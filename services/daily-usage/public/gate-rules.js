import { matchesAudience, validateAudience } from './audience.js';

export const maxGateRules = 24;
// A legacy audience can appear three times when its exceptions become branches.
export const maxGateBodyBytes = 131072;
// A migrated exception may wrap a full legacy audience and a username condition.
export const gateAudienceLimits = { maxDepth: 4, maxNodes: 26 };
export function validateGateRules(rules) {
  if (!Array.isArray(rules) || rules.length > maxGateRules)
    throw new Error(`Use up to ${maxGateRules} ordered audience rules.`);
  return rules.map(rule => {
    if (!rule || Object.keys(rule).some(key => !['audience', 'rollout'].includes(key)) ||
        !Number.isInteger(rule.rollout) || rule.rollout < 0 || rule.rollout > 100)
      throw new Error('Choose true, false, or a whole percentage from 1 to 99.');
    return { audience: validateAudience(rule.audience, gateAudienceLimits), rollout: rule.rollout };
  });
}

export async function sha256(input) {
  return crypto.subtle.digest('SHA-256', new TextEncoder().encode(input));
}

export async function resolveGate(key, rules, context, prepareAudience = audience => audience) {
  const index = rules.findIndex(rule => matchesAudience(prepareAudience(rule.audience), context));
  if (index < 0) return { index, value: false };
  const { rollout } = rules[index];
  if (rollout === 100) return { index, value: true };
  if (!rollout || !context.usernameHash) return { index, value: false };
  const hash = await sha256(key + '\0' + context.usernameHash);
  const bucket = new DataView(hash).getUint32(0) / 2 ** 32;
  return { index, value: bucket * 100 < rollout };
}
