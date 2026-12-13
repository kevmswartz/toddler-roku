import React, { useEffect, useRef, useState } from 'react';
import { Bookmark, BookmarkPlus, Pause, Play, Plus } from 'lucide-react';
import { getArt, getNowPlaying, inApp, press, seek } from './tvClient.js';

// Names for the apps the TV reports by package. Others show as the package itself.
export const APP_NAMES = {
  'com.google.android.youtube.tv': 'YouTube',
  'com.google.android.youtube.tvkids': 'YouTube Kids',
  'com.plexapp.android': 'Plex',
  'org.xbmc.kodi': 'Kodi',
  'com.disney.disneyplus': 'Disney+',
  'com.netflix.ninja': 'Netflix',
  'com.amazon.amazonvideo.livingroom': 'Prime Video',
  'com.cbs.ott': 'Paramount+',
  'org.pbskids.video': 'PBS Kids',
  'com.google.android.apps.tv.launcherx': 'Home screen',
  'com.google.android.tvlauncher': 'Home screen'
};

export const appName = app => APP_NAMES[app] ?? app;

export function clock(ms) {
  const seconds = Math.max(0, Math.floor(ms / 1000));
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor(seconds / 60) % 60;
  const rest = String(seconds % 60).padStart(2, '0');
  return hours ? `${hours}:${String(minutes).padStart(2, '0')}:${rest}` : `${minutes}:${rest}`;
}

/** The bookmarks saved for the title [now] describes, earliest first. */
export const bookmarksFor = (bookmarks, now) =>
  bookmarks.filter(({ app, title }) => app === now?.app && title === now?.title).sort((a, b) => a.ms - b.ms);

// Asks the TV helper what is playing every few seconds while [active].
function useNowPlaying(active) {
  const [now, setNow] = useState(null);
  const [art, setArt] = useState({ id: '', src: '' });
  const readAt = useRef(0);
  const [, setTick] = useState(0);

  useEffect(() => {
    if (!active || !inApp) return;
    let stopped = false;
    async function read() {
      if (document.hidden) return;
      try {
        const answer = await getNowPlaying();
        if (stopped) return;
        readAt.current = performance.now();
        setNow(answer);
      } catch {
        if (!stopped) setNow(null);
      }
    }
    void read();
    const poll = setInterval(read, 3000);
    const tick = setInterval(() => setTick(n => n + 1), 1000);
    document.addEventListener('visibilitychange', read);
    return () => {
      stopped = true;
      clearInterval(poll);
      clearInterval(tick);
      document.removeEventListener('visibilitychange', read);
    };
  }, [active]);

  // The picture changes only with the title, so fetch it once per title.
  const artId = now?.artId ?? '';
  useEffect(() => {
    if (!artId || art.id === artId) return;
    let stopped = false;
    getArt().then(src => { if (!stopped) setArt({ id: artId, src }); }, () => {});
    return () => { stopped = true; };
  }, [artId]);

  return { now, setNow, readAt, art: art.id === artId ? art.src : '' };
}

/**
 * What the TV is playing, from Toddler TV Helper on the TV, with the bookmarks saved for it. Shows
 * nothing until a parent sets the helper up. [onBookmark] and [onShortcut] are for the Parents page.
 */
export function NowPlaying({ active, bookmarks = [], quiet = false, onBookmark, onShortcut }) {
  const { now, setNow, readAt, art } = useNowPlaying(active);
  const [dragging, setDragging] = useState(null);
  const [problem, setProblem] = useState('');

  if (!now) return null;
  if (!now.available) {
    if (quiet || now.reason === 'setup') return null;
    return <p className="now-playing-note">{now.message || 'The TV helper is not answering.'}</p>;
  }
  if (now.state === 'none') return quiet ? null : <p className="now-playing-note">Nothing is playing.</p>;

  const app = now.app ? appName(now.app) : '';
  const duration = now.durationMs ?? 0;
  const playing = now.state === 'playing';
  let position = now.positionMs ?? 0;
  if (playing) position += performance.now() - readAt.current;
  if (duration) position = Math.min(position, duration);
  const shown = dragging ?? position;
  const marks = bookmarksFor(bookmarks, now);

  async function act(action, after) {
    setProblem('');
    try {
      await action();
      setNow(previous => ({ ...previous, ...after }));
      readAt.current = performance.now();
    } catch (error) {
      setProblem(error.message);
    }
  }

  const jump = ms => act(() => seek(ms), { positionMs: ms });

  function commit() {
    if (dragging === null) return;
    const target = dragging;
    setDragging(null);
    void jump(target);
  }

  return (
    <section className="now-playing" aria-label="Now playing">
      <div className="now-playing-top">
        {art && <img className="now-playing-art" src={art} alt="" />}
        <p>
          <strong>{now.title || app || 'Playing'}</strong>
          <small>{[now.subtitle, now.title ? app : '', playing ? '' : now.state].filter(Boolean).join(' · ')}</small>
        </p>
        <button type="button" className="sheet-button" aria-label={playing ? 'Pause' : 'Play'}
          // The TV's own play/pause key: apps such as Plex ignore play and pause from the helper.
          onClick={() => act(() => press('PlayPause'), { state: playing ? 'paused' : 'playing', positionMs: position })}>
          {playing ? <Pause aria-hidden="true" /> : <Play aria-hidden="true" />}
        </button>
      </div>
      {duration > 0 && (
        <div className="now-playing-seek">
          <span>{clock(shown)}</span>
          <input type="range" min={0} max={duration} step={1000} value={Math.round(shown)}
            aria-label="Position" disabled={!now.canSeek}
            onChange={event => setDragging(Number(event.target.value))}
            onPointerUp={commit} onKeyUp={commit} onBlur={commit} />
          <span>{clock(duration)}</span>
        </div>
      )}
      {marks.length > 0 && (
        <div className="bookmarks" role="group" aria-label="Bookmarks">
          {marks.map(mark => (
            <button key={mark.id} type="button" className="bookmark-chip" disabled={!now.canSeek}
              onClick={() => jump(mark.ms)}>
              <Bookmark aria-hidden="true" /> {mark.label} <small>{clock(mark.ms)}</small>
            </button>
          ))}
        </div>
      )}
      {marks.length > 0 && !now.canSeek && <p className="now-playing-note">{app || 'This app'} does not let the remote jump to a bookmark.</p>}
      {(onBookmark || onShortcut) && now.title && (
        <div className="now-playing-actions">
          {onBookmark && (
            <button type="button" className="soft-button" disabled={!duration}
              onClick={() => onBookmark({ app: now.app, title: now.title, ms: Math.round(position / 1000) * 1000 })}>
              <BookmarkPlus aria-hidden="true" /> Bookmark {clock(position)}
            </button>
          )}
          {onShortcut && (
            <button type="button" className="soft-button" onClick={() => onShortcut(now)}>
              <Plus aria-hidden="true" /> Make a shortcut
            </button>
          )}
        </div>
      )}
      {problem && <p className="now-playing-note">{problem}</p>}
    </section>
  );
}
