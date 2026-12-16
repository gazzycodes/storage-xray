package io.github.gazzycodes.storagexray.core

/** How safe a file is to remove, with the reason shown to the user. */
enum class Safety(val label: String) {
    /** An extra copy, a leftover or a file that is easy to get back. Pre-selected. */
    SAFE("Safe"),
    /** Probably fine, but worth a look. Not pre-selected. */
    CHECK("Check"),
    /** Could be the only copy of something personal. Never pre-selected. */
    CAREFUL("Careful"),
}

/** The cleanup finders. Each one makes one group of candidates. */
enum class FinderKind(val title: String, val blurb: String) {
    DUPLICATES("Exact duplicates", "Files saved more than once. One copy of each is kept."),
    CROSS_APP("Copies across apps", "The same file kept by WhatsApp, Telegram, Downloads or the gallery."),
    SIMILAR("Similar photos", "Bursts and retakes. The sharpest of each set is kept."),
    BLURRY("Blurry photos", "Photos that look out of focus or shaken."),
    SCREENSHOTS("Old screenshots", "Screenshots older than 90 days."),
    FORWARDS("Likely forwards", "Chat images with no camera details that arrived more than once."),
    CHAT_MEDIA("Chat media", "Everything WhatsApp and Telegram saved, by type."),
    LARGE_VIDEOS("Large videos", "Videos over 100 MB."),
    LARGE_FILES("Large files", "Any file over 250 MB."),
    OLD_DOWNLOADS("Old downloads", "Files in Download not changed for 60 days."),
    INSTALLED_APKS("Install files", "APK files for apps that are already installed."),
    LEFTOVERS("Leftovers", "Folders left behind by apps that are no longer installed."),
    EMPTY_FOLDERS("Empty folders", "Folders with nothing inside. They take no space, so removing them only tidies up."),
}

data class Candidate(
    val file: FileEntry,
    val safety: Safety,
    val reason: String,
    val preselected: Boolean = safety == Safety.SAFE,
    /** For folders (leftovers, empty folders) the whole folder is binned. */
    val isFolder: Boolean = false,
)

data class CandidateGroup(val kind: FinderKind, val candidates: List<Candidate>, val subtitle: String = kind.blurb) {
    val totalBytes: Long get() = candidates.sumOf { it.file.size }
    val preselectedBytes: Long get() = candidates.filter { it.preselected }.sumOf { it.file.size }
}

object SafetyRules {
    const val OLD_SCREENSHOT_DAYS = 90
    const val OLD_DOWNLOAD_DAYS = 60
    const val LARGE_VIDEO = 100 * Units.MB
    const val LARGE_FILE = 250 * Units.MB

    fun forDuplicateExtra(extra: FileEntry, keep: FileEntry, relKeep: String): Candidate =
        Candidate(extra, Safety.SAFE, "Exact copy of $relKeep")

    fun forSimilarExtra(p: PhotoPrint, keep: PhotoPrint): Candidate {
        val gap = kotlin.math.abs(p.file.modified - keep.file.modified) / 1000
        val sharper = keep.sharpness > p.sharpness * 1.2
        return Candidate(p.file, Safety.CHECK,
            if (sharper) "Taken ${gap}s from a sharper version that is kept" else "Taken ${gap}s from a near-identical photo that is kept")
    }

    fun forBlurry(f: FileEntry, cls: FileClass): Candidate =
        Candidate(f, if (cls.camera) Safety.CAREFUL else Safety.CHECK, "Looks blurry", preselected = false)

    fun forLargeVideo(f: FileEntry, cls: FileClass): Candidate = when {
        cls.camera -> Candidate(f, Safety.CAREFUL, "Your own video, possibly the only copy")
        cls.chat != null -> Candidate(f, Safety.CHECK, "${cls.chat.label} ${if (cls.sent) "sent" else "received"} video")
        else -> Candidate(f, Safety.CHECK, "Large video")
    }

    fun forChat(f: FileEntry, cls: FileClass, now: Long): Candidate {
        val age = ageDays(f, now)
        val who = if (cls.sent) "You sent this" else "Received"
        return when (cls.chatKind) {
            ChatKind.STICKERS, ChatKind.GIFS -> Candidate(f, Safety.SAFE, "$who, ${cls.chatKind.label.lowercase()} come back when used")
            ChatKind.DOCUMENTS -> Candidate(f, Safety.CAREFUL, "$who, ${age} days ago. Documents can be important", preselected = false)
            ChatKind.VOICE_NOTES -> Candidate(f, Safety.CHECK, "$who, ${age} days ago", preselected = false)
            else -> Candidate(f, Safety.CHECK, "$who, ${age} days ago", preselected = false)
        }
    }

    fun ageDays(f: FileEntry, now: Long): Long = ((now - f.modified) / Units.DAY_MS).coerceAtLeast(0)
}
