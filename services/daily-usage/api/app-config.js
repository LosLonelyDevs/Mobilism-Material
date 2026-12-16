import { gateSyncTag, withGateVersion } from '../lib/gate-sync.js';
import { query } from '../lib/database.js';
import { readConfig, publicConfig } from '../lib/app-config.js';
import { clientAppVersion, respond } from '../lib/protocol.js';
import { publicConfigTag, publicReadCache } from '../lib/public-cache.js';
import { evaluateGates } from '../lib/feature-gates.js';
import { requestBody } from '../lib/request-body.js';

export function createHandler(database = query, clock = () => Math.floor(Date.now() / 1000), store) {
  const cached = publicReadCache(clock, store);
  return async (req, res) => {
    const personalized = req.method === 'POST';
    if (!personalized && req.method !== 'GET') {
      res.setHeader('Allow', 'GET, POST');
      return respond(res, 405, { error: 'Use GET or POST' });
    }
    let context;
    if (personalized) {
      const request = requestBody(req, res, respond, 256);
      if (!request) return;
      const subject = request.usernameHash;
      if (Object.keys(request).some(key => !['usernameHash', 'androidApi'].includes(key)) ||
          (Object.hasOwn(request, 'androidApi') && (!Number.isInteger(request.androidApi) || request.androidApi < 1 || request.androidApi > 100)) ||
          !(subject === null || (typeof subject === 'string' && /^[0-9a-f]{64}$/.test(subject))))
        return respond(res, 400, { error: 'Invalid gate subject.' });
      context = { usernameHash: subject, signedIn: subject !== null, androidApi: request.androidApi,
        ...clientAppVersion(req.headers?.['user-agent']) };
    }
    try {
      const { body, expiresAt } = await cached('config', async () => {
        const now = clock();
        return { body: publicConfig(await readConfig(database)), expiresAt: now - now % 900 + 900 };
      }, publicConfigTag);
      if (personalized) {
        res.setHeader('Vercel-CDN-Cache-Control', 'no-store');
        // A gate outage must not suppress notices or replace a device's last good gate values.
        try {
          const { gateValues, gateSampling } = await evaluateGates(database, context, req.headers?.['x-supported-gates']);
          return respond(res, 200, { ...body, gateValues, gateSampling: req.headers?.['x-gate-sampling'] === '1' ? gateSampling : undefined });
        }
        catch { return respond(res, 200, body); }
      }
      res.setHeader('Vercel-Cache-Tag', [publicConfigTag, gateSyncTag].join(','));
      res.setHeader('Vercel-CDN-Cache-Control', 'public, s-maxage=' + Math.max(0, expiresAt - clock()));
      return respond(res, 200, body);
    } catch { return respond(res, 503, { error: 'Configuration unavailable' }); }
  };
}

export default withGateVersion(createHandler());
