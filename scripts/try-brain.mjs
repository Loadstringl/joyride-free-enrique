#!/usr/bin/env node
// Interactive Termux / CLI tester for the exact Multi-Provider QuickJS kernel used by Joyride Open.
// Usage:
//   node scripts/try-brain.mjs --provider offline_demo --prompt "open Settings"
//   node scripts/try-brain.mjs --provider gemini --key "$GEMINI_API_KEY" --prompt "Tap Search" --send
//   node scripts/try-brain.mjs --provider openrouter --key "$OPENROUTER_API_KEY" --prompt "Scroll down" --send
//   node scripts/try-brain.mjs --provider deepseek --key "$DEEPSEEK_API_KEY" --prompt "Open Chrome" --send

import { kernelListProviders, kernelPrepareStep, kernelProcessResponse } from '../kernel/runtime/skydive/multi_host.mjs';

function parseArgs(argv) {
  const out = { provider: 'offline_demo', key: '', model: '', url: '', prompt: 'open Settings', send: false };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '--list') out.list = true;
    else if (a === '--send') out.send = true;
    else if (a === '--provider') out.provider = argv[++i] || out.provider;
    else if (a === '--key') out.key = argv[++i] || '';
    else if (a === '--model') out.model = argv[++i] || '';
    else if (a === '--url') out.url = argv[++i] || '';
    else if (a === '--prompt') out.prompt = argv[++i] || out.prompt;
  }
  return out;
}

const args = parseArgs(process.argv.slice(2));
if (args.list) {
  console.table(kernelListProviders().map(p => ({ id: p.id, name: p.shortName, keyNeeded: p.requiresKey, vision: p.supportsVision, defaultModel: p.defaultModel })));
  process.exit(0);
}

const sampleObservation = {
  task: args.prompt,
  step: 1,
  screenWidth: 540,
  screenHeight: 1200,
  foregroundPackage: 'com.android.launcher',
  screenshotBase64: '',
  elements: [
    { id: 1, role: 'Button', label: 'Chrome', x: 140, y: 420, w: 96, h: 96, clickable: true },
    { id: 2, role: 'Button', label: 'Settings', x: 400, y: 420, w: 96, h: 96, clickable: true },
    { id: 3, role: 'EditText', label: 'Search apps', x: 270, y: 180, w: 460, h: 64, editable: true, focused: false },
  ],
};

const config = {
  providerId: args.provider,
  apiKey: args.key,
  ...(args.model ? { model: args.model } : {}),
  ...(args.url ? { baseUrl: args.url } : {}),
  confirmations: true,
};

const prepared = kernelPrepareStep(config, sampleObservation);
console.log('=== Kernel Mode:', prepared.mode, '===');
if (prepared.mode === 'steps') {
  console.log(JSON.stringify(prepared.result, null, 2));
  process.exit(0);
}
if (prepared.mode === 'gemini_live') {
  console.log('WebSocket URL:', prepared.live.url);
  console.log('Setup Frame:', JSON.stringify(prepared.live.setupMessage, null, 2));
  process.exit(0);
}

console.log('HTTP Request:', prepared.request.method, prepared.request.url);
console.log('Vision enabled:', prepared.visionEnabled);

if (!args.send) {
  console.log('Dry preview (pass --send with an API key or Ollama running to hit the live model).');
  console.log(JSON.stringify({ ...prepared.request.body, messages: prepared.request.body.messages?.map(m => ({ ...m, content: typeof m.content === 'string' ? m.content.slice(0, 300) : '[multimodal]' })) }, null, 2));
  process.exit(0);
}

const res = await fetch(prepared.request.url, {
  method: prepared.request.method,
  headers: prepared.request.headers,
  body: JSON.stringify(prepared.request.body),
});
const raw = await res.json();
if (!res.ok) {
  console.error('HTTP Error', res.status, JSON.stringify(raw, null, 2));
  process.exit(1);
}
const processed = kernelProcessResponse(config, raw, sampleObservation);
console.log('=== Validated Steps & Safety Gate ===');
console.log(JSON.stringify(processed, null, 2));
