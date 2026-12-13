import { normalizePassphrase } from '../shared/passphrase.js';
import { normalizeBookmarks, normalizeProfiles, normalizeShortcuts } from '../shared/shortcuts.js';

const MAX_BODY = 256 * 1024;

function json(data, status = 200, headers = {}) {
  return Response.json(data, { status, headers: { 'Cache-Control': 'no-store', ...headers } });
}

class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

// Anyone with the passphrase can load and save that config, so only its hash is stored.
async function configKey(request) {
  const phrase = normalizePassphrase(/^Bearer (.+)$/.exec(request.headers.get('Authorization') ?? '')?.[1]);
  if (!phrase) throw new HttpError(401, 'Enter a passphrase of at least five words.');
  const hash = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(`troku:${phrase}`));
  return `config:${[...new Uint8Array(hash)].map(byte => byte.toString(16).padStart(2, '0')).join('')}`;
}

async function readJson(request) {
  if (!request.headers.get('Content-Type')?.startsWith('application/json')) {
    throw new HttpError(415, 'Expected JSON.');
  }
  if (Number(request.headers.get('Content-Length')) > MAX_BODY) throw new HttpError(413, 'That is too much data.');
  const body = await request.text();
  if (body.length > MAX_BODY) throw new HttpError(413, 'That is too much data.');
  try {
    return JSON.parse(body);
  } catch {
    throw new HttpError(400, 'Invalid JSON.');
  }
}

async function limit(limiter, request) {
  const key = request.headers.get('CF-Connecting-IP') ?? 'local';
  if (!(await limiter.limit({ key })).success) {
    throw new HttpError(429, 'Too many tries. Wait a minute and try again.');
  }
}

async function handle(request, env) {
  const route = `${request.method} ${new URL(request.url).pathname}`;

  if (route === 'GET /api/config') {
    await limit(env.LOAD_LIMIT, request);
    const config = await env.SHORTCUTS.get(await configKey(request), 'json');
    if (!config) throw new HttpError(404, 'Nothing is saved under that passphrase yet.');
    return json(config);
  }

  if (route === 'PUT /api/config') {
    await limit(env.SAVE_LIMIT, request);
    const key = await configKey(request);
    const body = await readJson(request);
    // A page from before bookmarks sends only shortcuts: keep what it does not know about.
    const before = body?.bookmarks === undefined || body?.profiles === undefined
      ? await env.SHORTCUTS.get(key, 'json') ?? {}
      : {};
    let saved;
    try {
      saved = {
        shortcuts: normalizeShortcuts(body?.shortcuts),
        bookmarks: normalizeBookmarks(body?.bookmarks ?? before.bookmarks),
        profiles: normalizeProfiles(body?.profiles ?? before.profiles),
        updatedAt: new Date().toISOString()
      };
    } catch (error) {
      throw new HttpError(400, error.message);
    }
    await env.SHORTCUTS.put(key, JSON.stringify(saved));
    return json(saved);
  }

  throw new HttpError(404, 'Not found.');
}

export default {
  async fetch(request, env) {
    try {
      return await handle(request, env);
    } catch (error) {
      if (error instanceof HttpError) return json({ error: error.message }, error.status);
      console.error(JSON.stringify({ message: 'Request failed', error: error.message }));
      return json({ error: 'Something went wrong. Try again.' }, 500);
    }
  }
};
