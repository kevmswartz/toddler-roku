// Roku can report the playback position but has no "jump to" command. So we press Left or Right
// the estimated number of times, press OK, see where playback landed, and correct it.

const DEFAULT_STEP = 10000; // Most apps move ten seconds per press.
const MAX_PRESSES = 120;
const TEST_PRESSES = 4; // First try in an unfamiliar app, so a wrong guess can't overshoot the end.
const ROUNDS = 4;

const clamp = (value, low, high) => Math.min(Math.max(value, low), high);

/**
 * @param target position in milliseconds
 * @param read resolves to { state, position } for the current video
 * @param press sends one remote key
 * @param cancelled returns true once the user does something else
 * @returns { position, step } where playback ended up, or null when cancelled
 */
export async function seekTo(target, { read, press, wait, cancelled, step: knownStep }) {
  async function settled() {
    let now = await read();
    for (let i = 0; i < 4 && now.state === 'buffer'; i++) {
      await wait(1000);
      now = await read();
    }
    if (now.position == null) throw new Error('The video stopped, so it could not be moved.');
    return now;
  }

  let step = knownStep ?? DEFAULT_STEP;
  let measured = knownStep != null;
  let now = await settled();
  const wasPlaying = now.state !== 'pause';
  for (let round = 0; round < ROUNDS; round++) {
    if (cancelled()) return null;
    const distance = target - now.position;
    if (Math.abs(distance) <= Math.max(step * 0.6, 4000)) break;
    const direction = Math.sign(distance);
    const presses = clamp(Math.round(Math.abs(distance) / step), 1, measured ? MAX_PRESSES : TEST_PRESSES);
    for (let i = 0; i < presses; i++) {
      await press(direction > 0 ? 'Right' : 'Left');
      await wait(110);
      if (cancelled()) return null;
    }
    await wait(300);
    if (cancelled()) return null;
    await press('Select');
    await wait(1800);
    if (cancelled()) return null;
    let next = await settled();
    if (wasPlaying && next.state === 'pause') {
      await press('Play');
      await wait(1000);
      next = await settled();
    }
    const moved = direction * (next.position - now.position);
    if (moved < 2000 * presses * 0.5) throw new Error("This app doesn't let Troku move the video.");
    if (presses >= 3) {
      step = clamp(moved / presses, 1000, 60000);
      measured = true;
    }
    now = next;
  }
  return { position: now.position, step: measured ? step : undefined };
}

export function formatTime(ms) {
  const total = Math.max(0, Math.floor(ms / 1000));
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor(total / 60) % 60;
  const seconds = String(total % 60).padStart(2, '0');
  return hours ? `${hours}:${String(minutes).padStart(2, '0')}:${seconds}` : `${minutes}:${seconds}`;
}
