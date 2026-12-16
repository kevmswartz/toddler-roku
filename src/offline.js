import { shortcutImage } from '../shared/shortcuts.js';
import { buildId } from './update.js';

// sw.js is only made by a build; the dev server has none.
const canKeep = buildId !== 'dev' && 'serviceWorker' in navigator;

/** Keeps both pages on this device, so they open without internet. */
export function keepPages() {
  if (canKeep) navigator.serviceWorker.register('/sw.js').catch(error => console.warn('No offline copy:', error));
}

/** Keeps these shortcuts' pictures too, and drops the ones no longer used. */
export async function keepPictures(shortcuts) {
  if (!canKeep) return;
  const urls = shortcuts.map(shortcutImage).filter(src => src.startsWith('https://')).map(src => new URL(src).href);
  const { active } = await navigator.serviceWorker.ready;
  active.postMessage({ pictures: [...new Set(urls)] });
}
