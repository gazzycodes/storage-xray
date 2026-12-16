package com.uruj.storagexray.core

/** Where, inside a well-known app, its storage can be capped or reviewed. Menus vary a little by app version. */
data class AppTip(
    val pkg: String,
    val where: String,
    val why: String,
    /**
     * Set only for apps confirmed to keep their cache inside their data, where Android counts it as data
     * and not cache. Names what that cache holds, like "song cache".
     */
    val cacheInData: String? = null,
)

object KnownApps {
    val tips: Map<String, AppTip> = listOf(
        AppTip("com.spotify.music",
            "In Spotify: Settings, then Data-saving and offline, then Storage (just Storage on older versions). Lower Cache limit, or tap Clear cache. Your downloads are listed there too.",
            "Spotify keeps songs you streamed in a cache inside its own data, so Android counts it as data, not cache. It fills again as you listen, up to the Cache limit you set.",
            cacheInData = "song cache"),
        AppTip("org.telegram.messenger",
            "In Telegram: Settings, then Data and Storage, then Storage Usage. Set Keep Media to 1 week and lower Maximum Cache Size.",
            "Telegram saves every photo and video you scroll past. A cache limit makes it clean up on its own."),
        AppTip("org.telegram.messenger.web",
            "In Telegram: Settings, then Data and Storage, then Storage Usage. Set Keep Media to 1 week and lower Maximum Cache Size.",
            "Telegram saves every photo and video you scroll past. A cache limit makes it clean up on its own."),
        AppTip("com.whatsapp",
            "In WhatsApp: Settings, then Storage and data. Use Manage storage for the biggest chats, and turn off Media auto-download on mobile data.",
            "WhatsApp saves every photo, video and voice note in every chat. Auto-download is what keeps it growing."),
        AppTip("com.whatsapp.w4b",
            "In WhatsApp Business: Settings, then Storage and data. Use Manage storage, and turn off Media auto-download.",
            "Every chat's media is saved on the phone until you remove it."),
        AppTip("com.google.android.youtube",
            "In YouTube: You, then Downloads. Remove videos you've watched.",
            "YouTube's cache is rebuilt as you watch. Downloads are what stay."),
        AppTip("com.instagram.android",
            "Instagram has no setting to cap its cache.",
            "Instagram keeps pictures and videos from your feed and fills its cache again within days of clearing."),
        AppTip("com.zhiliaoapp.musically",
            "In TikTok: Profile, then the menu, then Settings and privacy, then Free up space.",
            "TikTok preloads videos ahead of you, so its cache comes back quickly."),
        AppTip("com.android.chrome",
            "In Chrome: Settings, then Privacy and security, then Delete browsing data, and choose Cached images and files.",
            "Chrome caches pages you visit. Site storage for heavy sites is under Settings, then Site settings."),
        AppTip("com.google.android.apps.photos",
            "In Google Photos: tap your profile picture, then Free up space. It removes photos from the phone that are already backed up.",
            "Photos keeps thumbnails in its cache. The originals on the phone are counted under Photos & videos."),
        AppTip("com.google.android.gm",
            "In Gmail: Settings, then your account, then Days of mail to sync.",
            "Gmail keeps a copy of recent mail and attachments on the phone."),
        AppTip("com.google.android.apps.maps",
            "In Maps: tap your profile picture, then Offline maps. Delete areas you don't need.",
            "Offline maps can each take hundreds of MB."),
        AppTip("com.facebook.katana",
            "Facebook has no setting to cap its cache.",
            "Facebook stores images and videos from your feed and refills its cache as you scroll."),
        AppTip("com.snapchat.android",
            "In Snapchat: Settings, then Clear Data, then Clear Cache.",
            "Snapchat preloads stories and refills its cache when you open it."),
        AppTip("com.netflix.mediaclient",
            "In Netflix: My Netflix, then Downloads.",
            "Downloaded episodes stay until you delete them or they expire."),
        AppTip("com.amazon.avod.thirdpartyclient",
            "In Prime Video: My Stuff, then Downloads.",
            "Downloaded videos stay until you delete them."),
        AppTip("com.jio.media.jiobeats",
            "In JioSaavn: My Library, then Downloads.",
            "Downloaded songs stay on the phone until removed."),
        AppTip("com.android.vending",
            "In Android: Settings, then Apps, then Google Play Store, then Storage, then Clear cache.",
            "Play Store's cache holds temporary files it downloaded. Clearing it doesn't sign you out or remove any app, and Android also trims caches on its own when space runs low."),
    ).associateBy { it.pkg }

    fun tip(pkg: String): AppTip? = tips[pkg]
}
