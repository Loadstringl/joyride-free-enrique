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
 