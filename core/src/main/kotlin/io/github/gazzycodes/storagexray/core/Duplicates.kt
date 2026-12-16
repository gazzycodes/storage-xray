package io.github.gazzycodes.storagexray.core

/** A set of files with identical content. [keep] is the copy kept by default. */
data class DuplicateGroup(val files: List<FileEntry>, val keep: FileEntry, val hash: String) {
    val size: Long get() = keep.size
    /** Space freed by binning every copy except [keep]. */
    val wasted: Long get() = size * (files.size - 1)
    val extras: List<FileEntry> get() = files.filter { it.path != keep.path }
}

/**
 * Exact duplicate finder. Files are grouped by size first, then by a quick hash of their first and last
 * blocks, then by a full hash, so only real candidates are read in full. Hashers are passed in so the
 * logic runs on a plain JVM in tests; they return null for a file that can't be read (it is then skipped).
 */
class DuplicateFinder(
    private val quickHash: (FileEntry) -> String?,
    private val fullHash: (FileEntry) -> String?,
    private val minSize: Long = 10 * Units.KB,
) {
    fun find(files: List<FileEntry>, cancelled: () -> Boolean = { false }): List<DuplicateGroup> {
        val out = mutableListOf<DuplicateGroup>()
        val bySize = files.asSequence().filter { it.size >= minSize }.groupBy { it.size }.values.filter { it.size > 1 }
        for (sameSize in bySize) {
            if (cancelled()) break
            // Hard links or the same path listed twice are not duplicates.
            val unique = sameSize.distinctBy { it.path }
            if (unique.size < 2) continue
            val byQuick = unique.mapNotNull { f -> quickHash(f)?.let { it to f } }.groupBy({ it.first }, { it.second }).values.filter { it.size > 1 }
            for (q in byQuick) {
                if (cancelled()) break
                val byFull = q.mapNotNull { f -> fullHash(f)?.let { it to f } }.groupBy({ it.first }, { it.second })
                for ((h, g) in byFull) if (g.size > 1) out += DuplicateGroup(g, Keeper.pick(g), h)
            }
        }
        return out.sortedByDescending { it.wasted }
    }
}

/** Chooses which copy to keep: the camera original first, then the gallery, then the oldest file. */
object Keeper {
    fun rank(f: FileEntry): Int {
        val p = f.path.lowercase()
        return when {
            "/dcim/camera/" in p -> 0
            "/dcim/" in p -> 1
            "/pictures/" in p || "/movies/" in p || "/music/" in p -> 2
            "/documents/" in p -> 3
            "/download/" in p -> 5
            "whatsapp" in p || "telegram" in p -> 6
            else -> 4
        } * 10 + if ("/sent/" in p) 1 else 0
    }

    fun pick(files: List<FileEntry>): FileEntry =
        files.sortedWith(compareBy<FileEntry> { rank(it) }.thenBy { it.modified }.thenBy { it.path.length }.thenBy { it.path }).first()
}
