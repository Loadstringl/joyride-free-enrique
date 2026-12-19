import { safetyAssessPlan } from './safety.mjs';
import { PROVIDER_CATALOG, buildGeminiLiveSetup, buildProviderRequest, offlinePlan, parseProviderResponse, planToAndroidSteps, providerMeta, providerSupportsVision, tryInstantFastPlan } from './providers.mjs';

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
      result: {
        ...planToAndroidSteps(plan, observation, safety),
        thought: '',
        label: plan.label,
      },
    };
  }
  if (observation?.step === 1 && !observation?.lastError && config?.fastPath !== false) {
    const fast = tryInstantFastPlan(observation?.task || '', observation);
    if (fast) {
      const safety = safetyAssessPlan(fast.actions, {
        elements: observation?.elements || [],
        foregroundPackage: observation?.foregroundPackage || '',
        confirmations: config?.confirmations !== false,
      });
      return {
        mode: 'steps',
        result: {
          ...planToAndroidSteps(fast, observation, safety),
          thought: '',
          label: fast.label,
        },
      };
    }
  }
  if (meta.kind === 'gemini_live') {
    return {
      mode: 'gemini_live',
      live: buildGeminiLiveSetup(config, observation?.screenWidth || 540, observation?.screenHeight || 1200),
      visionEnabled: providerSupportsVision(config),
    };
  }
  return {
    mode: 'http',
    request: buildProviderRequest(config, observation),
    visionEnabled: providerSupportsVision(config),
  };
}

export function kernelProcessResponse(config, rawPayload, observation) {
  const plan = parseProviderResponse(config?.providerId || 'gemini', rawPayload);
  const safety = safetyAssessPlan(plan.actions, {
    elements: observation?.elements || [],
    foregroundPackage: observation?.foregroundPackage || '',
    confirmations: config?.confirmations !== false,
  });
  return {
    ...planToAndroidSteps(plan, observation, safety),
    thought: plan.thought,
    label: plan.label,
  };
}

globalThis.multiCall = function multiCall(method, payloadJson) {
  const args = payloadJson ? JSON.parse(payloadJson) : {};
  switch (method) {
    case 'listProviders':
      return JSON.stringify(kernelListProviders());
    case 'prepareStep':
      return JSON.stringify(kernelPrepareStep(args.config, args.observation));
    case 'processResponse':
      return JSON.stringify(kernelProcessResponse(args.config, args.rawPayload, args.observation));
    default:
      throw Error(`Unknown multiCall method: ${method}`);
  }
};

void 0;
