// @vitest-environment node
import { expect, test } from 'vitest';
import { formatTime, seekTo } from './seek.js';

// A pretend player that scrubs on Left/Right and commits on Select.
function player({ step, position = 60000, works = true, pausesOnCommit = false }) {
  const tv = { position, state: 'play', keys: [] };
  let scrub = position;
  const run = (target, options = {}) => seekTo(target, {
    read: async () => ({ ...tv }),
    wait: async () => {},
    cancelled: () => false,
    press: async key => {
      tv.keys.push(key);
      if (key === 'Right') scrub += step;
      if (key === 'Left') scrub -= step;
      if (key === 'Select' && works) {
        tv.position = scrub;
        if (pausesOnCommit) tv.state = 'pause';
      }
      if (key === 'Play') tv.state = 'play';
    },
    ...options
  });
  return { tv, run };
}

test('moves forward and back', async () => {
  const { tv, run } = player({ step: 10000 });
  await run(300000);
  expect(tv.position).toBe(300000);
  await run(100000);
  expect(tv.position).toBe(100000);
});

test('learns apps that move by a different amount', async () => {
  for (const step of [5000, 15000, 30000]) {
    const { tv, run } = player({ step });
    const result = await run(900000);
    expect(Math.abs(tv.position - 900000)).toBeLessThanOrEqual(step);
    expect(result.step).toBe(step);
  }
});

test('never overshoots on the way to a target near the end', async () => {
  const { tv, run } = player({ step: 30000 });
  let furthest = 0;
  await run(900000, { read: async () => { furthest = Math.max(furthest, tv.position); return { ...tv }; } });
  expect(furthest).toBeLessThanOrEqual(930000);
});

test('resumes when confirming paused the video', async () => {
  const { tv, run } = player({ step: 10000, pausesOnCommit: true });
  await run(200000);
  expect(tv.state).toBe('play');
});

test('gives up when the app ignores it, and stops when cancelled', async () => {
  const stuck = player({ step: 10000, works: false });
  await expect(stuck.run(300000)).rejects.toThrow('move the video');
  const busy = player({ step: 10000 });
  expect(await busy.run(300000, { cancelled: () => busy.tv.keys.length >= 3 })).toBeNull();
  expect(busy.tv.keys).toEqual(['Right', 'Right', 'Right']);
});

test('formats times', () => {
  expect([0, 65000, 3661000].map(formatTime)).toEqual(['0:00', '1:05', '1:01:01']);
});
