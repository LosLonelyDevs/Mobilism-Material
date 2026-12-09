import { createHash } from 'node:crypto';
import catalog from './feature-catalog.json' with { type: 'json' };
import { matchesAudience, normalizeUsername, validateAudience } from '../public/audience.js';
import { hashedAudience, usernameHash } from './app-config.js';
import { sameOrigin } from './admin-auth.js';
import { authorize } from './access.js';
import { respond } from './protocol.js';
import { requestBody } from './request-body.js';

const fields = 'key, name, description, revision, enabled, audience, rollout, force_on, force_off';

function gateView(row) {
  const declared = catalog[row.key];
  return { key: row.key, name: row.name ?? declared?.name ?? row.key, fallback: declared?.fallback ?? null,
    description: row.description ?? '', revision: row.revision ?? 0, enabled: row.enabled ?? false,
    audience: row.audience ?? { type: 'everyone' }, rollout: row.rollout ?? (declared?.fallback ? 100 : 0),
    forceOn: row.force_on ?? [], forceOff: row.force_off ?? [] };
}

async function readGates(database) {
  const rows = await database(`SELECT ${fields} FROM feature_gates ORDER BY key`);
  const keys = new Set(rows.map(row => row.key));
  return [...rows, ...Object.keys(catalog).filter(key => !keys.has(key)).map(key => ({ key }))].map(gateView);
}

export async function evaluateGates(database, context) {
  const subject = context.usernameHash;
  const values = {};
  for (const gate of await readGates(database)) {
    // Unconfigured gates belong to the installed client's own fallbacks.
    if (!gate.revision) continue;
    if (!gate.enabled || !matchesAudience(hashedAudience(gate.audience), context)) values[gate.key] = false;
    else if (subject && gate.forceOn.some(name => usernameHash(name) === subject)) values[gate.key] = true;
    else if (subject && gate.forceOff.some(name => usernameHash(name) === subject)) values[gate.key] = false;
    else if (!subject) values[gate.key] = gate.rollout === 100;
    else {
      const bucket = createHash('sha256').update(gate.key + '\0' + subject).digest().readUInt32BE(0) / 2 ** 32;
      values[gate.key] = bucket * 100 < gate.rollout;
    }
  }
  return values;
}

function usernames(list) {
  if (!Array.isArray(list) || list.length > 100) throw Error();
  return [...new Set(list.map(name => {
    if (typeof name !== 'string' || /[\u0000-\u001f\u007f]/.test(name)) throw Error();
    const value = normalizeUsername(name);
    if (!value || value.length > 100) throw Error();
    return value;
  }))];
}

export async function manageGates(req, res, database, session) {
  if (!await authorize(req, res, 'gates', session)) return;
  try {
    if (req.method === 'GET') return respond(res, 200, { gates: await readGates(database) });
    if (!['POST', 'PUT'].includes(req.method)) {
      res.setHeader('Allow', 'GET, POST, PUT');
      return respond(res, 405, { error: 'Use GET, POST or PUT.' });
    }
    if (!sameOrigin(req)) return respond(res, 403, { error: 'Request denied.' });
    const body = requestBody(req, res, respond, 32768);
    if (!body) return;
    const { key, revision, rollout } = body, creating = req.method === 'POST';
    const conflict = () => respond(res, 409, { error: 'This gate changed elsewhere. Reload before saving.' });
    if (!creating && (!/^f[1-9]\d{0,8}$/.test(key) || !Number.isSafeInteger(revision) || revision < 0 || revision >= 2147483647))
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
    if (!Number.isInteger(rollout) || rollout < 0 || rollout > 100)
      return respond(res, 400, { error: 'Choose a percentage from 0 to 100.' });
    let audience;
    try { audience = validateAudience(body.audience); }
    catch (error) { return respond(res, 400, { error: error.message }); }
    let on, off;
    try { on = usernames(body.forceOn); off = usernames(body.forceOff); }
    catch { return respond(res, 400, { error: 'Use up to 100 valid usernames per list.' }); }
    if (on.some(name => off.includes(name))) return respond(res, 400, { error: 'A username can only appear in one list.' });
    const params = [body.name.trim(), body.description.trim(), JSON.stringify(audience), rollout, on, off];
    let rows;
    if (creating || revision === 0) {
      if (!creating && !Object.hasOwn(catalog, key)) return respond(res, 400, { error: 'Unknown gate.' });
      // Allocate a permanent wire ID without reusing a code-declared or previously saved gate.
      const chooseKey = creating ? `SELECT 'f' || n FROM generate_series(1,64) AS n
        WHERE NOT ('f' || n = ANY($7::text[])) AND NOT EXISTS (SELECT 1 FROM feature_gates WHERE key = 'f' || n)
        ORDER BY n LIMIT 1` : 'SELECT $7::text';
      rows = await database(`INSERT INTO feature_gates (key, revision, enabled, name, description, audience, rollout, force_on, force_off)
        SELECT id, 1, false, $1, $2, $3::jsonb, $4, $5, $6 FROM (${chooseKey}) candidate(id)
        ON CONFLICT DO NOTHING RETURNING ${fields}`, [...params, creating ? Object.keys(catalog) : key]);
      if (creating && !rows.length) return respond(res, 409, { error: 'No gate ID available. Reload and check the 64-gate limit.' });
    } else {
      rows = await database(`UPDATE feature_gates SET name = $1, description = $2, audience = $3::jsonb, rollout = $4,
        force_on = $5, force_off = $6, revision = revision + 1 WHERE key = $7 AND revision = $8 RETURNING ${fields}`, [...params, key, revision]);
    }
    return rows.length ? respond(res, creating ? 201 : 200, gateView(rows[0])) : conflict();
  } catch { return respond(res, 503, { error: 'Gates unavailable. Try again.' }); }
}
