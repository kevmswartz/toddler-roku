import React, { useCallback, useEffect, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { ArrowDownToLine, CircleAlert, CircleCheck, X } from 'lucide-react';
import '@fontsource-variable/dm-sans';
import '@fontsource-variable/space-grotesk';
import '../../rokuClient.js';
import { BottomNav } from '../BottomNav.jsx';
import { BrowserRoku } from '../BrowserRoku.jsx';
import { useConfig } from '../config.js';
import { useAutoUpdate } from '../update.js';
import { RemoteSheet, useSheet } from './RemoteSheet.jsx';
import { seekTo } from './seek.js';
import { Shortcuts } from './Shortcuts.jsx';
import './remote.css';

const client = window.rokuClient;
const apkUrl = document.querySelector('meta[name="troku-apk-url"]')?.content;
const playbackStates = {
  play: 'Playing', pause: 'Paused', buffer: 'Buffering', close: 'Nothing playing',
  stop: 'Nothing playing', none: 'Nothing playing'
};

function readPlayback(xml) {
  const player = xml.querySelector('player');
  const state = player?.getAttribute('state')?.toLowerCase();
  if (!state) throw new Error('Roku returned an invalid playback status.');
  const channel = player.querySelector('plugin');
  const channelName = channel?.getAttribute('name') || channel?.textContent.trim();
  const duration = Number.parseFloat(player.querySelector('duration')?.textContent);
  const position = Number.parseFloat(player.querySelector('position')?.textContent);
  const channelId = channel?.getAttribute('id') || '';
  const known = Number.isFinite(duration) && duration > 0 && Number.isFinite(position) && position >= 0;
  return {
    title: playbackStates[state] || 'Playback status', channel: channelName, channelId, state,
    position: known ? Math.min(position, duration) : null, duration: known ? duration : null
  };
}

const STEPS_KEY = 'troku_seek_steps';

// How far one press moves the video in each app, as measured by earlier seeks.
function readSteps() {
  try {
    return JSON.parse(localStorage.getItem(STEPS_KEY)) ?? {};
  } catch {
    return {};
  }
}

const readPlayer = async () => readPlayback(await client.requestXml(undefined, '/query/media-player'));

function useRemote() {
  const [playback, setPlayback] = useState(null);
  const [refreshing, setRefreshing] = useState(false);
  const [activeKey, setActiveKey] = useState(null);
  const [notice, setNotice] = useState(null);
  const lastKey = useRef(0);
  const pressTimer = useRef(0);
  const seeking = useRef(null);
  const [seekTarget, setSeekTarget] = useState(null);
  const [connectProblem, setConnectProblem] = useState(null);
  const lastRefresh = useRef(0);
  const launchedAt = useRef(0);

  const refresh = useCallback(async () => {
    if (!client.usesManagedTarget) return;
    const request = ++lastRefresh.current;
    setRefreshing(true);
    try {
      const next = readPlayer();
      if (request !== lastRefresh.current) return;
      setPlayback(next);
      setNotice(previous => previous?.error ? null : previous);
    } catch (error) {
      if (request !== lastRefresh.current) return;
      setPlayback(null);
      setNotice({ text: error.message, error: true });
    } finally {
      if (request === lastRefresh.current) setRefreshing(false);
    }
  }, []);

  useEffect(() => { void refresh(); }, [refresh]);
  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(null), notice.error ? 6000 : 2200);
    return () => clearTimeout(timer);
  }, [notice]);

  // Keeps the seek bar current without the spinner or error messages.
  const poll = useCallback(async () => {
    if (!client.usesManagedTarget || document.hidden || seeking.current) return;
    try {
      const next = await readPlayer();
      if (!seeking.current) setPlayback(next);
    } catch { /* the next poll may work */ }
  }, []);

  async function seek(target) {
    const token = {};
    const { channelId } = playback;
    seeking.current = token;
    lastKey.current++;
    setSeekTarget(target);
    try {
      const result = await seekTo(target, {
        step: readSteps()[channelId],
        read: async () => {
          const next = await readPlayer();
          return next.channelId === channelId ? next : { state: next.state, position: null };
        },
        press: key => client.request(undefined, `/keypress/${key}`, { method: 'POST' }),
        wait: ms => new Promise(resolve => setTimeout(resolve, ms)),
        cancelled: () => seeking.current !== token
      });
      if (result?.step && channelId) {
        localStorage.setItem(STEPS_KEY, JSON.stringify({ ...readSteps(), [channelId]: result.step }));
      }
    } catch (error) {
      if (seeking.current === token) setNotice({ text: error.message, error: true });
    } finally {
      if (seeking.current === token) {
        seeking.current = null;
        setSeekTarget(null);
        void poll();
      }
    }
  }

  async function run(code, done, endpoint) {
    if (!client.usesManagedTarget && !client.usesBrowser) {
      setNotice({ text: 'Open Troku on Android to control your Roku.', error: true });
      return;
    }
    if (client.usesBrowser && !client.getBrowserIp()) {
      setConnectProblem('');
      return;
    }
    // Pressing anything else takes over from a seek.
    seeking.current = null;
    setSeekTarget(null);
    const request = ++lastKey.current;
    // A quick flash for each tap, however long the Roku takes to answer.
    setActiveKey(code);
    clearTimeout(pressTimer.current);
    pressTimer.current = setTimeout(() => setActiveKey(null), 180);
    try {
      await client.request(undefined, endpoint, { method: 'POST' });
      if (request !== lastKey.current) return;
      setNotice({ text: done });
    } catch (error) {
      if (request !== lastKey.current) return;
      setPlayback(null);
      if (client.usesBrowser) setConnectProblem(error.message);
      else setNotice({ text: error.message, error: true });
    }
  }

  const send = (code, label) => run(code, `${label} sent`, `/keypress/${code}`);

  // Little fingers tap a lot: ignore more launches for a moment so the Roku isn't flooded.
  function launch(id, label, endpoint) {
    if (Date.now() - launchedAt.current < 2500) return;
    launchedAt.current = Date.now();
    return run(id, `Opening ${label}`, endpoint);
  }

  return { playback, refreshing, activeKey, notice, setNotice, refresh, poll, seek, seekTarget, send, launch, connectProblem, setConnectProblem };
}

function Feedback({ notice }) {
  return (
    <div className="feedback" aria-live="polite" aria-atomic="true">
      {notice && (
        <p className="feedback-message" data-error={Boolean(notice.error)}>
          {notice.error ? <CircleAlert aria-hidden="true" /> : <CircleCheck aria-hidden="true" />}
          {notice.text}
        </p>
      )}
    </div>
  );
}

function ConnectDialog({ problem, onClose, onConnected }) {
  const dialog = useRef(null);
  useEffect(() => { dialog.current.showModal(); }, []);
  return (
    <dialog ref={dialog} className="settings-dialog" aria-labelledby="connect-heading" onClose={onClose}>
      <div className="dialog-header">
        <h2 id="connect-heading">Connect your Roku</h2>
        <button className="icon-button" type="button" aria-label="Close" onClick={() => dialog.current.close()}>
          <X aria-hidden="true" />
        </button>
      </div>
      <BrowserRoku problem={problem} onConnected={onConnected} />
    </dialog>
  );
}

function App() {
  const remote = useRemote();
  const sheet = useSheet();
  const { shortcuts } = useConfig();
  const swipeStart = useRef(null);
  useAutoUpdate();

  return (
    <>
      <main className="page">
        {!client.usesNativeBridge && (
          <header className="page-top">
            <span className="brand">troku<span className="brand-period">.</span></span>
            {client.usesBrowser && apkUrl && (
              <a className="download-button" id="androidApkDownload" href={apkUrl}>
                <ArrowDownToLine aria-hidden="true" /> Android app
              </a>
            )}
          </header>
        )}
        <Shortcuts shortcuts={shortcuts} launch={remote.launch} launching={remote.activeKey} />
      </main>
      <div className="nav-swipe"
        onTouchStart={event => { swipeStart.current = event.touches[0].clientY; }}
        onTouchEnd={event => { if (swipeStart.current - event.changedTouches[0].clientY > 40) sheet.show(); }}>
        <BottomNav page="home" onRemote={sheet.show}
          onParentsTap={() => remote.setNotice({ text: 'Parents: press and hold to open.' })} />
      </div>
      <RemoteSheet {...sheet} remote={remote} managed={client.usesManagedTarget}>
        {sheet.open && <Feedback notice={remote.notice} />}
      </RemoteSheet>
      {!sheet.open && <Feedback notice={remote.notice} />}
      {remote.connectProblem !== null && (
        <ConnectDialog problem={remote.connectProblem} onClose={() => remote.setConnectProblem(null)}
          onConnected={() => {
            remote.setConnectProblem(null);
            remote.setNotice({ text: 'Connected. Try it now!' });
          }} />
      )}
    </>
  );
}

createRoot(document.getElementById('app')).render(<App />);
