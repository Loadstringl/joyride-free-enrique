package inc.`fun`.joyride.skydive

import android.util.Base64
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Minimal RFC 6455 TLS WebSocket client for Gemini Live bidirectional streaming (no extra Gradle deps). */
internal class GeminiLiveSocket : AutoCloseable {
    private var socket: Socket? = null
    private var input: BufferedInputStream? = null
    private var output: BufferedOutputStream? = null
    private val rng = SecureRandom()
    @Volatile private var closed = false
    @Volatile var closeReason: String? = null
        private set

    fun connect(url: String, headers: Map<String, String>) {
        closeReason = null
        val uri = URI(url)
        val wss = uri.scheme.equals("wss", ignoreCase = true)
        val host = uri.host ?: throw IOException("Missing host")
        val port = if (uri.port > 0) uri.port else if (wss) 443 else 80
        val path = buildString {
            append(uri.rawPath?.ifEmpty { "/" } ?: "/")
            if (!uri.rawQuery.isNullOrEmpty()) append("?").append(uri.rawQuery)
        }

        val sock = if (wss) {
            (SSLSocketFactory.getDefault().createSocket(host, port) as SSLSocket).apply {
                soTimeout = 45_000
                startHandshake()
            }
        } else {
            Socket(host, port).apply { soTimeout = 45_000 }
        }
        socket = sock
        val ins = BufferedInputStream(sock.getInputStream())
        val outs = BufferedOutputStream(sock.getOutputStream())
        input = ins
        output = outs

        val keyBytes = ByteArray(16).also(rng::nextBytes)
        val secKey = Base64.encodeToString(keyBytes, Base64.NO_WRAP)
        val handshake = buildString {
            append("GET $path HTTP/1.1\r\n")
            append("Host: $host\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Key: $secKey\r\n")
            append("Sec-WebSocket-Version: 13\r\n")
            for ((k, v) in headers) append("$k: $v\r\n")
            append("\r\n")
        }
        outs.write(handshake.toByteArray(Charsets.UTF_8))
        outs.flush()

        val statusLine = readHeaderLine(ins)
        if (!statusLine.contains(" 101 ")) throw IOException("WebSocket upgrade failed: $statusLine")
        var acceptHeader = ""
        while (true) {
            val line = readHeaderLine(ins)
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0 && line.substring(0, idx).equals("Sec-WebSocket-Accept", ignoreCase = true)) {
                acceptHeader = line.substring(idx + 1).trim()
            }
        }
        val expectedAccept = Base64.encodeToString(
            MessageDigest.getInstance("SHA-1")
                .digest((secKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII)),
            Base64.NO_WRAP,
        )
        if (acceptHeader != expectedAccept) throw IOException("Invalid Sec-WebSocket-Accept")
    }

    @Synchronized
    fun sendText(text: String) {
        sendFrame(0x1, text.toByteArray(Charsets.UTF_8))
    }

    @Synchronized
    private fun sendFrame(opcode: Int, payload: ByteArray) {
        if (closed) throw IOException("WebSocket closed")
        val out = output ?: throw IOException("Not connected")
        out.write(0x80 or opcode)
        val len = payload.size
        when {
            len <= 125 -> out.write(0x80 or len)
            len <= 65535 -> {
                out.write(0x80 or 126)
                out.write((len ushr 8) and 0xff)
                out.write(len and 0xff)
            }
            else -> {
                out.write(0x80 or 127)
                val l = len.toLong()
                for (shift in 56 downTo 0 step 8) out.write(((l ushr shift) and 0xff).toInt())
            }
        }
        val mask = ByteArray(4).also(rng::nextBytes)
        out.write(mask)
        val masked = ByteArray(len) { i -> (payload[i].toInt() xor mask[i % 4].toInt()).toByte() }
        out.write(masked)
        out.flush()
    }

    fun readJsonMessage(): JSONObject? {
        val ins = input ?: return null
        val messageBuf = ByteArrayOutputStream()
        while (!closed) {
            val b1 = ins.read()
            if (b1 < 0) return null
            val b2 = ins.read()
            if (b2 < 0) throw EOFException("Truncated WebSocket frame")
            val fin = (b1 and 0x80) != 0
            val opcode = b1 and 0x0f
            val masked = (b2 and 0x80) != 0
            var len = (b2 and 0x7f).toLong()
            if (len == 126L) {
                len = (((ins.read() and 0xff) shl 8) or (ins.read() and 0xff)).toLong()
            } else if (len == 127L) {
                len = 0L
                repeat(8) { len = (len shl 8) or (ins.read().toLong() and 0xff) }
            }
            if (len > 4 * 1024 * 1024) throw IOException("Oversized WebSocket message")
            val mask = if (masked) ByteArray(4).also { readExact(ins, it) } else null
            val payload = ByteArray(len.toInt())
            readExact(ins, payload)
            if (mask != null) {
                for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            }
            when (opcode) {
                0x8 -> {
                    closeReason = if (payload.size >= 2) {
                        val code = ((payload[0].toInt() and 0xff) shl 8) or (payload[1].toInt() and 0xff)
                        val text = payload.copyOfRange(2, payload.size).toString(Charsets.UTF_8).trim()
                        if (text.isNotEmpty()) "WS $code: $text" else "WS $code"
                    } else "WS closed"
                    close()
                    return null
                }
                0x9 -> sendFrame(0xA, payload) // pong
                0xA -> continue
                0x1, 0x2, 0x0 -> {
                    messageBuf.write(payload)
                    if (fin) return JSONObject(messageBuf.toString("UTF-8"))
                }
            }
        }
        return null
    }

    private fun readHeaderLine(ins: BufferedInputStream): String {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val b = ins.read()
            if (b < 0) throw EOFException("EOF in HTTP headers")
            if (b == '\n'.code) break
            if (b != '\r'.code) bytes.write(b)
        }
        return bytes.toString("UTF-8")
    }

    private fun readExact(ins: BufferedInputStream, dst: ByteArray) {
        var offset = 0
        while (offset < dst.size) {
            val n = ins.read(dst, offset, dst.size - offset)
            if (n < 0) throw EOFException("Unexpected EOF")
            offset += n
        }
    }

    override fun close() {
        closed = true
        runCatching { socket?.close() }
        socket = null
    }
}
