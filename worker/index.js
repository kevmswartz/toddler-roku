import { normalizePassphrase } from '../shared/passphrase.js';
import { normalizeBookmarks, normalizeProfiles, normalizeShortcuts } from '../shared/shortcuts.js';

const MAX_BODY = 256 * 1024;
// Cover pictures the TV helper sends are about 480 pixels wide, so 40 to 80 KB.
const MAX_ART = 200 * 1024;
const ART_PATH = /^\/api\/art\/([0-9a-f]{64})\.jpg$/;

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
  return `config:${hex(hash)}`;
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

const hex = buffer => [...new Uint8Array(buffer)].map(byte => byte.toString(16).padStart(2, '0')).join('');

// A shortcut's picture, taken from what the TV was playing. Saved under its own hash, so the same
// picture is stored once and its address cannot be guessed.
async function saveArt(request, env) {
  await configKey(request); // Only someone with a passphrase may store pictures.
  if (request.headers.get('Content-Type') !== 'image/jpeg') throw new HttpError(415, 'Expected a JPEG picture.');
  if (Number(request.headers.get('Content-Length')) > MAX_ART) throw new HttpError(413, 'That picture is too big.');
  const bytes = await request.arrayBuffer();
  const start = new Uint8Array(bytes, 0, Math.min(3, bytes.byteLength));
  if (bytes.byteLength > MAX_ART) throw new HttpError(413, 'That picture is too big.');
  if (start.length < 3 || start[0] !== 0xff || start[1] !== 0xd8 || start[2] !== 0xff) {
    throw new HttpError(400, 'That is not a JPEG picture.');
  }
  const id = hex(await crypto.subtle.digest('SHA-256', bytes));
  await env.SHORTCUTS.put(`art:${id}`, bytes);
  return json({ image: `/api/art/${id}.jpg` });
}

async function limit(limiter, request) {
  const key = request.headers.get('CF-Connecting-IP') ?? 'local';
  if (!(await limiter.limit({ key })).success) {
    throw new HttpError(429, 'Too many tries. Wait a minute and try again.');
  }
}

async function handle(request, env) {
  const route = `${request.method} ${new URL(request.url).pathname}`;

  const art = ART_PATH.exec(new URL(request.url).pathname);
  if (art && request.method === 'GET') {
    const bytes = await env.SHORTCUTS.get(`art:${art[1]}`, 'arrayBuffer');
    if (!bytes) throw new HttpError(404, 'Not found.');
    return new Response(bytes, {
      headers: {
        'Content-Type': 'image/jpeg',
        'Cache-Control': 'public, max-age=31536000, immutable',
        'X-Content-Type-Options': 'nosniff'
      }
    });
  }

  if (route === 'PUT /api/art') {
    await limit(env.SAVE_LIMIT, request);
    return saveArt(request, env);
  }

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
