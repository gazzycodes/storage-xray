package com.uruj.storagexray.shrink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.exifinterface.media.ExifInterface
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.uruj.storagexray.bin.SafeBin
import com.uruj.storagexray.core.Candidate
import com.uruj.storagexray.core.FileEntry
import com.uruj.storagexray.core.Safety
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

data class ShrinkResult(val file: FileEntry, val newSize: Long?, val error: String? = null) {
    val saved get() = newSize?.let { file.size - it } ?: 0
}

/**
 * Makes photos and videos smaller in place. The original goes to the safe bin for 7 days, so a result
 * the user doesn't like can be undone. A result that would save less than 20% is thrown away.
 */
class Shrinker(private val ctx: Context) {
    private val bin = SafeBin(ctx)

    suspend fun photo(f: FileEntry, quality: Int = 85, maxSide: Int = 4000): ShrinkResult = withContext(Dispatchers.IO) {
        val src = File(f.path)
        val tmp = File(src.parentFile, ".xray-shrink-${System.nanoTime()}.jpg")
        try {
            // A motion photo hides its video inside the JPEG; re-encoding would drop it.
            val xmp = runCatching { ExifInterface(f.path).getAttribute(ExifInterface.TAG_XMP) }.getOrNull().orEmpty()
            if (xmp.contains("MotionPhoto") || xmp.contains("MicroVideo") || f.path.contains("_MP.", true) || f.path.contains(".MP.", true))
                return@withContext ShrinkResult(f, null, "Motion photo, kept as it was so its video stays")
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return@withContext ShrinkResult(f, null, "Can't read this photo")
            if (bmp.hasAlpha()) { bmp.recycle(); return@withContext ShrinkResult(f, null, "Has see-through parts, kept as it was") }
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }
            bmp.recycle()
            copyExif(f.path, tmp.absolutePath)
            finish(f, tmp)
        } catch (e: Throwable) {
            tmp.delete(); ShrinkResult(f, null, e.message ?: "Failed")
        }
    }

    /** Re-encodes a video to H.264 at up to 1080p (or 720p) with a sensible bitrate. */
    suspend fun video(f: FileEntry, height: Int = 1080): ShrinkResult {
        val src = File(f.path)
        val tmp = File(src.parentFile, ".xray-shrink-${System.nanoTime()}.mp4")
        val bitrate = if (height <= 720) 2_500_000 else 5_000_000
        val err = suspendCancellableCoroutine<String?> { cont ->
            Handler(Looper.getMainLooper()).post {
                try {
                    val transformer = Transformer.Builder(ctx)
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .setEncoderFactory(DefaultEncoderFactory.Builder(ctx)
                            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build()).build())
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) { if (cont.isActive) cont.resume(null) }
                            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                                if (cont.isActive) cont.resume(exportException.message ?: "Couldn't convert")
                            }
                        }).build()
                    val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(src)))
                        .setEffects(Effects(listOf(), listOf(Presentation.createForHeight(height)))).build()
                    transformer.start(item, tmp.absolutePath)
                    cont.invokeOnCancellation { Handler(Looper.getMainLooper()).post { transformer.cancel(); tmp.delete() } }
                } catch (e: Throwable) { if (cont.isActive) cont.resume(e.message ?: "Couldn't start") }
            }
        }
        return withContext(Dispatchers.IO) {
            if (err != null) { tmp.delete(); ShrinkResult(f, null, err) }
            else { tmp.setLastModified(f.modified); finish(f, tmp) }
        }
    }

    /** Keeps the smaller file only if it saves at least 20%, and moves the original to the bin. */
    private fun finish(f: FileEntry, tmp: File): ShrinkResult {
        val newSize = tmp.length()
        if (newSize <= 0 || newSize > f.size * 0.8) { tmp.delete(); return ShrinkResult(f, null, "Already small, kept as it was") }
        // Never write over another file: a new extension can land on a name that's already taken.
        var target = if (f.extension == tmp.extension) File(f.path) else File(f.path.substringBeforeLast('.') + "." + tmp.extension)
        if (target.path != f.path) {
            var n = 1
            val stem = target.path.substringBeforeLast('.')
            while (target.exists()) target = File("$stem (small${if (n > 1) " $n" else ""}).${tmp.extension}").also { n++ }
        }
        val res = bin.move(listOf(Candidate(f, Safety.CHECK, "Shrink")), "Shrink")
        if (res.moved != 1) { tmp.delete(); return ShrinkResult(f, null, "Couldn't move the original") }
        if (!tmp.renameTo(target)) {
            // Put the original back so nothing changes.
            tmp.delete()
            res.ids.firstOrNull()?.let { id -> bin.items().firstOrNull { it.id == id }?.let { bin.restore(it) } }
            return ShrinkResult(f, null, "Couldn't save the smaller copy, so the original stays")
        }
        target.setLastModified(f.modified)
        runCatching { android.media.MediaScannerConnection.scanFile(ctx, arrayOf(target.absolutePath), null, null) }
        return ShrinkResult(f, newSize)
    }

    private fun copyExif(from: String, to: String) = runCatching {
        val a = ExifInterface(from); val b = ExifInterface(to)
        for (tag in listOf(ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
            ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_ORIENTATION, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_ISO_SPEED_RATINGS,
            ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_OFFSET_TIME_ORIGINAL)) a.getAttribute(tag)?.let { b.setAttribute(tag, it) }
        b.saveAttributes()
    }
}
