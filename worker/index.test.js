// @vitest-environment node
import { beforeEach, expect, test } from 'vitest';
import worker from './index.js';
import { makePassphrase, normalizePassphrase } from '../shared/passphrase.js';
import {
  DEFAULT_SHORTCUTS, formatStartTime, isTvLink, missingDefaults, normalizeShortcuts, parsePlexLink, parseStartTime,
  parseYouTubeId, plexLink
} from '../shared/shortcuts.js';

const PHRASE = 'otter moon pickle train daisy';
const item = { id: 'a', label: 'Bluey', link: 'https://www.youtube.com/watch?v=JXOTmWl5t3A' };
let env;
let store;

beforeEach(() => {
  store = new Map();
  const limiter = () => ({ limit: async () => ({ success: true }) });
  env = {
    LOAD_LIMIT: limiter(),
    SAVE_LIMIT: limiter(),
    SHORTCUTS: {
      get: async key => JSON.parse(store.get(key) ?? 'null'),
      put: async (key, value) => { store.set(key, value); }
    }
  };
});

function call(method, body, phrase = PHRASE, path = '') {
  return worker.fetch(new Request(`https://troku.test/api/config${path}`, {
    method, body: body && JSON.stringify(body),
    headers: { 'Content-Type': 'application/json', ...(phrase && { Authorization: `Bearer ${phrase}` }) }
  }), env);
}

test('saves and loads a config by passphrase, however it is typed', async () => {
  expect((await call('GET')).status).toBe(404);
  expect((await call('PUT', { shortcuts: [item, { ...item, id: 'b', hidden: true }] })).status).toBe(200);
  const config = await (await call('GET', undefined, ' Otter-MOON, pickle  train daisy')).json();
  expect(config.shortcuts.map(({ id }) => id)).toEqual(['a', 'b']);
  expect((await call('GET', undefined, 'otter moon pickle train tulip')).status).toBe(404);
  expect([...store.keys()].join()).not.toContain('otter');
});

test('rejects missing or short passphrases', async () => {
  for (const phrase of [null, 'one two', 'a b c d e']) {
    expect((await call('GET', undefined, phrase)).status).toBe(401);
    expect((await call('PUT', { shortcuts: [item] }, phrase)).status).toBe(401);
  }
  expect(store.size).toBe(0);
});

test('limits guesses and saves', async () => {
  env.LOAD_LIMIT.limit = env.SAVE_LIMIT.limit = async () => ({ success: false });
  expect((await call('GET')).status).toBe(429);
  expect((await call('PUT', { shortcuts: [item] })).status).toBe(429);
});

// Saves are timestamped to the millisecond, so space them out.
const tick = () => new Promise(resolve => setTimeout(resolve, 3));

test('a save based on an older copy is refused, with the newer copy', async () => {
  const first = await (await call('PUT', { shortcuts: [item], basedOn: '' })).json();
  await tick();
  const second = await (await call('PUT', { shortcuts: [{ ...item, label: 'Phone A' }], basedOn: first.updatedAt })).json();
  const refused = await call('PUT', { shortcuts: [{ ...item, label: 'Phone B' }], basedOn: first.updatedAt });
  expect(refused.status).toBe(409);
  const { current } = await refused.json();
  expect(current).toEqual(second);
  expect((await (await call('GET')).json()).shortcuts[0].label).toBe('Phone A');
  await tick();
  expect((await call('PUT', { shortcuts: [{ ...item, label: 'Phone B' }], basedOn: current.updatedAt })).status).toBe(200);
  // A new setup must not replace one that is already there.
  expect((await call('PUT', { shortcuts: [item], basedOn: '' })).status).toBe(409);
});

test('keeps the last five copies a save replaced, apart from the setup itself', async () => {
  expect(await (await call('GET', undefined, PHRASE, '/previous')).json()).toEqual([]);
  for (let i = 0; i < 8; i++) {
    expect((await call('PUT', { shortcuts: [{ ...item, label: `Save ${i}` }] })).status).toBe(200);
  }
  const previous = await (await call('GET', undefined, PHRASE, '/previous')).json();
  expect(previous.map(({ shortcuts }) => shortcuts[0].label)).toEqual(['Save 6', 'Save 5', 'Save 4', 'Save 3', 'Save 2']);
  expect(previous[0]).not.toHaveProperty('previous');
  expect(await (await call('GET')).json()).not.toHaveProperty('previous');
  expect((await call('GET', undefined, null, '/previous')).status).toBe(401);
});

test('makes valid passphrases', () => {
  for (let i = 0; i < 50; i++) expect(normalizePassphrase(makePassphrase())).not.toBeNull();
});

test('rejects bad shortcut lists', async () => {
  for (const shortcuts of [null, [null], [item, item], [{ ...item, link: 'javascript:alert(1)' }], [{ ...item, image: 'javascript:alert(1)' }]]) {
    expect((await call('PUT', { shortcuts })).status).toBe(400);
  }
});

test('turns shortcuts saved for the Roku into links', () => {
  const roku = [
    { id: 'a', label: 'Bluey', appId: '837', contentId: 'JXOTmWl5t3A', mediaType: '' },
    { id: 'b', label: 'Moana', appId: '291097', contentId: 'abc', mediaType: 'movie' }
  ];
  expect(normalizeShortcuts(roku).map(({ link }) => link)).toEqual([item.link, 'https://www.disneyplus.com/play/abc']);
  expect(() => normalizeShortcuts([{ id: 'c', label: 'Unknown app', appId: '999' }])).toThrow('needs a link');
});

test('reads YouTube links', () => {
  for (const link of ['JXOTmWl5t3A', 'youtu.be/JXOTmWl5t3A?t=3', 'https://m.youtube.com/watch?list=x&v=JXOTmWl5t3A', 'https://www.youtube.com/shorts/JXOTmWl5t3A']) {
    expect(parseYouTubeId(link)).toBe('JXOTmWl5t3A');
  }
  expect(parseYouTubeId('https://evil.test/watch?v=JXOTmWl5t3A')).toBeNull();
});

test('the built-in list can be saved as it is', () => {
  expect(normalizeShortcuts(DEFAULT_SHORTCUTS)).toEqual(DEFAULT_SHORTCUTS);
});

test('finds only the built-in shows a saved list lacks', () => {
  const renamed = { ...DEFAULT_SHORTCUTS[2], id: 'mine', label: 'My name for it' };
  const missing = missingDefaults([item, renamed]);
  expect(missing).not.toContainEqual(DEFAULT_SHORTCUTS[2]);
  expect(missing.map(({ link }) => link)).not.toContain(item.link);
  expect(missing).toHaveLength(DEFAULT_SHORTCUTS.length - 2);
  expect(missingDefaults(DEFAULT_SHORTCUTS)).toEqual([]);
});

test('builds Plex links that open a title, and updates the old kind', () => {
  const server = '0123456789abcdef0123456789abcdef01234567';
  const web = `https://app.plex.tv/desktop/#!/server/${server}/details?key=%2Flibrary%2Fmetadata%2F12345`;
  expect(parsePlexLink(web)).toEqual({ server, item: '12345', isShow: false });
  const link = plexLink(server, '12345');
  expect(link).toBe(`plex://libraries/${server}/unmatched/%2Flibrary%2Fmetadata%2F12345`);
  expect(parsePlexLink(plexLink(server, '12345', true)).isShow).toBe(true);
  expect(isTvLink(link)).toBe(true);
  expect(isTvLink('plex://anything')).toBe(false);
  const old = `plex://server://${server}/com.plexapp.plugins.library/library/metadata/12345?viewOffset=3723000&autoPlay=1`;
  expect(normalizeShortcuts([{ id: 'p', label: 'Movie', link: old }])[0].link).toBe(link);
});

test('keeps a start time for any link', () => {
  const [video, plex] = normalizeShortcuts([
    { id: 'v', label: 'Bluey', link: 'https://www.youtube.com/watch?v=JXOTmWl5t3A', start: 95 },
    { id: 'p', label: 'Movie', link: plexLink('0123456789abcdef0123456789abcdef01234567', '1'), start: 95 }
  ]);
  expect(video.start).toBe(95);
  expect(plex.start).toBe(95);
  expect(parseStartTime('1:02:03')).toBe(3723);
  expect(formatStartTime(3723)).toBe('1:02:03');
  expect(normalizeShortcuts([{ ...item, start: 0 }])[0]).not.toHaveProperty('start');
  expect(() => normalizeShortcuts([{ ...item, start: 1.5 }])).toThrow('start time');
  expect(() => normalizeShortcuts([{ ...item, start: '95' }])).toThrow('start time');
});

test('saves bookmarks and profile names, and keeps them when an older page saves only shortcuts', async () => {
  const mark = { id: 'm1', app: 'com.google.android.youtube.tv', title: 'Bluey Theme', label: 'Dance', ms: 42000 };
  const profiles = { 'com.plexapp.android': 'emch2', 'com.google.android.youtube.tv': ' tffff2 ' };
  expect((await call('PUT', { shortcuts: [item], bookmarks: [mark], profiles })).status).toBe(200);
  expect((await call('PUT', { shortcuts: [item] })).status).toBe(200);
  const config = await (await call('GET')).json();
  expect(config.bookmarks).toEqual([mark]);
  expect(config.profiles).toEqual({ 'com.plexapp.android': 'emch2', 'com.google.android.youtube.tv': 'tffff2' });
  expect((await call('PUT', { shortcuts: [item], bookmarks: [{ ...mark, ms: -1 }], profiles })).status).toBe(400);
  expect((await call('PUT', { shortcuts: [item], bookmarks: [{ ...mark, app: 'not a package' }], profiles })).status).toBe(400);
  expect((await call('PUT', { shortcuts: [item], bookmarks: [], profiles: { 'com.plexapp.android': 'a|b' } })).status).toBe(400);
});

test('app shortcuts name an app the TV helper opens', () => {
  expect(isTvLink('app:org.pbskids.video')).toBe(true);
  expect(isTvLink('app:org pbskids')).toBe(false);
  expect(isTvLink('app:intent://evil')).toBe(false);
});
