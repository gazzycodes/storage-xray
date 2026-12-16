package io.github.gazzycodes.storagexray.core

/** One file or folder in the safe bin. */
data class BinItem(
    val id: Long,
    val originalPath: String,
    val binPath: String,
    val size: Long,
    val binnedAt: Long,
    val expiresAt: Long,
    /** What put it there: "Exact duplicates", a rule's name, "Shrink" and so on. */
    val source: String,
    val isFolder: Boolean = false,
)

object BinMath {
    const val KEEP_DAYS = 7
    const val KEEP_MS = KEEP_DAYS * Units.DAY_MS

    fun expiry(binnedAt: Long, keepMs: Long = KEEP_MS): Long = binnedAt + keepMs

    fun expired(items: List<BinItem>, now: Long): List<BinItem> = items.filter { it.expiresAt <= now }

    /** Name used inside the bin: unique per item, keeps the extension so previews still work. */
    fun binName(id: Long, originalName: String): String {
        val safe = originalName.replace('/', '_').ifBlank { "file" }
        return "${id}__$safe"
    }

    /**
     * Where a restored file goes. If something now exists at the original path, the restored file gets
     * " (restored)" before its extension, then " (restored 2)" and so on. Never overwrites.
     */
    fun restoreTarget(original: String, exists: (String) -> Boolean, isFolder: Boolean = false): String {
        if (!exists(original)) return original
        val dir = original.substringBeforeLast('/')
        val name = original.substringAfterLast('/')
        val dot = if (isFolder) -1 else name.lastIndexOf('.')
        val (base, ext) = if (dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
        var n = 1
        while (true) {
            val label = if (n == 1) " (restored)" else " (restored $n)"
            val candidate = "$dir/$base$label$ext"
            if (!exists(candidate)) return candidate
            n++
        }
    }

    /** Space the bin will free, grouped by the day it frees it (start of day in ms, local). */
    fun freesByDay(items: List<BinItem>, zoneOffsetMs: Long): Map<Long, Long> =
        items.groupBy { Math.floorDiv(it.expiresAt + zoneOffsetMs, Units.DAY_MS) * Units.DAY_MS - zoneOffsetMs }
            .mapValues { (_, v) -> v.sumOf { it.size } }.toSortedMap()
}
