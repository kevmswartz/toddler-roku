import React, { useEffect, useRef, useState } from 'react';
import { RotateCw } from 'lucide-react';
import { ShortcutPicture } from '../ShortcutPicture.jsx';
import { getNowPlaying } from '../tvClient.js';
import { hasStarted, helperState, longestWait, problemWith } from './starting.js';

const SHORTEST_MS = 1500;
const CHECK_MS = 1500;
const PROBLEMS = { failed: 'This did not start:', unsure: 'The TV does not say if this started:' };

// The { link, title } that last started.
let last = null;

/**
 * Covers the shows while the TV opens [shortcut], so a toddler sees that the tap worked and does
 * not tap again. Closes by itself once the show plays, and offers to try again when it does not.
 * [before]: a promise of what played before.
 */
export function Starting({ shortcut, before, onDone, onRetry, children }) {
  const dialog = useRef(null);
  const [problem, setProblem] = useState('');

  useEffect(() => {
    dialog.current.showModal();
    dialog.current.focus(); // Otherwise the button opens looking selected.
    const { link } = shortcut;
    const openedAt = Date.now();
    let stopped = false;
    let helper = '';
    let timer;

    async function check() {
      const previous = await before;
      const now = await getNowPlaying().catch(() => null);
      if (stopped) return;
      helper = helperState(helper, now);
      if (hasStarted(link, previous, now)) {
        last = { link, title: now.title };
        return onDone();
      }
      if (Date.now() - openedAt >= longestWait(link, helper)) {
        const found = problemWith(link, helper, now, last);
        if (!found) return onDone();
        setProblem(found);
      }
      // Also after a problem: a slow show may still start.
      timer = setTimeout(check, CHECK_MS);
    }
    timer = setTimeout(check, SHORTEST_MS);
    return () => {
      stopped = true;
      clearTimeout(timer);
    };
  }, []);

  return (
    <dialog ref={dialog} className="starting" data-problem={Boolean(problem)} tabIndex={-1} aria-labelledby="starting-label"
      onCancel={event => { event.preventDefault(); onDone(); }}>
      <div className="starting-card"><ShortcutPicture shortcut={shortcut} /></div>
      <p id="starting-label" role="status"><small>{PROBLEMS[problem] ?? 'Starting'}</small> {shortcut.label}</p>
      {problem
        ? <button type="button" className="primary-button starting-retry" onClick={onRetry}><RotateCw aria-hidden="true" /> Try again</button>
        : <span className="starting-dots" aria-hidden="true"><i /><i /><i /></span>}
      <button type="button" className="starting-back" onClick={onDone}>Back to shows</button>
      {children}
    </dialog>
  );
}
