import { safetyAssessPlan } from './safety.mjs';
import { PROVIDER_CATALOG, buildGeminiLiveSetup, buildProviderRequest, classifyTaskIntent, extractStreamDelta, offlinePlan, parseProviderResponse, planToAndroidSteps, providerMeta, providerSupportsVision, summarizePayloadStructure, tryInstantFastPlan, validatePlanActions } from './providers.mjs';

export function kernelListProviders() {
  return Object.values(PROVIDER_CATALOG).map(p => ({
    id: p.id,
    name: p.name,
    shortName: p.shortName,
    requiresKey: p.requiresKey,
    supportsVision: p.supportsVision,
    defaultModel: p.defaultModel,
    baseUrl: p.baseUrl,
    presets: p.presets,
    keyHint: p.keyHint,
  }));
}

export function kernelClassifyIntent(config, observation) {
  const meta = providerMeta(config?.providerId);
  if (meta.kind === 'offline') {
    return {
      intent: 'instant_action',
      needsScreenContext: Boolean(observation?.elements?.length),
      visionEnabled: false,
    };
  }
  const intent = classifyTaskIntent(observation?.task || '', observation);
  if (intent === 'instant_action') {
    return { intent, needsScreenContext: false, visionEnabled: false };
  }
  if (intent === 'conversation') {
    return { intent, needsScreenContext: false, visionEnabled: false };
  }
  return {
    intent: 'device_task',
    needsScreenContext: true,
    visionEnabled: meta.kind === 'chatgpt_skydive' ? true : providerSupportsVision(config),
  };
}

export function kernelPrepareStep(config, observation) {
  const meta = providerMeta(config?.providerId);
  if (meta.kind === 'offline') {
    const plan = offlinePlan(observation?.task || '', observation);
    const safety = safetyAssessPlan(plan.actions, {
      elements: observation?.elements || [],
      foregroundPackage: observation?.foregroundPackage || '',
      confirmations: config?.confirmations !== false,
    });
    return {
      mode: 'steps',
      conversation: false,
      result: {
        ...planToAndroidSteps(plan, observation, safety),
        thought: '',
        label: plan.label,
        valid: true,
      },
    };
  }

  const intent = (observation?.step === 1 && !observation?.lastError && config?.fastPath !== false && !observation?.forceDeviceMode)
    ? classifyTaskIntent(observation?.task || '', observation)
    : (observation?.conversation ? 'conversation' : 'device_task');

  if (intent === 'instant_action') {
    const fast = tryInstantFastPlan(observation?.task || '', observation);
    if (fast) {
      const safety = safetyAssessPlan(fast.actions, {
        elements: observation?.elements || [],
        foregroundPackage: observation?.foregroundPackage || '',
        confirmations: config?.confirmations !== false,
      });
      return {
        mode: 'steps',
        conversation: false,
        result: {
          ...planToAndroidSteps(fast, observation, safety),
          thought: '',
          label: fast.label,
          valid: true,
        },
      };
    }
  }

  const isConversation = intent === 'conversation';
  if (meta.kind === 'gemini_live' && !isConversation) {
    return {
      mode: 'gemini_live',
      conversation: false,
      live: buildGeminiLiveSetup(config, observation?.screenWidth || 540, observation?.screenHeight || 1200),
      visionEnabled: providerSupportsVision(config),
    };
  }

  const effectiveObs = isConversation ? { ...observation, conversation: true } : observation;
  return {
    mode: 'http',
    conversation: isConversation,
    request: buildProviderRequest(config, effectiveObs),
    visionEnabled: isConversation ? false : providerSupportsVision(config),
  };
}

function buildRepairInstruction(validation) {
  return [
    `Schema error (${validation.errorCode}): ${validation.errorMessage}.`,
    `Failed structure: ${validation.payloadSummary}.`,
    'Regenerate ONE valid JSON object where every item in "actions" is an object with an explicit valid "type" field and required parameters.',
  ].join(' ');
}

export function kernelProcessResponse(config, rawPayload, observation) {
  const isConversation = Boolean(observation?.conversation);
  if (isConversation) {
    const plan = parseProviderResponse(config?.providerId || 'gemini', rawPayload, { conversation: true });
    return {
      valid: true,
      conversation: true,
      steps: [],
      done: true,
      say: plan.say,
      thought: '',
      label: plan.label,
      requiresConfirm: null,
    };
  }

  let plan;
  try {
    plan = parseProviderResponse(config?.providerId || 'gemini', rawPayload, { conversation: false });
  } catch (err) {
    const msg = String(err?.message || 'Invalid JSON response');
    if (msg.startsWith('Provider error:')) throw err;
    const validation = {
      valid: false,
      errorCode: 'MALFORMED_JSON',
      errorMessage: msg,
      payloadSummary: summarizePayloadStructure(typeof rawPayload === 'string' ? { rawText: rawPayload } : rawPayload),
    };
    return {
      ...validation,
      repairInstruction: buildRepairInstruction(validation),
      steps: [],
      done: false,
      say: '',
      label: '',
      thought: '',
      requiresConfirm: null,
    };
  }

  const validation = validatePlanActions(plan, observation);
  if (!validation.valid) {
    return {
      valid: false,
      errorCode: validation.errorCode,
      errorMessage: validation.errorMessage,
      payloadSummary: validation.payloadSummary,
      repairInstruction: buildRepairInstruction(validation),
      steps: [],
      done: false,
      say: '',
      label: plan.label,
      thought: plan.thought,
      requiresConfirm: null,
    };
  }

  const cleanPlan = { ...plan, actions: validation.actions };
  // Prevent multi-turn loops when the model replies conversationally with zero actions.
  if (!cleanPlan.actions.length && !cleanPlan.continue && cleanPlan.say) {
    cleanPlan.done = true;
  }

  const safety = safetyAssessPlan(cleanPlan.actions, {
    elements: observation?.elements || [],
    foregroundPackage: observation?.foregroundPackage || '',
    confirmations: config?.confirmations !== false,
  });
  return {
    valid: true,
    ...planToAndroidSteps(cleanPlan, observation, safety),
    thought: cleanPlan.thought,
    label: cleanPlan.label,
  };
}

globalThis.multiCall = function multiCall(method, payloadJson) {
  const args = payloadJson ? JSON.parse(payloadJson) : {};
  switch (method) {
    case 'listProviders':
      return JSON.stringify(kernelListProviders());
    case 'classifyIntent':
      return JSON.stringify(kernelClassifyIntent(args.config, args.observation));
    case 'prepareStep':
      return JSON.stringify(kernelPrepareStep(args.config, args.observation));
    case 'processResponse':
      return JSON.stringify(kernelProcessResponse(args.config, args.rawPayload, args.observation));
    case 'extractStreamDelta':
      return JSON.stringify({ delta: extractStreamDelta(args.providerId, args.chunk) });
    default:
      throw Error(`Unknown multiCall method: ${method}`);
  }
};

void 0;
