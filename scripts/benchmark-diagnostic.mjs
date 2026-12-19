#!/usr/bin/env node
// Controlled reproducible diagnostic benchmark comparing BEFORE vs AFTER request pipelines
// over a real local HTTP/SSE mock server for Joyride 2.0 (Issue A & Issue B).

import http from 'node:http';
import { performance } from 'node:perf_hooks';
import { readFileSync } from 'node:fs';
import {
  kernelClassifyIntent,
  kernelPrepareStep,
  kernelProcessResponse,
} from '../kernel/runtime/skydive/multi_host.mjs';
import { extractStreamDelta } from '../kernel/runtime/skydive/providers.mjs';

const delay = ms => new Promise(r => setTimeout(r, ms));

// Deterministic mock model server supporting BOTH legacy buffered non-SSE and streaming SSE endpoints.
const server = http.createServer(async (req, res) => {
  const chunks = [];
  for await (const c of req) chunks.push(c);
  const body = JSON.parse(Buffer.concat(chunks).toString('utf8') || '{}');
  const scenario = req.headers['x-test-scenario'] || 'simple_chat';
  const attempt = Number(req.headers['x-attempt'] || '1');
  const isSse = req.url.includes('streamGenerateContent');
  const hasVision = JSON.stringify(body).includes('inlineData');

  // Realistic API latency model: vision images add prefill overhead; thinking adds generation delay.
  const basePrefillMs = hasVision ? 180 : 45;
  const totalGenMs = scenario === 'complex_reasoning' ? 280 : (hasVision ? 260 : 120);

  if (isSse) {
    res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache' });
    await delay(basePrefillMs);
    const chunksOut = payloadChunksFor(scenario, attempt);
    const perChunk = Math.max(15, Math.floor((totalGenMs - basePrefillMs) / chunksOut.length));
    for (const part of chunksOut) {
      res.write(`data: ${JSON.stringify({ candidates: [{ content: { parts: [{ text: part }] } }] })}\n\n`);
      await delay(perChunk);
    }
    res.end();
  } else {
    await delay(basePrefillMs + totalGenMs);
    const fullText = payloadChunksFor(scenario, attempt).join('');
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ candidates: [{ content: { parts: [{ text: fullText }] } }] }));
  }
});

function payloadChunksFor(scenario, attempt) {
  switch (scenario) {
    case 'simple_chat':
      return ['Hello! ', 'I am ', 'doing well, ', 'how can I help?'];
    case 'simple_chat_legacy':
      return [JSON.stringify({ label: 'Reply', say: 'Hello there!', done: false, actions: [] })];
    case 'complex_reasoning':
      return [
        'Quick sort ', 'averages O(n log n) ', 'in-place with O(log n) stack; ',
        'merge sort guarantees O(n log n) worst-case using O(n) extra space.',
      ];
    case 'valid_action':
      return [JSON.stringify({ label: 'Opening Settings', say: 'Opening Settings.', done: true, actions: [{ type: 'tap_element', element: 1 }] })];
    case 'invalid_action':
      if (attempt === 1) {
        return [JSON.stringify({ label: 'Bad', actions: [{ type: 'fly_to_mars', destination: 'orbit' }] })];
      }
      return [JSON.stringify({ label: 'Fallback tap', say: 'Tapped Settings.', done: true, actions: [{ type: 'tap_element', element: 1 }] })];
    case 'missing_type_recover':
      if (attempt === 1) {
        return [JSON.stringify({ label: 'Tap', actions: [{ element: 1, label: 'Settings' }] })];
      }
      return [JSON.stringify({ label: 'Tap Settings', say: 'Opening Settings.', done: true, actions: [{ type: 'tap_element', element: 1 }] })];
    case 'missing_type_permanent_fail':
      return [JSON.stringify({ label: 'Tap', actions: [{ x: 270, y: 200 }] })];
    default:
      return ['{"label":"OK","done":true,"actions":[]}'];
  }
}

async function runHttpSse(reqSpec, headersExtra = {}) {
  const t0 = performance.now();
  const res = await fetch(reqSpec.url, {
    method: reqSpec.method,
    headers: { ...reqSpec.headers, ...headersExtra },
    body: JSON.stringify(reqSpec.body),
  });
  const ct = (res.headers.get('content-type') || '').toLowerCase();
  if (!ct.includes('text/event-stream')) {
    const raw = await res.json();
    const total = performance.now() - t0;
    return { ttftMs: total, apiMs: total, payload: raw };
  }
  let acc = '';
  let ttftMs = -1;
  let leftover = '';
  for await (const chunk of res.body) {
    leftover += Buffer.from(chunk).toString('utf8');
    const lines = leftover.split(/\r?\n/);
    leftover = lines.pop() || '';
    for (const line of lines) {
      if (!line.startsWith('data:')) continue;
      const dataStr = line.slice(5).trim();
      if (!dataStr || dataStr === '[DONE]') continue;
      const delta = extractStreamDelta('gemini', dataStr);
      if (delta) {
        if (ttftMs < 0) ttftMs = performance.now() - t0;
        acc += delta;
      }
    }
  }
  const total = performance.now() - t0;
  return { ttftMs: ttftMs < 0 ? total : ttftMs, apiMs: total, payload: { streamedText: acc } };
}

const sampleElements = [
  { id: 1, role: 'Button', label: 'Settings', x: 270, y: 200, w: 120, h: 60, clickable: true },
];

await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
const port = server.address().port;
const baseUrl = `http://127.0.0.1:${port}/v1beta`;

// Legacy simulated pipeline (mirrors pre-fix behavior: forced screenshot capture + UI tree + double prepareStep + non-SSE + loops when done:false).
async function runLegacyBefore(task, scenario, legacyLoopSteps = 2) {
  const t0 = performance.now();
  let calls = 0;
  let totalTtft = 0;
  let totalApi = 0;
  for (let s = 1; s <= legacyLoopSteps; s++) {
    // 1) UI tree + initial prepareStep + screenshot capture + 2nd prepareStep + delays
    await delay(110); // screenshot + UI tree capture simulation
    kernelPrepareStep({ providerId: 'gemini', apiKey: 'test', baseUrl, stream: false }, { task, step: s, elements: sampleElements, forceDeviceMode: true });
    const req2 = kernelPrepareStep({ providerId: 'gemini', apiKey: 'test', baseUrl, stream: false }, { task, step: s, screenshotBase64: 'FAKEIMG', elements: sampleElements, forceDeviceMode: true });
    const out = await runHttpSse(req2.request, { 'x-test-scenario': scenario });
    calls++;
    totalTtft = out.ttftMs;
    totalApi += out.apiMs;
  }
  return {
    totalMs: performance.now() - t0,
    ttftMs: totalTtft,
    apiMs: totalApi,
    modelCalls: calls,
  };
}

// Fixed pipeline (matches MultiProviderSession + multi_host.mjs).
async function runFixedAfter(task, scenario, { forceDevice = false, conversationHistory = [] } = {}) {
  const t0 = performance.now();
  let calls = 0;
  let executed = false;
  let status = 'ok';
  let ttftMs = 0;
  let apiMs = 0;
  const config = { providerId: 'gemini', apiKey: 'test', baseUrl, stream: true };

  const intentInfo = kernelClassifyIntent(config, { step: 1, task, forceDeviceMode: forceDevice });
  const obs = {
    task,
    step: 1,
    screenWidth: 540,
    screenHeight: 1200,
    elements: intentInfo.needsScreenContext ? sampleElements : [],
    screenshotBase64: intentInfo.visionEnabled ? 'FAKEIMG' : '',
    conversation: intentInfo.intent === 'conversation',
    conversationHistory,
    forceDeviceMode: forceDevice,
  };
  if (intentInfo.needsScreenContext) await delay(45); // half-res cached fast screenshot

  const prep = kernelPrepareStep(config, obs);
  if (prep.mode === 'steps') {
    executed = prep.result.steps.length > 0;
    return { totalMs: performance.now() - t0, ttftMs: performance.now() - t0, apiMs: 0, modelCalls: 0, executed, status: 'instant' };
  }

  let res = await runHttpSse(prep.request, { 'x-test-scenario': scenario, 'x-attempt': '1' });
  calls++;
  ttftMs = res.ttftMs;
  apiMs += res.apiMs;
  let processed = kernelProcessResponse(config, res.payload, obs);

  if (!processed.valid) {
    // 1 controlled regeneration max
    const repairObs = { ...obs, lastError: processed.repairInstruction, forceDeviceMode: true };
    const repairPrep = kernelPrepareStep(config, repairObs);
    const repairRes = await runHttpSse(repairPrep.request, { 'x-test-scenario': scenario, 'x-attempt': '2' });
    calls++;
    apiMs += repairRes.apiMs;
    processed = kernelProcessResponse(config, repairRes.payload, repairObs);
  }

  if (!processed.valid) {
    status = processed.errorCode;
    executed = false;
  } else {
    executed = true;
    status = processed.done ? 'done' : 'step';
  }
  return { totalMs: performance.now() - t0, ttftMs, apiMs, modelCalls: calls, executed, status, say: processed.say };
}

try {
  // Verify bundle concat latency on startup vs cached reuse
  const bundleStart = performance.now();
  const combined = ['safety', 'providers', 'multi_host'].map(f => readFileSync(`kernel/runtime/skydive/${f}.mjs`, 'utf8')).join('\n');
  const coldInitMs = performance.now() - bundleStart;

  const beforeSimple = await runLegacyBefore('how are you?', 'simple_chat_legacy', 2); // loop=2 when done:false
  const afterSimple = await runFixedAfter('how are you?', 'simple_chat');
  const afterComplex = await runFixedAfter('Compare quick sort vs merge sort and derive complexity', 'complex_reasoning');
  const afterValidAction = await runFixedAfter('Tap Settings on screen', 'valid_action', { forceDevice: true });
  const afterInvalidAction = await runFixedAfter('Do impossible thing on screen', 'invalid_action', { forceDevice: true });
  const afterMissingRecover = await runFixedAfter('Tap element on screen', 'missing_type_recover', { forceDevice: true });
  const afterMissingPermanent = await runFixedAfter('Tap coordinates on screen', 'missing_type_permanent_fail', { forceDevice: true });

  // 3 consecutive conversation turns
  const hist = [];
  const consecutive = [];
  for (const q of ['Hi Joy', 'Tell me one fact', 'Tell me another one']) {
    const r = await runFixedAfter(q, 'simple_chat', { conversationHistory: hist });
    hist.push({ role: 'user', text: q }, { role: 'assistant', text: r.say });
    consecutive.push(r);
  }

  const report = {
    environment: 'Local deterministic HTTP/SSE mock harness (measured on Node ' + process.version + ')',
    bundleReadBytes: combined.length,
    coldBundleReadMs: +coldInitMs.toFixed(2),
    scenarios: {
      before_simple_chat_legacy_2step_loop: beforeSimple,
      after_simple_chat_streaming: afterSimple,
      after_complex_reasoning_streaming: afterComplex,
      after_valid_action: afterValidAction,
      after_invalid_action_1_regen_recovered: afterInvalidAction,
      after_missing_type_1_regen_recovered: afterMissingRecover,
      after_missing_type_rejected_safely: afterMissingPermanent,
      consecutive_3_turns_avg_ms: +(consecutive.reduce((a, x) => a + x.totalMs, 0) / consecutive.length).toFixed(2),
      consecutive_3_turns_avg_ttft_ms: +(consecutive.reduce((a, x) => a + x.ttftMs, 0) / consecutive.length).toFixed(2),
      consecutive_3_turns_calls_each: consecutive.map(x => x.modelCalls),
    },
  };
  console.log(JSON.stringify(report, null, 2));
} finally {
  server.close();
}
