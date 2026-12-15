import React, { useEffect, useState } from 'react';
import { Timer } from 'lucide-react';
import { clock } from '../NowPlaying.jsx';
import { getNowPlaying, setTimer } from '../tvClient.js';

const MINUTE = 60000;
const MOST = 180;

/** A countdown that Toddler TV Helper draws over the video on the TV. */
export function TimerCard({ onMessage }) {
  const [endsAt, setEndsAt] = useState(0);
  const [minutes, setMinutes] = useState('10');
  const [pause, setPause] = useState(true);
  const [busy, setBusy] = useState(false);
  const [, setTick] = useState(0);
  const left = endsAt - Date.now();
  const running = left > 0;

  // Another phone may have set one.
  useEffect(() => {
    let stopped = false;
    async function read() {
      if (document.hidden) return;
      const now = await getNowPlaying().catch(() => null);
      if (!stopped && now?.available) setEndsAt(now.timerMs > 0 ? Date.now() + now.timerMs : 0);
    }
    void read();
    document.addEventListener('visibilitychange', read);
    return () => {
      stopped = true;
      document.removeEventListener('visibilitychange', read);
    };
  }, []);

  useEffect(() => {
    if (!running) return;
    const timer = setInterval(() => setTick(n => n + 1), 500);
    return () => clearInterval(timer);
  }, [running]);

  async function set(ms) {
    setBusy(true);
    try {
      await setTimer(ms, pause);
      setEndsAt(ms ? Date.now() + ms : 0);
    } catch (failure) {
      onMessage({
        text: failure.message.startsWith('Unsupported TV command')
          ? 'The timer needs the newest Android app. Tap Check for updates below.' : failure.message,
        error: true
      });
    } finally {
      setBusy(false);
    }
  }

  function submit(event) {
    event.preventDefault();
    void set(Number(minutes) * MINUTE);
  }

  return (
    <section className="side-card" aria-labelledby="timer-heading">
      <h2 id="timer-heading">Timer on the TV</h2>
      {running ? (
        <>
          <p className="timer-left" role="timer">{clock(left + 999)}</p>
          <div className="card-actions">
            <button className="soft-button" type="button" disabled={busy || left + 5 * MINUTE > MOST * MINUTE}
              onClick={() => set(endsAt - Date.now() + 5 * MINUTE)}>5 more minutes</button>
            <button className="soft-button" type="button" disabled={busy} onClick={() => set(0)}>Stop timer</button>
          </div>
        </>
      ) : (
        <form onSubmit={submit}>
          <p className="card-help">Counts down in the corner of the TV, over the video.</p>
          <div className="timer-choices" role="group" aria-label="Minutes">
            {[5, 10, 15, 30].map(choice => (
              <button key={choice} type="button" aria-pressed={minutes === String(choice)}
                onClick={() => setMinutes(String(choice))}>{choice}</button>
            ))}
          </div>
          <label>Minutes
            <input type="number" inputMode="numeric" min={1} max={MOST} step={1} required
              value={minutes} onChange={event => setMinutes(event.target.value)} />
          </label>
          <label className="check">
            <input type="checkbox" checked={pause} onChange={event => setPause(event.target.checked)} />
            Pause the video when time is up
          </label>
          <div className="card-actions">
            <button className="primary-button" disabled={busy}><Timer aria-hidden="true" /> Start timer</button>
          </div>
        </form>
      )}
    </section>
  );
}
