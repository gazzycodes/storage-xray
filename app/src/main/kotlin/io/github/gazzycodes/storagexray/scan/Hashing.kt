package io.github.gazzycodes.storagexray.scan

import io.github.gazzycodes.storagexray.core.FileEntry
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/** File fingerprints for the duplicate finder. Both return null when a file can't be read. */
object Hashing {
    private const val EDGE = 64 * 1024

    /** First and last 64 KB plus the size: cheap, and different files almost never share it. */
    fun quick(f: FileEntry): String? = try {
        RandomAccessFile(File(f.path), "r").use { raf ->
            val md = MessageDigest.getInstance("SHA-256")
            val len = raf.length()
            if (len != f.size) return null // changed since the scan
            val buf = ByteArray(EDGE)
            val n1 = raf.read(buf, 0, minOf(EDGE.toLong(), len).toInt()).coerceAtLeast(0)
            md.update(buf, 0, n1)
            if (len > EDGE) {
                raf.seek(maxOf(EDGE.toLong(), len - EDGE))
                val n2 = raf.read(buf).coerceAtLeast(0)
                md.update(buf, 0, n2)
            }
            md.update(len.toString().toByteArray())
            hex(md.digest())
        }
    } catch (e: Exception) { null }

    /** The whole file. Only run on files whose quick hash already matched another file's. */
    fun full(f: FileEntry): String? = try {
        File(f.path).inputStream().buffered(256 * 1024).use { input ->
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(256 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
                total += n
            }
            if (total != f.size) null else hex(md.digest())
        }
    } catch (e: Exception) { null }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}
