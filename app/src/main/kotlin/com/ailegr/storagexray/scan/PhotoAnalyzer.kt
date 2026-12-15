package com.ailegr.storagexray.scan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import com.ailegr.storagexray.core.FileEntry
import com.ailegr.storagexray.core.ImageMath
import com.ailegr.storagexray.core.PhotoPrint
import com.ailegr.storagexray.data.Db
import kotlin.coroutines.coroutineContext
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

    suspend fun analyse(files: List<FileEntry>, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): List<PhotoFacts> {
        val cache = db.prints()
        val out = ArrayList<PhotoFacts>(files.size)
        val fresh = ArrayList<Pair<String, Db.PrintRow>>()
        val photos = files.filter(::isPhoto)
        photos.forEachIndexed { i, f ->
            coroutineContext.ensureActive()
            val c = cache[f.path]
            val row = if (c != null && c.size == f.size && c.modified == f.modified) c else measure(f)?.also { fresh += f.path to it }
            if (row != null) out += PhotoFacts(PhotoPrint(f, row.hash, row.sharp), row.camera)
            if (fresh.size >= 200) { db.savePrints(fresh); fresh.clear() }
            if (i % 50 == 0) onProgress(i, photos.size)
        }
        if (fresh.isNotEmpty()) db.savePrints(fresh)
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
            val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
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
