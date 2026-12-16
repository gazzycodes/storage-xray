package io.github.gazzycodes.storagexray

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.gazzycodes.storagexray.archive.ArchiveServer
import io.github.gazzycodes.storagexray.core.FileEntry
import java.io.File
import java.net.Socket
import java.net.URL
import java.util.zip.ZipInputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArchiveTest {
    private val dir get() = File(E2E.root, "XrayE2E/archive")
    private var server: ArchiveServer? = null

    @Before fun setUp() { E2E.grantAccess(); E2E.clean(dir) }
    @After fun tearDown() { server?.stop(); E2E.clean(dir) }

    /** A bare HTTP/1.1 GET over a socket, like a browser on the computer would send. */
    private class Res(val code: Int, val headers: Map<String, String>, val body: ByteArray) {
        fun header(name: String) = headers[name.lowercase()]
        val text get() = String(body)
    }

    private fun get(url: String, cookie: String? = null): Res {
        val u = URL(url)
        Socket(u.host, u.port).use { s ->
            s.soTimeout = 15_000
            val path = u.file.ifEmpty { "/" }
            s.getOutputStream().write(("GET $path HTTP/1.1\r\nHost: ${u.host}:${u.port}\r\n" +
                (cookie?.let { "Cookie: $it\r\n" } ?: "") + "Connection: close\r\n\r\n").toByteArray())
            val all = s.getInputStream().readBytes()
            val split = (0 until all.size - 3).first { all[it] == '\r'.code.toByte() && all[it + 1] == '\n'.code.toByte() && all[it + 2] == '\r'.code.toByte() && all[it + 3] == '\n'.code.toByte() }
            val head = String(all, 0, split).split("\r\n")
            val code = head[0].split(' ')[1].toInt()
            val headers = head.drop(1).associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
            return Res(code, headers, all.copyOfRange(split + 4, all.size))
        }
    }

    @Test fun codeGatesDownloadsAndFilesArriveWhole() {
        assumeTrue("needs a Wi-Fi address", ArchiveServer.lanAddress() != null)
        val a = E2E.bytes(File(dir, "one.bin"), 300_000, seed = 1)
        val b = E2E.bytes(File(dir, "sub/one.bin"), 1_000, seed = 2) // same name: the zip must keep both
        val files = listOf(a, b).map { FileEntry(it.absolutePath, it.length(), it.lastModified()) }
        val s = ArchiveServer(files).also { server = it }
        s.start()
        val st = s.state.value
        assertTrue(st.error, st.running)

        // Without the code nothing is served.
        val locked = get("${st.url}/f/0")
        assertEquals(200, locked.code)
        assertTrue(locked.text.contains("code"))

        val wrong = get("${st.url}/?code=000000")
        assertTrue(wrong.header("Set-Cookie") == null)

        val ok = get("${st.url}/?code=${st.code}")
        assertEquals(303, ok.code)
        val cookie = ok.header("Set-Cookie")!!.substringBefore(';')

        val f0 = get("${st.url}/f/0", cookie)
        assertEquals(200, f0.code)
        assertArrayEquals(a.readBytes(), f0.body)
        Thread.sleep(200)
        assertTrue(s.state.value.done.contains(a.absolutePath))

        val zip = get("${st.url}/all.zip", cookie)
        val names = mutableListOf<String>()
        ZipInputStream(zip.body.inputStream()).use { z -> while (true) { val e = z.nextEntry ?: break; names += e.name; z.readBytes() } }
        assertEquals(listOf("one.bin", "one (2).bin"), names)

        assertEquals(404, get("${st.url}/f/9", cookie).code)
        assertEquals(404, get("${st.url}/../../etc/passwd", cookie).code)
    }
}
