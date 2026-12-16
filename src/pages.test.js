import { expect, test } from 'vitest';
import { readShare, shortcutFromShare } from './share.js';
import { hasStarted, helperState, longestWait, problemWith } from './remote/starting.js';

const VIDEO = 'https://www.youtube.com/watch?v=JXOTmWl5t3A';
const YOUTUBE = 'com.google.android.youtube.tv';

test('makes a shortcut from what another app shares', () => {
  const hash = `#share=${encodeURIComponent('https://youtu.be/JXOTmWl5t3A?si=a&b')}&title=${encodeURIComponent('Watch "Bluey Theme" on YouTube')}`;
  expect(shortcutFromShare(readShare(hash))).toEqual({ link: VIDEO, label: 'Bluey Theme', kind: 'youtube' });
  expect(shortcutFromShare({ text: 'Look at this: https://www.youtube.com/shorts/JXOTmWl5t3A', title: '' }).link).toBe(VIDEO);
  expect(shortcutFromShare({ text: 'https://www.netflix.com/title/123', title: 'Show' }))
    .toEqual({ link: 'https://www.netflix.com/title/123', label: 'Show', kind: 'link' });
  expect(shortcutFromShare({ text: 'x https://youtu.be/JXOTmWl5t3A', title: 'n'.repeat(90) }).label).toHaveLength(40);
  expect(shortcutFromShare({ text: VIDEO, title: 'Samuel E. Wright - Under the Sea (from The Little Mermaid)' }).label)
    .toBe('Samuel E. Wright - Under the Sea');
  expect(shortcutFromShare({ text: 'no link here', title: '' })).toBeNull();
  expect(shortcutFromShare({ text: 'javascript:alert(1)', title: '' })).toBeNull();
  expect(readShare('#remote')).toBeNull();
  expect(readShare('')).toBeNull();
});

test('a show has started when the TV plays something new in its app', () => {
  const none = { available: true, state: 'none' };
  const old = { available: true, state: 'playing', app: YOUTUBE, title: 'Old', positionMs: 60000 };
  expect(hasStarted(VIDEO, none, { ...old, title: 'New', positionMs: 0 })).toBe(true);
  expect(hasStarted(VIDEO, old, { ...old, title: 'New', positionMs: 0 })).toBe(true);
  expect(hasStarted(VIDEO, old, { ...old, positionMs: 63000 })).toBe(false);
  expect(hasStarted(VIDEO, old, { ...old, positionMs: 500 })).toBe(true);
  expect(hasStarted(VIDEO, none, { ...old, state: 'loading' })).toBe(false);
  expect(hasStarted(VIDEO, none, { ...old, app: 'com.disney.disneyplus' })).toBe(false);
  expect(hasStarted(VIDEO, none, { available: false })).toBe(false);
  expect(hasStarted(VIDEO, null, null)).toBe(false);
});

test('Plex may play in Kodi, and an app alone has started once it is on screen', () => {
  const plex = `plex://libraries/${'a'.repeat(40)}/unmatched/%2Flibrary%2Fmetadata%2F1`;
  const none = { available: true, state: 'none' };
  expect(hasStarted(plex, none, { available: true, state: 'playing', app: 'org.xbmc.kodi', title: 'Movie' })).toBe(true);
  expect(hasStarted('app:org.pbskids.video', none, { ...none, foreground: 'org.pbskids.video' })).toBe(true);
  expect(hasStarted('https://www.disneyplus.com', none, { ...none, foreground: YOUTUBE })).toBe(false);
  expect(longestWait(VIDEO, '')).toBeLessThan(longestWait(VIDEO, 'answers'));
});

test('offers another try only when the helper should know whether the show started', () => {
  const on = { available: true, state: 'playing', app: YOUTUBE, title: 'Bluey', foreground: YOUTUBE };
  const idle = { available: true, state: 'none' };
  expect(problemWith(VIDEO, 'answers', idle, null)).toBe('failed');
  expect(problemWith(VIDEO, 'answers', null, null)).toBe('failed');
  expect(problemWith(VIDEO, 'silent', null, null)).toBe('unsure');
  expect(problemWith(VIDEO, '', null, null)).toBe('');
  // The show that was tapped is the one already playing; another one still playing is a failure.
  expect(problemWith(VIDEO, 'answers', on, { link: VIDEO, title: 'Bluey' })).toBe('');
  expect(problemWith(VIDEO, 'answers', on, { link: 'https://youtu.be/GC_mV1IpjWA', title: 'Bluey' })).toBe('failed');
  // An app that should be in front, with and without the helper's screen reader.
  expect(problemWith('https://www.disneyplus.com', 'answers', on, null)).toBe('failed');
  expect(problemWith('https://www.disneyplus.com', 'answers', idle, null)).toBe('');
  expect(problemWith('https://www.netflix.com/title/123', 'answers', on, null)).toBe('');
});

test('knows whether the helper is set up, and forgives a missed answer', () => {
  expect(helperState('', { available: false, reason: 'setup' })).toBe('');
  expect(helperState('', null)).toBe('');
  expect(helperState('', { available: false, reason: 'missing' })).toBe('silent');
  expect(helperState('silent', { available: true })).toBe('answers');
  expect(helperState('answers', { available: false, reason: 'missing' })).toBe('answers');
});
