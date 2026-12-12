import React, { useEffect, useRef, useState } from 'react';
import { RefreshCw, X } from 'lucide-react';
import { Controller } from './Controller.jsx';
import { SeekBar } from './SeekBar.jsx';

const isOpen = () => location.hash === '#remote';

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

export function RemoteSheet({ open, hide, remote, managed, children }) {
  const dialog = useRef(null);
  const dragStart = useRef(null);

  useEffect(() => {
    if (open && !dialog.current.open) {
      dialog.current.showModal();
      dialog.current.focus(); // Otherwise the first button opens looking selected.
      void remote.refresh();
    } else if (!open) dialog.current.close();
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const timer = setInterval(remote.poll, 1500);
    return () => clearInterval(timer);
  }, [open, remote.poll]);

  function dragEnd(event) {
    if (dragStart.current !== null && event.clientY - dragStart.current > 45) hide();
    dragStart.current = null;
  }

  const { playback, refreshing } = remote;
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
              <strong>{playback?.title || (refreshing ? 'Checking Roku…' : 'Roku remote')}</strong>
              <small>{playback?.channel || (managed || window.rokuClient.getBrowserIp() ? 'Ready when you are' : 'Hold Parents to connect your Roku')}</small>
            </p>
            {managed && <button type="button" className="sheet-button" aria-label="Refresh playback"
              onClick={remote.refresh} disabled={refreshing}>
              <RefreshCw aria-hidden="true" className={refreshing ? 'rotating' : ''} />
            </button>}
            <button type="button" className="sheet-button" aria-label="Close remote" onClick={hide}>
              <X aria-hidden="true" />
            </button>
          </div>
        </div>
        {playback?.duration != null && (
          <SeekBar key={playback.channelId} position={playback.position} duration={playback.duration}
            target={remote.seekTarget} onSeek={remote.seek} />
        )}
        <Controller send={remote.send} activeKey={remote.activeKey} />
        {children}
      </div>
    </dialog>
  );
}
