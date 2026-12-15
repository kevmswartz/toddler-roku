import React, { useEffect, useRef } from 'react';
import { ShortcutPicture } from '../ShortcutPicture.jsx';
import { getNowPlaying } from '../tvClient.js';
import { hasStarted, longestWait } from './starting.js';

const SHORTEST_MS = 1500;
const CHECK_MS = 1500;

/**
 * Covers the shows while the TV opens [shortcut], so a toddler sees that the tap worked and does
 * not tap again. Closes by itself once the show plays. [before]: a promise of what played before.
 */
export function Starting({ shortcut, before, onDone, children }) {
  const dialog = useRef(null);

  useEffect(() => {
    dialog.current.showModal();
    dialog.current.focus(); // Otherwise the button opens looking selected.
    const openedAt = Date.now();
    let stopped = false;
    let helper = false;
    let timer;

    async function check() {
      const previous = await before;
      const now = await getNowPlaying().catch(() => null);
      if (stopped) return;
      helper ||= Boolean(now?.available);
      if (hasStarted(shortcut.link, previous, now) || Date.now() - openedAt >= longestWait(shortcut.link, helper)) onDone();
      else timer = setTimeout(check, CHECK_MS);
    }
    timer = setTimeout(check, SHORTEST_MS);
    return () => {
      stopped = true;
      clearTimeout(timer);
    };
  }, []);

  return (
    <dialog ref={dialog} className="starting" tabIndex={-1} aria-labelledby="starting-label"
      onCancel={event => { event.preventDefault(); onDone(); }}>
      <div className="starting-card"><ShortcutPicture shortcut={shortcut} /></div>
      <p id="starting-label" role="status"><small>Starting</small> {shortcut.label}</p>
      <span className="starting-dots" aria-hidden="true"><i /><i /><i /></span>
      <button type="button" className="starting-back" onClick={onDone}>Back to shows</button>
      {children}
    </dialog>
  );
}
