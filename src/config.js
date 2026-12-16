import { useEffect, useState } from 'react';
import { DEFAULT_SHORTCUTS, normalizeBookmarks, normalizeProfiles, normalizeShortcuts } from '../shared/shortcuts.js';

const CONFIG_KEY = 'troku_config';
const PASSPHRASE_KEY = 'troku_passphrase';

export const getPassphrase = () => localStorage.getItem(PASSPHRASE_KEY) ?? '';

export function setPassphrase(phrase) {
  if (phrase) localStorage.setItem(PASSPHRASE_KEY, phrase);
  else localStorage.removeItem(PASSPHRASE_KEY);
}

export function readConfig() {
  try {
    return normalizeConfig(JSON.parse(localStorage.getItem(CONFIG_KEY)));
  } catch {
    return { shortcuts: DEFAULT_SHORTCUTS, bookmarks: [], profiles: {}, updatedAt: '' };
  }
}

const normalizeConfig = ({ shortcuts, bookmarks, profiles, updatedAt }) => ({
  shortcuts: normalizeShortcuts(shortcuts), bookmarks: normalizeBookmarks(bookmarks),
  profiles: normalizeProfiles(profiles), updatedAt
});

export function storeConfig(saved) {
  const config = normalizeConfig(saved);
  localStorage.setItem(CONFIG_KEY, JSON.stringify(config));
  return config;
}

async function api(phrase, method, body, path = '') {
  let response;
  try {
    response = await fetch(`/api/config${path}`, {
      method,
      cache: 'no-store',
      signal: AbortSignal.timeout(10000),
      headers: { Authorization: `Bearer ${phrase}`, ...(body && { 'Content-Type': 'application/json' }) },
      body: body && JSON.stringify(body)
    });
  } catch {
    throw new Error('Could not reach Troku. Check your internet connection.');
  }
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    throw Object.assign(new Error(data.error || 'Could not reach Troku.'), { status: response.status, current: data.current });
  }
  return data;
}

export const loadConfig = phrase => api(phrase, 'GET');
/** The last few copies that saves replaced, newest first. */
export const loadPrevious = phrase => api(phrase, 'GET', undefined, '/previous');
/**
 * [basedOn] is the updatedAt of the copy these changes started from, '' for a new setup. When
 * another phone has saved since, this fails with status 409 and that phone's copy as [current].
 */
export const saveConfig = (phrase, { shortcuts, bookmarks, profiles }, basedOn) =>
  api(phrase, 'PUT', { shortcuts, bookmarks, profiles, basedOn });

// Shows this device's copy at once, then picks up newer changes whenever the remote comes into view.
export function useConfig() {
  const [config, setConfig] = useState(readConfig);

  useEffect(() => {
    async function refresh() {
      const phrase = getPassphrase();
      if (document.hidden || !phrase) return;
      try {
        const latest = await loadConfig(phrase);
        // Cloudflare can return an older copy for about a minute after a save.
        if (getPassphrase() === phrase && latest.updatedAt > (readConfig().updatedAt ?? '')) setConfig(storeConfig(latest));
      } catch (error) {
        console.warn('Using the shortcuts saved on this device:', error);
      }
    }
    void refresh();
    document.addEventListener('visibilitychange', refresh);
    addEventListener('online', refresh);
    return () => {
      document.removeEventListener('visibilitychange', refresh);
      removeEventListener('online', refresh);
    };
  }, []);

  return config;
}
