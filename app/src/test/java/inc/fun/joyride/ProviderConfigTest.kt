package inc.`fun`.joyride

import org.junit.Assert.*
import org.junit.Test

class ProviderConfigTest {
    @Test fun catalogCoversProFreeAndLocalBackends() {
        val ids = ProviderConfig.CATALOG.map { it.id }.toSet()
        for (id in listOf("gemini", "gemini_live", "openrouter", "claude", "openai", "deepseek", "groq", "ollama", "offline_demo", "chatgpt_skydive")) {
            assertTrue("Missing provider $id", ids.contains(id))
        }
        assertFalse(ProviderConfig.spec("offline_demo").requiresKey)
        assertFalse(ProviderConfig.spec("ollama").requiresKey)
        assertFalse(ProviderConfig.spec("deepseek").supportsVision)
    }

    @Test fun baseUrlValidationAllowsHttpsWssAndLoopbackOnlyForHttp() {
        assertNull(ProviderConfig.validateBaseUrl("https://api.deepseek.com/chat/completions"))
        assertNull(ProviderConfig.validateBaseUrl("wss://generativelanguage.googleapis.com/ws/test"))
        assertNull(ProviderConfig.validateBaseUrl("http://127.0.0.1:11434/v1/chat/completions"))
        assertNull(ProviderConfig.validateBaseUrl("http://localhost:11434/v1/chat/completions"))
        assertNotNull(ProviderConfig.validateBaseUrl("http://example.com/v1/chat/completions"))
        assertNotNull(ProviderConfig.validateBaseUrl("not a url"))
    }
}
