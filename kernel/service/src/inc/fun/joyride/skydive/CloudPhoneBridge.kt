package inc.`fun`.joyride.skydive

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.content.Context
import android.graphics.Path
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import inc.`fun`.joyride.ProviderConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

internal class CloudPhoneBridge(private val ax: SkydiveWindows) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private val prefs = ax.getSharedPreferences("enrique_cloud_phone", Context.MODE_PRIVATE)
    @Volatile private var closed = false
    @Volatile private var base = ""
    @Volatile private var deviceId = ""
    @Volatile private var token = ""
    @Volatile private var guestToken = ""
    @Volatile private var frameW = 0
    @Volatile private var frameH = 0

    fun start() {
        instance?.close()
        instance = this
        scope.launch {
            base = runCatching { ProviderConfig.refreshCloudEndpoint() }.getOrDefault("").substringBefore("/v1/").removeSuffix("/")
            if (!base.startsWith("http")) return@launch
            deviceId = prefs.getString("device_id", "").orEmpty()
            token = prefs.getString("device_token", "").orEmpty()
            if (deviceId.isBlank() || token.isBlank()) pair()
            var tick = 0
            while (isActive && !closed) {
                if (tick++ % 10 == 0) runCatching { guest() }
                runCatching { postFrame() }
                runCatching { pollCommands() }
                delay(1_100L)
            }
        }
    }

    private fun pair() {
        val res = http("POST", "$base/api/device/pair", """{"name":"ENRIQUE CLOUD PHONE"}""", null)
        deviceId = res.optString("device_id")
        token = res.optString("device_token")
        val code = res.optString("pair_code")
        if (deviceId.isNotBlank() && token.isBlank().not()) {
            prefs.edit().putString("device_id", deviceId).putString("device_token", token).apply()
            if (code.isNotBlank()) runCatching {
                http("POST", "$base/api/device/confirm", """{"pair_code":"$code"}""", null)
            }
        }
    }

    private fun guest() {
        val uid = prefs.getString("guest_id", "").orEmpty()
        val res = http("POST", "$base/api/cloudphone/guest",
            """{"guest_id":"$uid","device_id":"$deviceId"}""", null)
        guestToken = res.optString("token")
        val newUid = res.optString("uid")
        if (newUid.isNotBlank()) prefs.edit().putString("guest_id", newUid).apply()
        guestUid = newUid
        gems = res.optLong("gems", 1000000)
        wallet = res.optLong("wallet", 100)
    }

    private suspend fun postFrame() {
        if (deviceId.isBlank() || token.isBlank()) return
        val jpeg = captureJpeg(360, 640) ?: return
        http("POST", "$base/api/devices/$deviceId/frame", "", token, jpeg)
    }

    private suspend fun captureJpeg(targetW: Int, targetH: Int): ByteArray? =
        suspendCancellableCoroutine { cont ->
            ax.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                ax.mainExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        val data = try {
                            screenshot.hardwareBuffer.use { hw ->
                                val raw = Bitmap.wrapHardwareBuffer(hw, screenshot.colorSpace) ?: return@use null
                                try {
                                    val soft = if (raw.config == Bitmap.Config.HARDWARE)
                                        raw.copy(Bitmap.Config.ARGB_8888, false) else raw
                                    val w = soft.width
                                    val h = soft.height
                                    val scaled = if (w != targetW || h != targetH)
                                        Bitmap.createScaledBitmap(soft, targetW, targetH, true) else soft
                                    frameW = scaled.width
                                    frameH = scaled.height
                                    val out = ByteArrayOutputStream()
                                    scaled.compress(Bitmap.CompressFormat.JPEG, 55, out)
                                    if (scaled !== soft) scaled.recycle()
                                    if (soft !== raw) soft.recycle()
                                    out.toByteArray()
                                } finally {
                                    raw.recycle()
                                }
                            }
                        } catch (_: Exception) {
                            null
                        }
                        if (cont.isActive) cont.resume(data)
                    }
                    override fun onFailure(errorCode: Int) {
                        if (cont.isActive) cont.resume(null)
                    }
                },
            )
        }

    private fun pollCommands() {
        if (deviceId.isBlank() || token.isBlank()) return
        val res = http("GET", "$base/api/devices/$deviceId/commands?limit=5", "", token)
        val arr = res.optJSONArray("commands") ?: return
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optString("id")
            val kind = item.optString("kind")
            val payload = item.optJSONObject("payload") ?: JSONObject()
            if (id.isBlank()) continue
            val ok = execute(kind, payload)
            http("POST", "$base/api/devices/$deviceId/commands/$id/result",
                JSONObject().put("status", if (ok) "done" else "failed").put("result", JSONObject().put("ok", ok)).toString(), token)
        }
    }

    private fun mapX(x: Int): Float {
        val b = ax.getSystemService(android.view.WindowManager::class.java)!!.maximumWindowMetrics.bounds
        return b.left + x.toFloat() * b.width() / (frameW.takeIf { it > 0 } ?: b.width())
    }

    private fun mapY(y: Int): Float {
        val b = ax.getSystemService(android.view.WindowManager::class.java)!!.maximumWindowMetrics.bounds
        return b.top + y.toFloat() * b.height() / (frameH.takeIf { it > 0 } ?: b.height())
    }

    private fun gesture(stroke: StrokeDescription): Boolean {
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        main.post {
            val g = GestureDescription.Builder().addStroke(stroke).build()
            ax.dispatchGesture(g, object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(description: GestureDescription) = done.set(true)
                override fun onCancelled(description: GestureDescription) = done.set(false)
            }, main)
        }
        val until = System.currentTimeMillis() + 2_000L
        while (System.currentTimeMillis() < until && !done.get()) Thread.sleep(40)
        return done.get()
    }

    private fun execute(kind: String, p: JSONObject): Boolean = when (kind) {
        "home" -> ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        "back" -> ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        "recents" -> ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
        "key" -> when (p.optString("key").lowercase()) {
            "home" -> ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            "back" -> ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            "recents" -> ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            "power", "lock" -> ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            "volume_up" -> adjustVolume(AudioManager.ADJUST_RAISE)
            "volume_down" -> adjustVolume(AudioManager.ADJUST_LOWER)
            else -> false
        }
        "tap" -> gesture(StrokeDescription(Path().apply { moveTo(mapX(p.optInt("x")), mapY(p.optInt("y"))) }, 0L, 90))
        "long_press" -> gesture(StrokeDescription(Path().apply { moveTo(mapX(p.optInt("x")), mapY(p.optInt("y"))) }, 0L, p.optLong("duration", 600).coerceIn(200, 3000)))
        "swipe" -> gesture(StrokeDescription(Path().apply {
            moveTo(mapX(p.optInt("x1")), mapY(p.optInt("y1")))
            lineTo(mapX(p.optInt("x2")), mapY(p.optInt("y2")))
        }, 0L, p.optLong("duration", 300).coerceIn(80, 2000)))
        "input_text" -> typeText(p.optString("text"))
        "open_app" -> {
            val pkg = p.optString("package")
            val launch = ax.packageManager.getLaunchIntentForPackage(pkg) ?: return false
            launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ax.startActivity(launch) }.isSuccess
        }
        "screenshot", "notify", "get_status" -> true
        else -> false
    }

    private fun adjustVolume(direction: Int): Boolean {
        val audio = ax.getSystemService(AudioManager::class.java) ?: return false
        audio.adjustVolume(direction, AudioManager.FLAG_SHOW_UI)
        return true
    }

    private fun typeText(text: String): Boolean {
        if (text.isEmpty()) return false
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        main.post {
            val root = ax.rootInActiveWindow
            val node = root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
            done.set(node?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) == true)
        }
        val until = System.currentTimeMillis() + 1_500L
        while (System.currentTimeMillis() < until && !done.get()) Thread.sleep(40)
        return done.get()
    }

    private fun http(method: String, url: String, body: String, auth: String?, bytes: ByteArray? = null): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5_000
            readTimeout = 8_000
            if (auth != null) setRequestProperty("X-Device-Token", auth)
            if (guestToken.isNotBlank()) setRequestProperty("X-Guest-Token", guestToken)
            if (bytes != null) {
                doOutput = true
                setRequestProperty("Content-Type", "image/jpeg")
            } else if (method == "POST") {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        if (bytes != null) conn.outputStream.use { it.write(bytes) }
        else if (method == "POST") conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val text = runCatching { conn.inputStream.bufferedReader().use { it.readText() } }.getOrDefault("")
        conn.responseCode
        conn.disconnect()
        return runCatching { JSONObject(text.ifBlank { "{}" }) }.getOrDefault(JSONObject())
    }

    fun close() {
        closed = true
        if (instance === this) instance = null
        scope.cancel()
    }

    companion object {
        @Volatile var instance: CloudPhoneBridge? = null
            private set
        @Volatile var gems: Long = 0
        @Volatile var wallet: Long = 0
        @Volatile var guestUid: String = ""
    }
}
