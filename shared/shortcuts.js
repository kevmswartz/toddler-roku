// Shortcut rules shared by the remote, the parent page and the Cloudflare Worker.

export const YOUTUBE_APP_ID = '837';
export const MAX_SHORTCUTS = 100;

export const COMMON_APPS = [
  { appId: '291097', name: 'Disney+' },
  { appId: '31440', name: 'Paramount+' },
  { appId: '837', name: 'YouTube' },
  { appId: '12', name: 'Netflix' },
  { appId: '13', name: 'Prime Video' }
];

const video = (contentId, label) => ({
  id: `yt-${contentId}`, label, emoji: '🎵', image: '', appId: YOUTUBE_APP_ID, contentId, mediaType: '', hidden: false
});
const app = (id, label, emoji, appId, image) => ({
  id, label, emoji, image, appId, contentId: '', mediaType: '', hidden: false
});

const movie = (contentId, label, art) => ({
  ...app(`disney-${contentId}`, label, '🧚', '291097',
    `https://disney.images.edge.bamgrid.com/ripcut-delivery/v2/variant/disney/${art}/compose?format=webp&width=500`),
  contentId, mediaType: 'movie'
});

// Shown until a parent saves or loads their own list.
export const DEFAULT_SHORTCUTS = [
  app('disney', 'Disney+', '🧚', '291097', '/06d8Po5VgMWjpiRU0RpZoul-18.webp'),
  app('paramount', 'Paramount+', '🌟', '31440', '/f7c0cf5003624d98fbe69b2156453e9c.webp'),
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
  const targets = new Set(list.map(launchPath));
  return DEFAULT_SHORTCUTS.filter(item => !ids.has(item.id) && !targets.has(launchPath(item)));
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

export function launchPath({ appId, contentId, mediaType }) {
  const params = [];
  if (contentId) params.push(`contentId=${encodeURIComponent(contentId)}`);
  if (contentId && mediaType) params.push(`mediaType=${encodeURIComponent(mediaType)}`);
  return `/launch/${appId}${params.length ? `?${params.join('&')}` : ''}`;
}

export function shortcutImage({ appId, contentId, image }) {
  if (image) return image;
  return appId === YOUTUBE_APP_ID && /^[\w-]{11}$/.test(contentId)
    ? `https://i.ytimg.com/vi/${contentId}/mqdefault.jpg` : '';
}

function text(value, max) {
  if (value === undefined || value === null) return '';
  if (typeof value !== 'string') throw new Error('Shortcut fields must be text.');
  const trimmed = value.trim();
  if (trimmed.length > max) throw new Error(`A shortcut field is longer than ${max} characters.`);
  return trimmed;
}

export function normalizeShortcut(item) {
  if (!item || typeof item !== 'object') throw new Error('Invalid shortcut.');
  const shortcut = {
    id: text(item.id, 64), label: text(item.label, 40), emoji: text(item.emoji, 16),
    image: text(item.image, 500), appId: text(item.appId, 10),
    contentId: text(item.contentId, 200), mediaType: text(item.mediaType, 20),
    hidden: item.hidden === true
  };
  if (!/^[\w-]+$/.test(shortcut.id)) throw new Error('A shortcut has an invalid ID.');
  if (!shortcut.label) throw new Error('Every shortcut needs a name.');
  if (!/^\d+$/.test(shortcut.appId)) throw new Error(`"${shortcut.label}" needs a numeric Roku app ID.`);
  if (shortcut.image && !/^(https:\/\/|\/(?!\/))/.test(shortcut.image)) {
    throw new Error(`The picture link for "${shortcut.label}" must start with https://`);
  }
  if (!/^[A-Za-z]*$/.test(shortcut.mediaType)) throw new Error(`"${shortcut.label}" has an invalid media type.`);
  return shortcut;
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
