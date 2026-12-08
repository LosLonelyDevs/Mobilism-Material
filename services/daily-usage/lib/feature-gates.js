import { createHash } from 'node:crypto';
import catalog from './feature-catalog.json' with { type: 'json' };
import { normalizeUsername } from '../public/audience.js';
import { usernameHash } from './app-config.js';
import { sameOrigin } from './admin-auth.js';
import { authorize } from './access.js';
import { respond } from './protocol.js';
import { requestBody } from './request-body.js';

async function readGates(database) {
  const rows = await database('SELECT key, revision, rollout, force_on, force_off FROM feature_gates');
  return Object.entries(catalog).map(([key, { name, fallback }]) => {
    const row = rows.find(row => row.key === key);
    return { key, name, fallback, revision: row?.revision ?? 0, rollout: row?.rollout ?? (fallback ? 100 : 0),
      forceOn: row?.force_on ?? [], forceOff: row?.force_off ?? [] };
  });
}

export async function evaluateGates(database, subject) {
  const values = {};
  for (const gate of await readGates(database)) {
    // Unconfigured gates belong to the installed client's own fallbacks.
    if (!gate.revision) continue;
    if (subject && gate.forceOn.some(name => usernameHash(name) === subject)) values[gate.key] = true;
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
    if (req.method !== 'PUT') {
      res.setHeader('Allow', 'GET, PUT');
      return respond(res, 405, { error: 'Use GET or PUT.' });
    }
    if (!sameOrigin(req)) return respond(res, 403, { error: 'Request denied.' });
    const body = requestBody(req, res, respond, 32768);
    if (!body) return;
    const { key, revision, rollout } = body;
    if (typeof key !== 'string' || !Object.hasOwn(catalog, key) ||
      !Number.isSafeInteger(revision) || revision < 0 || revision >= 2147483647 ||
      !Number.isInteger(rollout) || rollout < 0 || rollout > 100)
      return respond(res, 400, { error: 'Choose a registered gate and a percentage from 0 to 100.' });
    let on, off;
    try { on = usernames(body.forceOn); off = usernames(body.forceOff); }
    catch { return respond(res, 400, { error: 'Use up to 100 valid usernames per list.' }); }
    if (on.some(name => off.includes(name))) return respond(res, 400, { error: 'A username can only appear in one list.' });
    const params = [key, rollout, on, off];
    const rows = revision === 0
      ? await database(`INSERT INTO feature_gates (key, revision, rollout, force_on, force_off)
          VALUES ($1, 1, $2, $3, $4) ON CONFLICT DO NOTHING RETURNING revision`, params)
      : await database(`UPDATE feature_gates SET revision = revision + 1, rollout = $2, force_on = $3, force_off = $4
          WHERE key = $1 AND revision = $5 RETURNING revision`, [...params, revision]);
    if (!rows.length) return respond(res, 409, { error: 'This gate changed elsewhere. Reload before saving.' });
    return respond(res, 200, { key, ...catalog[key], revision: rows[0].revision, rollout, forceOn: on, forceOff: off });
  } catch { return respond(res, 503, { error: 'Gates unavailable. Try again.' }); }
}
