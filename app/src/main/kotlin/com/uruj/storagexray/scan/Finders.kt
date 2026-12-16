package com.uruj.storagexray.scan

import android.content.pm.PackageManager
import android.os.Build
import com.uruj.storagexray.core.Candidate
import com.uruj.storagexray.core.CandidateGroup
import com.uruj.storagexray.core.Category
import com.uruj.storagexray.core.ChatApp
import com.uruj.storagexray.core.ChatKind
import com.uruj.storagexray.core.Classifier
import com.uruj.storagexray.core.DuplicateFinder
import com.uruj.storagexray.core.FileClass
import com.uruj.storagexray.core.FileEntry
import com.uruj.storagexray.core.FinderKind
import com.uruj.storagexray.core.Ghosts
import com.uruj.storagexray.core.ImageMath
import com.uruj.storagexray.core.MediaType
import com.uruj.storagexray.core.Safety
import com.uruj.storagexray.core.SafetyRules
import com.uruj.storagexray.core.SimilarPhotos
import com.uruj.storagexray.core.Units
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

/** Where a file lives, for "copies across apps". */
private enum class Area { CAMERA, GALLERY, WHATSAPP, TELEGRAM, DOWNLOADS, OTHER }

/** What the cleanup finders found in one scan, plus breakdowns for the X-ray screen. */
data class CleanReport(
    val time: Long,
    val groups: List<CandidateGroup>,
    val byCategory: Map<Category, Long>,
    val chats: Map<ChatApp, Map<ChatKind, Long>>,
    val chatSentBytes: Map<ChatApp, Long>,
    val photosAnalysed: Int,
    /** Files in Android/media/<app> of installed apps on the phone. Android already counts these in that app's data. */
    val appMediaBytes: Long = 0,
    /** Files on other drives, like an SD card. They are not part of the phone's used space. */
    val otherDriveBytes: Long = 0,
) {
    fun group(kind: FinderKind) = groups.firstOrNull { it.kind == kind }

    companion object { val EMPTY = CleanReport(0, emptyList(), emptyMap(), emptyMap(), emptyMap(), 0) }
}

/**
 * Turns a scan into review groups. Nothing here deletes anything; every candidate carries a safety
 * level and a plain reason. Files under Android/data, Android/obb and other apps' private folders are
 * never offered, except chat media and whole leftover folders of uninstalled apps.
 */
class Finders(
    private val pm: PackageManager,
    private val analyzer: PhotoAnalyzer,
    private val onStep: (String) -> Unit = {},
    /** Called with every group except the photo ones, before the slow photo pass starts. */
    private val onPartial: (CleanReport) -> Unit = {},
    private val onPhotos: (done: Int, total: Int) -> Unit = { _, _ -> },
) {
    /**
     * [appData] is each app's data without cache, from the latest snapshot. It decides, per app, whether
     * Android counted its Android/media folder in that data: the docs say it does, and when the data is at
     * least as big as the folder we take that as confirmed and don't count the folder again. When the data
     * is smaller, Android can't have counted it, so the folder stays in the file categories.
     */
    suspend fun run(scan: ScanResult, now: Long = System.currentTimeMillis(), appData: Map<String, Long> = emptyMap()): CleanReport {
        val vols = scan.volumes
        val rel = HashMap<String, String>(scan.files.size * 2)
        val cls = HashMap<String, FileClass>(scan.files.size * 2)
        val byCategory = HashMap<Category, Long>()
        var appMediaBytes = 0L
        var otherDrive = 0L
        val installedCache = HashMap<String, Boolean>()
        fun installed(pkg: String) = installedCache.getOrPut(pkg) { AppStats.isInstalled(pm, pkg) }
        val phoneRoot = vols.firstOrNull { it.primary }?.root
        val countedCache = HashMap<String, Boolean>()
        fun mediaCounted(pkg: String) = countedCache.getOrPut(pkg) {
            val folder = phoneRoot?.let { scan.folderSizes["$it/Android/media/$pkg"] } ?: 0L
            val data = appData[pkg] ?: return@getOrPut false
            data >= folder * 9 / 10
        }
        val chats = HashMap<ChatApp, HashMap<ChatKind, Long>>()
        val chatSent = HashMap<ChatApp, Long>()
        val offerable = ArrayList<FileEntry>(scan.files.size)
        for (f in scan.files) {
            val r = Volumes.relative(f.path, vols)
            val c = Classifier.classify(r)
            rel[f.path] = r; cls[f.path] = c
            // Android's app sizes already include Android/data, Android/obb and Android/media/<app> on the
            // phone's own storage, so counting them here too would count them twice.
            val onPhone = Volumes.of(f.path, vols)?.primary != false
            val inPrivate = r.startsWith("Android/data/", true) || r.startsWith("Android/obb/", true)
            val mediaPkg = if (r.startsWith("Android/media/", true)) r.split('/').getOrNull(2) else null
            val appMedia = onPhone && mediaPkg != null && installed(mediaPkg) && mediaCounted(mediaPkg)
            when {
                !onPhone -> otherDrive += f.size
                appMedia -> appMediaBytes += f.size
                !inPrivate -> byCategory.merge(c.category, f.size, Long::plus)
            }
            val chat = c.chat
            if (chat != null) {
                chats.getOrPut(chat) { HashMap() }.merge(c.chatKind ?: ChatKind.OTHER, f.size, Long::plus)
                if (c.sent) chatSent.merge(chat, f.size, Long::plus)
            }
            val inAndroid = r.startsWith("Android/", ignoreCase = true)
            if (!inAndroid || c.chat != null) offerable += f
        }
        coroutineContext.ensureActive()

        val groups = ArrayList<CandidateGroup>()

        // Exact duplicates, split into same-place copies and copies kept by different apps.
        onStep("Looking for exact copies")
        val dupFinder = DuplicateFinder(Hashing::quick, Hashing::full)
        val dups = dupFinder.find(offerable.filter { cls[it.path]?.chatKind != ChatKind.OTHER || cls[it.path]?.chat == null })
        coroutineContext.ensureActive()
        val same = ArrayList<Candidate>()
        val cross = ArrayList<Candidate>()
        for (g in dups) {
            val areas = g.files.map { area(rel[it.path] ?: it.path) }.toSet()
            val target = if (areas.size > 1) cross else same
            for (e in g.extras) target += SafetyRules.forDuplicateExtra(e, g.keep, rel[g.keep.path] ?: g.keep.path)
        }
        if (same.isNotEmpty()) groups += CandidateGroup(FinderKind.DUPLICATES, same)
        if (cross.isNotEmpty()) groups += CandidateGroup(FinderKind.CROSS_APP, cross)
        val dupExtras = (same + cross).mapTo(HashSet()) { it.file.path }

        // Screenshots, downloads, big files.
        onStep("Sorting files")
        val shots = ArrayList<Candidate>(); val downloads = ArrayList<Candidate>(); val bigVideos = ArrayList<Candidate>()
        val bigFiles = ArrayList<Candidate>(); val chat = ArrayList<Candidate>(); val apks = ArrayList<Candidate>()
        for (f in offerable) {
            val c = cls.getValue(f.path)
            val age = SafetyRules.ageDays(f, now)
            when {
                c.media == MediaType.APK -> apkCandidate(f)?.let { apks += it }
                c.screenshot && age >= SafetyRules.OLD_SCREENSHOT_DAYS -> shots += Candidate(f, Safety.CHECK, "Screenshot from $age days ago")
                c.download && age >= SafetyRules.OLD_DOWNLOAD_DAYS -> downloads += Candidate(f, Safety.CHECK, "Downloaded and untouched for $age days")
            }
            if (c.chat != null && c.chatKind != ChatKind.OTHER) chat += SafetyRules.forChat(f, c, now)
            if (c.media == MediaType.VIDEO && f.size >= SafetyRules.LARGE_VIDEO) bigVideos += SafetyRules.forLargeVideo(f, c)
            else if (f.size >= SafetyRules.LARGE_FILE) bigFiles += Candidate(f, Safety.CHECK, "${Units.bytes(f.size)} ${c.media.name.lowercase()} file")
        }
        if (shots.isNotEmpty()) groups += CandidateGroup(FinderKind.SCREENSHOTS, shots.sortedBy { it.file.modified })
        if (downloads.isNotEmpty()) groups += CandidateGroup(FinderKind.OLD_DOWNLOADS, downloads.sortedByDescending { it.file.size })
        if (apks.isNotEmpty()) groups += CandidateGroup(FinderKind.INSTALLED_APKS, apks)
        if (bigVideos.isNotEmpty()) groups += CandidateGroup(FinderKind.LARGE_VIDEOS, bigVideos.sortedByDescending { it.file.size })
        if (bigFiles.isNotEmpty()) groups += CandidateGroup(FinderKind.LARGE_FILES, bigFiles.sortedByDescending { it.file.size })
        if (chat.isNotEmpty()) groups += CandidateGroup(FinderKind.CHAT_MEDIA, chat.sortedByDescending { it.file.size })

        // Leftovers of uninstalled apps, and empty folders.
        val left = Ghosts.find(scan.folderSizes, { AppStats.isInstalled(pm, it) }).map {
            Candidate(FileEntry(it.path, it.bytes, File(it.path).lastModified()), Safety.CHECK,
                "Left by ${it.pkg}, which isn't installed", preselected = false, isFolder = true)
        }
        if (left.isNotEmpty()) groups += CandidateGroup(FinderKind.LEFTOVERS, left)
        val empty = scan.emptyFolders.filter { isRemovableEmpty(Volumes.relative(it, vols)) }
            .map { Candidate(FileEntry(it, 0, File(it).lastModified()), Safety.SAFE, "Nothing inside", isFolder = true) }
        if (empty.isNotEmpty()) groups += CandidateGroup(FinderKind.EMPTY_FOLDERS, empty)

        // Photos: similar sets, blurry shots, likely forwards.
        onPartial(CleanReport(now, groups.sortedByDescending { it.preselectedBytes * 4 + it.totalBytes }, byCategory, chats, chatSent, 0, appMediaBytes, otherDrive))
        onStep("Checking photos")
        val facts = analyzer.analyse(offerable) { done, total -> onPhotos(done, total) }
        coroutineContext.ensureActive()
        val factByPath = facts.associateBy { it.print.file.path }
        val ownPhotos = facts.filter { val c = cls[it.print.file.path]; c != null && c.chat == null && !c.screenshot && it.print.file.path !in dupExtras }
        val similar = SimilarPhotos.group(ownPhotos.map { it.print }).flatMap { g -> g.extras.map { SafetyRules.forSimilarExtra(it, g.keep) } }
        if (similar.isNotEmpty()) groups += CandidateGroup(FinderKind.SIMILAR, similar)
        val similarPaths = similar.mapTo(HashSet()) { it.file.path }

        val blurry = facts.filter {
            val p = it.print.file.path
            val c = cls[p]
            it.print.sharpness < ImageMath.BLURRY_BELOW && c != null && c.chatKind != ChatKind.STICKERS &&
                !c.screenshot && p !in dupExtras && p !in similarPaths && it.print.file.extension != "png"
        }.map { SafetyRules.forBlurry(it.print.file, cls.getValue(it.print.file.path).copy(camera = it.camera)) }
        if (blurry.isNotEmpty()) groups += CandidateGroup(FinderKind.BLURRY, blurry)

        // Forwards: received chat images with no camera details whose look appears more than once.
        val chatImages = facts.filter { val c = cls[it.print.file.path]; c?.chat != null && !c.sent && c.chatKind == ChatKind.IMAGES && !it.camera }
        val seen = HashMap<Long, Int>()
        for (p in chatImages) seen.merge(p.print.hash, 1, Int::plus)
        val forwards = chatImages.filter { (seen[it.print.hash] ?: 0) > 1 && it.print.file.path !in dupExtras }
            .map { Candidate(it.print.file, Safety.CHECK, "Received ${(seen[it.print.hash] ?: 2)} times, no camera details") }
        if (forwards.isNotEmpty()) groups += CandidateGroup(FinderKind.FORWARDS, forwards)

        return CleanReport(now, groups.sortedByDescending { it.preselectedBytes * 4 + it.totalBytes }, byCategory, chats, chatSent, facts.size, appMediaBytes, otherDrive)
    }

    private fun apkCandidate(f: FileEntry): Candidate? {
        val info = runCatching { pm.getPackageArchiveInfo(f.path, 0) }.getOrNull()
            ?: return Candidate(f, Safety.CHECK, "Install file that can't be read")
        val installed = runCatching { pm.getPackageInfo(info.packageName, 0) }.getOrNull()
            ?: return Candidate(f, Safety.CHECK, "Installs ${info.packageName}, which isn't installed")
        val apkVer = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        val have = if (Build.VERSION.SDK_INT >= 28) installed.longVersionCode else @Suppress("DEPRECATION") installed.versionCode.toLong()
        return if (have >= apkVer) Candidate(f, Safety.SAFE, "Already installed, same or newer version")
        else Candidate(f, Safety.CHECK, "Newer than the installed version")
    }

    private fun area(rel: String): Area {
        val l = rel.lowercase()
        return when {
            l.startsWith("dcim/") -> Area.CAMERA
            l.contains("whatsapp") -> Area.WHATSAPP
            l.contains("telegram") -> Area.TELEGRAM
            l.startsWith("download") -> Area.DOWNLOADS
            l.startsWith("pictures/") || l.startsWith("movies/") -> Area.GALLERY
            else -> Area.OTHER
        }
    }

    private val standard = setOf("dcim", "download", "downloads", "pictures", "music", "movies", "documents", "alarms",
        "notifications", "ringtones", "podcasts", "audiobooks", "recordings", "android")

    private fun isRemovableEmpty(rel: String): Boolean {
        val segs = rel.trim('/').split('/')
        if (rel.isBlank()) return false
        if (segs.first().lowercase() == "android") return false
        if (segs.any { it.startsWith(".") }) return false // apps often keep hidden marker folders on purpose
        if (segs.size == 1 && segs[0].lowercase() in standard) return false
        if (segs.size == 2 && segs[0].lowercase() == "dcim" && segs[1].lowercase() == "camera") return false
        return true
    }
}
