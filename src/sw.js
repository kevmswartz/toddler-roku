// Keeps a copy of both pages and the shows' pictures on the phone, so the remote opens without
// internet. The build (vite.config.mjs) fills in the two names below.
const CACHE = 'troku-pages-__BUILD__';
const FILES = __FILES__;
const PAGES = ['/', '/admin'];
const PICTURES = 'troku-pictures';
// A router with no internet behind it can leave a request hanging instead of failing.
const PAGE_WAIT_MS = 4000;

// Just after a deploy, Cloudflare can serve the old page beside the new files. Keeping that pair
// would leave a page that cannot start, so give up and let the browser try again later.
async function install() {
  const cache = await caches.open(CACHE);
  await cache.addAll([...PAGES, ...FILES].map(url => new Request(url, { cache: 'reload' })));
  for (const page of PAGES) {
    const html = await (await cache.match(page)).text();
    const used = html.match(/\/assets\/[\w.-]+/g) ?? [];
    if (used.length === 0 || used.some(url => !FILES.includes(url))) {
      await caches.delete(CACHE);
      throw new Error(`${page} is from another version.`);
    }
  }
  await self.skipWaiting();
}

async function activate() {
  for (const name of await caches.keys()) {
    if (name.startsWith('troku-pages-') && name !== CACHE) await caches.delete(name);
  }
  await self.clients.claim();
}

// The newest page when there is internet, else the copy.
async function page(request, path) {
  const copy = await (await caches.open(CACHE)).match(path);
  const live = fetch(request);
  if (!copy) return live;
  const late = new Promise(resolve => setTimeout(resolve, PAGE_WAIT_MS, copy));
  try {
    const response = await Promise.race([live, late]);
    return response.status >= 500 ? copy : response;
  } catch {
    return copy;
  }
}

async function file(request, cacheName) {
  const copy = await (await caches.open(cacheName)).match(request.url);
  return copy ?? fetch(request);
}

// Keeps exactly the pictures in [urls], including those the kid has not scrolled to yet.
async function keepPictures(urls) {
  const cache = await caches.open(PICTURES);
  const kept = new Set((await cache.keys()).map(({ url }) => url));
  for (const url of kept) if (!urls.includes(url)) await cache.delete(url);
  for (const url of urls) {
    if (kept.has(url)) continue;
    const options = { credentials: 'omit', referrerPolicy: 'no-referrer' };
    try {
      // Some hosts do not allow other sites to read their pictures, only to show them.
      const response = await fetch(url, options).catch(() => fetch(url, { ...options, mode: 'no-cors' }));
      if (response.ok || response.type === 'opaque') await cache.put(url, response);
    } catch {
      // No internet. The next visit tries again.
    }
  }
}

self.addEventListener('install', event => event.waitUntil(install()));
self.addEventListener('activate', event => event.waitUntil(activate()));
self.addEventListener('message', event => {
  if (Array.isArray(event.data?.pictures)) event.waitUntil(keepPictures(event.data.pictures));
});
self.addEventListener('fetch', event => {
  const { request } = event;
  if (request.method !== 'GET') return;
  const { origin, pathname } = new URL(request.url);
  if (origin !== location.origin) {
    if (request.destination === 'image') event.respondWith(file(request, PICTURES));
  } else if (request.mode === 'navigate') {
    if (PAGES.includes(pathname)) event.respondWith(page(request, pathname));
  } else if (FILES.includes(pathname)) event.respondWith(file(request, CACHE));
});
