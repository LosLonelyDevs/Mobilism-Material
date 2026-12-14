import { expireTag, publicReadCache } from './public-cache.js';
import { query } from './database.js';

export const gateSyncTag = 'gate-sync-version';
export const gateVersion = async database =>
  (await database('SELECT version FROM gate_sync WHERE singleton'))[0].version;

export async function bumpGateVersion(database, expected) {
  const [row] = await database(`UPDATE gate_sync SET version = version + 1
    WHERE singleton AND version = $1 RETURNING version`, [expected]);
  if (row) {
    // The bump is durable even if cache invalidation fails.
    try { await expireTag(gateSyncTag); }
    catch { console.warn('Gate sync cache purge failed'); }
  }
  return row?.version;
}

// Read before evaluating personalized gates. A concurrent bump must never label old values as new.
export function withGateVersion(handler, database = query, store, clock = () => Math.floor(Date.now() / 1000)) {
  const cached = publicReadCache(clock, store);
  return async (req, res) => {
    try {
      const { version } = await cached(gateSyncTag, async () => ({
        version: await gateVersion(database), expiresAt: clock() + 60,
      }), gateSyncTag);
      res.setHeader('X-Feature-Gate-Version', String(version));
    } catch { /* A missing signal must not block the original response. */ }
    return handler(req, res);
  };
}
