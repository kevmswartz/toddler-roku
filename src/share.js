import { YOUTUBE_APP, appOfLink, isTvLink, parseYouTubeId } from '../shared/shortcuts.js';

/** What the Android app put after the # when something was shared to it: { text, title }, or null. */
export function readShare(hash) {
  const params = new URLSearchParams(hash.replace(/^#/, ''));
  const text = params.get('share');
  return text ? { text, title: params.get('title') ?? '' } : null;
}

// YouTube's own share text wraps the title: Watch "Title" on YouTube.
// Names fit in 40 characters: cut a longer title after a whole word.
function cleanTitle(title) {
  const name = (/^Watch ["“](.+)["”] on YouTube$/i.exec(title.trim())?.[1] ?? title).trim();
  if (name.length <= 40) return name;
  const space = name.lastIndexOf(' ', 40);
  // Nor leave a bracket or dash that has just begun, like "Under the Sea (from".
  return name.slice(0, space > 0 ? space : 40).replace(/\s+[([|–-]\s*\w*$/, '');
}

/** The link and name in a share, or null when there is no link a shortcut can open. */
export function shortcutFromShare({ text, title }) {
  const found = /https:\/\/\S+/.exec(text)?.[0];
  if (!found) return null;
  const id = parseYouTubeId(found);
  const link = id ? `https://www.youtube.com/watch?v=${id}` : found;
  if (!isTvLink(link) || link.length > 500) return null;
  // A channel or playlist is not one video; the link still opens in the YouTube app.
  return { link, label: cleanTitle(title), kind: id ? 'youtube' : 'link' };
}

/** A YouTube video's title, or '' when YouTube will not say. */
export async function youTubeTitle(link) {
  if (appOfLink(link) !== YOUTUBE_APP) return '';
  try {
    const response = await fetch(`https://www.youtube.com/oembed?format=json&url=${encodeURIComponent(link)}`,
      { signal: AbortSignal.timeout(6000), referrerPolicy: 'no-referrer', credentials: 'omit' });
    return response.ok ? cleanTitle(String((await response.json()).title ?? '')) : '';
  } catch {
    return '';
  }
}
