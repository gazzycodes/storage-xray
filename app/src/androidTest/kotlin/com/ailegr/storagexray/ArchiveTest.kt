package com.ailegr.storagexray

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ailegr.storagexray.archive.ArchiveServer
import com.ailegr.storagexray.core.FileEntry
import java.io.File
import java.net.HttpURLConnection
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

    private fun get(url: String, cookie: String? = null): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false; connectTimeout = 5000; readTimeout = 10000
            cookie?.let { setRequestProperty("Cookie", it) }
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
        assertEquals(200, locked.responseCode)
        assertTrue(locked.inputStream.bufferedReader().readText().contains("code"))

        val wrong = get("${st.url}/?code=000000").also { it.responseCode }
        assertTrue(wrong.getHeaderField("Set-Cookie") == null)

        val ok = get("${st.url}/?code=${st.code}")
        assertEquals(303, ok.responseCode)
        val cookie = ok.getHeaderField("Set-Cookie").substringBefore(';')

        val f0 = get("${st.url}/f/0", cookie)
        assertEquals(200, f0.responseCode)
        assertArrayEquals(a.readBytes(), f0.inputStream.readBytes())
        Thread.sleep(200)
        assertTrue(s.state.value.done.contains(a.absolutePath))

        val zip = get("${st.url}/all.zip", cookie)
        val names = mutableListOf<String>()
        ZipInputStream(zip.inputStream).use { z -> while (true) { val e = z.nextEntry ?: break; names += e.name; z.readBytes() } }
        assertEquals(listOf("one.bin", "one (2).bin"), names)

        assertEquals(404, get("${st.url}/f/9", cookie).responseCode)
        assertEquals(404, get("${st.url}/../../etc/passwd", cookie).responseCode)
    }
}
