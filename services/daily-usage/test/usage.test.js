import { after, before, beforeEach, test } from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { randomUUID } from 'node:crypto';
import { PGlite } from '@electric-sql/pglite';
import { createHandler as pingHandler } from '../api/ping.js';
import { createHandler as statsHandler } from '../api/stats.js';
import { createHandler as cleanupHandler } from '../api/cleanup.js';
import { recordReport } from '../lib/database.js';
import { DAY, utcDay, validateReport } from '../lib/protocol.js';
import { dailySettingsRows, settingsSections } from '../public/settings-counts.js';

let db;
const query = async (sql, values) => (await db.query(sql, values)).rows;
const today = () => utcDay();
const dateAgo = days => utcDay(new Date(Date.now() - days * DAY));
const token = 'test-only-token-with-at-least-32-characters';
const report = (values = {}) => ({ schema: 1, day: today(), pingId: randomUUID(), appVersion: '0.1.18',
  versionCode: 19, androidApi: 36, manufacturer: 'Google', model: 'Pixel 9', ...values });

async function call(handler, { method = 'POST', body, headers = {}, url = '/api/ping' } = {}) {
  const res = {
    headers: {}, statusCode: 0,
    setHeader(key, value) { this.headers[key] = value; },
    end(body) { this.body = JSON.parse(body); },
  };
  await handler({ method, body, headers: { 'content-type': 'application/json', ...headers }, url }, res);
  return res;
}

before(async () => {
  db = new PGlite();
  await db.exec(await readFile(new URL('../schema.sql', import.meta.url), 'utf8'));
});
beforeEach(async () => { await db.exec('TRUNCATE usage_receipts, daily_usage, daily_setting_counts, request_receipts, daily_requests, reporting_install_days, daily_gate_checks'); });
after(async () => { await db.close(); });

test('concurrent duplicate requests count one device and acknowledge every retry', async () => {
  const body = report();
  const responses = await Promise.all(Array.from({ length: 20 }, () => call(pingHandler(query), { body })));
  assert.equal(responses.filter(res => !res.body.duplicate).length, 1);
  assert.ok(responses.every(res => res.statusCode === 200 && res.body.accepted && res.body.pingId === body.pingId));
  assert.equal((await query('SELECT devices::text FROM daily_usage'))[0].devices, '1');
  assert.equal((await query('SELECT count(*)::int AS count FROM usage_receipts'))[0].count, 1);
});

test('different daily receipts count separately when clients omit their installation ID', async () => {
  await recordReport(query, report());
  await recordReport(query, report());
  await recordReport(query, report({ day: dateAgo(1) }));
  assert.deepEqual((await query('SELECT devices::text FROM daily_usage ORDER BY day')).map(row => row.devices), ['1', '2']);
});

test('distinct reach counts installations across UTC days, with separate coverage for legacy clients', async () => {
  const first = randomUUID(), second = randomUUID();
  const one = report({ installId: first });
  await Promise.all([recordReport(query, one), recordReport(query, one)]);
  await recordReport(query, report({ day: dateAgo(1), installId: first }));
  await recordReport(query, report({ installId: second }));
  await recordReport(query, report());
  assert.equal(validateReport(report({ installId: 'some-user' })), false);
  const stats = statsHandler(query, () => token, () => new Date(), () => false, async () => ({ versions: [] }));
  const res = await call(stats, { method: 'GET', url: `/api/stats?from=${dateAgo(1)}&to=${today()}&group=period`,
    headers: { authorization: `Bearer ${token}` } });
  assert.deepEqual(res.body.reach, { installs: '2', oneDay: '1', returning: '1', installDays: '3', reports: '4' });
  assert.ok(!JSON.stringify(res.body).includes(first));
});

test('gate counter batches deduplicate retries and skip unknown or unsampled gates', async () => {
  await query("INSERT INTO feature_gates (key,revision,rollout,sample_rate) VALUES ('f1',1,10,75),('off',1,0,0)");
  const bucket = { day: dateAgo(1), id: randomUUID(), appVersion: '0.1.29', versionCode: 30, metrics: [],
    gates: Object.fromEntries(['f1','off','unknown'].map(key => [key, { checks: 6, passed: 2 }])) };
  const body = report({ requestTraffic: [bucket] });
  assert.equal(validateReport(body), true);
  assert.equal(validateReport(report({ requestTraffic: [{ ...bucket, gates: { f1: { checks: 1, passed: 2 } } }] })), false);
  await Promise.all([recordReport(query, body), recordReport(query, body)]);
  await recordReport(query, report({ requestTraffic: [bucket] }));
  assert.deepEqual(await query('SELECT gate_key, checks::int, passed::int FROM daily_gate_checks'), [{ gate_key: 'f1', checks: 6, passed: 2 }]);
});

test('settings count the first daily receipt and distinguish disabled from unreported', async () => {
  const oldDay = dateAgo(1);
  const body = report({ settings: { developerOptions: true, reduceMotion: false, compactFeed: true,
    customCategories: false, theme: 'custom', font: 'Custom' } });
  await Promise.all(Array.from({ length: 4 }, () => call(pingHandler(query), { body })));
  await call(pingHandler(query), { body: { ...body, settings: { theme: 'dracula', developerOptions: false } } });
  await recordReport(query, report());
  await recordReport(query, report({ day: oldDay, settings: { developerOptions: false } }));
  const stats = statsHandler(query, () => token, () => new Date(), () => false, async () => ({ versions: [] }));
  for (const suffix of ['', '&group=period']) {
    const result = await call(stats, { method: 'GET', url: `/api/stats?from=${oldDay}&to=${today()}${suffix}`,
      headers: { authorization: `Bearer ${token}` } });
    assert.equal(result.statusCode, 200);
    const forDay = day => settingsSections.flatMap(section => {
      const rows = dailySettingsRows(result.body.settingsCounts.filter(row => row.day === day), section);
      return rows.map(row => [section.title, row.label, row.devices]);
    });
    assert.deepEqual(forDay(today()), [
      ['Theme', 'Custom theme', '1'], ['Font', 'Custom font', '1'],
      ['Features', 'Compact feed', '1'], ['Features', 'Custom categories', '0'],
      ['Accessibility & Developer Options', 'Reduce motion', '0'],
      ['Accessibility & Developer Options', 'Developer options', '1'],
    ]);
    assert.deepEqual(forDay(oldDay), [['Accessibility & Developer Options', 'Developer options', '0']]);
    assert.deepEqual(forDay(dateAgo(2)), []);
    assert.equal(result.body.daily.at(-1).devices, '2');
  }
});

test('a retried daily report carries observations without counting the installation twice', async () => {
  const body = report();
  await call(pingHandler(query), { body });
  const readAt = Math.floor(Date.now() / 1000) - 86400;
  const observations = { readAt, adultFiltered: true, items: [{
    id: 3, name: 'Calendar', version: '3.4', title: 'Calendar v3.4', postedAt: readAt, author: 'Uploader',
  }] };
  const result = await call(pingHandler(query), { body: { report: body, observations } });
  assert.equal(result.body.duplicate, true);
  assert.equal(result.headers['X-App-Observations-Accepted'], '1');
  assert.equal((await query("SELECT items->0->>'version' AS version FROM latest_apps_cache"))[0].version, '3.4');
  assert.equal((await query('SELECT devices::text FROM daily_usage'))[0].devices, '1');
});

test('replayed ID with changed app or device metadata cannot add another count', async () => {
  const body = report();
  await recordReport(query, body);
  assert.equal(await recordReport(query, { ...body, appVersion: '9.9.9', model: 'Different' }), false);
  const rows = await query('SELECT app_version, model, devices::text FROM daily_usage');
  assert.deepEqual(rows, [{ app_version: '0.1.18', model: 'Pixel 9', devices: '1' }]);
});

test('failed aggregation rolls back the receipt so a retry can succeed', async () => {
  const body = report();
  await assert.rejects(recordReport(query, { ...body, model: 'x'.repeat(121) }));
  assert.equal((await query('SELECT count(*)::int AS count FROM usage_receipts'))[0].count, 0);
  assert.equal(await recordReport(query, body), true);
});

test('invalid, oversized, future, expired, and unexpected identity fields never reach storage', async () => {
  const noDatabase = () => { throw new Error('Should not query'); };
  const invalid = [null, [], {}, report({ schema: 2 }), report({ pingId: 'permanent-device-id' }),
    report({ day: '2026-02-30' }), report({ day: dateAgo(-1) }), report({ day: dateAgo(8) }),
    report({ androidApi: 25 }), report({ versionCode: 1.5 }), report({ model: 'x'.repeat(121) }),
    report({ manufacturer: 'test\nheader' }), report({ accountId: '123' }),
    ...[null, [], {}, { developerOptions: 1 }, { compactFeed: 'true' }, { theme: 'private-theme' },
      { font: 'local-file.ttf' }, { username: 'example' }, { theme: 'constructor' }].map(settings => report({ settings }))];
  for (const body of invalid) {
    assert.equal((await call(pingHandler(noDatabase), { body })).statusCode, 400);
  }
  assert.equal((await call(pingHandler(noDatabase), { body: 'x'.repeat(2049) })).statusCode, 400);
  assert.equal((await call(pingHandler(noDatabase), { body: '{' })).statusCode, 400);
  assert.equal((await call(pingHandler(noDatabase), { body: report(), headers: { 'content-type': 'text/plain' } })).statusCode, 400);
  assert.equal((await call(pingHandler(noDatabase), { method: 'GET' })).statusCode, 405);
  assert.equal(validateReport(report({ day: dateAgo(7) })), true);
});

test('database failures return retryable responses without revealing credentials', async () => {
  const result = await call(pingHandler(() => { throw new Error('postgres://private-credential'); }), { body: report() });
  assert.equal(result.statusCode, 503);
  assert.deepEqual(result.body, { error: 'Please retry later' });
});

test('statistics require a separate strong token and include daily totals and dimensions', async () => {
  await recordReport(query, report());
  await recordReport(query, report({ model: 'Other phone', appVersion: '0.1.17', versionCode: 18 }));
  const handler = statsHandler(query, () => token, () => new Date(), () => false, async () => ({ versions: [] }));
  assert.equal((await call(handler, { method: 'GET' })).statusCode, 401);
  assert.equal((await call(statsHandler(query, () => ''), { method: 'GET', headers: { authorization: 'Bearer ' } })).statusCode, 401);
  const result = await call(handler, { method: 'GET', url: `/api/stats?record=1&from=${dateAgo(1)}&to=${today()}`,
    headers: { authorization: `Bearer ${token}` } });
  assert.equal(result.statusCode, 200);
  assert.equal(result.headers['Cache-Control'], 'no-store');
  assert.deepEqual(result.body.daily, [{ day: dateAgo(1), devices: '0', versions: [] }, { day: today(), devices: '2', versions: [
    { appVersion: '0.1.17', devices: '1' }, { appVersion: '0.1.18', devices: '1' },
  ] }]);
  assert.equal(result.body.breakdown.length, 2);
  assert.deepEqual(result.body.record, { day: today(), devices: '2', previous: null });
  assert.ok(result.body.breakdown.every(row => !('pingId' in row)));
  assert.equal((await call(handler, { method: 'GET', url: '/api/stats?from=bad',
    headers: { authorization: `Bearer ${token}` } })).statusCode, 400);
});

test('retention keeps all still-retryable IDs and prevents counting expired replays', async () => {
  const expired = report({ day: dateAgo(8) });
  await query('INSERT INTO usage_receipts (day, ping_id) VALUES ($1, $2)', [expired.day, expired.pingId]);
  const boundary = report({ day: dateAgo(7) });
  await recordReport(query, boundary);
  await query(`INSERT INTO daily_usage VALUES ($1, 'old', 1, 26, 'Old', 'Phone', 1)`, [dateAgo(365)]);
  await query("INSERT INTO daily_setting_counts VALUES ($1, 'theme', 'dracula', 1)", [dateAgo(365)]);
  const handler = cleanupHandler(query, () => token);
  assert.equal((await call(handler, { method: 'GET' })).statusCode, 401);
  const result = await call(handler, { method: 'GET', headers: { authorization: `Bearer ${token}` } });
  assert.deepEqual(result.body, { receipts: 1, aggregates: 1 });
  assert.equal((await query('SELECT count(*)::int AS n FROM daily_setting_counts'))[0].n, 0);
  assert.deepEqual(await query('SELECT day::text, devices::text FROM archived_usage_record'), [{ day: dateAgo(365), devices: '1' }]);
  assert.equal(await recordReport(query, boundary), false);
  assert.equal((await call(pingHandler(query), { body: expired })).statusCode, 400);
  assert.equal((await query('SELECT devices::text FROM daily_usage'))[0].devices, '1');
});
