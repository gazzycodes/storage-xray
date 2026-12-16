package io.github.gazzycodes.storagexray.scan

import io.github.gazzycodes.storagexray.core.FileEntry
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

/** Everything one file scan found. */
class ScanResult(
    val time: Long,
    val volumes: List<Volume>,
    val files: List<FileEntry>,
    /** Every folder's total size, by absolute path, including each volume root. */
    val folderSizes: Map<String, Long>,
    /** Number of files under each folder, for the explorer. */
    val folderCounts: Map<String, Int>,
    /** Folders with no files and no subfolders at all. */
    val emptyFolders: List<String>,
    /** Folders the scanner was not allowed into (Android/data and Android/obb on Android 11 and newer). */
    val closedFolders: List<String>,
    val durationMs: Long,
    /** True when the scan was stopped early. */
    val partial: Boolean,
) {
    fun childrenOf(dir: String): List<String> = childIndex[dir] ?: emptyList()

    private val childIndex: Map<String, List<String>> by lazy {
        val m = HashMap<String, MutableList<String>>()
        for (p in folderSizes.keys) {
            val parent = p.substringBeforeLast('/', "")
            if (parent.isNotEmpty() && parent != p) m.getOrPut(parent) { mutableListOf() } += p
        }
        m
    }

    val filesByDir: Map<String, List<FileEntry>> by lazy { files.groupBy { it.parent } }

    companion object {
        val EMPTY = ScanResult(0, emptyList(), emptyList(), emptyMap(), emptyMap(), emptyList(), emptyList(), 0, false)
    }
}

/**
 * Walks every drive with plain file access (needs All files access). Folders are walked with an explicit
 * stack, so very deep trees can't overflow, and symbolic links are not followed, so loops can't happen.
 * Files that vanish or change mid-scan are simply recorded as they were seen, or skipped.
 */
class FileScanner(
    private val onProgress: (files: Int, bytes: Long, current: String) -> Unit = { _, _, _ -> },
) {
    /** The safe bin's folder name. Its contents are never scanned or offered for cleaning. */
    companion object {
        const val BIN_DIR = ".StorageXrayBin"
        private val CLOSED = setOf("Android/data", "Android/obb")
    }

    suspend fun scan(volumes: List<Volume>): ScanResult {
        val start = System.currentTimeMillis()
        val files = ArrayList<FileEntry>(32_000)
        val sizes = HashMap<String, Long>(8_000)
        val counts = HashMap<String, Int>(8_000)
        val empty = ArrayList<String>()
        val closed = ArrayList<String>()
        var bytes = 0L
        var lastReport = 0

        for (vol in volumes) {
            val stack = ArrayDeque<File>()
            stack += File(vol.root)
            sizes[vol.root] = 0
            counts[vol.root] = 0
            while (stack.isNotEmpty()) {
                coroutineContext.ensureActive()
                val dir = stack.removeLast()
                val dirPath = dir.absolutePath
                val rel = dirPath.removePrefix(vol.root).trimStart('/')
                if (rel == BIN_DIR) continue
                val isClosedArea = rel in CLOSED || CLOSED.any { rel.startsWith("$it/") }
                val children = dir.listFiles()
                if (children == null || (isClosedArea && children.isEmpty())) {
                    if (isClosedArea) closed += dirPath
                    continue
                }
                if (children.isEmpty()) {
                    if (dirPath != vol.root) empty += dirPath
                    continue
                }
                sizes.putIfAbsent(dirPath, 0)
                counts.putIfAbsent(dirPath, 0)
                for (c in children) {
                    val attrs = attrs(c) ?: continue // vanished mid-scan, or unreadable
                    if (attrs.isSymbolicLink) continue
                    if (attrs.isDirectory) { stack += c; continue }
                    if (!attrs.isRegularFile) continue
                    val len = attrs.size()
                    val path = c.absolutePath
                    files += FileEntry(path, len, attrs.lastModifiedTime().toMillis())
                    bytes += len
                    // Add to every folder up to the volume root.
                    var p = dirPath
                    while (true) {
                        sizes[p] = (sizes[p] ?: 0) + len
                        counts[p] = (counts[p] ?: 0) + 1
                        if (p.length <= vol.root.length) break
                        p = p.substringBeforeLast('/')
                    }
                    if (files.size - lastReport >= 400) {
                        lastReport = files.size
                        onProgress(files.size, bytes, dirPath)
                    }
                }
            }
        }
        onProgress(files.size, bytes, "")
        return ScanResult(start, volumes, files, sizes, counts, empty, closed, System.currentTimeMillis() - start, false)
    }

    private fun attrs(f: File): BasicFileAttributes? = try {
        Files.readAttributes(f.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
    } catch (e: Exception) { null }
}
