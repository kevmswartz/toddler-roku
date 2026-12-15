import { DISNEY_APP, PLEX_APP, YOUTUBE_APP, appOfLink, parseYouTubeId } from '../../shared/shortcuts.js';

const KODI_APP = 'org.xbmc.kodi';

/** True for a link to one title, which should start playing; false for one that only opens an app. */
function isTitle(link) {
  const app = appOfLink(link);
  if (app === YOUTUBE_APP) return Boolean(parseYouTubeId(link));
  if (app === DISNEY_APP) return /\.com\/(play|video|movies|series)\/./.test(link);
  return app === PLEX_APP;
}

/**
 * The longest to show the Starting screen, in milliseconds. Without the TV helper ([helper] false)
 * nothing says when a show has started, so it is a guess.
 */
export function longestWait(link, helper) {
  if (!helper) return 7000;
  if (!isTitle(link)) return 10000;
  // Plex may have to start Kodi first.
  return appOfLink(link) === PLEX_APP ? 60000 : 30000;
}

/** Whether what the helper says [now] means the link has opened. [before] is what it said just before. */
export function hasStarted(link, before, now) {
  if (!now?.available) return false;
  const app = appOfLink(link);
  if (app && !isTitle(link)) return now.foreground === app;
  if (now.state !== 'playing') return false;
  if (app && now.app !== app && !(app === PLEX_APP && now.app === KODI_APP)) return false;
  if (before?.state !== 'playing' || before.app !== now.app || before.title !== now.title) return true;
  // The same title was already playing: it has started again once it has moved back.
  return (now.positionMs ?? 0) < (before.positionMs ?? 0);
}
