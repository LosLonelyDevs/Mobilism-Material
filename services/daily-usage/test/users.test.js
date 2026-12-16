import { after, before, beforeEach, test } from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { randomBytes } from 'node:crypto';
import { PGlite } from '@electric-sql/pglite';
import { createHandler as loginHandler } from '../api/admin-session.js';
import { createHandler as usersHandler } from '../api/users.js';
import { createHandler as accountHandler } from '../api/account.js';
import { createHandler as statsHandler } from '../api/stats.js';
import { createHandler as controlsHandler } from '../api/control-config.js';
import { createHandler as appConfigHandler } from '../api/app-config.js';
import { usernameHash } from '../lib/app-config.js';
import { withGateVersion } from '../lib/gate-sync.js';
import { createHandler as followingHandler } from '../api/following-cache.js';
import { createHandler as releasesHandler } from '../api/releases.js';
import { encodeBase32, totp } from '../lib/admin-auth.js';
import { sessionUser } from '../lib/access.js';
import { generateCredentials, openSecret, userStore, verifyPassword } from '../lib/user-store.js';
import { canAccess, navigation, PAGES } from '../public/access.js';

const env = { ADMIN_USERNAME: 'test-owner', ADMIN_PASSWORD: randomBytes(32).toString('base64url'),
  ADMIN_TOTP_SECRET: encodeBase32(randomBytes(20)), ADMIN_SESSION_SECRET: randomBytes(48).toString('base64url'), VERCEL: '1' };
let db, time, login, users, account, ownerCookie;
const query = async (sql, values) => (await db.query(sql, values)).rows;
const cookies = response => [response.headers['Set-Cookie']].flat().filter(Boolean).map(value => value.split(';')[0]).join('; ');
const owner = { username: env.ADMIN_USERNAME, password: env.ADMIN_PASSWORD, totpSecret: env.ADMIN_TOTP_SECRET };
const access = req => sessionUser(req, { database: query, env, now: time });
async function call(handler, { body, method = 'POST', cookie = ownerCookie, origin = 'https://usage.example', type = 'application/json', ip = '192.0.2.1', url = '/api/test', agent, supported } = {}) {
  const response = { headers: {}, setHeader(key, value) { this.headers[key] = value; }, end(value) { this.body = JSON.parse(value); } };
  await handler({ method, body, url, headers: { host: 'usage.example', origin, cookie,
    'x-forwarded-proto': 'https', 'x-vercel-forwarded-for': ip, 'content-type': type, 'user-agent': agent,
    'x-supported-gates': supported } }, response);
  return response;
}
async function signIn(credentials, ip = '192.0.2.1') {
  const first = await call(login, { cookie: '', ip, body: { step: 'password', username: credentials.username, password: credentials.password } });
  assert.equal(first.statusCode, 200);
  const second = await call(login, { cookie: cookies(first), ip, body: { step: 'otp', code: totp(credentials.totpSecret, time / 30000) } });
  assert.equal(second.statusCode, 200);
  return { cookie: cookies(second), user: second.body };
}
async function createUser(pages = [], isAdmin = false, username = 'new-user') {
  const credentials = { username, ...generateCredentials() };
  const result = await call(users, { body: { ...credentials, pages, isAdmin } });
  assert.equal(result.statusCode, 201);
  return { ...credentials, ...result.body.user };
}
before(async () => { db = new PGlite(); await db.exec(await readFile(new URL('../schema.sql', import.meta.url), 'utf8')); });
beforeEach(async () => {
  await db.exec('TRUNCATE dashboard_users, dashboard_sessions, admin_login_limits, admin_login_challenges, admin_totp_counters, app_control, feature_gates CASCADE');
  time = Date.UTC(2026, 10, 16, 12);
  const dependencies = { database: query, env, now: () => time };
  login = loginHandler(dependencies); users = usersHandler(dependencies); account = accountHandler(dependencies);
  ownerCookie = (await signIn(owner)).cookie;
});
after(async () => { await db.close(); });

test('only an explicit authorized sync advances the version, once per confirmation', async () => {
  const handler = controlsHandler(query, access);
  const url = '/api/control-config?view=gates';
  const read = async () => (await call(handler, { url, method: 'GET' })).body.syncVersion;
  const sync = (options = {}) => call(handler, { url: url + '&action=sync', body: { syncVersion: 0 }, ...options });
  const config = withGateVersion(appConfigHandler(query), query);
  const header = 'X-Feature-Gate-Version';
  assert.equal(await read(), 0);
  assert.equal((await call(config, { method: 'GET' })).headers[header], '0');
  assert.equal((await sync({ cookie: '' })).statusCode, 401);
  assert.equal((await sync({ origin: 'https://other.example' })).statusCode, 403);
  const restricted = await signIn(await createUser(['app-controls']));
  assert.equal((await sync({ cookie: restricted.cookie })).statusCode, 403);
  assert.equal((await sync({ body: { syncVersion: -1 } })).statusCode, 400);
  assert.equal((await call(handler, { url, body: { name: 'Demo', description: '', sampleRate: 0, rules: [
    { audience: { type: 'everyone' }, rollout: 100 }] } })).statusCode, 201);
  assert.equal(await read(), 0);
  assert.equal((await sync()).body.syncVersion, 1);
  assert.equal((await sync()).statusCode, 409);
  assert.equal(await read(), 1);
  const result = await call(config, { body: { usernameHash: null } });
  assert.equal(result.headers[header], '1');
  assert.equal(result.body.gateValues.demo, false);
  await db.exec('UPDATE gate_sync SET version = 0');
});

test('owner is bootstrapped once, protected from deletion and access changes, and never leaks credentials', async () => {
  const list = await call(users, { method: 'GET' });
  assert.equal(list.body.users[0].isOwner, true);
  assert.deepEqual(list.body.users[0].pages, PAGES.map(page => page.id));
  assert.equal((await call(users, { method: 'DELETE', body: { id: 'owner', version: 1 } })).statusCode, 403);
  assert.equal((await call(users, { method: 'PUT', body: { id: 'owner', version: 1, isAdmin: false, pages: [] } })).statusCode, 403);
  const serialized = JSON.stringify(list);
  for (const secret of [env.ADMIN_PASSWORD, env.ADMIN_TOTP_SECRET, 'password_hash', 'totp_secret']) assert.equal(serialized.includes(secret), false);
  await userStore(query, env).ensureOwner();
  assert.equal((await query('SELECT id FROM dashboard_users')).length, 1);
});

test('new users get random 20-character passwords, encrypted TOTP keys, and independent sign-ins', async () => {
  const first = await call(users, { body: { action: 'generate' } });
  const second = await call(users, { body: { action: 'generate' } });
  assert.equal(first.body.password.length, 20);
  assert.match(first.body.totpSecret, /^[A-Z2-7]{32}$/);
  assert.notEqual(first.body.password, second.body.password);
  assert.notEqual(first.body.totpSecret, second.body.totpSecret);
  const user = await createUser(['app-usage']);
  const stored = await userStore(query, env).get(user.id);
  assert.notEqual(stored.password_hash, user.password); assert.notEqual(stored.totp_secret, user.totpSecret);
  assert.equal(await verifyPassword(user.password, stored.password_hash), true);
  assert.equal(openSecret(stored.totp_secret, env), user.totpSecret);
  const signedIn = await signIn(user);
  assert.equal(signedIn.user.authenticated, true); assert.equal(signedIn.user.isAdmin, false);
  assert.deepEqual(signedIn.user.pages, ['app-usage']);
  assert.equal((await call(users, { body: { ...user, username: user.username.toUpperCase() } })).statusCode, 409);
});

test('page grants control navigation and API access, including direct endpoint requests', async () => {
  const user = await createUser(['app-usage']);
  const signedIn = await signIn(user), cookie = signedIn.cookie;
  assert.deepEqual(navigation(signedIn.user).map(item => item.id), ['app-usage', 'account']);
  assert.equal(canAccess(signedIn.user, 'overview'), false);
  assert.equal(canAccess(signedIn.user, 'users'), false);
  assert.equal(canAccess(signedIn.user, 'app-controls'), false);
  const stats = statsHandler(query, () => '', () => new Date(time), access, async () => ({ versions: [] }));
  const controls = controlsHandler(query, access), releases = releasesHandler(async () => ({ releases: [] }), access);
  assert.equal((await call(stats, { method: 'GET', cookie })).statusCode, 200);
  assert.equal((await call(controls, { method: 'GET', cookie })).statusCode, 403);
  assert.equal((await call(controls, { method: 'PUT', cookie, body: {} })).statusCode, 403);
  assert.equal((await call(releases, { method: 'GET', cookie })).statusCode, 403);
  for (const method of ['GET', 'POST', 'PUT', 'DELETE']) assert.equal((await call(users, { method, cookie, body: { action: 'generate' } })).statusCode, 403);
  assert.equal((await call(stats, { method: 'GET', cookie: '' })).statusCode, 401);
});

test('gate sync registers saved IDs once without changing rollout or exposing metadata', async () => {
  const controls = controlsHandler(query, access);
  const manage = options => call(controls, { url: '/api/control-config?view=gates', method: 'GET', ...options });
  const gate = (await manage({ method: 'POST', body: { name: 'New option', description: '', rules: [] } })).body;
  const read = async () => (await manage()).body.gates.find(item => item.key === gate.key);
  const agent = 'MobilismMaterial/0.1.31 (Android; build 32)';
  const sync = (supported, userAgent = agent, method = 'POST') => call(appConfigHandler(query),
    { method, cookie: '', body: { usernameHash: null }, supported, agent: userAgent });
  await sync(gate.key, agent, 'GET');
  await sync(gate.key, 'unknown');
  for (const ids of [undefined, 'unknown', 'new_option,!', Array(65).fill(gate.key).join(',')]) {
    assert.deepEqual((await sync(ids)).body.gateValues, { new_option: false });
  }
  assert.equal((await read()).firstSeenVersion, null);
  const result = await sync('new_option,unknown');
  assert.deepEqual(result.body.gateValues, { new_option: false });
  assert.ok(!JSON.stringify(result.body).includes('0.1.31'));
  await sync(gate.key, 'MobilismMaterial/0.1.32 (Android; build 33)');
  assert.deepEqual(await read(), { ...gate, firstSeenVersion: '0.1.31' });
  assert.equal((await manage({ method: 'PUT', body: { key: gate.key, revision: gate.revision, enabled: true } })).body.firstSeenVersion, '0.1.31');
});

test('Gates is owner-only until explicitly granted; only the requesting subject gets resolved booleans', async () => {
  const controls = controlsHandler(query, access);
  const manage = options => call(controls, { url: '/api/control-config?view=gates', method: 'GET', ...options });
  const summary = options => manage({ url: '/api/control-config?view=gates&summary=1', ...options });
  const publicApi = appConfigHandler(query);
  const evaluate = hash => call(publicApi, { cookie: '', body: { usernameHash: hash } });
  const original = (await manage()).body.gates.find(gate => gate.name === 'SnowBackground');
  assert.equal(original.sampleRate, 0);
  assert.equal(original.fallback, false);
  assert.equal(original.revision, 0);
  assert.deepEqual((await evaluate(null)).body.gateValues, {});
  assert.equal((await manage({ cookie: '' })).statusCode, 401);
  const credentials = await createUser(['app-controls'], true, 'second-admin');
  const signedIn = await signIn(credentials);
  assert.equal(canAccess(signedIn.user, 'gates'), false);
  assert.equal((await summary({ cookie: signedIn.cookie })).statusCode, 403);
  for (const method of ['GET', 'PUT']) assert.equal((await manage({ method, cookie: signedIn.cookie })).statusCode, 403);
  const change = await call(users, { method: 'PUT', body: { id: credentials.id, version: credentials.version, isAdmin: false, pages: ['gates'] } });
  assert.equal(change.statusCode, 200);
  time += 30_000;
  const editor = await signIn(credentials);
  assert.deepEqual(navigation(editor.user).map(p => p.id), ['gates', 'account']);
  assert.equal((await call(controls, { method: 'GET', cookie: editor.cookie })).statusCode, 403);
  const names = values => ({ type: 'rule', field: 'username', operator: 'in', values });
  const everyone = { type: 'everyone' };
  const draft = { ...original, rules: [
    { audience: names(['  Ａlice  ']), rollout: 100 }, { audience: names(['bob']), rollout: 0 }, { audience: everyone, rollout: 0 },
  ] };
  const save = (body, extra) => manage({ body, cookie: editor.cookie, method: 'PUT', ...extra });
  assert.equal((await save(draft, { origin: 'https://elsewhere.example' })).statusCode, 403);
  assert.equal((await save({ ...draft, rules: [{ audience: everyone, rollout: 101 }] })).statusCode, 400);
  assert.equal((await save({ ...draft, forceOff: ['Alice'] })).statusCode, 409);
  assert.equal((await save({ ...draft, key: 'UnknownGate' })).statusCode, 400);
  assert.equal((await save({ ...draft, sampleRate: 101 })).statusCode, 400);
  const created = await save({ ...draft, enabled: true, sampleRate: 82 });
  assert.equal(created.body.sampleRate, 82);
  assert.equal(created.statusCode, 200);
  assert.equal(created.body.enabled, false);
  assert.equal((await evaluate(usernameHash('alice'))).body.gateValues[original.key], false);
  const published = await save({ key: original.key, revision: created.body.revision, enabled: true });
  assert.deepEqual(published.body.rules[0].audience.values, ['alice']);
  assert.equal((await save(draft)).statusCode, 409);
  const alice = await evaluate(usernameHash('alice'));
  assert.deepEqual(alice.body.gateValues, { [original.key]: true });
  assert.equal(alice.headers['Vercel-CDN-Cache-Control'], 'no-store');
  assert.equal(alice.headers['Cache-Control'], 'no-store');
  for (const subject of [usernameHash('bob'), usernameHash('charlie'), null])
    assert.deepEqual((await evaluate(subject)).body.gateValues, { [original.key]: false });
  assert.equal((await evaluate('raw-user')).statusCode, 400);
  assert.doesNotMatch(JSON.stringify(alice.body), /forceOn|alice|bob|SnowBackground/);
  assert.ok(!Object.hasOwn((await call(publicApi, { method: 'GET' })).body, 'gateValues'));
  const changeLast = (gate, rollout) => save({ ...gate, rules: [...gate.rules.slice(0, -1), { ...gate.rules.at(-1), rollout }] });
  const next = await changeLast(published.body, 50);
  const cohort = async () => Promise.all(Array.from({ length: 20 }, async (_, i) =>
    (await evaluate(usernameHash('member' + i))).body.gateValues[original.key]));
  const first = await cohort();
  assert.ok(first.includes(false) && first.includes(true)); assert.deepEqual(await cohort(), first);
  const overlap = await save({ ...next.body, name: 'Renamed during rollout', rules: [...next.body.rules, { audience: everyone, rollout: 100 }] });
  assert.deepEqual(await cohort(), first);
  assert.equal((await evaluate(null)).body.gateValues[original.key], false);
  const reordered = await save({ ...overlap.body, rules: [next.body.rules[1], next.body.rules[0], ...overlap.body.rules.slice(2)] });
  assert.deepEqual(await cohort(), first);
  await save({ ...reordered.body, rules: [...next.body.rules.slice(0, 2), { audience: everyone, rollout: 100 }] });
  assert.equal((await evaluate(null)).body.gateValues[original.key], true);
  assert.equal((await evaluate(usernameHash('bob'))).body.gateValues[original.key], false);

  const audience = { type: 'all', conditions: [
    { type: 'rule', field: 'username', operator: 'in', values: ['Alice'] },
    { type: 'rule', field: 'versionCode', operator: 'lte', value: 30 },
    { type: 'any', conditions: [{ type: 'rule', field: 'androidApi', operator: 'gte', value: 35 },
      { type: 'rule', field: 'versionName', operator: 'in', values: ['0.1.28'] }] },
  ] };
  const custom = await manage({ cookie: editor.cookie, method: 'POST', body: { name: 'SnowBackground Feature', description: 'Preview',
    rules: [{ audience, rollout: 100 }] } });
  assert.equal(custom.statusCode, 201);
  const { key, revision } = custom.body;
  assert.equal(key, 'snow_background_feature');
  const createNamed = name => manage({ cookie: editor.cookie, method: 'POST', body: { ...draft, name } });
  assert.equal((await createNamed('Snow background FEATURE')).statusCode, 409);
  assert.equal((await createNamed('f1')).statusCode, 409);
  assert.equal((await createNamed('!!!')).statusCode, 400);
  const acronym = await createNamed('HTTPServer 2.0');
  assert.equal(acronym.body.key, 'http_server_2_0');
  assert.notEqual(key, original.key);
  assert.equal(custom.body.enabled, false);
  assert.equal(custom.body.fallback, null);
  assert.ok((await manage({ cookie: editor.cookie })).body.gates.some(g => g.key === key));
  const active = (await save({ key, revision, enabled: true })).body;
  const edited = (await save({ ...active, name: 'Renamed', description: 'Edited' })).body;
  assert.equal(edited.key, key);
  assert.equal(edited.enabled, true);
  assert.deepEqual((await summary({ cookie: editor.cookie })).body, { enabled: 2, rules: 4, gradual: 0 });
  const empty = await save({ ...edited, rules: [] });
  assert.equal((await evaluate(usernameHash('alice'))).body.gateValues[key], false);
  assert.deepEqual((await summary({ cookie: editor.cookie })).body, { enabled: 2, rules: 3, gradual: 0 });
  const gradual = await save({ ...empty.body, rules: [{ audience, rollout: 25 }] });
  assert.deepEqual((await summary({ cookie: editor.cookie })).body, { enabled: 2, rules: 4, gradual: 1 });
  const resumed = await changeLast(gradual.body, 100);
  async function targeted(username, version = '0.1.29', build = 30, sdk) {
    const res = await call(publicApi, { cookie: '', agent: `MobilismMaterial/${version} (Android; build ${build})`,
      body: { usernameHash: username && usernameHash(username), ...(sdk && { androidApi: sdk }) } });
    return res.body.gateValues[key];
  }
  assert.equal(await targeted('alice', '0.1.29', 30, 36), true);
  assert.equal(await targeted('alice', '0.1.29', 31, 36), false);
  assert.equal(await targeted('other', '0.1.29', 30, 36), false);
  assert.equal(await targeted(null, '0.1.28', 29), false);
  assert.equal(await targeted('alice', '0.1.28', 29), true);
  assert.equal(await targeted('alice'), false);
  assert.equal((await call(publicApi, { cookie: '', body: { usernameHash: null, androidApi: '36' } })).statusCode, 400);
  assert.equal((await save({ key, revision, enabled: false })).statusCode, 409);
  await save({ key, revision: resumed.body.revision, enabled: false });
  assert.equal(await targeted('alice', '0.1.29', 30, 36), false);
});

test('legacy gates retain scoped exceptions and deterministic cohorts when saved as ordered rules', async () => {
  const group = conditions => ({ type: 'all', conditions });
  const signedIn = { type: 'rule', field: 'signedIn', operator: 'eq', value: true };
  const recent = { type: 'rule', field: 'androidApi', operator: 'gte', value: 35 };
  const audience = group([group(Array(12).fill(signedIn)), group([group([recent]), ...Array(7).fill(signedIn)])]);
  await query(`INSERT INTO feature_gates(key, revision, enabled, audience, force_on, force_off, rollout)
    VALUES ('f1', 9, true, $1::jsonb, ARRAY['alice'], ARRAY['bob'], 45)`, [JSON.stringify(audience)]);
  const controls = controlsHandler(query, access), publicApi = appConfigHandler(query);
  const opts = { url: '/api/control-config?view=gates' };
  const result = async (name, androidApi) => (await call(publicApi, { body: { usernameHash: usernameHash(name), androidApi } })).body.gateValues.f1;
  const members = ['alice', 'bob', 'tester', 'other'];
  const before = await Promise.all(members.map(name => result(name, 36)));
  assert.deepEqual(before.slice(0, 2), [true, false]);
  assert.equal(await result('alice', 32), false);
  const gate = (await call(controls, { ...opts, method: 'GET' })).body.gates[0];
  assert.equal(gate.rules.length, 3);
  const saved = await call(controls, { ...opts, method: 'PUT', body: gate });
  assert.equal(saved.statusCode, 200);
  assert.equal(saved.body.revision, 10);
  assert.deepEqual(await Promise.all(members.map(name => result(name, 36))), before);
  assert.equal(await result('alice', 32), false);
});

test('app-controls grant permits saving fields without admin status or app-usage access', async () => {
  const user = await createUser(['app-controls']), { cookie } = await signIn(user);
  const controls = controlsHandler(query, access);
  const config = await call(controls, { method: 'GET', cookie });
  assert.equal(config.statusCode, 200);
  const saved = await call(controls, { method: 'PUT', cookie, body: { ...config.body, limits: { searchSpacingMs: 10000 } } });
  assert.equal(saved.statusCode, 200);
  assert.equal((await call(controls, { method: 'GET', cookie })).body.limits.searchSpacingMs, 10000);
  assert.equal((await call(statsHandler(query, () => '', () => new Date(time), access), { method: 'GET', cookie })).statusCode, 403);
});

test('admin status grants Following cache and user management; owner remains protected', async () => {
  const user = await createUser([], true), { cookie, user: auth } = await signIn(user);
  assert.deepEqual(navigation(auth).map(item => item.id), ['following-cache', 'users', 'account']);
  assert.equal((await call(users, { method: 'GET', cookie })).statusCode, 200);
  assert.equal((await call(users, { method: 'DELETE', cookie, body: { id: 'owner', version: 1 } })).statusCode, 403);
  assert.equal((await call(users, { method: 'DELETE', cookie, body: { id: user.id, version: 1 } })).statusCode, 403);
  assert.equal((await call(users, { method: 'PUT', body: { id: user.id, version: 1, pages: [], isAdmin: false } })).statusCode, 200);
  assert.equal((await call(users, { method: 'GET', cookie })).statusCode, 401);
  time += 30000;
  const demoted = await signIn(user);
  assert.equal((await call(users, { method: 'GET', cookie: demoted.cookie })).statusCode, 403);
  assert.equal(canAccess(demoted.user, 'following-cache'), false);
});

test('Following cache has its own grant and owns the pull switch across concurrent config edits', async () => {
  const following = followingHandler(query, access, async () => ({ versions: [{ version: '0.1.24', prerelease: false, versionCode: 25 }] }));
  const controls = controlsHandler(query, access);
  const general = await signIn(await createUser(['app-usage', 'app-controls']));
  const editor = await signIn(await createUser(['following-cache'], false, 'cache-editor'));
  const read = (handler, cookie) => call(handler, { method: 'GET', cookie });
  const put = (handler, cookie, body) => call(handler, { method: 'PUT', cookie, body });
  const toggle = { revision: 0, enabled: true };
  assert.equal((await read(following, general.cookie)).statusCode, 403);
  assert.equal((await put(following, general.cookie, toggle)).statusCode, 403);
  assert.equal((await read(controls, editor.cookie)).statusCode, 403);
  const initial = (await read(controls, general.cookie)).body;
  assert.deepEqual((await read(following, editor.cookie)).body.pullToRefresh, { revision: 0, enabled: false });
  assert.equal((await call(following, { method: 'PUT', origin: 'https://elsewhere.example', cookie: editor.cookie, body: toggle })).statusCode, 403);
  assert.equal((await put(following, editor.cookie, { ...toggle, limits: {} })).statusCode, 400);
  assert.deepEqual((await put(following, editor.cookie, toggle)).body, { revision: 1, enabled: true });
  assert.equal((await put(following, editor.cookie, toggle)).statusCode, 409);
  assert.equal((await put(controls, general.cookie, initial)).statusCode, 409);
  const current = (await read(controls, general.cookie)).body;
  assert.equal('followPullToRefreshEnabled' in current.limits, false);
  assert.equal((await put(controls, general.cookie, { ...current, limits: { followPullToRefreshEnabled: false } })).statusCode, 403);
  assert.equal((await put(controls, general.cookie, { ...current, limits: {} })).statusCode, 200);
  assert.equal((await read(following, editor.cookie)).body.pullToRefresh.enabled, true);
  const storage = { capacity: 1500, retentionHours: 48 };
  assert.equal((await put(following, editor.cookie, { revision: 2, storage })).statusCode, 403);
  assert.equal((await put(controls, general.cookie, { ...current, revision: 2, followingStorage: storage })).statusCode, 403);
  assert.equal((await put(following, ownerCookie, { revision: 2, storage: { ...storage, capacity: 2001 } })).statusCode, 400);
  assert.equal((await put(following, ownerCookie, { revision: 2, storage })).statusCode, 200);
  assert.equal((await put(following, ownerCookie, { revision: 2, storage })).statusCode, 409);
  const ordinary = (await read(controls, general.cookie)).body;
  assert.equal('followingStorage' in ordinary, false);
  assert.equal((await put(controls, general.cookie, ordinary)).statusCode, 200);
  assert.deepEqual((await read(following, ownerCookie)).body.storage, storage);
});

test('access changes revoke sessions and pending challenges; stale edits and deleted users cannot restore access', async () => {
  const user = await createUser(['app-usage']), { cookie } = await signIn(user);
  const challenge = cookies(await call(login, { cookie: '', body: { step: 'password', username: user.username, password: user.password } }));
  const body = { id: user.id, version: 1, isAdmin: false, pages: [] };
  assert.equal((await call(users, { method: 'PUT', body })).statusCode, 200);
  assert.equal((await call(users, { method: 'PUT', body })).statusCode, 409);
  assert.equal(await access({ headers: { cookie } }), null);
  const replayChallenge = cookies(await call(login, { cookie: '', body: { step: 'password', username: user.username, password: user.password } }));
  assert.equal((await call(login, { cookie: replayChallenge, body: { step: 'otp', code: totp(user.totpSecret, time / 30000) } })).statusCode, 401);
  time += 30000;
  assert.equal((await call(login, { cookie: challenge, body: { step: 'otp', code: totp(user.totpSecret, time / 30000) } })).statusCode, 401);
  const next = await signIn(user);
  assert.deepEqual(navigation(next.user).map(item => item.id), ['account']);
  assert.equal((await call(users, { method: 'DELETE', body: { id: user.id, version: 2 } })).statusCode, 200);
  assert.equal(await access({ headers: { cookie: next.cookie } }), null);
  assert.equal((await call(login, { cookie: '', body: { step: 'password', username: user.username, password: user.password } })).statusCode, 401);
});

test('password changes preserve TOTP, revoke all sessions, and ignore attempts to update another user', async () => {
  const user = await createUser(['app-usage']), first = await signIn(user);
  time += 30000;
  const second = await signIn(user);
  time += 30000;
  const newPassword = generateCredentials().password;
  const result = await call(account, { cookie: second.cookie, body: { action: 'password', id: 'owner', newPassword,
    currentPassword: user.password, currentCode: totp(user.totpSecret, time / 30000) } });
  assert.equal(result.statusCode, 200);
  assert.equal(await access({ headers: { cookie: first.cookie } }), null);
  assert.equal(await access({ headers: { cookie: second.cookie } }), null);
  const stored = await userStore(query, env).get(user.id);
  assert.equal(openSecret(stored.totp_secret, env), user.totpSecret);
  assert.equal(await verifyPassword(newPassword, stored.password_hash), true);
  assert.equal(await verifyPassword(env.ADMIN_PASSWORD, (await userStore(query, env).get('owner')).password_hash), true);
  assert.equal((await call(login, { cookie: '', body: { step: 'password', username: user.username, password: user.password } })).statusCode, 401);
  time += 30000;
  assert.equal((await signIn({ ...user, password: newPassword })).user.id, user.id);
});

test('authenticator changes require both old and new codes, preserve password, and revoke pending challenges', async () => {
  const user = await createUser(), signedIn = await signIn(user);
  const next = generateCredentials().totpSecret;
  const challenge = cookies(await call(login, { cookie: '', body: { step: 'password', username: user.username, password: user.password } }));
  time += 30000;
  const body = { action: 'totp', totpSecret: next, currentPassword: user.password, currentCode: totp(user.totpSecret, time / 30000) };
  assert.equal((await call(account, { cookie: signedIn.cookie, body: { ...body, newCode: 'bad' } })).statusCode, 400);
  assert.equal((await call(account, { cookie: signedIn.cookie, body: { ...body, newCode: totp(next, time / 30000) } })).statusCode, 200);
  const stored = await userStore(query, env).get(user.id);
  assert.equal(await verifyPassword(user.password, stored.password_hash), true);
  assert.equal(openSecret(stored.totp_secret, env), next);
  assert.equal((await call(login, { cookie: challenge, body: { step: 'otp', code: totp(user.totpSecret, time / 30000) } })).statusCode, 401);
  time += 30000;
  await signIn({ ...user, totpSecret: next });
});

test('owner can rotate credentials independently without environment bootstrap overwriting them', async () => {
  time += 30000;
  const newPassword = generateCredentials().password;
  assert.equal((await call(account, { body: { action: 'password', currentPassword: owner.password,
    currentCode: totp(owner.totpSecret, time / 30000), newPassword } })).statusCode, 200);
  await userStore(query, env).ensureOwner();
  time += 30000;
  const signedIn = await signIn({ ...owner, password: newPassword });
  assert.equal(signedIn.user.isOwner, true); assert.equal(signedIn.user.isAdmin, true);
});

test('security updates reject CSRF, invalid bodies, reused codes, and rate-limit wrong reauthentication', async () => {
  const user = await createUser(), { cookie } = await signIn(user);
  const body = { action: 'password', currentPassword: user.password, currentCode: totp(user.totpSecret, time / 30000), newPassword: generateCredentials().password };
  assert.equal((await call(account, { cookie, body, origin: 'https://attacker.example' })).statusCode, 403);
  assert.equal((await call(users, { body: { action: 'generate' }, origin: 'https://attacker.example' })).statusCode, 403);
  assert.equal((await call(account, { cookie, body, type: 'text/plain' })).statusCode, 415);
  assert.equal((await call(account, { cookie, body: 'x'.repeat(5000) })).statusCode, 413);
  assert.equal((await call(account, { cookie, body })).statusCode, 400);
  time += 30000;
  for (let attempt = 0; attempt < 4; attempt++) {
    const result = await call(account, { cookie, body: { ...body, currentPassword: 'wrong', currentCode: totp(user.totpSecret, time / 30000) } });
    assert.equal(result.statusCode, attempt === 3 ? 429 : 400);
  }
  assert.equal((await call(login, { cookie: '', body: { step: 'password', username: user.username, password: user.password } })).statusCode, 429);
});

test('schema migration is idempotent and database failures fail closed', async () => {
  const existing = await createUser(['app-controls']);
  await db.exec(`UPDATE dashboard_users SET pages = array_remove(pages, 'gates');
    ALTER TABLE feature_gates DROP COLUMN enabled, DROP COLUMN name, DROP COLUMN description, DROP COLUMN audience;
    INSERT INTO feature_gates (key, revision, rollout, force_on) VALUES ('f1', 4, 25, ARRAY['tester']);
    ALTER TABLE dashboard_users DROP CONSTRAINT dashboard_users_pages_v3,
      ADD CONSTRAINT dashboard_users_pages_v2 CHECK (pages <@ ARRAY['overview', 'app-usage', 'app-controls', 'following-cache']::text[])`);
  const schema = await readFile(new URL('../schema.sql', import.meta.url), 'utf8');
  await db.exec(schema);
  await db.exec("INSERT INTO feature_gates (key, revision, rollout) VALUES ('f2', 1, 100)");
  await db.exec(schema);
  assert.deepEqual(await query('SELECT key, revision, enabled, rollout, force_on, audience FROM feature_gates ORDER BY key'), [
    { key: 'f1', revision: 4, enabled: true, rollout: 25, force_on: ['tester'], audience: { type: 'everyone' } },
    { key: 'f2', revision: 1, enabled: false, rollout: 100, force_on: [], audience: { type: 'everyone' } },
  ]);
  assert.ok((await userStore(query, env).get('owner')).pages.includes('gates'));
  assert.deepEqual((await userStore(query, env).get(existing.id)).pages, ['app-controls']);
  assert.equal((await call(users, { method: 'PUT', body: { id: existing.id, version: existing.version, isAdmin: false, pages: ['gates'] } })).statusCode, 200);
  const broken = async () => { throw new Error(env.ADMIN_PASSWORD); };
  const result = await call(usersHandler({ database: broken, env, now: () => time }), { method: 'GET' });
  assert.equal(result.statusCode, 503); assert.equal(JSON.stringify(result).includes(env.ADMIN_PASSWORD), false);
  assert.equal((await call(accountHandler({ database: broken, env, now: () => time }), { body: {} })).statusCode, 503);
});
