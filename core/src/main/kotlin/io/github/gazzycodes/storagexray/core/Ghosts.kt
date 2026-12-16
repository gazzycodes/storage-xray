package io.github.gazzycodes.storagexray.core

/** A folder that belongs to an app that is no longer installed. */
data class Leftover(val path: String, val pkg: String, val bytes: Long)

object Ghosts {
    private val PKG = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+){1,}$")

    /** Folders in the storage root that known apps create, by package. */
    val KNOWN_ROOT_FOLDERS = mapOf(
        "Telegram" to "org.telegram.messenger",
        "WhatsApp" to "com.whatsapp",
        "WhatsApp Business" to "com.whatsapp.w4b",
        "Snapseed" to "com.niksoftware.snapseed",
        "VidMate" to "com.nemo.vidmate",
        "SHAREit" to "com.lenovo.anyshare.gps",
        "Xender" to "cn.xender",
        "TikTok" to "com.zhiliaoapp.musically",
        "PicsArt" to "com.picsart.studio",
        "InShot" to "com.camerasideas.instashot",
        "CapCut" to "com.lemon.lvoverseas",
        "Truecaller" to "com.truecaller",
        "MX Player" to "com.mxtech.videoplayer.ad",
    )

    fun looksLikePackage(name: String): Boolean = PKG.matches(name) && !name.startsWith(".")

    /**
     * [folders] maps a folder's absolute path to its size. A folder counts as a leftover when its name is a
     * package name (Android/data, Android/media, Android/obb) or a known app folder in the storage root,
     * and that package is not installed. [isInstalled] must cover every user on the phone the app can see.
     */
    fun find(folders: Map<String, Long>, isInstalled: (String) -> Boolean, ownPackagePrefix: String = "io.github.gazzycodes.storagexray"): List<Leftover> {
        val out = mutableListOf<Leftover>()
        for ((path, size) in folders) {
            val name = path.trimEnd('/').substringAfterLast('/')
            val parent = path.trimEnd('/').substringBeforeLast('/').substringAfterLast('/')
            val grand = path.trimEnd('/').substringBeforeLast('/').substringBeforeLast('/').substringAfterLast('/')
            val pkg = when {
                grand.equals("Android", true) && parent in setOf("data", "media", "obb") && looksLikePackage(name) -> name
                else -> KNOWN_ROOT_FOLDERS[name]?.takeIf { isRootFolder(path) }
            } ?: continue
            if (pkg.startsWith(ownPackagePrefix)) continue
            if (!isInstalled(pkg)) out += Leftover(path, pkg, size)
        }
        return out.sortedByDescending { it.bytes }
    }

    /** /storage/emulated/0/Telegram or /storage/XXXX-XXXX/Telegram. */
    private fun isRootFolder(path: String): Boolean {
        val segs = path.trim('/').split('/')
        return (segs.size == 4 && segs[0] == "storage" && segs[1] == "emulated") || (segs.size == 3 && segs[0] == "storage")
    }
}
