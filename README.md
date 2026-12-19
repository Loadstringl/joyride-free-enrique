# Joyride 2.0 (Skydive UI + Free / BYOK Multi-Provider Android Agent)

Built cleanly on top of MIT-licensed **Joyride** ([`fundotinc/joyride`](https://github.com/fundotinc/joyride)), keeping the exact **foil-pouch OpenGL unwrap opening**, setup flow, Joy animated orb, floating ink & pointer overlays, Home widget, Quick Settings tile, and optional ChatGPT Pro Skydive WebRTC support — while removing the ChatGPT Pro requirement so anyone can run with **free or own API keys**.

## Supported AI Backends

| Provider ID | Mode / Transport | Requirements |
| :--- | :--- | :--- |
| `gemini` | Google Gemini REST Vision + AX Tree (`gemini-3.5-flash-lite` + 503/404 auto-failover) | Free Google AI Studio key |
| `gemini_live` | Google Gemini Live Bidirectional WebSocket (`BidiGenerateContent`) | Google AI Studio key |
| `openrouter` | OpenRouter Chat Completions (supports `:free` vision & reasoning models) | OpenRouter API key |
| `claude` | Anthropic Claude Messages API (`claude-haiku-5-5`, `claude-sonnet-5-5`) | Anthropic API key |
| `openai` | OpenAI Standard API (`/v1/chat/completions`, no Pro subscription needed) | OpenAI API key |
| `deepseek` | DeepSeek Chat / Reasoner controlled via Accessibility UI Element Tree | DeepSeek API key |
| `groq` | Groq Cloud Llama Vision / Chat | Groq free-tier key |
| `ollama` | Local / Self-hosted OpenAI-compatible server (`qwen2.5vl:7b`, `qwen3-vl`) | No key needed |
| `offline_demo` | Built-in local commands (`open`, `scroll`, `back`, `home`, `draw`, `clear`) | Zero network / zero key |
| `chatgpt_skydive` | Original Joyride WebRTC to OpenAI (`chatgpt.com/realtime/sd`) | ChatGPT Pro account |

## Architecture Highlights

- **Exact Joyride Opening & Overlays:** [`WelcomeView`](app/src/main/java/inc/fun/joyride/art/SetupViews.kt) foil pouch unwrap shader, [`SkydivePointer`](kernel/service/src/inc/fun/joyride/skydive/SkydivePointer.kt), [`SkydiveInk`](kernel/service/src/inc/fun/joyride/skydive/SkydiveInk.kt), [`StartWidget`](app/src/main/java/inc/fun/joyride/StartWidget.kt), [`StartTile`](app/src/main/java/inc/fun/joyride/StartTile.kt).
- **Android 13+ Multi-Provider Runtime:** [`MultiProviderSession`](kernel/service/src/inc/fun/joyride/skydive/MultiProviderSession.kt) uses `AccessibilityService.takeScreenshot()` + [`AccessibilityTree`](kernel/service/src/inc/fun/joyride/skydive/AccessibilityTree.kt) (`#N` elements) + Android `SpeechRecognizer` & `TextToSpeech`, keeping keys encrypted with `AndroidKeyStore` AES-GCM in [`ProviderConfig`](app/src/main/java/inc/fun/joyride/ProviderConfig.kt).
- **On-Device Safety Gate:** [`safety.mjs`](kernel/runtime/skydive/safety.mjs) blocks password/OTP typing and installer/permission packages, and triggers an interactive physical-tap [`SkydiveConfirmOverlay`](kernel/service/src/inc/fun/joyride/skydive/SkydiveConfirmOverlay.kt) before risky operations (`send`, `delete`, `pay`, `uninstall`).

## Test & Try Right Now in Termux / Node

```sh
node --test tests/*.test.mjs
node scripts/try-brain.mjs --list
node scripts/try-brain.mjs --provider offline_demo --prompt "draw highlight"
```

## Build APK (PC or GitHub Actions)

Termux on Android typically lacks the Android SDK / JDK. You can build the `.apk` either:
1. **Automatically on GitHub:** Push this folder to GitHub — [`.github/workflows/android-apk.yml`](.github/workflows/android-apk.yml) runs tests and outputs `joyride-open-debug-apk` cleanly on GitHub Actions!
2. **Locally with JDK 21 + Android SDK 37:** Run `./gradlew testDebugUnitTest assembleDebug`.

---

MIT License. Based on Joyride (c) 2026 Thomas Dimson and contributors.
