import { useEffect } from 'react';

/* global __BUILD_ID__ */
export const buildId = __BUILD_ID__;
const TRIED_KEY = 'troku_update_tried';

// Returns true when it found a newer version and is reloading into it.
export async function updateNow() {
  if (buildId === 'dev') return false;
  const response = await fetch('/version.json', { cache: 'no-store', signal: AbortSignal.timeout(8000) });
  if (!response.ok) throw new Error(`HTTP ${response.status}`);
  const { build } = await response.json();
  // Try each version once, so a stale cached page cannot reload forever.
  if (!build || build === buildId || sessionStorage.getItem(TRIED_KEY) === build) return false;
  sessionStorage.setItem(TRIED_KEY, build);
  location.reload();
  return true;
}

// Updates whenever the app is opened or brought back, and every 15 minutes while it stays open.
export function useAutoUpdate() {
  useEffect(() => {
    let retry;
    function check() {
      clearTimeout(retry);
      if (document.hidden) return;
      updateNow().catch(error => {
        // Wi-Fi is often still reconnecting when a phone wakes up.
        console.warn('Update check failed:', error);
        retry = setTimeout(check, 20000);
      });
    }
    check();
    addEventListener('online', check);
    document.addEventListener('visibilitychange', check);
    const timer = setInterval(check, 15 * 60 * 1000);
    return () => {
      clearTimeout(retry);
      removeEventListener('online', check);
      document.removeEventListener('visibilitychange', check);
      clearInterval(timer);
    };
  }, []);
}
