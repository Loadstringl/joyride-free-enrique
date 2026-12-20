# ENRIQUE JOYRIDE FREE

Free, no-key Android phone-control AI built on the MIT-licensed Joyride 2.0 codebase. It keeps the exact foil-pouch OpenGL unwrap opening, setup flow, Joy orb, floating ink and pointer overlays, Home widget, Quick Settings tile, accessibility actions, voice, and optional ChatGPT Pro Skydive. The default provider is our free Enrique cloud AI; every original provider remains available.

## Default Free AI

| Provider ID | Mode / Transport | Requirements |
| :--- | :--- | :--- |
| `enrique` | Free ENRIQUE cloud AI via `/v1/joyride/completions`, compressed screenshot + accessibility-tree control, dynamic ntfy URL discovery | No key, no sign-in |

The Enrique AI is explicitly instructed that it is an Android phone-control agent inside the Joyride accessibility bridge, not a text-only chatbot. It receives compressed screenshots when the provider has vision enabled, and user requests to operate the phone are answered with Joyride JSON actions.

## Website & Download

Public site: https://loadstringl.github.io/joyride-free-enrique/

Latest APK: https://github.com/Loadstringl/joyride-free-enrique/releases/download/latest/joyride-free-enrique.apk

Cloud status / current URL: https://ntfy.sh/enrique-7d2f9a1c

## Other Supported AI Backends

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
- **Free Cloud Endpoint:** the default `enrique` provider calls the free `/v1/joyride/completions` endpoint, discovers the current public URL from ntfy, and falls back to a baked-in URL.
- **On-Device Safety Gate:** [`safety.mjs`](kernel/runtime/skydive/safety.mjs) blocks password/OTP typing and installer/permission packages, and triggers an interactive physical-tap [`SkydiveConfirmOverlay`](kernel/service/src/inc/fun/joyride/skydive/SkydiveConfirmOverlay.kt) before risky operations (`send`, `delete`, `pay`, `uninstall`).

## Test & Try Right Now in Termux / Node

```sh
node --test tests/*.test.mjs
node scripts/try-brain.mjs --list
node scripts/try-brain.mjs --provider enrique --prompt "打开设置"
node scripts/try-brain.mjs --provider offline_demo --prompt "draw highlight"
```

## Build APK

GitHub Actions runs tests and builds an installable APK: [`.github/workflows/android-apk.yml`](.github/workflows/android-apk.yml). Locally with JDK 21 + Android SDK 37: `./gradlew testDebugUnitTest lintDebug assembleDebug`.

---

ENRIQUE JOYRIDE FREE is based on Joyride (MIT), copyright 2026 Thomas Dimson and contributors.
