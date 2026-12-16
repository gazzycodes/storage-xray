package io.github.gazzycodes.storagexray.core

/**
 * Picture maths on small grayscale arrays (0..255 per pixel, row by row), so it runs without Android.
 * The app scales each photo down and converts it to grayscale before calling these.
 */
object ImageMath {
    /** Difference hash: needs a 9 wide by 8 high grayscale image. 64 bits; similar pictures differ in few bits. */
    fun dHash(gray9x8: IntArray): Long {
        require(gray9x8.size == 72) { "dHash needs 9x8 pixels" }
        var h = 0L
        var bit = 0
        for (y in 0 until 8) for (x in 0 until 8) {
            if (gray9x8[y * 9 + x] > gray9x8[y * 9 + x + 1]) h = h or (1L shl bit)
            bit++
        }
        return h
    }

    fun hamming(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    /**
     * Sharpness as the variance of the Laplacian. Higher is sharper. On a 256 px wide downscale,
     * under about 60 is usually blurry. Returns 0 for images smaller than 3x3.
     */
    fun laplacianVariance(gray: IntArray, width: Int, height: Int): Double {
        if (width < 3 || height < 3) return 0.0
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            val c = gray[y * width + x]
            val v = gray[(y - 1) * width + x] + gray[(y + 1) * width + x] + gray[y * width + x - 1] + gray[y * width + x + 1] - 4 * c
            sum += v
            sumSq += v.toDouble() * v
            n++
        }
        val mean = sum / n
        return sumSq / n - mean * mean
    }

    /** Mean brightness, 0..255. Very dark or very bright pictures make sharpness less reliable. */
    fun meanBrightness(gray: IntArray): Double = if (gray.isEmpty()) 0.0 else gray.average()

    const val BLURRY_BELOW = 60.0
}

/** A photo with its fingerprint and sharpness, as the similar-photo finder sees it. */
data class PhotoPrint(val file: FileEntry, val hash: Long, val sharpness: Double)

/** A set of near-identical photos. [keep] is the sharpest one (ties: the biggest file). */
data class SimilarGroup(val photos: List<PhotoPrint>, val keep: PhotoPrint) {
    val extras: List<PhotoPrint> get() = photos.filter { it.file.path != keep.file.path }
    val wasted: Long get() = extras.sumOf { it.file.size }
}

object SimilarPhotos {
    /** Pictures at most this many bits apart count as similar. */
    const val MAX_DISTANCE = 6
    /** Only pictures taken within this time of each other are compared (bursts, retakes). */
    const val MAX_GAP_MS = 10 * 60_000L

    /**
     * Groups photos whose fingerprints are close and that were taken close in time. Photos are compared
     * in time order with a sliding window, so this stays fast for tens of thousands of photos.
     * Exact duplicates are left to [DuplicateFinder]; pass photos that are not exact copies of each other.
     */
    fun group(prints: List<PhotoPrint>, maxDistance: Int = MAX_DISTANCE, maxGapMs: Long = MAX_GAP_MS): List<SimilarGroup> {
        val s = prints.sortedBy { it.file.modified }
        val parent = IntArray(s.size) { it }
        fun find(i: Int): Int { var x = i; while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }; return x }
        fun union(a: Int, b: Int) { val ra = find(a); val rb = find(b); if (ra != rb) parent[rb] = ra }
        var start = 0
        for (i in s.indices) {
            while (s[i].file.modified - s[start].file.modified > maxGapMs) start++
            for (j in start until i) if (ImageMath.hamming(s[i].hash, s[j].hash) <= maxDistance) union(i, j)
        }
        return s.indices.groupBy { find(it) }.values.filter { it.size > 1 }.map { idx ->
            val photos = idx.map { s[it] }
            val keep = photos.sortedWith(compareByDescending<PhotoPrint> { it.sharpness }.thenByDescending { it.file.size }).first()
            SimilarGroup(photos, keep)
        }.sortedByDescending { it.wasted }
    }
}
