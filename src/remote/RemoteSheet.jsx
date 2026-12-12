import React, { useEffect, useRef, useState } from 'react';
import { RefreshCw, X } from 'lucide-react';
import { Controller } from './Controller.jsx';
import { inApp } from '../tvClient.js';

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
        <Controller send={remote.send} activeKey={remote.activeKey} />
        {children}
      </div>
    </dialog>
  );
}
