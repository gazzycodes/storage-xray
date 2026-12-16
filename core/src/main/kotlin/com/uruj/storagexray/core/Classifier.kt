package com.uruj.storagexray.core

/** Broad categories for the storage ring. */
enum class Category(val label: String) {
    PHOTOS("Photos & videos"),
    CHATS("Chat media"),
    AUDIO("Music & audio"),
    DOCUMENTS("Documents"),
    DOWNLOADS("Downloads"),
    APKS("Install files"),
    OTHER("Other files"),
}

/** Media type, from the file extension. */
enum class MediaType { IMAGE, VIDEO, AUDIO, DOCUMENT, ARCHIVE, APK, OTHER }

/** Which chat app a file belongs to, if any. */
enum class ChatApp(val label: String) { WHATSAPP("WhatsApp"), WHATSAPP_BUSINESS("WhatsApp Business"), TELEGRAM("Telegram") }

/** The kind of chat media, from the chat app's own folder names. */
enum class ChatKind(val label: String) {
    IMAGES("Images"), VIDEOS("Videos"), VOICE_NOTES("Voice notes"), AUDIO("Audio"),
    DOCUMENTS("Documents"), STICKERS("Stickers"), GIFS("GIFs"), STATUSES("Saved statuses"), OTHER("Other")
}

/** What the classifier knows about one file. */
data class FileClass(
    val category: Category,
    val media: MediaType,
    val chat: ChatApp? = null,
    val chatKind: ChatKind? = null,
    /** True for files the user sent from a chat app (WhatsApp keeps them in a "Sent" folder). */
    val sent: Boolean = false,
    val screenshot: Boolean = false,
    val camera: Boolean = false,
    val download: Boolean = false,
    val hidden: Boolean = false,
)

object Classifier {
    private val IMAGE = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "dng", "raw", "avif")
    private val VIDEO = setOf("mp4", "mkv", "mov", "3gp", "webm", "avi", "m4v", "ts")
    private val AUDIO = setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac", "amr", "wma", "mid")
    private val DOC = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "odt", "ods", "odp", "csv", "epub", "rtf", "md")
    private val ARCHIVE = setOf("zip", "rar", "7z", "tar", "gz", "xz", "bz2")

    fun mediaType(ext: String): MediaType = when (ext.lowercase()) {
        in IMAGE -> MediaType.IMAGE
        in VIDEO -> MediaType.VIDEO
        in AUDIO -> MediaType.AUDIO
        in DOC -> MediaType.DOCUMENT
        in ARCHIVE -> MediaType.ARCHIVE
        "apk", "apks", "xapk", "apkm" -> MediaType.APK
        else -> MediaType.OTHER
    }

    /**
     * Classifies a path relative to its volume root, such as "DCIM/Camera/IMG_1.jpg" or
     * "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/Sent/IMG-1.jpg".
     */
    fun classify(relPath: String): FileClass {
        val p = relPath.trimStart('/')
        val lower = p.lowercase()
        val segs = lower.split('/')
        val name = segs.last()
        val ext = name.substringAfterLast('.', "")
        val media = mediaType(ext)
        val hidden = segs.dropLast(1).any { it.startsWith(".") }

        val chat = chatOf(lower)
        if (chat != null) {
            val kind = chatKindOf(chat, lower, media)
            val sent = segs.dropLast(1).contains("sent")
            return FileClass(Category.CHATS, media, chat, kind, sent = sent, hidden = hidden)
        }

        // A document someone filed in a "Screenshots" folder isn't a screenshot: only pictures and screen recordings are.
        val screenshot = (segs.dropLast(1).any { it == "screenshots" || it == "screenshot" } && (media == MediaType.IMAGE || media == MediaType.VIDEO)) ||
            (media == MediaType.IMAGE && (name.startsWith("screenshot_") || name.startsWith("screenshot-")))
        val camera = !screenshot && (lower.startsWith("dcim/camera/") || lower.startsWith("dcim/100andro/") ||
            (lower.startsWith("dcim/") && (name.startsWith("img_") || name.startsWith("vid_") || name.startsWith("pxl_"))))
        val download = segs.first() == "download" || segs.first() == "downloads"

        val category = when {
            media == MediaType.APK -> Category.APKS
            download -> Category.DOWNLOADS
            media == MediaType.IMAGE || media == MediaType.VIDEO -> Category.PHOTOS
            media == MediaType.AUDIO -> Category.AUDIO
            media == MediaType.DOCUMENT -> Category.DOCUMENTS
            else -> Category.OTHER
        }
        return FileClass(category, media, screenshot = screenshot, camera = camera, download = download, hidden = hidden)
    }

    private fun chatOf(lower: String): ChatApp? = when {
        lower.contains("com.whatsapp.w4b/") || lower.startsWith("whatsapp business/") -> ChatApp.WHATSAPP_BUSINESS
        lower.contains("com.whatsapp/") || lower.startsWith("whatsapp/") -> ChatApp.WHATSAPP
        lower.contains("org.telegram.messenger") || lower.startsWith("telegram/") -> ChatApp.TELEGRAM
        else -> null
    }

    private fun chatKindOf(chat: ChatApp, lower: String, media: MediaType): ChatKind {
        if (chat == ChatApp.TELEGRAM) return when {
            lower.contains("telegram images") -> ChatKind.IMAGES
            lower.contains("telegram video") -> ChatKind.VIDEOS
            lower.contains("telegram audio") -> if (media == MediaType.AUDIO && lower.endsWith(".ogg")) ChatKind.VOICE_NOTES else ChatKind.AUDIO
            lower.contains("telegram documents") -> ChatKind.DOCUMENTS
            lower.contains("telegram stickers") -> ChatKind.STICKERS
            else -> byMedia(media)
        }
        return when {
            lower.contains(" voice notes/") -> ChatKind.VOICE_NOTES
            lower.contains(" images/") -> ChatKind.IMAGES
            lower.contains(" video/") -> ChatKind.VIDEOS
            lower.contains(" animated gifs/") -> ChatKind.GIFS
            lower.contains(" stickers/") -> ChatKind.STICKERS
            lower.contains(" documents/") -> ChatKind.DOCUMENTS
            lower.contains(" audio/") -> ChatKind.AUDIO
            lower.contains("/.statuses/") || lower.contains("/statuses/") -> ChatKind.STATUSES
            else -> byMedia(media)
        }
    }

    private fun byMedia(media: MediaType) = when (media) {
        MediaType.IMAGE -> ChatKind.IMAGES
        MediaType.VIDEO -> ChatKind.VIDEOS
        MediaType.AUDIO -> ChatKind.AUDIO
        MediaType.DOCUMENT -> ChatKind.DOCUMENTS
        else -> ChatKind.OTHER
    }
}
