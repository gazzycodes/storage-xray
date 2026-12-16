package io.github.gazzycodes.storagexray.core

/** What a cleanup rule looks at. */
enum class RuleTarget(val label: String) {
    WHATSAPP_VIDEOS("WhatsApp videos"),
    WHATSAPP_IMAGES("WhatsApp images"),
    WHATSAPP_DOCUMENTS("WhatsApp documents"),
    WHATSAPP_VOICE("WhatsApp voice notes"),
    WHATSAPP_ALL("All WhatsApp media"),
    TELEGRAM_ALL("All Telegram media"),
    TELEGRAM_DOCUMENTS("Telegram documents"),
    SCREENSHOTS("Screenshots"),
    DOWNLOADS("Downloads"),
    APKS("APK files"),
    FOLDER("A folder"),
}

enum class SentFilter(val label: String) { ANY("Sent or received"), SENT("Only sent"), RECEIVED("Only received") }
enum class RuleAction(val label: String) { BIN("Move to safe bin"), NOTIFY("Only tell me") }

data class Rule(
    val id: Long = 0,
    val name: String,
    val target: RuleTarget,
    /** For [RuleTarget.FOLDER]: path relative to the volume root, such as "Movies/Edits". */
    val folder: String = "",
    val olderThanDays: Int = 30,
    val minBytes: Long = 0,
    val sent: SentFilter = SentFilter.ANY,
    val action: RuleAction = RuleAction.BIN,
    val enabled: Boolean = false,
)

object RuleEngine {
    fun matches(rule: Rule, relPath: String, f: FileEntry, cls: FileClass, now: Long): Boolean {
        if (SafetyRules.ageDays(f, now) < rule.olderThanDays) return false
        if (f.size < rule.minBytes) return false
        when (rule.sent) {
            SentFilter.SENT -> if (!cls.sent) return false
            SentFilter.RECEIVED -> if (cls.sent) return false
            SentFilter.ANY -> {}
        }
        val wa = cls.chat == ChatApp.WHATSAPP || cls.chat == ChatApp.WHATSAPP_BUSINESS
        return when (rule.target) {
            RuleTarget.WHATSAPP_VIDEOS -> wa && cls.chatKind == ChatKind.VIDEOS
            RuleTarget.WHATSAPP_IMAGES -> wa && cls.chatKind == ChatKind.IMAGES
            RuleTarget.WHATSAPP_DOCUMENTS -> wa && cls.chatKind == ChatKind.DOCUMENTS
            RuleTarget.WHATSAPP_VOICE -> wa && cls.chatKind == ChatKind.VOICE_NOTES
            // Database backups and other non-media files in the WhatsApp folder are never touched.
            RuleTarget.WHATSAPP_ALL -> wa && cls.chatKind != null && cls.chatKind != ChatKind.OTHER
            RuleTarget.TELEGRAM_ALL -> cls.chat == ChatApp.TELEGRAM
            RuleTarget.TELEGRAM_DOCUMENTS -> cls.chat == ChatApp.TELEGRAM && cls.chatKind == ChatKind.DOCUMENTS
            RuleTarget.SCREENSHOTS -> cls.screenshot
            RuleTarget.DOWNLOADS -> cls.download
            RuleTarget.APKS -> cls.media == MediaType.APK
            RuleTarget.FOLDER -> rule.folder.isNotBlank() &&
                relPath.trimStart('/').lowercase().startsWith(rule.folder.trim('/').lowercase() + "/")
        }
    }

    /** Ready-made rules, off until the user switches them on. */
    val presets = listOf(
        Rule(name = "WhatsApp videos older than 30 days", target = RuleTarget.WHATSAPP_VIDEOS, olderThanDays = 30),
        Rule(name = "Received WhatsApp images older than 90 days", target = RuleTarget.WHATSAPP_IMAGES, olderThanDays = 90, sent = SentFilter.RECEIVED),
        Rule(name = "Screenshots older than 90 days", target = RuleTarget.SCREENSHOTS, olderThanDays = 90),
        Rule(name = "APK files older than 7 days", target = RuleTarget.APKS, olderThanDays = 7),
        Rule(name = "Telegram documents older than 60 days", target = RuleTarget.TELEGRAM_DOCUMENTS, olderThanDays = 60),
        Rule(name = "Downloads untouched for 180 days", target = RuleTarget.DOWNLOADS, olderThanDays = 180, action = RuleAction.NOTIFY),
    )
}
