// Shortcut rules shared by the remote, the parent page and the Cloudflare Worker.

export const MAX_SHORTCUTS = 100;
export const MAX_BOOKMARKS = 300;

export const PLEX_APP = 'com.plexapp.android';
export const YOUTUBE_APP = 'com.google.android.youtube.tv';
export const DISNEY_APP = 'com.disney.disneyplus';

export const COMMON_APPS = [
  { name: 'Disney+', link: 'https://www.disneyplus.com' },
  { name: 'Paramount+', link: 'https://www.paramountplus.com' },
  { name: 'YouTube', link: 'https://www.youtube.com' },
  { name: 'Netflix', link: 'https://www.netflix.com/title' },
  { name: 'Prime Video', link: 'https://app.primevideo.com' },
  // Opened by name on the TV, by Toddler TV Helper: for apps with no web address.
  { name: 'PBS Kids (needs the TV helper)', link: 'app:org.pbskids.video' },
  { name: 'YouTube Kids (needs the TV helper)', link: 'app:com.google.android.youtube.tvkids' }
];

const youTubeLink = id => `https://www.youtube.com/watch?v=${id}`;
const disneyLink = id => `https://www.disneyplus.com/play/${id}`;

const video = (id, label) => ({
  id: `yt-${id}`, label, emoji: '🎵', image: '', link: youTubeLink(id), hidden: false
});
const app = (id, label, emoji, link, image) => ({ id, label, emoji, image, link, hidden: false });
const movie = (id, label, art) => app(`disney-${id}`, label, '🧚', disneyLink(id),
  `https://disney.images.edge.bamgrid.com/ripcut-delivery/v2/variant/disney/${art}/compose?format=webp&width=500`);

// Shown until a parent saves or loads their own list.
export const DEFAULT_SHORTCUTS = [
  app('disney', 'Disney+', '🧚', COMMON_APPS[0].link, '/06d8Po5VgMWjpiRU0RpZoul-18.webp'),
  app('paramount', 'Paramount+', '🌟', COMMON_APPS[1].link, '/f7c0cf5003624d98fbe69b2156453e9c.webp'),
  video('OBqZDyVlFP8', 'Baby Shark Theme'),
  video('TtX8yVEF0-w', '5 Little Frogs'),
  video('e_04ZrNroTo', 'Wheels on the Bus'),
  video('JXOTmWl5t3A', 'Bluey Theme'),
  video('GC_mV1IpjWA', 'Under the Sea'),
  video('rnEB2F_v_cE', 'In Summer'),
  video('xlkH17apLMY', 'Dora Theme'),
  video('TeQ_TTyLGMs', 'Build a Snowman'),
  video('bBeZSuHI4Qc', "Isa's Song"),
  video('kaOIxll4LCA', 'Hakuna Matata'),
  video('XqZsoesa55w', 'Baby Shark'),
  video('A3lvmq-iG4c', 'Lesson #1'),
  video('RTWhvp_OD6s', "Where You're From"),
  video('4XLQpRI_wOQ', 'This is the Way'),
  video('eBVqcTEC3zQ', 'One Little Finger'),
  video('fXFg5QsTcLQ', 'The Muffin Man'),
  video('HGgsklW-mtg', 'Hickory Dickory Dock'),
  video('_Ir0Mc6Qilo', 'Yes, I Can!'),
  video('xNw1SSz18Gg', 'How Many Fingers?'),
  video('yWirdnSDsV4', 'The Wheels On The Bus'),
  video('tVlcKp3bWH8', 'Hello!'),
  video('DzA1VQL1oME', 'Open Shut Them 2'),
  video('ZZiTNJ6QleA', 'My Yellow Car'),
  video('KgCjQBIZ-BM', 'First We Wash Our Hands'),
  video('NvM3nMbyeM8', 'Remy Making Soup'),
  video('YW1AkbZp4wA', 'Zazu Sings to Scar'),
  video('TjmGTbNLj6Q', '10 Little Dinosaurs'),
  video('hju35eDKXzQ', 'Meeko'),
  video('W9rX6ApYqjo', 'Happy Face'),
  video('MR5XSOdjKMA', 'Baa Baa Black Sheep'),
  video('wTNJZEcHdPw', '10 Little Duckies'),
  video('79DijItQXMM', "You're Welcome"),
  video('cPAbx5kgCJo', "How Far I'll Go"),
  video('93lrosBEW-Q', 'Shiny'),
  video('3YG4h5GbTqU', 'Remy Cooks Ratatouille'),
  video('blU9Yhn1kgU', 'Remy Short'),
  video('7bqSFXuEUgo', 'Dora Theme (New)'),
  video('L0MK7qz13bU', 'Let it Go'),
  video('Wm4R8d0d8kU', 'Old MacDonald - Cocomelon'),
  video('0lS9btv3GVk', '10 Apples on My Head'),
  video('pDuaaEq7rk4', 'Wind the Bobbin Up'),
  video('EHaoEKcuX0g', 'Here We Go Looby Loo'),
  video('nFxAiWkSePk', 'A Sailor Went to Sea'),
  video('4SUpJide3RI', 'Beyond'),
  video('KNg04Ew6Rh4', 'What could be better than this?'),
  video('GsdxoL89Qsc', 'Can I Get A Chee Hoo?'),
  video('yKFiMhobOr8', "We're Back"),
  video('Pk6ijWVFOtk', 'Get Lost'),
  video('XbuPyN_XFNk', 'Five Little Shapes'),
  movie('354e4deb-0eac-4a9b-8265-303c4293ee67', 'Moana',
    '5973815d-cd3f-445c-b7a7-6fe5222a005b'),
  movie('15149446-6018-4a4c-908b-0433b530c8e4', 'Encanto',
    'a5b4444d-82d1-4b37-ab0c-129c740be5bd'),
  movie('5001c2ec-ce1d-474f-8cda-59f3dc3839ac', 'Frozen',
    '3d1a42fe-b53f-44d9-9987-e1b2acf7109d'),
  movie('d0f7b7af-f042-468d-ab01-09139d1d335f', 'Frozen II',
    'fc2dbe5b-a445-4d99-b92a-3098f6401d34'),
  movie('e33d5b99-5424-4015-84ee-d2cf5632e910', 'The Lion King',
    'e1bbae48-e681-4648-979a-00e19de823ee'),
  movie('ab7c4e29-04f1-46dd-931a-d43be1ce0f8c', 'Ratatouille',
    'dcb0a241-a928-4719-9234-bec074d7a045'),
  movie('a89be7cf-d4a6-41e8-9e85-2040be26f401', 'Mulan',
    'b3df96a8-0ad4-4280-9b88-d1ef46fd89a7'),
  movie('bfad6284-a0aa-4ae1-8469-dc1653121dbb', 'Aladdin',
    'ed2921f7-da30-441b-82ec-7465f0d5e476'),
  movie('e291d4ea-cd86-4eb2-9f39-20d2b75165ee', 'Lilo & Stitch',
    '842bf1ce-3f48-463b-9d7e-52db27f88fb6'),
  movie('97babebc-7013-455a-b377-aa3d7a6e79c1', 'Beauty & The Beast',
    'b3542c3b-65e8-41b0-8217-c97849a409b7'),
  movie('6d583ea7-a5f7-4f8b-9168-941db3f40acd', 'Mulan II',
    '15d02e54-84b4-43f0-af7a-edc132cfa167'),
  movie('87056d92-21b6-4e70-a0d4-a959b6c60599', 'Pocahontas',
    'c235f3ee-340f-47c3-af26-f1bd97bd0e18'),
  movie('a21ee2fc-421e-4839-bfcc-0bf2ba815875', 'Moana 2',
    'a754c6db-f78c-44a4-9e08-fd783a04a472')
];

// Built-in shows a saved list does not have yet, so it can catch up without losing its own changes.
export function missingDefaults(list) {
  const ids = new Set(list.map(({ id }) => id));
  const targets = new Set(list.map(({ link }) => link));
  return DEFAULT_SHORTCUTS.filter(item => !ids.has(item.id) && !targets.has(item.link));
}

export function parseYouTubeId(value) {
  const text = String(value ?? '').trim();
  if (/^[\w-]{11}$/.test(text)) return text;
  let url;
  try {
    url = new URL(/^https?:\/\//i.test(text) ? text : `https://${text}`);
  } catch {
    return null;
  }
  const host = url.hostname.replace(/^(www|m|music)\./, '');
  let id = null;
  if (host === 'youtu.be') id = url.pathname.split('/')[1];
  else if (host === 'youtube.com' || host === 'youtube-nocookie.com') {
    id = url.searchParams.get('v') ?? /^\/(?:embed|shorts|live)\/([^/]+)/.exec(url.pathname)?.[1];
  }
  return /^[\w-]{11}$/.test(id ?? '') ? id : null;
}

// Plex for Google TV opens a title's page from this link (the user presses play there). It ignores
// the older plex://server:// links, and no link can start playback or set a start time. Shows need
// the extra "tv/". The server ID and item number come from the address of the title in Plex Web.
// With Kodi and PlexKodiConnect on the TV, the helper plays the item number there instead.
const PLEX_LINK = /^plex:\/\/libraries\/([0-9a-f]{20,64})\/unmatched\/(tv\/)?%2Flibrary%2Fmetadata%2F(\d{1,10})$/;
const OLD_PLEX_LINK = /^plex:\/\/server:\/\/([0-9a-f]{20,64})\/com\.plexapp\.plugins\.library\/library\/metadata\/(\d{1,10})\?viewOffset=\d{1,10}&autoPlay=1$/;

export function plexLink(server, item, isShow = false) {
  return `plex://libraries/${server}/unmatched/${isShow ? 'tv/' : ''}%2Flibrary%2Fmetadata%2F${item}`;
}

/** Reads a Plex Web address (app.plex.tv/desktop/#!/server/…/details?key=…) or a plex:// link. */
export function parsePlexLink(value) {
  const text = String(value ?? '').trim();
  const saved = PLEX_LINK.exec(text);
  if (saved) return { server: saved[1], item: saved[3], isShow: Boolean(saved[2]) };
  const old = OLD_PLEX_LINK.exec(text);
  if (old) return { server: old[1], item: old[2], isShow: false };
  const server = /\/server\/([0-9a-f]{20,64})\//i.exec(text)?.[1]?.toLowerCase();
  let key = /[?&]key=([^&#\s]+)/.exec(text)?.[1] ?? '';
  try {
    key = decodeURIComponent(key);
  } catch {
    return null;
  }
  const item = /^\/library\/metadata\/(\d{1,10})$/.exec(key)?.[1];
  return server && item ? { server, item, isShow: false } : null;
}

// Shortcuts saved by app 2.2.0 use the link Plex ignores.
function currentPlexLink(link) {
  const old = OLD_PLEX_LINK.exec(link);
  return old ? plexLink(old[1], old[2]) : link;
}

/** "1:02:03", "12:30" or "95" to seconds. Blank is the beginning. Null when unreadable. */
export function parseStartTime(value) {
  const text = String(value ?? '').trim();
  if (!text) return 0;
  if (!/^\d{1,3}(:[0-5]?\d){0,2}$/.test(text)) return null;
  return text.split(':').reduce((total, part) => total * 60 + Number(part), 0);
}

export function formatStartTime(seconds) {
  if (!seconds) return '';
  const parts = [Math.floor(seconds / 3600), Math.floor(seconds / 60) % 60, seconds % 60];
  const [hours, ...rest] = parts;
  return (hours ? [hours, ...rest.map(n => String(n).padStart(2, '0'))] : [rest[0], String(rest[1]).padStart(2, '0')]).join(':');
}

const MAX_START = 48 * 60 * 60;

// app:<package> opens an app by name, which only Toddler TV Helper on the TV can do.
const APP_LINK = /^app:[A-Za-z]\w*(\.[A-Za-z]\w*)+$/;

export const isTvLink = link => /^https:\/\/\S+$/.test(link) || PLEX_LINK.test(link) || APP_LINK.test(link);

/** Which TV app a shortcut's link opens, when the remote can tell. */
export function appOfLink(link) {
  if (PLEX_LINK.test(link)) return PLEX_APP;
  if (parseYouTubeId(link) || /^https:\/\/(www\.)?youtube\.com\/?$/.test(link)) return YOUTUBE_APP;
  if (/^https:\/\/www\.disneyplus\.com(\/|$)/.test(link)) return DISNEY_APP;
  return APP_LINK.test(link) ? link.slice(4) : null;
}

export function shortcutImage({ link, image }) {
  if (image) return image;
  const id = parseYouTubeId(link);
  return id ? `https://i.ytimg.com/vi/${id}/mqdefault.jpg` : '';
}

function text(value, max) {
  if (value === undefined || value === null) return '';
  if (typeof value !== 'string') throw new Error('Shortcut fields must be text.');
  const trimmed = value.trim();
  if (trimmed.length > max) throw new Error(`A shortcut field is longer than ${max} characters.`);
  return trimmed;
}

// Lists saved by the Roku version name an app number and a title ID instead of a link.
function linkFromRoku({ appId, contentId }) {
  const id = encodeURIComponent(contentId ?? '');
  if (appId === '837') return id ? youTubeLink(id) : 'https://www.youtube.com';
  if (appId === '291097') return id ? disneyLink(id) : 'https://www.disneyplus.com';
  if (appId === '31440') return 'https://www.paramountplus.com';
  if (appId === '12') return id ? `https://www.netflix.com/title/${id}` : 'https://www.netflix.com/title';
  if (appId === '13') return 'https://app.primevideo.com';
  return '';
}

export function normalizeShortcut(item) {
  if (!item || typeof item !== 'object') throw new Error('Invalid shortcut.');
  const shortcut = {
    id: text(item.id, 64), label: text(item.label, 40), emoji: text(item.emoji, 16),
    image: text(item.image, 500), link: currentPlexLink(text(item.link ?? linkFromRoku(item), 500)),
    hidden: item.hidden === true
  };
  if (!/^[\w-]+$/.test(shortcut.id)) throw new Error('A shortcut has an invalid ID.');
  if (!shortcut.label) throw new Error('Every shortcut needs a name.');
  if (!isTvLink(shortcut.link)) throw new Error(`"${shortcut.label}" needs a link starting with https:// or a Plex link`);
  if (shortcut.image && !/^(https:\/\/|\/(?!\/))/.test(shortcut.image)) {
    throw new Error(`The picture link for "${shortcut.label}" must start with https://`);
  }
  // Seconds into the title. Toddler TV Helper on the TV moves playback there once it starts.
  const start = item.start ?? 0;
  if (!Number.isInteger(start) || start < 0 || start > MAX_START) {
    throw new Error(`The start time for "${shortcut.label}" is not one the remote can use.`);
  }
  if (start > 0) shortcut.start = start;
  return shortcut;
}

const PACKAGE = /^[A-Za-z]\w*(\.[A-Za-z]\w*)+$/;

/**
 * A point in a title that the toddler can jump to. The title is known by what the TV helper reports
 * as playing: the app and the title, as the app names it.
 */
export function normalizeBookmark(item) {
  if (!item || typeof item !== 'object') throw new Error('Invalid bookmark.');
  const bookmark = {
    id: text(item.id, 64), app: text(item.app, 150), title: text(item.title, 200), label: text(item.label, 40)
  };
  if (!/^[\w-]+$/.test(bookmark.id)) throw new Error('A bookmark has an invalid ID.');
  if (!PACKAGE.test(bookmark.app) || !bookmark.title) throw new Error('A bookmark is missing its show.');
  if (!bookmark.label) throw new Error('Every bookmark needs a name.');
  if (!Number.isInteger(item.ms) || item.ms < 0 || item.ms > MAX_START * 1000) {
    throw new Error(`The time for "${bookmark.label}" is not one the remote can use.`);
  }
  bookmark.ms = item.ms;
  return bookmark;
}

export function normalizeBookmarks(list = []) {
  if (!Array.isArray(list)) throw new Error('Expected a list of bookmarks.');
  if (list.length > MAX_BOOKMARKS) throw new Error(`You can save up to ${MAX_BOOKMARKS} bookmarks.`);
  const bookmarks = list.map(normalizeBookmark);
  if (new Set(bookmarks.map(({ id }) => id)).size !== bookmarks.length) throw new Error('Two bookmarks have the same ID.');
  return bookmarks;
}

/** The profile to choose when an app asks who is watching: app package to profile name. */
export function normalizeProfiles(profiles = {}) {
  if (!profiles || typeof profiles !== 'object' || Array.isArray(profiles)) throw new Error('Invalid profile names.');
  const entries = Object.entries(profiles);
  if (entries.length > 20) throw new Error('Too many profile names.');
  const result = {};
  for (const [app, name] of entries) {
    if (!PACKAGE.test(app)) throw new Error('A profile name is for an unknown app.');
    const trimmed = text(name, 60);
    if (trimmed.includes('|')) throw new Error('Profile names cannot contain |.');
    if (trimmed) result[app] = trimmed;
  }
  return result;
}

export function normalizeShortcuts(list) {
  if (!Array.isArray(list)) throw new Error('Expected a list of shortcuts.');
  if (list.length > MAX_SHORTCUTS) throw new Error(`You can save up to ${MAX_SHORTCUTS} shortcuts.`);
  const shortcuts = list.map(normalizeShortcut);
  if (new Set(shortcuts.map(({ id }) => id)).size !== shortcuts.length) {
    throw new Error('Two shortcuts have the same ID.');
  }
  return shortcuts;
}
