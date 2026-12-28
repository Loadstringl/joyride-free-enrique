package inc.`fun`.joyride

import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.atomic.AtomicReference

class CloudPlayActivity : ComponentActivity() {
    private lateinit var web: WebView
    private var proxy: ServerSocket? = null
    private val upstream = AtomicReference("https://northwest-completely-threatening-management.trycloudflare.com")

    private inner class FloatBridge {
        @JavascriptInterface
        fun show(): Boolean = enterPip()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch(Dispatchers.IO) {
            ProviderConfig.refreshCloudEndpoint()
            startProxy()
        }
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            settings.userAgentString =
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            addJavascriptInterface(FloatBridge(), "EnriqueFloat")
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        setContentView(web)
        web.loadUrl("http://localhost:8765/play")
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })
    }

    private fun refreshUpstream() {
        val base = ProviderConfig.cachedCloudEndpoint.removeSuffix("/v1/joyride/completions")
        if (base.startsWith("https://")) upstream.set(base)
    }

    private fun startProxy() {
        try {
            val s = ServerSocket(8765, 50, InetAddress.getByName("127.0.0.1"))
            proxy = s
            while (!s.isClosed) {
                val client = try {
                    s.accept()
                } catch (_: Exception) {
                    break
                }
                lifecycleScope.launch(Dispatchers.IO) { handle(client) }
            }
        } catch (_: Exception) {
        }
    }

    private fun handle(client: java.net.Socket) {
        client.use { sock ->
            try {
                val input = sock.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                val line = input.readLine() ?: return
                val parts = line.split(" ")
                if (parts.size < 2) return
                val method = parts[0]
                val path = parts[1]
                val headers = mutableMapOf<String, String>()
                while (true) {
                    val h = input.readLine() ?: break
                    if (h.isEmpty()) break
                    val idx = h.indexOf(':')
                    if (idx > 0) headers[h.substring(0, idx).lowercase()] = h.substring(idx + 1).trim()
                }
                val bodyLen = headers["content-length"]?.toIntOrNull() ?: 0
                val body = if (bodyLen > 0) {
                    val buf = CharArray(bodyLen)
                    var off = 0
                    while (off < bodyLen) {
                        val n = input.read(buf, off, bodyLen - off)
                        if (n < 0) break
                        off += n
                    }
                    String(buf, 0, off).toByteArray(Charsets.ISO_8859_1)
                } else {
                    ByteArray(0)
                }
                refreshUpstream()
                val target = URL(upstream.get() + path)
                val conn = target.openConnection() as HttpURLConnection
                conn.requestMethod = method
                conn.connectTimeout = 20_000
                conn.readTimeout = 60_000
                conn.doInput = true
                conn.setRequestProperty("Accept-Encoding", "identity")
                for ((k, v) in headers) {
                    if (k !in setOf("host", "connection", "accept-encoding", "content-length", "upgrade")) {
                        conn.setRequestProperty(k, v)
                    }
                }
                if (body.isNotEmpty()) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Length", body.size.toString())
                    conn.outputStream.use { it.write(body) }
                }
                val out: OutputStream = sock.getOutputStream()
                val status = conn.responseCode
                val reason = conn.responseMessage ?: "OK"
                out.write("HTTP/1.1 $status $reason\r\n".toByteArray(Charsets.ISO_8859_1))
                val ct = conn.contentType
                if (ct != null) out.write("Content-Type: $ct\r\n".toByteArray(Charsets.ISO_8859_1))
                val len = conn.contentLengthLong
                if (len >= 0) out.write("Content-Length: $len\r\n".toByteArray(Charsets.ISO_8859_1))
                out.write("Connection: close\r\nAccess-Control-Allow-Origin: *\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                out.flush()
                val src: InputStream = try {
                    conn.inputStream
                } catch (_: Exception) {
                    conn.errorStream
                }
                src.use { it.copyTo(out) }
                out.flush()
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private fun enterPip(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return try {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(4, 3))
                .build()
            enterPictureInPictureMode(params)
        } catch (_: Exception) {
            false
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        enterPip()
    }

    override fun onDestroy() {
        try {
            proxy?.close()
        } catch (_: Exception) {
        }
        proxy = null
        web.destroy()
        super.onDestroy()
    }
}
