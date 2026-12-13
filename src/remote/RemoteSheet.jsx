import React, { useEffect, useRef, useState } from 'react';
import { Pause, Play, RefreshCw, X } from 'lucide-react';
import { Controller } from './Controller.jsx';
import { getNowPlaying, inApp, press, seek } from '../tvClient.js';

const isOpen = () => location.hash === '#remote';

// Names for the apps the TV reports by package. Others show as the package itself.
const APP_NAMES = {
  'com.google.android.youtube.tv': 'YouTube',
  'com.google.android.youtube.tvkids': 'YouTube Kids',
  'com.disney.disneyplus': 'Disney+',
  'com.netflix.ninja': 'Netflix',
  'com.amazon.amazonvideo.livingroom': 'Prime Video',
  'com.cbs.ott': 'Paramount+',
  'org.pbskids.video': 'PBS Kids',
  'com.google.android.apps.tv.launcherx': 'Home screen',
  'com.google.android.tvlauncher': 'Home screen'
};

// One short line from what the TV has told the app about itself.
export function tvSummary(tv) {
  if (tv.on === false) return 'The TV is off';
  const parts = [];
  if (tv.app) parts.push(APP_NAMES[tv.app] ?? tv.app);
  if (tv.muted) parts.push('Muted');
  else if (Number.isInteger(tv.volume) && tv.volumeMax > 0) parts.push(`Volume ${tv.volume} of ${tv.volumeMax}`);
  return parts.join(' · ') || 'Ready when you are';
}

export function clock(ms) {
  const seconds = Math.max(0, Math.floor(ms / 1000));
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor(seconds / 60) % 60;
  const rest = String(seconds % 60).padStart(2, '0');
  return hours ? `${hours}:${String(minutes).padStart(2, '0')}:${rest}` : `${minutes}:${rest}`;
}

// What the TV is playing, from Toddler TV Helper on the TV. Shows nothing until a parent sets it up.
function NowPlaying({ open }) {
  const [now, setNow] = useState(null);
  const [dragging, setDragging] = useState(null);
  const [problem, setProblem] = useState('');
  const readAt = useRef(0);
  const [, setTick] = useState(0);

  useEffect(() => {
    if (!open || !inApp) return;
    let stopped = false;
    async function read() {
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
    return () => { stopped = true; clearInterval(poll); clearInterval(tick); };
  }, [open]);

  if (!now) return null;
  if (!now.available) {
    return now.reason === 'setup' ? null : (
      <p className="now-playing-note">{now.message || 'The TV helper is not answering.'}</p>
    );
  }
  if (now.state === 'none') return <p className="now-playing-note">Nothing is playing.</p>;

  const app = now.app ? APP_NAMES[now.app] ?? now.app : '';
  const duration = now.durationMs ?? 0;
  const playing = now.state === 'playing';
  let position = now.positionMs ?? 0;
  if (playing) position += performance.now() - readAt.current;
  if (duration) position = Math.min(position, duration);
  const shown = dragging ?? position;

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

  function commit() {
    if (dragging === null) return;
    const target = dragging;
    setDragging(null);
    void act(() => seek(target), { positionMs: target });
  }

  return (
    <section className="now-playing" aria-label="Now playing">
      <div className="now-playing-top">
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
      {problem && <p className="now-playing-note">{problem}</p>}
    </section>
  );
}

// The address bar's #remote holds the open state, so Android's Back button closes the sheet.
export function useSheet() {
  const [open, setOpen] = useState(isOpen);
  const pushed = useRef(false);
  const closing = useRef(false);

  useEffect(() => {
    function sync() {
      closing.current = false;
      setOpen(isOpen());
      if (!isOpen()) pushed.current = false;
    }
    addEventListener('popstate', sync);
    return () => removeEventListener('popstate', sync);
  }, []);

  function show() {
    if (isOpen()) return;
    history.pushState(null, '', '#remote');
    pushed.current = true;
    setOpen(true);
  }

  function hide() {
    if (!isOpen() || closing.current) return;
    setOpen(false);
    if (pushed.current) {
      closing.current = true;
      history.back();
    } else history.replaceState(null, '', '/');
  }

  return { open, show, hide };
}

export function RemoteSheet({ open, hide, remote, children }) {
  const dialog = useRef(null);
  const dragStart = useRef(null);

  useEffect(() => {
    if (open && !dialog.current.open) {
      dialog.current.showModal();
      dialog.current.focus(); // Otherwise the first button opens looking selected.
      void remote.refresh();
    } else if (!open) dialog.current.close();
  }, [open]);

  function dragEnd(event) {
    if (dragStart.current !== null && event.clientY - dragStart.current > 45) hide();
    dragStart.current = null;
  }

  const { tv, refreshing } = remote;
  return (
    <dialog ref={dialog} className="remote-sheet" tabIndex={-1} aria-label="Remote"
      onCancel={event => { event.preventDefault(); hide(); }}
      onClose={hide}
      onClick={event => { if (event.target === dialog.current) hide(); }}>
      <div className="sheet-body">
        <div className="sheet-top"
          onPointerDown={event => { dragStart.current = event.clientY; }}
          onPointerUp={dragEnd} onPointerCancel={() => { dragStart.current = null; }}>
          <span className="sheet-handle" aria-hidden="true" />
          <div className="sheet-status">
            <p aria-live="polite">
              <strong>{tv?.name || (refreshing ? 'Finding your TV…' : 'TV remote')}</strong>
              <small>{tv ? tvSummary(tv) : inApp ? 'Hold Parents to choose your TV' : 'Buttons work in the Android app'}</small>
            </p>
            {inApp && <button type="button" className="sheet-button" aria-label="Check the TV"
              onClick={remote.refresh} disabled={refreshing}>
              <RefreshCw aria-hidden="true" className={refreshing ? 'rotating' : ''} />
            </button>}
            <button type="button" className="sheet-button" aria-label="Close remote" onClick={hide}>
              <X aria-hidden="true" />
            </button>
          </div>
        </div>
        <NowPlaying open={open} />
        <Controller send={remote.send} activeKey={remote.activeKey} />
        {children}
      </div>
    </dialog>
  );
}
