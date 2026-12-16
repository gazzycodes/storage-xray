package com.uruj.storagexray.core

/** A folder that belongs to an app that is no longer installed. */
data class Leftover(val path: String, val pkg: String, val bytes: Long)

object Ghosts {
    private val PKG = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+){1,}$")

    /**
     * Folders in the storage root that known apps create, with every package known to use each one
     * (forks and paid editions included). It is a leftover only when none of them is installed.
     */
    val KNOWN_ROOT_FOLDERS: Map<String, List<String>> = mapOf(
        "Telegram" to listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram", "org.telegram.plus", "tw.nekomimi.nekogram"),
        "WhatsApp" to listOf("com.whatsapp"),
        "WhatsApp Business" to listOf("com.whatsapp.w4b"),
        "Snapseed" to listOf("com.niksoftware.snapseed"),
        "VidMate" to listOf("com.nemo.vidmate"),
        "SHAREit" to listOf("com.lenovo.anyshare.gps", "shareit.lite"),
        "Xender" to listOf("cn.xender"),
        "TikTok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        "PicsArt" to listOf("com.picsart.studio"),
        "InShot" to listOf("com.camerasideas.instashot"),
        "CapCut" to listOf("com.lemon.lvoverseas"),
        "Truecaller" to listOf("com.truecaller"),
        "MX Player" to listOf("com.mxtech.videoplayer.ad", "com.mxtech.videoplayer.pro"),
    )

    fun looksLikePackage(name: String): Boolean = PKG.matches(name) && !name.startsWith(".")

    /**
     * [folders] maps a folder's absolute path to its size. A folder counts as a leftover when its name is a
     * package name (Android/data, Android/media, Android/obb) or a known app folder in the storage root,
     * and that package is not installed. [isInstalled] must cover every user on the phone the app can see.
     */
    fun find(folders: Map<String, Long>, isInstalled: (String) -> Boolean, ownPackagePrefix: String = "com.uruj.storagexray"): List<Leftover> {
        val out = mutableListOf<Leftover>()
        for ((path, size) in folders) {
            val name = path.trimEnd('/').substringAfterLast('/')
            val parent = path.trimEnd('/').substringBeforeLast('/').substringAfterLast('/')
            val grand = path.trimEnd('/').substringBeforeLast('/').substringBeforeLast('/').substringAfterLast('/')
            val pkgs = when {
                grand.equals("Android", true) && parent in setOf("data", "media", "obb") && looksLikePackage(name) -> listOf(name)
                else -> KNOWN_ROOT_FOLDERS[name]?.takeIf { isRootFolder(path) }
            } ?: continue
            if (pkgs.any { it.startsWith(ownPackagePrefix) }) continue
            if (pkgs.none(isInstalled)) out += Leftover(path, pkgs.first(), size)
        }
        return out.sortedByDescending { it.bytes }
    }

    /** /storage/emulated/0/Telegram or /storage/XXXX-XXXX/Telegram. */
    private fun isRootFolder(path: String): Boolean {
        val segs = path.trim('/').split('/')
        return (segs.size == 4 && segs[0] == "storage" && segs[1] == "emulated") || (segs.size == 3 && segs[0] == "storage")
    }
}
