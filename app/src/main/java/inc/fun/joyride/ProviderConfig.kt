package inc.`fun`.joyride

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.Key
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/** Encrypted BYOK / Free API configuration alongside optional ChatGPT Pro Skydive. */
internal class ProviderConfig(context: Context) {
    data class Spec(
        val id: String,
        val title: String,
        val shortName: String,
        val defaultModel: String,
        val baseUrl: String,
        val requiresKey: Boolean,
        val supportsVision: Boolean,
        val presets: List<String>,
        val keyHint: String,
    )

    companion object {
        private const val KEY_ALIAS = "joyride.provider.keys"
        private const val GCM_TAG_BITS = 128
        private const val ENRIQUE_ENDPOINT = "https://drawing-invitation-helmet-payroll.trycloudflare.com/v1/joyride/completions"
        @Volatile private var cachedCloudEndpoint: String = ENRIQUE_ENDPOINT

        val CATALOG: List<Spec> = listOf(
            Spec(
                id = "enrique",
                title = "ENRIQUE JOYRIDE FREE（无需 key，可看屏幕）",
                shortName = "Enrique Free",
                defaultModel = "aicode-fast",
                baseUrl = ENRIQUE_ENDPOINT,
                requiresKey = false,
                supportsVision = true,
                presets = listOf("aicode-fast", "aicode-vision", "aicode-local"),
                keyHint = "免费云端 AI，不需要 API key；可看屏幕截图并控制手机，地址自动从 ntfy 获取",
            ),
            Spec(
                id = "gemini",
                title = "Google Gemini (Free API Tier)",
                shortName = "Gemini",
                defaultModel = "gemini-3.5-flash-lite",
                baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                requiresKey = true,
                supportsVision = true,
                presets = listOf(
                    "gemini-3.5-flash-lite",
                    "gemini-flash-latest",
                    "gemini-3.6-flash",
                    "gemini-2.5-flash-lite",
                    "gemini-3.8-flash",
                ),
                keyHint = "Free AI Studio key from aistudio.google.com",
            ),
            Spec(
                id = "gemini_live",
                title = "Google Gemini Live (Realtime WebSocket)",
                shortName = "Gemini Live",
                defaultModel = "models/gemini-4-live",
                baseUrl = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent",
                requiresKey = true,
                supportsVision = true,
                presets = listOf(
                    "models/gemini-4-live",
                    "models/gemini-3.8-live",
                    "models/gemini-3.1-flash-live-preview",
                    "models/gemini-2.5-flash-native-audio-preview-12-2025",
                ),
                keyHint = "Live bidirectional session with your Google AI Studio key",
            ),
            Spec(
                id = "openrouter",
                title = "OpenRouter (Free & Paid Models)",
                shortName = "OpenRouter",
                defaultModel = "openrouter/free",
                baseUrl = "https://openrouter.ai/api/v1/chat/completions",
                requiresKey = true,
                supportsVision = true,
                presets = listOf(
                    "openrouter/free",
                    "nvidia/nemotron-3.5-super-vl:free",
                    "google/gemma-4-26b-a4b-it:free",
                    "google/gemma-4-31b-it:free",
                    "anthropic/claude-sonnet-5-5",
                ),
                keyHint = "Use `openrouter/free` auto-router or `:free` models via openrouter.ai",
            ),
            Spec(
                id = "claude",
                title = "Anthropic Claude API",
                shortName = "Claude",
                defaultModel = "claude-haiku-5-5",
                baseUrl = "https://api.anthropic.com/v1/messages",
                requiresKey = true,
                supportsVision = true,
                presets = listOf("claude-haiku-5-5", "claude-sonnet-5-5", "claude-haiku-4-5-20251001"),
                keyHint = "Anthropic API key (console.anthropic.com)",
            ),
            Spec(
                id = "openai",
                title = "OpenAI API (Standard Key, No Pro Needed)",
                shortName = "OpenAI API",
                defaultModel = "gpt-4o-mini",
                baseUrl = "https://api.openai.com/v1/chat/completions",
                requiresKey = true,
                supportsVision = true,
                presets = listOf("gpt-4o-mini", "gpt-4.1-mini", "gpt-5-mini", "gpt-4o"),
                keyHint = "Standard OpenAI API key — no ChatGPT Pro subscription needed",
            ),
            Spec(
                id = "deepseek",
                title = "DeepSeek API (Live UI-Tree Control)",
                shortName = "DeepSeek",
                defaultModel = "deepseek-chat",
                baseUrl = "https://api.deepseek.com/chat/completions",
                requiresKey = true,
                supportsVision = false,
                presets = listOf("deepseek-chat", "deepseek-reasoner"),
                keyHint = "Uses Android Accessibility UI tree — works cleanly with DeepSeek keys",
            ),
            Spec(
                id = "groq",
                title = "Groq Cloud (Fast Free Tier)",
                shortName = "Groq",
                defaultModel = "meta-llama/llama-4-scout-17b-16e-instruct",
                baseUrl = "https://api.groq.com/openai/v1/chat/completions",
                requiresKey = true,
                supportsVision = true,
                presets = listOf(
                    "meta-llama/llama-4-scout-17b-16e-instruct",
                    "meta-llama/llama-4-maverick-17b-128e-instruct",
                    "llama-3.3-70b-versatile",
                ),
                keyHint = "Fast inference free tier key (console.groq.com)",
            ),
            Spec(
                id = "ollama",
                title = "Local Ollama / Custom Endpoint",
                shortName = "Local Ollama",
                defaultModel = "qwen2.5vl:7b",
                baseUrl = "http://127.0.0.1:11434/v1/chat/completions",
                requiresKey = false,
                supportsVision = true,
                presets = listOf("qwen2.5vl:7b", "qwen3-vl:4b", "llava:7b", "gemma3:4b"),
                keyHint = "Free local Termux / loopback or HTTPS Tailscale server (optional key)",
            ),
            Spec(
                id = "offline_demo",
                title = "Offline Demo & Instant Commands",
                shortName = "Offline Demo",
                defaultModel = "instant-local",
                baseUrl = "",
                requiresKey = false,
                supportsVision = false,
                presets = listOf("instant-local"),
                keyHint = "Works with zero API key: open apps, scroll, back, home, draw",
            ),
            Spec(
                id = "chatgpt_skydive",
                title = "ChatGPT Pro (Official Skydive)",
                shortName = "ChatGPT Pro",
                defaultModel = "skydive",
                baseUrl = "https://chatgpt.com/realtime/sd",
                requiresKey = false,
                supportsVision = true,
                presets = listOf("skydive"),
                keyHint = "Requires ChatGPT Pro account outside EU/UK/CH",
            ),
        )

        private val RETIRED_MODELS = mapOf(
            "gemini" to setOf(
                "gemini-2.5-flash",
                "gemini-2.0-flash",
                "gemini-2.0-flash-exp",
                "gemini-1.5-flash",
                "gemini-1.5-pro",
            ),
            "openrouter" to setOf(
                "google/gemini-2.0-flash-exp:free",
                "qwen/qwen2.5-vl-72b-instruct:free",
                "meta-llama/llama-3.2-11b-vision-instruct:free",
                "deepseek/deepseek-chat-v3-0324:free",
            ),
            "gemini_live" to setOf(
                "models/gemini-2.0-flash-live-001",
                "gemini-2.0-flash-live-001",
            ),
        )

        fun spec(id: String?): Spec = CATALOG.firstOrNull { it.id == id } ?: CATALOG.first()

        fun resolveModel(providerId: String, saved: String?): String {
            val s = spec(providerId)
            val cleaned = saved?.trim().orEmpty()
            if (cleaned.isEmpty()) return s.defaultModel
            val normalized = if (s.id == "gemini") cleaned.removePrefix("models/") else cleaned
            if (RETIRED_MODELS[s.id]?.contains(normalized.lowercase()) == true) return s.defaultModel
            return normalized
        }

        fun fetchLiveModels(providerId: String, baseUrl: String, apiKey: String): List<String> {
            val s = spec(providerId)
            val key = apiKey.trim()
            val trimmedUrl = baseUrl.trim().ifEmpty { s.baseUrl }.trimEnd('/')
            val endpoint: String
            val headers = mutableMapOf<String, String>()
            when (s.id) {
                "enrique" -> return s.presets
                "gemini", "gemini_live" -> {
                    if (key.isEmpty()) return s.presets
                    val restBase = if (trimmedUrl.startsWith("wss://") || trimmedUrl.startsWith("ws://") || !trimmedUrl.contains("/v1")) {
                        "https://generativelanguage.googleapis.com/v1beta"
                    } else {
                        trimmedUrl.substringBefore("/models")
                    }
                    endpoint = "$restBase/models?pageSize=100"
                    headers["x-goog-api-key"] = key
                }
                "openrouter" -> {
                    endpoint = "https://openrouter.ai/api/v1/models"
                    if (key.isNotEmpty()) headers["Authorization"] = "Bearer $key"
                }
                "claude" -> {
                    if (key.isEmpty()) return s.presets
                    endpoint = trimmedUrl.removeSuffix("/messages") + "/models"
                    headers["x-api-key"] = key
                    headers["anthropic-version"] = "2023-06-01"
                }
                "openai", "groq", "deepseek" -> {
                    if (key.isEmpty()) return s.presets
                    endpoint = when {
                        trimmedUrl.endsWith("/chat/completions") -> trimmedUrl.removeSuffix("/chat/completions") + "/models"
                        trimmedUrl.endsWith("/v1") -> "$trimmedUrl/models"
                        else -> trimmedUrl.substringBefore("/chat") + "/models"
                    }
                    headers["Authorization"] = "Bearer $key"
                }
                "ollama" -> {
                    endpoint = trimmedUrl.removeSuffix("/v1/chat/completions").removeSuffix("/v1") + "/api/tags"
                    if (key.isNotEmpty()) headers["Authorization"] = "Bearer $key"
                }
                else -> return s.presets
            }
            if (validateBaseUrl(endpoint) != null) return s.presets
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 10_000
                useCaches = false
                for ((k, v) in headers) setRequestProperty(k, v)
            }
            val raw = try {
                if (conn.responseCode !in 200..299) return s.presets
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
            val parsed = parseDiscoveredModels(s.id, raw)
            return if (parsed.isNotEmpty()) parsed else s.presets
        }

        internal fun parseDiscoveredModels(providerId: String, rawJson: String): List<String> {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
            return when (providerId) {
                "gemini", "gemini_live" -> {
                    val wantMethod = if (providerId == "gemini_live") "bidiGenerateContent" else "generateContent"
                    val arr = root.optJSONArray("models") ?: JSONArray()
                    val scored = mutableListOf<Pair<Int, String>>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val fullName = obj.optString("name").trim()
                        if (fullName.isEmpty()) continue
                        val methods = obj.optJSONArray("supportedGenerationMethods")
                        val supported = buildSet {
                            if (methods != null) {
                                for (j in 0 until methods.length()) add(methods.optString(j))
                            }
                        }
                        if (!supported.contains(wantMethod)) continue
                        val lower = fullName.lowercase()
                        if (RETIRED_MODELS["gemini"]?.contains(lower.removePrefix("models/")) == true) continue
                        if (providerId == "gemini" && listOf("embedding", "tts", "imagen", "veo", "aqa", "robotics", "native-audio", "live", "-image").any { lower.contains(it) }) {
                            continue
                        }
                        var score = 0
                        if (lower.contains("flash")) score += 100
                        if (lower.contains("gemini-3.5-flash-lite")) score += 85
                        else if (lower.contains("gemini-flash-latest")) score += 80
                        else if (lower.contains("gemini-3.6")) score += 75
                        else if (lower.contains("gemini-4")) score += 70
                        else if (lower.contains("gemini-2.5-flash-lite")) score += 62
                        else if (lower.contains("gemini-3.8")) score += 55
                        else if (lower.contains("gemini-3")) score += 50
                        if (lower.contains("pro") && !lower.contains("flash")) score += 20
                        if (lower.contains("exp") || lower.contains("preview")) score -= 4
                        val idOut = if (providerId == "gemini_live") fullName else fullName.removePrefix("models/")
                        scored += score to idOut
                    }
                    scored.sortedWith(compareByDescending<Pair<Int, String>> { it.first }.thenBy { it.second })
                        .map { it.second }
                        .distinct()
                        .take(15)
                }
                "openrouter" -> {
                    val arr = root.optJSONArray("data") ?: JSONArray()
                    val visionFree = mutableListOf<String>()
                    val textFree = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id").trim()
                        if (id != "openrouter/free" && !id.endsWith(":free")) continue
                        if (id == "openrouter/free") continue
                        val inputs = obj.optJSONObject("architecture")?.optJSONArray("input_modalities")
                        var hasImage = false
                        if (inputs != null) {
                            for (j in 0 until inputs.length()) {
                                if (inputs.optString(j) == "image") hasImage = true
                            }
                        }
                        if (hasImage) visionFree += id else textFree += id
                    }
                    (listOf("openrouter/free") + visionFree + textFree).distinct().take(15)
                }
                "ollama" -> {
                    val arr = root.optJSONArray("models") ?: JSONArray()
                    val models = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        val name = arr.optJSONObject(i)?.optString("name")?.trim().orEmpty()
                        if (name.isNotEmpty()) models += name
                    }
                    models.sortedByDescending {
                        val l = it.lowercase()
                        if (l.contains("vl") || l.contains("vision") || l.contains("llava")) 1 else 0
                    }.distinct().take(15)
                }
                else -> {
                    val arr = root.optJSONArray("data") ?: JSONArray()
                    val ids = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        val id = arr.optJSONObject(i)?.optString("id")?.trim().orEmpty()
                        if (id.isEmpty()) continue
                        val l = id.lowercase()
                        if (listOf("whisper", "tts", "embedding", "dall-e", "moderation", "realtime", "guard", "transcribe", "audio").any { l.contains(it) }) {
                            continue
                        }
                        ids += id
                    }
                    ids.distinct().take(15)
                }
            }
        }

        fun resolveCloudEndpoint(): String {
            val fallback = ENRIQUE_ENDPOINT
            return try {
                val conn = URL("https://ntfy.sh/enrique-7d2f9a1c/json?poll=1").openConnection() as HttpURLConnection
                conn.connectTimeout = 5_000
                conn.readTimeout = 8_000
                val lines = try {
                    if (conn.responseCode !in 200..299) return fallback
                    conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readLines() }
                } finally {
                    conn.disconnect()
                }
                val times = mutableMapOf<String, Long>()
                for (line in lines) {
                    val obj = runCatching { JSONObject(line) }.getOrNull() ?: continue
                    val msg = obj.optString("message")
                    if (msg.startsWith("PUBLIC ")) {
                        val url = msg.removePrefix("PUBLIC ").trim()
                        val time = obj.optLong("time", 0L)
                        if (url.startsWith("https://") && time >= (times[url] ?: -1L)) times[url] = time
                    }
                }
                val latest = times.maxByOrNull { it.value }?.key ?: return fallback
                latest.trimEnd('/') + "/v1/joyride/completions"
            } catch (_: Exception) {
                fallback
            }
        }

        fun refreshCloudEndpoint(): String {
            cachedCloudEndpoint = resolveCloudEndpoint()
            return cachedCloudEndpoint
        }

        fun validateBaseUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return "Enter a valid URL"
            val scheme = uri.scheme?.lowercase().orEmpty()
            val host = uri.host?.lowercase().orEmpty()
            if (host.isEmpty()) return "URL must include a hostname"
            val loopback = host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2"
            return when {
                scheme == "https" || scheme == "wss" -> null
                (scheme == "http" || scheme == "ws") && loopback -> null
                else -> "Remote endpoints must use https:// (or wss://); http:// is restricted to localhost/127.0.0.1"
            }
        }
    }

    private val store = context.getSharedPreferences("providers", Context.MODE_PRIVATE)

    var activeProviderId: String
        get() = store.getString("active_provider", "enrique").orEmpty().ifEmpty { "enrique" }
        set(value) = store.edit().putString("active_provider", spec(value).id).apply()

    var confirmationsEnabled: Boolean
        get() = store.getBoolean("confirmations", true)
        set(value) = store.edit().putBoolean("confirmations", value).apply()

    var voiceLoopEnabled: Boolean
        get() = store.getBoolean("voice_loop", true)
        set(value) = store.edit().putBoolean("voice_loop", value).apply()

    fun activeSpec(): Spec = spec(activeProviderId.ifEmpty { "gemini" })

    fun isConfigured(chatSignedIn: Boolean): Boolean {
        val currentId = activeProviderId
        if (currentId.isEmpty()) return chatSignedIn
        val s = spec(currentId)
        return when (s.id) {
            "chatgpt_skydive" -> chatSignedIn
            "enrique", "offline_demo", "ollama" -> true
            else -> !s.requiresKey || apiKey(s.id).isNotBlank()
        }
    }

    fun model(providerId: String = activeSpec().id): String {
        val s = spec(providerId)
        val raw = store.getString("model_${s.id}", s.defaultModel)
        val resolved = resolveModel(s.id, raw)
        if (raw != null && raw.isNotBlank() && resolved != raw.trim() && resolved == s.defaultModel) {
            store.edit().putString("model_${s.id}", resolved).apply()
        }
        return resolved
    }

    fun setModel(providerId: String, value: String) {
        val s = spec(providerId)
        store.edit().putString("model_${s.id}", value.trim().ifBlank { s.defaultModel }).apply()
    }

    fun baseUrl(providerId: String = activeSpec().id): String {
        val s = spec(providerId)
        if (s.id == "enrique") return cachedCloudEndpoint
        return store.getString("url_${s.id}", s.baseUrl).orEmpty().ifBlank { s.baseUrl }
    }

    fun setBaseUrl(providerId: String, value: String) {
        val s = spec(providerId)
        store.edit().putString("url_${s.id}", value.trim().ifBlank { s.baseUrl }).apply()
    }

    private fun secretKey(): Key {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return ks.getKey(KEY_ALIAS, null) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    fun saveApiKey(providerId: String, plainKey: String) {
        val cleaned = plainKey.trim()
        val s = spec(providerId)
        if (cleaned.isEmpty()) {
            store.edit().remove("key_${s.id}").apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        val sealed = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))
        val blob = JSONObject()
            .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(sealed, Base64.NO_WRAP))
            .toString()
        store.edit().putString("key_${s.id}", blob).apply()
    }

    fun apiKey(providerId: String = activeSpec().id): String {
        val s = spec(providerId)
        val raw = store.getString("key_${s.id}", null) ?: return ""
        return runCatching {
            val json = JSONObject(raw)
            val iv = Base64.decode(json.getString("iv"), Base64.NO_WRAP)
            val data = Base64.decode(json.getString("data"), Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            }
            String(cipher.doFinal(data), Charsets.UTF_8)
        }.getOrDefault("")
    }

    fun clearAll() {
        store.edit().clear().apply()
        runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(KEY_ALIAS)
        }
    }

    fun summaryBadge(chatSignedIn: Boolean): String {
        val s = activeSpec()
        if (activeProviderId.isEmpty() && chatSignedIn) return "ChatGPT Pro • Skydive"
        return when (s.id) {
            "chatgpt_skydive" -> if (chatSignedIn) "ChatGPT Pro • Skydive" else "ChatGPT Pro (Sign in)"
            "enrique" -> "Enrique Free • Cloud AI"
            "offline_demo" -> "Offline Demo • Zero API key"
            else -> "${s.shortName} • ${model(s.id).substringAfterLast('/')}"
        }
    }

    fun toKernelJson(providerId: String = activeSpec().id): JSONObject {
        val s = spec(providerId)
        return JSONObject()
            .put("providerId", s.id)
            .put("model", model(s.id))
            .put("baseUrl", baseUrl(s.id))
            .put("apiKey", apiKey(s.id))
            .put("confirmations", confirmationsEnabled)
    }

    fun redactSecrets(message: String): String {
        var out = message
        for (s in CATALOG) {
            val k = apiKey(s.id)
            if (k.length >= 6) out = out.replace(k, "[redacted]")
        }
        return out
    }
}
