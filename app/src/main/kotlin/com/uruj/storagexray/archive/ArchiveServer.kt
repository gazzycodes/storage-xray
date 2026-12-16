package com.uruj.storagexray.archive

import com.uruj.storagexray.core.FileEntry
import com.uruj.storagexray.core.Units
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ArchiveState(
    val running: Boolean = false,
    val url: String = "",
    val code: String = "",
    val error: String = "",
    /** Paths the computer has fully downloaded. */
    val done: Set<String> = emptySet(),
    val sentBytes: Long = 0,
)

/**
 * A tiny web server on the local Wi-Fi so a computer can copy files off the phone with just a browser.
 * It only serves the files the user picked, asks for a one-time code first, listens only on the Wi-Fi
 * or hotspot address, and stops after 30 minutes without a request or when the screen closes.
 */
class ArchiveServer(private val files: List<FileEntry>) {
    private val _state = MutableStateFlow(ArchiveState()); val state: StateFlow<ArchiveState> = _state.asStateFlow()
    private var server: ServerSocket? = null
    private val code = (100000 + SecureRandom().nextInt(900000)).toString()
    /** Wrong codes so far. After [MAX_WRONG] the server stops, so a 6-digit code can't be guessed by trying them all. */
    private val wrongTries = java.util.concurrent.atomic.AtomicInteger(0)
    private val token = java.util.UUID.randomUUID().toString().replace("-", "")
    private val done = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var lastRequest = System.currentTimeMillis()
    @Volatile private var sent = 0L

    fun start() {
        val ip = lanAddress()
        if (ip == null) { _state.value = ArchiveState(error = "Connect to Wi-Fi or turn on the hotspot first"); return }
        val s = (8080..8099).firstNotNullOfOrNull { p -> runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(ip, p)) } }.getOrNull() }
        if (s == null) { _state.value = ArchiveState(error = "No free port"); return }
        server = s
        _state.value = ArchiveState(true, "http://${ip.hostAddress}:${s.localPort}", code)
        thread(name = "archive-accept", isDaemon = true) {
            while (!s.isClosed) {
                val sock = runCatching { s.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { handle(sock) }; runCatching { sock.close() } }
            }
        }
        thread(name = "archive-idle", isDaemon = true) {
            while (!s.isClosed) {
                Thread.sleep(15_000)
                if (System.currentTimeMillis() - lastRequest > 30 * 60_000L) stop()
            }
        }
    }

    fun stop() {
        runCatching { server?.close() }
        _state.value = _state.value.copy(running = false)
    }

    private fun handle(sock: Socket) {
        sock.soTimeout = 30_000
        val input = sock.getInputStream()
        val reqLine = readLine(input) ?: return
        val headers = HashMap<String, String>()
        while (true) {
            val l = readLine(input) ?: return
            if (l.isEmpty()) break
            val i = l.indexOf(':'); if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
        }
        lastRequest = System.currentTimeMillis()
        val parts = reqLine.split(' ')
        if (parts.size < 2 || parts[0] != "GET") return respond(sock.getOutputStream(), 405, "text/plain", "Only GET")
        val target = parts[1]
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "").split('&').filter { '=' in it }
            .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val authed = headers["cookie"]?.split(';')?.any { it.trim() == "xr=$token" } == true
        val out = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)

        if (!authed) {
            if (query["code"] == code) {
                out.write("HTTP/1.1 303 See Other\r\nSet-Cookie: xr=$token; HttpOnly; SameSite=Strict; Path=/\r\nLocation: /\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                out.flush(); return
            }
            if (query.containsKey("code")) {
                if (wrongTries.incrementAndGet() >= MAX_WRONG) {
                    respond(out, 403, "text/plain", "Too many wrong codes. Sharing stopped on the phone; start it again there.")
                    stop(); return
                }
            }
            val wrong = if (query.containsKey("code")) "<p class=e>That code didn't match. ${(MAX_WRONG - wrongTries.get()).coerceAtLeast(1)} tries left.</p>" else ""
            return respond(out, 200, "text/html", page("""<h1>Storage X-ray</h1><p>Type the code shown on the phone.</p>$wrong
                <form><input name=code inputmode=numeric autofocus maxlength=6><button>Open</button></form>"""))
        }
        when {
            path == "/" -> {
                val rows = files.mapIndexed { i, f ->
                    val ok = if (f.path in done) " ✓" else ""
                    "<tr><td><a href='/f/$i'>${esc(f.name)}</a>$ok</td><td>${Units.bytes(f.size)}</td></tr>"
                }.joinToString("")
                respond(out, 200, "text/html", page("""<h1>Storage X-ray</h1><p>${Units.count(files.size, "file")}, ${Units.bytes(files.sumOf { it.size })}.
                    <a class=b href='/all.zip'>Download all as one zip</a></p><table>$rows</table>
                    <p class=m>Files stay on the phone until you choose to remove them there.</p>"""))
            }
            path.startsWith("/f/") -> {
                val f = path.removePrefix("/f/").toIntOrNull()?.let { files.getOrNull(it) } ?: return respond(out, 404, "text/plain", "Not found")
                val file = File(f.path)
                if (!file.isFile) return respond(out, 404, "text/plain", "Gone")
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: ${file.length()}\r\n" +
                    "Content-Disposition: attachment; filename*=UTF-8''${java.net.URLEncoder.encode(f.name, "UTF-8").replace("+", "%20")}\r\nConnection: close\r\n\r\n").toByteArray())
                file.inputStream().use { copy(it, out) }
                out.flush()
                markDone(listOf(f.path))
            }
            path == "/all.zip" -> {
                out.write("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\nContent-Disposition: attachment; filename=\"storage-xray.zip\"\r\nConnection: close\r\n\r\n".toByteArray())
                val names = HashSet<String>()
                val zip = ZipOutputStream(out).apply { setLevel(0) } // photos and videos don't compress; store is fastest
                val sentHere = mutableListOf<String>()
                for (f in files) {
                    val file = File(f.path); if (!file.isFile) continue
                    var name = f.name; var n = 2
                    while (!names.add(name)) {
                        val base = if (f.extension.isEmpty()) f.name else f.name.substringBeforeLast('.')
                        name = if (f.extension.isEmpty()) "$base ($n)" else "$base ($n).${f.extension}"
                        n++
                    }
                    zip.putNextEntry(ZipEntry(name).apply { time = f.modified })
                    file.inputStream().use { copy(it, zip) }
                    zip.closeEntry()
                    sentHere += f.path
                }
                zip.finish(); out.flush()
                markDone(sentHere)
            }
            else -> respond(out, 404, "text/plain", "Not found")
        }
    }

    private fun markDone(paths: List<String>) {
        done.addAll(paths)
        _state.value = _state.value.copy(done = done.toSet(), sentBytes = sent)
    }

    private fun copy(i: InputStream, o: OutputStream) {
        val buf = ByteArray(128 * 1024)
        while (true) { val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); sent += n; lastRequest = System.currentTimeMillis() }
    }

    private fun respond(out: OutputStream, status: Int, type: String, body: String) {
        val b = body.toByteArray()
        out.write("HTTP/1.1 $status OK\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${b.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(b); out.flush()
    }

    private fun readLine(i: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = i.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            if (sb.length > 8192) return null
            sb.append(c.toChar())
        }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&#39;")

    private fun page(body: String) = """<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width'>
        <title>Storage X-ray</title><style>body{background:#07090f;color:#e5e9f0;font:16px system-ui;max-width:760px;margin:40px auto;padding:0 16px}
        h1{color:#3df5ff;letter-spacing:.1em;font-size:18px}a{color:#3df5ff}td{padding:6px 10px;border-bottom:1px solid #1c2333}
        input{font-size:28px;width:7em;background:#0f1320;color:#fff;border:1px solid #3df5ff;border-radius:8px;padding:6px}
        button,.b{background:#3df5ff;color:#07090f;border:0;border-radius:8px;padding:10px 16px;font-weight:700;text-decoration:none;margin-left:8px}
        .e{color:#f87171}.m{color:#8b93a7}</style></head><body>$body</body></html>"""

    companion object {
        const val MAX_WRONG = 5

        fun lanAddress(): InetAddress? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .sortedBy { if (it.name.startsWith("wlan")) 0 else if (it.name.startsWith("ap") || it.name.startsWith("swlan")) 1 else 2 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
        }.getOrNull()
    }
}
