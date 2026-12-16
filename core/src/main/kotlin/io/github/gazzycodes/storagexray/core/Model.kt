package io.github.gazzycodes.storagexray.core

/** One app's sizes in one snapshot. [dataBytes] includes [cacheBytes], as Android reports it. */
data class AppSize(
    val pkg: String,
    val appBytes: Long,
    val dataBytes: Long,
    val cacheBytes: Long,
) {
    val total: Long get() = appBytes + dataBytes
}

/** The whole phone at one moment: free space, every app's size and the size of each tracked folder. */
data class Snapshot(
    val time: Long,
    val totalBytes: Long,
    val freeBytes: Long,
    val apps: Map<String, AppSize> = emptyMap(),
    val folders: Map<String, Long> = emptyMap(),
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0)
}

/** A point on a time series: (time in ms, value). */
data class Point(val time: Long, val value: Long)

/** A file the scanner saw. [path] is absolute. [modified] is in ms. */
data class FileEntry(
    val path: String,
    val size: Long,
    val modified: Long,
) {
    val name: String get() = path.substringAfterLast('/')
    val parent: String get() = path.substringBeforeLast('/', "")
    val extension: String get() = name.substringAfterLast('.', "").lowercase()
}
