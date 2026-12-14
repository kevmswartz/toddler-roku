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

async function api(phrase, method, body) {
  let response;
  try {
    response = await fetch('/api/config', {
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
    throw Object.assign(new Error(data.error || 'Could not reach Troku.'), { status: response.status });
  }
  return data;
}

/** Stores a JPEG data address from the TV helper; answers the picture's address on this site. */
export async function saveArt(phrase, dataUrl) {
  const base64 = /^data:image\/jpeg;base64,([A-Za-z0-9+/=]+)$/.exec(dataUrl)?.[1];
  if (!base64) throw new Error('The TV sent a picture the page could not read.');
  const bytes = Uint8Array.from(atob(base64), char => char.charCodeAt(0));
  let response;
  try {
    response = await fetch('/api/art', {
      method: 'PUT',
      cache: 'no-store',
      signal: AbortSignal.timeout(10000),
      headers: { Authorization: `Bearer ${phrase}`, 'Content-Type': 'image/jpeg' },
      body: bytes
    });
  } catch {
    throw new Error('Could not reach Troku to save the picture.');
  }
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(data.error || 'Could not save the picture.');
  return data.image;
}

export const loadConfig = phrase => api(phrase, 'GET');
export const saveConfig = (phrase, { shortcuts, bookmarks, profiles }) => api(phrase, 'PUT', { shortcuts, bookmarks, profiles });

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
    return () => document.removeEventListener('visibilitychange', refresh);
  }, []);

  return config;
}
