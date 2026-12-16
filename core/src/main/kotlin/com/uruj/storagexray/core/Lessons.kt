package com.uruj.storagexray.core

/** Short explanations shown when they apply. [id] is stable, so the app can remember which were read. */
data class Lesson(val id: String, val title: String, val body: String)

object Lessons {
    val CACHE = Lesson("cache", "What cache is",
        "Cache is a copy of things an app already fetched, kept so it opens faster and uses less data. " +
            "Clearing it is safe: nothing personal is lost, and Android trims it on its own when space runs low. " +
            "But the app fills it again as you use it.")
    val REFILL = Lesson("refill", "Why clearing cache doesn't last",
        "Streaming and social apps refill their cache within days. Clearing them again and again only costs data. " +
            "A limit inside the app, or removing old downloads, is what keeps space free. Some apps, like Spotify, keep " +
            "their cache inside their data, where Android can't label it as cache, so Storage X-ray watches both: a big " +
            "drop that grows back within a week counts as a refill.")
    val DATA = Lesson("data", "Why an app's data can be bigger than the app",
        "The app itself is the program. Its data is everything it saved since: downloads, offline songs, chats, " +
            "game levels, databases, and its folder in Android/media (WhatsApp keeps its photos there). Some apps also " +
            "keep a cache in it. Clearing data resets the app like new, so it is never done here.")
    val WHATSAPP = Lesson("whatsapp", "Where WhatsApp media lives",
        "WhatsApp saves photos, videos, voice notes and documents in Android/media/com.whatsapp. Files you sent " +
            "are in Sent folders, and are often copies of photos already in your gallery.")
    val ANDROID_DATA = Lesson("android_data", "What Android/data is",
        "Since Android 11, each app's private folder in Android/data is hidden from other apps. Sizes still show " +
            "here from Android's own figures. With Shizuku, Storage X-ray can look inside.")
    val SAFE_BIN = Lesson("safe_bin", "How the safe bin works",
        "Cleaned files are moved to a hidden folder on the same drive for 7 days (you can change this in Settings), then removed. Restore puts them " +
            "back where they were. Space is only freed when the bin empties.")
    val SYSTEM = Lesson("system", "What \"System\" means",
        "What's left once apps and your files are counted: Android itself, space kept for updates, other users " +
            "or a work profile, and files the scan couldn't see. Most of it can't be cleaned, and it grows a little " +
            "with each system update.")
    val FORECAST = Lesson("forecast", "How the full-by date works",
        "It draws a straight line through the last 14 days of used space and finds where free space drops to " +
            "500 MB. One big download can move it a lot, so it settles after a few days.")
    val DUPLICATES = Lesson("duplicates", "How duplicates are found",
        "Files of the same size are compared by their content, not their names, so a file renamed or saved " +
            "by two apps is still found. The copy in your camera folder, or the oldest one, is kept.")

    val all = listOf(CACHE, REFILL, DATA, WHATSAPP, ANDROID_DATA, SAFE_BIN, SYSTEM, FORECAST, DUPLICATES)
    fun byId(id: String) = all.firstOrNull { it.id == id }
}
