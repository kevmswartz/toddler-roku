import React, { useCallback, useEffect, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { ArrowDownToLine, CircleAlert, CircleCheck } from 'lucide-react';
import '@fontsource-variable/dm-sans';
import '@fontsource-variable/space-grotesk';
import { BottomNav } from '../BottomNav.jsx';
import { useConfig } from '../config.js';
import { keepPages, keepPictures } from '../offline.js';
import { useAutoUpdate } from '../update.js';
import { RemoteSheet, useSheet } from './RemoteSheet.jsx';
import { getNowPlaying, getStatus, inApp, openLink, press } from '../tvClient.js';
import { Shortcuts } from './Shortcuts.jsx';
import { Starting } from './Starting.jsx';
import { appOfLink, parseYouTubeId } from '../../shared/shortcuts.js';
import { NowPlaying } from '../NowPlaying.jsx';
import './remote.css';

// YouTube videos go by YouTube's own scheme, which the TV gives straight to the YouTube app.
// Some TVs say no app can open the https form of the same link.
function tvLink(link) {
  const id = parseYouTubeId(link);
  return id ? `vnd.youtube://${id}` : link;
}

const apkUrl = document.querySelector('meta[name="troku-apk-url"]')?.content;

function useRemote() {
  const [tv, setTv] = useState(null);
  const [refreshing, setRefreshing] = useState(false);
  const [activeKey, setActiveKey] = useState(null);
  const [notice, setNotice] = useState(null);
  const [starting, setStarting] = useState(null);
  const lastKey = useRef(0);
  const pressTimer = useRef(0);
  const launchedAt = useRef(0);

  const refresh = useCallback(async () => {
    if (!inApp) return;
    setRefreshing(true);
    try {
      setTv(await getStatus());
      setNotice(previous => previous?.error ? null : previous);
    } catch (error) {
      setTv(null);
      setNotice({ text: error.message, error: true });
    } finally {
      setRefreshing(false);
    }
  }, []);

  useEffect(() => { void refresh(); }, [refresh]);
  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(null), notice.error ? 6000 : 2200);
    return () => clearTimeout(timer);
  }, [notice]);

  async function run(code, done, action) {
    const request = ++lastKey.current;
    // A quick flash for each tap, however long the TV takes to answer.
    setActiveKey(code);
    clearTimeout(pressTimer.current);
    pressTimer.current = setTimeout(() => setActiveKey(null), 180);
    try {
      const result = await action();
      if (request !== lastKey.current) return;
      // Each answer from the app carries what the TV last said about itself.
      let skipped = '';
      try {
        if (result) {
          const status = JSON.parse(result);
          skipped = typeof status.startSkipped === 'string' ? status.startSkipped : '';
          setTv(status);
        }
      } catch {
        // An older app answers with no status. Keep what we had.
      }
      setNotice(skipped || done ? { text: skipped || done } : null);
    } catch (error) {
      if (request !== lastKey.current) return;
      setTv(null);
      setNotice({ text: error.message, error: true });
    }
  }

  const send = (code, label) => run(code, `${label} sent`, () => press(code));

  // Little fingers tap a lot: ignore more launches for a moment so the TV isn't flooded.
  // [profiles]: who to choose if the app asks who is watching.
  function launch(shortcut, profiles = {}) {
    const { id, link, start } = shortcut;
    if (Date.now() - launchedAt.current < 2500) return;
    launchedAt.current = Date.now();
    const app = appOfLink(link) ?? '';
    // The Starting screen says that it is opening, so there is no notice for that.
    if (inApp) setStarting({ shortcut, key: launchedAt.current, before: getNowPlaying().catch(() => null) });
    return run(id, '', async () => {
      try {
        return await openLink(tvLink(link), start, profiles[app] ?? '', app);
      } catch (error) {
        setStarting(null);
        throw error;
      }
    });
  }

  return { tv, refreshing, activeKey, notice, setNotice, refresh, send, launch, starting, endStarting: () => setStarting(null) };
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

function App() {
  const remote = useRemote();
  const sheet = useSheet();
  const { shortcuts, bookmarks, profiles } = useConfig();
  const swipeStart = useRef(null);
  useAutoUpdate();
  useEffect(() => { void keepPictures(shortcuts); }, [shortcuts]);

  return (
    <>
      <main className="page">
        {!inApp && (
          <header className="page-top">
            <span className="brand">troku<span className="brand-period">.</span></span>
            {apkUrl && (
              <a className="download-button" id="androidApkDownload" href={apkUrl}>
                <ArrowDownToLine aria-hidden="true" /> Android app
              </a>
            )}
          </header>
        )}
        <NowPlaying active={!sheet.open && !remote.starting} bookmarks={bookmarks} quiet />
        <Shortcuts shortcuts={shortcuts} launch={shortcut => remote.launch(shortcut, profiles)} launching={remote.activeKey} />
      </main>
      <div className="nav-swipe"
        onTouchStart={event => { swipeStart.current = event.touches[0].clientY; }}
        onTouchEnd={event => { if (swipeStart.current - event.changedTouches[0].clientY > 40) sheet.show(); }}>
        <BottomNav page="home" onRemote={sheet.show}
          onParentsTap={() => remote.setNotice({ text: 'Parents: press and hold to open.' })} />
      </div>
      <RemoteSheet {...sheet} remote={remote} bookmarks={bookmarks}>
        {sheet.open && <Feedback notice={remote.notice} />}
      </RemoteSheet>
      {remote.starting && (
        <Starting key={remote.starting.key} {...remote.starting} onDone={remote.endStarting}
          onRetry={() => remote.launch(remote.starting.shortcut, profiles)}>
          <Feedback notice={remote.notice} />
        </Starting>
      )}
      {!sheet.open && !remote.starting && <Feedback notice={remote.notice} />}
    </>
  );
}

keepPages();
createRoot(document.getElementById('app')).render(<App />);
