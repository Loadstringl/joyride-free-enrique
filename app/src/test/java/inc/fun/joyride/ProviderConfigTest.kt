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

    @Test fun migratesRetiredModelsAndParsesLiveDiscovery() {
        assertEquals("gemini-3.5-flash-lite", ProviderConfig.resolveModel("gemini", "gemini-2.5-flash"))
        assertEquals("gemini-3.5-flash-lite", ProviderConfig.resolveModel("gemini", "models/gemini-2.5-flash"))
        assertEquals("gemini-flash-latest", ProviderConfig.resolveModel("gemini", "models/gemini-flash-latest"))
        assertEquals("openrouter/free", ProviderConfig.resolveModel("openrouter", "google/gemini-2.0-flash-exp:free"))

        val fakeGeminiModels = """{"models":[
            {"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]},
            {"name":"models/embedding-001","supportedGenerationMethods":["embedContent"]},
            {"name":"models/gemini-3.8-flash","supportedGenerationMethods":["generateContent"]},
            {"name":"models/gemini-3.5-flash-lite","supportedGenerationMethods":["generateContent"]}
        ]}"""
        val discovered = ProviderConfig.parseDiscoveredModels("gemini", fakeGeminiModels)
        assertTrue(discovered.isNotEmpty())
        assertEquals("gemini-3.5-flash-lite", discovered.first())
        assertFalse(discovered.contains("gemini-2.5-flash"))
        assertFalse(discovered.contains("embedding-001"))
    }
}
