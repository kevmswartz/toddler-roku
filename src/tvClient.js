// Buttons and links go through the Android app, which holds the TV connection. A web page cannot
// open that kind of connection itself.
const bridge = window.TvBridge;
const pending = new Map();
let nextId = 0;

export const inApp = typeof bridge?.postMessage === 'function';

if (inApp) {
  bridge.onmessage = ({ data }) => {
    let reply;
    try {
      reply = JSON.parse(data);
    } catch {
      return;
    }
    const request = pending.get(reply?.id);
    if (!request) return;
    pending.delete(reply.id);
    clearTimeout(request.timeout);
    if (reply.ok === true) request.resolve(reply.result);
    else request.reject(new Error(reply.error || 'The Android app sent an invalid reply.'));
  };
}

function ask(command, params) {
  if (!inApp) return Promise.reject(new Error('Open Troku on Android to control your TV.'));
  const id = String(++nextId);
  return new Promise((resolve, reject) => {
    const timeout = setTimeout(() => {
      pending.delete(id);
      reject(new Error('The Android app did not answer.'));
    }, 20000); // Finding a TV that has a new address takes a while.
    pending.set(id, { resolve, reject, timeout });
    bridge.postMessage(JSON.stringify({ id, command, ...params }));
  });
}

export const getStatus = async () => JSON.parse(await ask('getStatus'));
export const press = key => ask('keypress', { key });
// [profile] is who to choose if [app] asks who is watching.
export const openLink = (link, start = 0, profile = '', app = '') =>
  ask('launch', { link, ...(start > 0 && { startMs: start * 1000 }), ...(profile && { profile, ...(app && { app }) }) });
export const chooseTv = () => ask('chooseTv');

// Playback comes from Toddler TV Helper on the TV (android/tvhelper), when it is set up.
export const getNowPlaying = async () => JSON.parse(await ask('nowPlaying'));
export const seek = ms => ask('seek', { ms: Math.max(0, Math.round(ms)) });
/** Counts [ms] down on the TV, over the video; 0 takes the countdown away. [pause]: pause the video at the end. */
export const setTimer = (ms, pause) => ask('timer', { ms: Math.max(0, Math.round(ms)), pause });
export const pairHelper = () => ask('pairHelper');
/** The cover picture of what is playing, as an address an <img> can show, or ''. */
export const getArt = async () => JSON.parse(await ask('art')).src ?? '';
/** What played on the TV, newest first: { app, title, subtitle, start, end }. */
export const getHistory = async () => JSON.parse(await ask('history'));
/** Names each app's "Who's watching?" screen showed, in TV order: { screen, apps: { app: { names, selected } } }. */
export const getSeenProfiles = async () => JSON.parse(await ask('profiles'));
