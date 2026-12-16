package io.github.gazzycodes.storagexray.scan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import io.github.gazzycodes.storagexray.core.FileEntry
import io.github.gazzycodes.storagexray.core.ImageMath
import io.github.gazzycodes.storagexray.core.PhotoPrint
import io.github.gazzycodes.storagexray.data.Db
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive

/** One analysed photo: its look-alike hash, how sharp it is and whether a camera made it. */
data class PhotoFacts(val print: PhotoPrint, val camera: Boolean)

/**
 * Reads photos small (about 256 px) and measures them. Results are cached by path, size and date in the
 * database, so only new or changed photos are read again.
 */
class PhotoAnalyzer(private val db: Db) {
    private val photoExt = setOf("jpg", "jpeg", "png", "webp", "heic", "heif")

    fun isPhoto(f: FileEntry) = f.extension in photoExt && f.size in 8_000L..60_000_000L

    /**
     * Measures new photos on several cores at once (each photo is independent), and reports progress
     * after every small batch so the screen never looks stuck.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun analyse(files: List<FileEntry>, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): List<PhotoFacts> {
        val cache = db.prints()
        val photos = files.filter(::isPhoto)
        val out = ArrayList<PhotoFacts>(photos.size)
        val todo = ArrayList<FileEntry>()
        for (f in photos) {
            val c = cache[f.path]
            if (c != null && c.size == f.size && c.modified == f.modified) out += PhotoFacts(PhotoPrint(f, c.hash, c.sharp), c.camera)
            else todo += f
        }
        val done = AtomicInteger(out.size)
        onProgress(done.get(), photos.size)
        val workers = Dispatchers.Default.limitedParallelism(Runtime.getRuntime().availableProcessors().coerceIn(2, 6))
        for (batch in todo.chunked(48)) {
            coroutineContext.ensureActive()
            val rows = coroutineScope {
                batch.map { f -> async(workers) { measure(f)?.let { f to it }.also { done.incrementAndGet() } } }.awaitAll()
            }.filterNotNull()
            for ((f, r) in rows) out += PhotoFacts(PhotoPrint(f, r.hash, r.sharp), r.camera)
            if (rows.isNotEmpty()) db.savePrints(rows.map { it.first.path to it.second })
            onProgress(done.get(), photos.size)
        }
        onProgress(photos.size, photos.size)
        // Forget photos that are gone so the cache doesn't grow forever.
        val alive = files.mapTo(HashSet()) { it.path }
        val gone = cache.keys.filter { it !in alive }
        if (gone.isNotEmpty()) db.forgetPrints(gone)
        return out
    }

    private fun measure(f: FileEntry): Db.PrintRow? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null else {
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 256) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.RGB_565 }
            val bmp = BitmapFactory.decodeFile(f.path, opts)
            if (bmp == null) null else try {
                val small = Bitmap.createScaledBitmap(bmp, 256, (256f * bmp.height / bmp.width).toInt().coerceIn(32, 1024), true)
                val gray = gray(small)
                val sharp = ImageMath.laplacianVariance(gray, small.width, small.height)
                val tiny = Bitmap.createScaledBitmap(small, 9, 8, true)
                val hash = ImageMath.dHash(gray(tiny))
                if (tiny !== small) tiny.recycle()
                if (small !== bmp) small.recycle()
                Db.PrintRow(f.size, f.modified, hash, sharp, hasCamera(f.path))
            } finally { bmp.recycle() }
        }
    } catch (e: Throwable) { null } // corrupt, too big or vanished

    private fun gray(b: Bitmap): IntArray {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        for (i in px.indices) {
            val c = px[i]
            px[i] = (((c shr 16) and 0xff) * 299 + ((c shr 8) and 0xff) * 587 + (c and 0xff) * 114) / 1000
        }
        return px
    }

    private fun hasCamera(path: String): Boolean = try {
        val e = ExifInterface(path)
        !e.getAttribute(ExifInterface.TAG_MAKE).isNullOrBlank() || !e.getAttribute(ExifInterface.TAG_MODEL).isNullOrBlank()
    } catch (e: Exception) { false }
}
