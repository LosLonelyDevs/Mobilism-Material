import catalog from './feature-catalog.json' with { type: 'json' };
import { maxGateBodyBytes, resolveGate, validateGateRules } from '../public/gate-rules.js';
import { hashedAudience } from './app-config.js';
import { sameOrigin } from './admin-auth.js';
import { authorize } from './access.js';
import { respond } from './protocol.js';
import { requestBody } from './request-body.js';
import { gateIdFromName } from '../public/gate-id.js';
import { bumpGateVersion, gateVersion } from './gate-sync.js';

const fields = 'key, name, description, revision, enabled, rules, audience, rollout, force_on, force_off, sample_rate, first_seen_version';

function legacyRules(row) {
  if (!row.revision) return [];
  const audience = row.audience ?? { type: 'everyone' };
  const rules = [];
  for (const [names, rollout] of [[row.force_on, 100], [row.force_off, 0]]) {
    if (!names?.length) continue;
    const users = { type: 'rule', field: 'username', operator: 'in', values: names };
    rules.push({ audience: audience.type === 'everyone' ? users : { type: 'all', conditions: [audience, users] }, rollout });
  }
  rules.push({ audience, rollout: row.rollout });
  return rules;
}

function gateView(row) {
  const declared = Object.hasOwn(catalog, row.key) ? catalog[row.key] : null;
  return { key: row.key, name: row.name ?? declared?.name ?? row.key, fallback: declared?.fallback ?? null,
    firstSeenVersion: row.first_seen_version ?? null,
    description: row.description ?? '', revision: row.revision ?? 0, enabled: row.enabled ?? false,
    sampleRate: row.sample_rate ?? 0, rules: row.rules ?? legacyRules(row) };
}

async function readGates(database) {
  const rows = await database(`SELECT ${fields} FROM feature_gates ORDER BY key`);
  const keys = new Set(rows.map(row => row.key));
  return [...rows, ...Object.keys(catalog).filter(key => !keys.has(key)).map(key => ({ key }))].map(gateView);
}

async function recordSupportedGates(database, saved, header, version) {
  if (!version || typeof header !== 'string' || header.length > 64 * 121 - 1) return;
  const ids = header.split(',');
  if (ids.length > 64 || ids.some(id => !/^[a-z0-9_]{1,120}$/.test(id))) return;
  const pending = saved.filter(gate => !gate.firstSeenVersion && ids.includes(gate.key));
  if (!pending.length) return;
  // Concurrent syncs must preserve the first report without changing the gate revision.
  await database(`UPDATE feature_gates SET first_seen_version = $1
    WHERE first_seen_version IS NULL AND key = ANY($2::text[])`, [version, pending.map(gate => gate.key)]);
}

export async function evaluateGates(database, context, supportedGates) {
  const saved = (await readGates(database)).filter(gate => gate.revision);
  try { await recordSupportedGates(database, saved, supportedGates, context.versionName); }
  catch { console.warn('Gate registration failed. Retrying on the next sync.'); }
  const gateValues = Object.fromEntries(await Promise.all(saved.map(async gate => [
    gate.key, gate.enabled && (await resolveGate(gate.key, gate.rules, context, hashedAudience)).value,
  ])));
  return { gateValues, gateSampling: Object.fromEntries(saved.filter(g => g.sampleRate > 0).map(g => [g.key, g.sampleRate])) };
}

export async function manageGates(req, res, database, session) {
  if (!await authorize(req, res, 'gates', session)) return;
  try {
    if (req.method === 'GET') {
      if (new URL(req.url, 'http://localhost').searchParams.get('summary') === '1') {
        const enabled = (await readGates(database)).filter(gate => gate.enabled);
        const rules = enabled.flatMap(gate => gate.rules);
        return respond(res, 200, { enabled: enabled.length, rules: rules.length,
          gradual: rules.filter(rule => rule.rollout > 0 && rule.rollout < 100).length });
      }
      const [gates, metrics] = await Promise.all([readGates(database), database(`SELECT day::text, gate_key AS key, checks::text, passed::text
        FROM daily_gate_checks WHERE day >= (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')::date - 7 ORDER BY day DESC, gate_key`)]);
      return respond(res, 200, { gates, metrics, syncVersion: await gateVersion(database) });
    }
    if (!['POST', 'PUT'].includes(req.method)) {
      res.setHeader('Allow', 'GET, POST, PUT');
      return respond(res, 405, { error: 'Use GET, POST or PUT.' });
    }
    if (!sameOrigin(req)) return respond(res, 403, { error: 'Request denied.' });
    const body = requestBody(req, res, respond, maxGateBodyBytes);
    if (!body) return;
    if (new URL(req.url, 'http://localhost').searchParams.get('action') === 'sync') {
      const { syncVersion } = body;
      if (req.method !== 'POST' || Object.keys(body).length !== 1 ||
          !Number.isInteger(syncVersion) || syncVersion < 0 || syncVersion >= 2147483647)
        return respond(res, 400, { error: 'Invalid sync version.' });
      const next = await bumpGateVersion(database, syncVersion);
      return next ? respond(res, 200, { syncVersion: next }) :
        respond(res, 409, { error: 'Another sync was already requested. Reload to see the latest version.' });
    }
    const { key, revision } = body, creating = req.method === 'POST';
    const conflict = () => respond(res, 409, { error: 'This gate changed elsewhere. Reload before saving.' });
    if (!creating && (typeof key !== 'string' || !/^[a-z0-9_]{1,120}$/.test(key) || !Number.isSafeInteger(revision) || revision < 0 || revision >= 2147483647))
      return respond(res, 400, { error: 'Invalid gate ID or revision.' });
    if (!creating && Object.keys(body).every(field => ['key', 'revision', 'enabled'].includes(field))) {
      if (typeof body.enabled !== 'boolean' || revision === 0) return respond(res, 400, { error: 'Save the gate before enabling it.' });
      const [row] = await database(`UPDATE feature_gates SET enabled = $3, revision = revision + 1
        WHERE key = $1 AND revision = $2 RETURNING ${fields}`, [key, revision, body.enabled]);
      return row ? respond(res, 200, gateView(row)) : conflict();
    }
    if (typeof body.name !== 'string' || !body.name.trim() || body.name.length > 120 ||
        typeof body.description !== 'string' || body.description.length > 500)
      return respond(res, 400, { error: 'Use a name up to 120 characters and a description up to 500 characters.' });
    if (['audience', 'rollout', 'forceOn', 'forceOff'].some(field => Object.hasOwn(body, field)))
      return respond(res, 409, { error: 'Gate rules have changed. Reload the dashboard before saving.' });
    let rules;
    try { rules = validateGateRules(body.rules); }
    catch (error) { return respond(res, 400, { error: error.message }); }
    const params = [body.name.trim(), body.description.trim(), JSON.stringify(rules)];
    if (Object.hasOwn(body, 'sampleRate') && (!Number.isInteger(body.sampleRate) || body.sampleRate < 0 || body.sampleRate > 100))
      return respond(res, 400, { error: 'Metrics sampling must be a whole percentage from 0 to 100.' });
    let rows;
    if (creating || revision === 0) {
      if (!creating && !Object.hasOwn(catalog, key)) return respond(res, 400, { error: 'Unknown gate.' });
      const id = creating ? gateIdFromName(body.name) : key;
      if (!id || id.length > 120)
        return respond(res, 400, { error: 'Choose a name that generates a nonempty gate ID of at most 120 characters.' });
      if (creating && Object.hasOwn(catalog, id))
        return respond(res, 409, { error: 'This gate ID is already registered. Choose another name.' });
      // Declared gates reserve capacity even before their first save.
      const capacity = creating ? `WHERE (SELECT count(*) FROM
        (SELECT key FROM feature_gates UNION SELECT unnest($6::text[])) reserved) < 64` : '';
      const insert = [...params, id, body.sampleRate ?? 0];
      rows = await database(`INSERT INTO feature_gates (key, revision, enabled, name, description, rules, rollout, sample_rate)
        SELECT $4, 1, false, $1, $2, $3::jsonb, 0, $5 ${capacity}
        ON CONFLICT DO NOTHING RETURNING ${fields}`, creating ? [...insert, Object.keys(catalog)] : insert,
        { serializable: creating });
      if (creating && !rows.length) return respond(res, 409, { error: 'This gate ID already exists or all 64 gates are in use.' });
    } else {
      rows = await database(`UPDATE feature_gates SET name = $1, description = $2, rules = $3::jsonb,
        rollout = 0, force_on = '{}', force_off = '{}', audience = '{"type":"everyone"}',
        sample_rate = coalesce($6, sample_rate), revision = revision + 1 WHERE key = $4 AND revision = $5 RETURNING ${fields}`, [...params, key, revision, body.sampleRate ?? null]);
    }
    return rows.length ? respond(res, creating ? 201 : 200, gateView(rows[0])) : conflict();
  } catch (error) {
    if (error.code === '40001') return respond(res, 409, { error: 'Another gate was saved at the same time. Retry your save.' });
    return respond(res, 503, { error: 'Gates unavailable. Try again.' });
  }
}
