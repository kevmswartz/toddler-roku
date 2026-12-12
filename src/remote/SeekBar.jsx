import React, { useEffect, useRef, useState } from 'react';
import { formatTime } from './seek.js';

export function SeekBar({ position, duration, target, onSeek }) {
  const input = useRef(null);
  const seek = useRef(onSeek);
  const [draft, setDraft] = useState(null);
  seek.current = onSeek;

  // React's onChange fires while dragging; the browser's own change event fires on release.
  useEffect(() => {
    const element = input.current;
    function commit() {
      setDraft(null);
      seek.current(Number(element.value));
    }
    element.addEventListener('change', commit);
    return () => element.removeEventListener('change', commit);
  }, []);

  const shown = Math.min(draft ?? target ?? position, duration);
  return (
    <div className="seek" data-moving={target != null}>
      <input ref={input} type="range" min={0} max={Math.floor(duration)} step={1000} value={Math.round(shown)}
        style={{ '--done': `${(shown / duration) * 100}%` }}
        aria-label="Move through the video" aria-valuetext={`${formatTime(shown)} of ${formatTime(duration)}`}
        onChange={event => setDraft(Number(event.target.value))} />
      <div className="seek-times">
        <span>{formatTime(shown)}</span>
        {target != null && <span role="status">Moving…</span>}
        <span>{formatTime(duration)}</span>
      </div>
    </div>
  );
}
