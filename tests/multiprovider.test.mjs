import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { kernelClassifyIntent, kernelListProviders, kernelPrepareStep, kernelProcessResponse } from '../kernel/runtime/skydive/multi_host.mjs';
import { safetyAssessAction, safetyAssessPlan } from '../kernel/runtime/skydive/safety.mjs';
import { PROVIDER_CATALOG, extractStreamDelta, providerSupportsVision, summarizePayloadStructure, validatePlanActions } from '../kernel/runtime/skydive/providers.mjs';

const sampleElements = [
  { id: 1, role: 'Button', label: 'Settings', x: 270, y: 200, w: 120, h: 60, clickable: true },
  { id: 2, role: 'EditText', label: 'Search apps', x: 270, y: 360, w: 400, h: 70, editable: true, focused: true },
  { id: 3, role: 'Button', label: 'Send Payment', x: 400, y: 1050, w: 180, h: 70, clickable: true },
  { id: 4, role: 'EditText', label: 'Password', x: 270, y: 500, w: 400, h: 70, editable: true, focused: false, password: true },
];

const obs = {
  task: 'Open Chrome and search weather',
  step: 1,
  screenWidth: 540,
  screenHeight: 1200,
  foregroundPackage: 'com.android.launcher',
  screenshotBase64: '/9j/fakebase64',
  elements: sampleElements,
};

test('all major free/BYOK providers are registered cleanly', () => {
  const list = kernelListProviders();
  const ids = new Set(list.map(p => p.id));
  for (const id of ['gemini', 'gemini_live', 'claude', 'openai', 'deepseek', 'openrouter', 'groq', 'ollama', 'chatgpt_skydive', 'offline_demo']) {
    assert.ok(ids.has(id), `Expected provider ${id}`);
  }
  assert.equal(PROVIDER_CATALOG.ollama.requiresKey, false);
  assert.equal(PROVIDER_CATALOG.offline_demo.requiresKey, false);
  assert.equal(PROVIDER_CATALOG.gemini.defaultModel, 'gemini-3.5-flash-lite');
  assert.equal(PROVIDER_CATALOG.openrouter.defaultModel, 'openrouter/free');
});

test('Gemini Free API request encodes inlineData image and x-goog-api-key header', () => {
  const out = kernelPrepareStep({ providerId: 'gemini', apiKey: 'AIza-test' }, obs);
  assert.equal(out.mode, 'http');
  assert.ok(out.request.url.includes('gemini-3.5-flash-lite:generateContent'));
  const prefixed = kernelPrepareStep({ providerId: 'gemini', apiKey: 'AIza-test', model: 'models/gemini-flash-latest' }, obs);
  assert.ok(prefixed.request.url.includes('gemini-flash-latest:generateContent'));
  assert.ok(!prefixed.request.url.includes('models/models'));
  assert.equal(out.request.headers['x-goog-api-key'], 'AIza-test');
  const parts = out.request.body.contents[0].parts;
  assert.equal(parts[0].inlineData.mimeType, 'image/jpeg');
  assert.equal(parts[0].inlineData.data, '/9j/fakebase64');
  assert.ok(parts[1].text.includes('#1[Button]"Settings"'));
  assert.deepEqual(out.request.body.generationConfig.thinkingConfig, { thinkingLevel: 'MINIMAL' });
  assert.equal(out.request.body.generationConfig.maxOutputTokens, 2048);

  const v25 = kernelPrepareStep({ providerId: 'gemini', apiKey: 'AIza-test', model: 'gemini-2.5-flash-lite' }, obs);
  assert.deepEqual(v25.request.body.generationConfig.thinkingConfig, { thinkingBudget: 0 });
});

test('Anthropic Claude request uses x-api-key, anthropic-version, and image block', () => {
  const out = kernelPrepareStep({ providerId: 'claude', apiKey: 'sk-ant-test' }, obs);
  assert.equal(out.request.url, 'https://api.anthropic.com/v1/messages');
  assert.equal(out.request.headers['x-api-key'], 'sk-ant-test');
  assert.equal(out.request.headers['anthropic-version'], '2023-06-01');
  assert.equal(out.request.body.messages[0].content[0].type, 'image');
  assert.equal(out.request.body.messages[0].content[0].source.data, '/9j/fakebase64');
});

test('DeepSeek automatically switches to AX-tree text mode with zero image_url blocks', () => {
  assert.equal(providerSupportsVision({ providerId: 'deepseek', model: 'deepseek-chat' }), false);
  const out = kernelPrepareStep({ providerId: 'deepseek', apiKey: 'sk-ds-test' }, obs);
  assert.equal(out.visionEnabled, false);
  assert.equal(out.request.url, 'https://api.deepseek.com/chat/completions');
  assert.equal(typeof out.request.body.messages[1].content, 'string');
  assert.ok(out.request.body.messages[1].content.includes('#3[Button]"Send Payment"'));
});

test('Instant fast path handles single-step open/back/scroll locally while routing multi-step to AI', () => {
  const instantOpen = kernelPrepareStep({ providerId: 'gemini', apiKey: 'AIza-test' }, { ...obs, task: 'open YouTube' });
  assert.equal(instantOpen.mode, 'steps');
  assert.deepEqual(instantOpen.result.steps[1], { kind: 'open_app', app: 'YouTube' });

  const multiStep = kernelPrepareStep({ providerId: 'gemini', apiKey: 'AIza-test' }, { ...obs, task: 'open YouTube and play lo-fi' });
  assert.equal(multiStep.mode, 'http');
});

test('OpenRouter free reasoning models automatically strip images while vision free models keep images', () => {
  const router = kernelPrepareStep({ providerId: 'openrouter', apiKey: 'sk-or', model: 'openrouter/free' }, obs);
  assert.equal(router.visionEnabled, true);
  assert.ok(Array.isArray(router.request.body.messages[1].content));

  const vl = kernelPrepareStep({ providerId: 'openrouter', apiKey: 'sk-or', model: 'nvidia/nemotron-3.5-super-vl:free' }, obs);
  assert.equal(vl.visionEnabled, true);
  assert.ok(Array.isArray(vl.request.body.messages[1].content));

  const r1 = kernelPrepareStep({ providerId: 'openrouter', apiKey: 'sk-or', model: 'deepseek/deepseek-r1:free' }, obs);
  assert.equal(r1.visionEnabled, false);
  assert.equal(typeof r1.request.body.messages[1].content, 'string');
});

test('Ollama works with no API key on loopback HTTP', () => {
  const out = kernelPrepareStep({ providerId: 'ollama', model: 'qwen3-vl:4b' }, obs);
  assert.equal(out.request.url, 'http://127.0.0.1:11434/v1/chat/completions');
  assert.equal(out.request.headers.Authorization, undefined);
  assert.equal(out.request.body.model, 'qwen3-vl:4b');
});

test('Gemini Live returns WebSocket Bidi setup frame', () => {
  const out = kernelPrepareStep({ providerId: 'gemini_live', apiKey: 'AIza-live' }, obs);
  assert.equal(out.mode, 'gemini_live');
  assert.ok(out.live.url.startsWith('wss://generativelanguage.googleapis.com/ws/'));
  assert.equal(out.live.headers['x-goog-api-key'], 'AIza-live');
  assert.ok(out.live.setupMessage.setup.model.startsWith('models/'));
});

test('Response parser extracts fenced JSON and resolves #element taps and ink overlays', () => {
  const claudeRaw = {
    content: [{
      type: 'text',
      text: '```json\n{"label":"Opening Settings","say":"Opening Settings now.","done":false,"actions":[{"type":"tap_element","element":1},{"type":"ink_text","x":100,"y":200,"text":"Tap!"}]}\n```',
    }],
  };
  const out = kernelProcessResponse({ providerId: 'claude' }, claudeRaw, obs);
  assert.equal(out.done, false);
  assert.equal(out.say, 'Opening Settings now.');
  assert.equal(out.requiresConfirm, null);
  assert.deepEqual(out.steps[0], { kind: 'announce', text: 'Opening Settings' });
  assert.deepEqual(out.steps[1], { kind: 'click', x: 270, y: 200, button: 'left', count: 1 });
  assert.deepEqual(out.steps[2], { kind: 'ink_text', xy: [100, 200], text: 'Tap!', color: 'white', size: 24 });

  const withThink = kernelProcessResponse(
    { providerId: 'openrouter' },
    { choices: [{ message: { content: '<think>Consider {broken: json} first</think>{"label":"OK","done":true,"actions":[]}' } }] },
    obs,
  );
  assert.equal(withThink.label, 'OK');
  assert.equal(withThink.done, true);
});

test('SafetyGate demands confirmation before tapping Send/Pay/Delete buttons and blocks installer/password input', () => {
  const riskyPlan = kernelProcessResponse(
    { providerId: 'gemini', confirmations: true },
    { candidates: [{ content: { parts: [{ text: JSON.stringify({
      label: 'Sending payment',
      actions: [{ type: 'tap_element', element: 3 }],
    }) }] } }] },
    obs,
  );
  assert.equal(riskyPlan.requiresConfirm.verdict, 'confirm');
  assert.ok(riskyPlan.requiresConfirm.reason.includes('Send Payment'));

  const blockInstaller = safetyAssessPlan(
    [{ type: 'tap', x: 100, y: 200 }],
    { foregroundPackage: 'com.google.android.packageinstaller', elements: [] },
  );
  assert.equal(blockInstaller.verdict, 'deny');

  const blockPassword = safetyAssessAction(
    { type: 'type_element', element: 4, text: 'hunter2' },
    { elements: sampleElements },
  );
  assert.equal(blockPassword.verdict, 'deny');

  const blockShell = safetyAssessAction(
    { type: 'type', text: 'rm -rf / --no-preserve-root' },
    { elements: sampleElements },
  );
  assert.equal(blockShell.verdict, 'deny');
});

test('Offline Demo runs instant commands with zero API key', () => {
  const openStep = kernelPrepareStep({ providerId: 'offline_demo' }, { ...obs, task: 'open Settings' });
  assert.equal(openStep.mode, 'steps');
  assert.deepEqual(openStep.result.steps[1], { kind: 'open_app', app: 'Settings' });

  const drawStep = kernelPrepareStep({ providerId: 'offline_demo' }, { ...obs, task: 'draw highlight' });
  assert.equal(drawStep.mode, 'steps');
  const ink = drawStep.result.steps.find(s => s.kind === 'ink');
  assert.ok(ink);
  assert.ok(Array.isArray(ink.xy) && ink.xy.length >= 4 && ink.xy.length % 2 === 0);
});

test('QuickJS concat loader yields undefined and executes multiCall via deliverResult in bare sandbox', () => {
  // Verify MultiProviderSession.kt concat transformation evaluates to undefined (so QuickJs.evaluate<Unit>
  // never throws "No such type converter to convert 'com.dokar.quickjs.binding.JsObject' to 'kotlin.Unit'").
  const combined = ['safety', 'providers', 'multi_host'].map(name => {
    const src = readFileSync(new URL(`../kernel/runtime/skydive/${name}.mjs`, import.meta.url), 'utf8');
    return src.split('\n').filter(line => !line.startsWith('import ')).map(line => line.replace(/^export /, '')).join('\n');
  }).join('\n') + '\nvoid 0;';

  let delivered = null;
  const sandbox = Object.create(null);
  sandbox.globalThis = sandbox;
  sandbox.deliverResult = (s) => { delivered = s; };

  const initResult = vm.runInNewContext(combined, sandbox);
  assert.strictEqual(initResult, undefined);

  const listResult = vm.runInNewContext('deliverResult(globalThis.multiCall("listProviders", "{}"));\nvoid 0;', sandbox);
  assert.strictEqual(listResult, undefined);
  assert.equal(typeof delivered, 'string');
  const parsedList = JSON.parse(delivered);
  assert.equal(parsedList.length, 10);

  const payload = JSON.stringify({ config: { providerId: 'offline_demo' }, observation: { ...obs, task: 'draw highlight' } });
  const stepResult = vm.runInNewContext(`deliverResult(globalThis.multiCall("prepareStep", ${JSON.stringify(payload)}));\nvoid 0;`, sandbox);
  assert.strictEqual(stepResult, undefined);
  const parsedStep = JSON.parse(delivered);
  assert.equal(parsedStep.mode, 'steps');
  assert.ok(parsedStep.result.steps.some(s => s.kind === 'ink'));
});

test('Conversation short-path skips vision/planning overhead and streams plain text across consecutive turns', () => {
  const simpleIntent = kernelClassifyIntent({ providerId: 'gemini', apiKey: 'AIza-test' }, { step: 1, task: 'hello how are you?' });
  assert.equal(simpleIntent.intent, 'conversation');
  assert.equal(simpleIntent.needsScreenContext, false);
  assert.equal(simpleIntent.visionEnabled, false);

  const prep = kernelPrepareStep(
    { providerId: 'gemini', apiKey: 'AIza-test', stream: true },
    {
      step: 1,
      task: 'And when was he born?',
      conversationHistory: [
        { role: 'user', text: 'Who created Python?' },
        { role: 'assistant', text: 'Guido van Rossum created Python.' },
      ],
    },
  );
  assert.equal(prep.mode, 'http');
  assert.equal(prep.conversation, true);
  assert.equal(prep.visionEnabled, false);
  assert.ok(prep.request.url.includes(':streamGenerateContent?alt=sse'));
  assert.equal(prep.request.body.generationConfig.responseMimeType, undefined);
  assert.equal(prep.request.body.contents.length, 3);
  assert.equal(prep.request.body.contents[0].role, 'user');
  assert.equal(prep.request.body.contents[1].role, 'model');

  // Complex reasoning preserves higher output token cap and does not force MINIMAL thinking degradation.
  const complex = kernelPrepareStep(
    { providerId: 'gemini', apiKey: 'AIza-test', model: 'gemini-3.8-flash', stream: true },
    { step: 1, task: 'Compare quick sort vs merge sort and derive their space complexity' },
  );
  assert.equal(complex.conversation, true);
  assert.equal(complex.request.body.generationConfig.maxOutputTokens, 4096);
  assert.equal(complex.request.body.generationConfig.thinkingConfig, undefined);

  assert.equal(extractStreamDelta('gemini', { candidates: [{ content: { parts: [{ text: 'Hello ' }] } }] }), 'Hello ');
  assert.equal(extractStreamDelta('openai', { choices: [{ delta: { content: 'world' } }] }), 'world');
  assert.equal(extractStreamDelta('claude', { type: 'content_block_delta', delta: { type: 'text_delta', text: '!' } }), '!');

  const parsedChat = kernelProcessResponse({ providerId: 'gemini' }, { streamedText: 'Hello there!' }, { conversation: true });
  assert.equal(parsedChat.valid, true);
  assert.equal(parsedChat.done, true);
  assert.deepEqual(parsedChat.steps, []);
  assert.equal(parsedChat.say, 'Hello there!');
});

test('Canonical schema rejects missing action type and unknown actions safely without silent execution', () => {
  // Missing action type: { x: 100, y: 200 }
  const missingType = kernelProcessResponse(
    { providerId: 'gemini' },
    { candidates: [{ content: { parts: [{ text: JSON.stringify({
      label: 'Tapping secret',
      actions: [{ x: 100, y: 200, text: 'super-secret-value-123456' }],
    }) }] } }] },
    obs,
  );
  assert.equal(missingType.valid, false);
  assert.equal(missingType.errorCode, 'MISSING_ACTION_TYPE');
  assert.deepEqual(missingType.steps, []);
  assert.equal(missingType.payloadSummary, '{x:number,y:number,text:string}');
  assert.ok(!missingType.payloadSummary.includes('super-secret-value'));
  assert.ok(missingType.repairInstruction.includes('MISSING_ACTION_TYPE'));

  // Unknown action type: { type: 'fly_to_mars' }
  const unknownType = kernelProcessResponse(
    { providerId: 'gemini' },
    { candidates: [{ content: { parts: [{ text: JSON.stringify({
      label: 'Invalid tool',
      actions: [{ type: 'fly_to_mars', target: 'mars' }],
    }) }] } }] },
    obs,
  );
  assert.equal(unknownType.valid, false);
  assert.equal(unknownType.errorCode, 'UNKNOWN_ACTION_TYPE');
  assert.deepEqual(unknownType.steps, []);

  // Safety gate also blocks unknown action types directly.
  const safetyUnknown = safetyAssessAction({ type: 'shell_exec', cmd: 'id' }, { elements: sampleElements });
  assert.equal(safetyUnknown.verdict, 'deny');
  assert.ok(safetyUnknown.reason.includes('Unknown action type'));

  // Missing element target rejected safely.
  const badTarget = validatePlanActions({ actions: [{ type: 'tap_element', element: 999 }] }, obs);
  assert.equal(badTarget.valid, false);
  assert.equal(badTarget.errorCode, 'INVALID_ACTION_TARGET');

  // Redacted structure never exposes string values.
  const summary = summarizePayloadStructure({ type: 'open_app', app: 'SecretApp', apiKey: 'AIzaSySecret123456' });
  assert.ok(!summary.includes('AIzaSySecret'));
  assert.ok(!summary.includes('SecretApp'));

  // Conversational answer inside device_task with zero actions terminates cleanly (no 12x loop).
  const zeroActionReply = kernelProcessResponse(
    { providerId: 'gemini' },
    { candidates: [{ content: { parts: [{ text: JSON.stringify({ label: 'Done', say: 'Here you go.', done: false, actions: [] }) }] } }] },
    obs,
  );
  assert.equal(zeroActionReply.valid, true);
  assert.equal(zeroActionReply.done, true);
});
