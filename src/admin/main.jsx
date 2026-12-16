import React, { useEffect, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import {
  ArrowDown, ArrowDownToLine, ArrowUp, Bookmark, CloudDownload, CloudUpload, Dices, Eye, EyeOff, History, Pencil, Play, Plus,
  RefreshCw, Trash2, Tv, X
} from 'lucide-react';
import '@fontsource-variable/dm-sans';
import '@fontsource-variable/space-grotesk';
import '../remote/remote.css';
import './admin.css';
import { makePassphrase, normalizePassphrase } from '../../shared/passphrase.js';
import {
  COMMON_APPS, DISNEY_APP, MAX_BOOKMARKS, MAX_SHORTCUTS, PLEX_APP, YOUTUBE_APP, formatStartTime, isTvLink, missingDefaults,
  normalizeBookmark, normalizeShortcut, parsePlexLink, parseStartTime, parseYouTubeId, plexLink
} from '../../shared/shortcuts.js';
import { BottomNav } from '../BottomNav.jsx';
import { getPassphrase, loadConfig, loadPrevious, readConfig, saveConfig, setPassphrase, storeConfig } from '../config.js';
import { ShortcutPicture } from '../ShortcutPicture.jsx';
import { NowPlaying, appName, clock } from '../NowPlaying.jsx';
import { chooseTv, getHistory, getSeenProfiles, inApp, pairHelper } from '../tvClient.js';
import { apkUrl, newerApp, updateNow } from '../update.js';
import { readShare, shortcutFromShare, youTubeTitle } from '../share.js';
import { keepPages } from '../offline.js';
import { PinCard, PinLock, useLock } from './pin.jsx';
import { TimerCard } from './TimerCard.jsx';

function Editor({ shortcut, onSave, onClose }) {
  const dialog = useRef(null);
  const isVideo = Boolean(parseYouTubeId(shortcut.link));
  const plex = shortcut.link.startsWith('plex://') ? parsePlexLink(shortcut.link) : null;
  const [kind, setKind] = useState(shortcut.kind ?? (plex ? 'plex' : shortcut.isNew || isVideo ? 'youtube' : 'link'));
  const [error, setError] = useState('');

  const name = useRef(null);

  useEffect(() => {
    dialog.current.showModal();
    if (!shortcut.findName) return;
    // Shared without a title: ask YouTube, unless the parent types one first.
    let stopped = false;
    youTubeTitle(shortcut.link).then(title => {
      if (!stopped && title && name.current && !name.current.value) name.current.value = title;
    });
    return () => { stopped = true; };
  }, []);

  function submit(event) {
    event.preventDefault();
    const form = Object.fromEntries(new FormData(event.currentTarget));
    const videoId = kind === 'youtube' ? parseYouTubeId(form.video) : null;
    if (kind === 'youtube' && !videoId) {
      setError('That does not look like a YouTube video link.');
      return;
    }
    let link = videoId ? `https://www.youtube.com/watch?v=${videoId}` : form.link;
    let start = parseStartTime(form.start);
    if (start === null) {
      setError('Write the start time like 1:05:30 or 12:30, or leave it blank for the beginning.');
      return;
    }
    if (kind === 'plex') {
      const title = parsePlexLink(form.plex);
      if (!title) {
        setError('Open the movie or show in Plex on the web and paste the whole address.');
        return;
      }
      link = plexLink(title.server, title.item, form.show === 'on');
    }
    try {
      onSave(normalizeShortcut({
        id: shortcut.id, hidden: shortcut.hidden, label: form.label, emoji: form.emoji, image: form.image, link, start
      }));
    } catch (failure) {
      setError(failure.message);
    }
  }

  return (
    <dialog ref={dialog} className="settings-dialog editor" aria-labelledby="editor-heading" onClose={onClose}>
      <div className="dialog-header">
        <h2 id="editor-heading">{shortcut.isNew ? 'Add a shortcut' : 'Edit shortcut'}</h2>
        <button className="icon-button" type="button" aria-label="Close" onClick={() => dialog.current.close()}>
          <X aria-hidden="true" />
        </button>
      </div>
      <form onSubmit={submit}>
        {shortcut.hint && <p className="card-help">{shortcut.hint}</p>}
        <div className="segmented" role="group" aria-label="Shortcut type">
          <button type="button" aria-pressed={kind === 'youtube'} onClick={() => setKind('youtube')}>YouTube video</button>
          <button type="button" aria-pressed={kind === 'link'} onClick={() => setKind('link')}>App or show</button>
          <button type="button" aria-pressed={kind === 'plex'} onClick={() => setKind('plex')}>Plex</button>
        </div>
        <label>Name
          <input ref={name} name="label" defaultValue={shortcut.label} maxLength={40} required autoFocus />
        </label>
        {kind === 'plex' ? (
          <>
            <label>Plex link
              <input key="plex" name="plex" defaultValue={plex ? shortcut.link : ''}
                placeholder="https://app.plex.tv/desktop/#!/server/…" maxLength={500} required />
              <small>Open the movie or show at app.plex.tv and copy the address.</small>
            </label>
            <label className="check">
              <input key="show" name="show" type="checkbox" defaultChecked={plex?.isShow} />
              This is a TV show
            </label>
          </>
        ) : kind === 'youtube' ? (
          <label>YouTube link
            <input key="video" name="video" defaultValue={isVideo ? shortcut.link : ''}
              placeholder="https://youtu.be/…" required />
          </label>
        ) : (
          <label>Link
            <input key="link" name="link" type="url" list="common-apps" defaultValue={isVideo || plex ? '' : shortcut.link}
              placeholder="https://…" maxLength={500} required />
            <datalist id="common-apps">
              {COMMON_APPS.map(({ name, link }) => <option key={link} value={link}>{name}</option>)}
            </datalist>
            <small>Paste the web address of a show or movie, or pick an app.</small>
          </label>
        )}
        <label>Start at
          <input key={`start-${kind}`} name="start" placeholder="Beginning" maxLength={9}
            defaultValue={formatStartTime(shortcut.start)} />
          <small>
            Like 1:05:30 or 12:30. Leave blank to start at the beginning. Needs Toddler TV Helper on the TV.
            {kind === 'plex' && ' Plex titles play in Kodi when it is on the TV (a show plays on from the next episode). Without Kodi, the Plex app starts from the beginning.'}
          </small>
        </label>
        <details>
          <summary>More options</summary>
          <label>Emoji, if there is no picture
            <input name="emoji" defaultValue={shortcut.emoji} maxLength={16} />
          </label>
          <label>Picture link
            <input name="image" defaultValue={shortcut.image} placeholder="https://…" maxLength={500} />
          </label>
        </details>
        {error && <p className="form-error" role="alert">{error}</p>}
        <button className="primary-button">{shortcut.saves ? 'Add and save' : shortcut.isNew ? 'Add' : 'Done'}</button>
      </form>
    </dialog>
  );
}

// Only shown until a passphrase is stored on this device.
function ConnectForm({ busy, onLoad, onCreate }) {
  const [words, setWords] = useState('');
  const [problem, setProblem] = useState(null);

  async function load(event) {
    event.preventDefault();
    const phrase = normalizePassphrase(words);
    if (!phrase) {
      setProblem({ text: 'Use at least five words.' });
      return;
    }
    setProblem(null);
    try {
      await onLoad(phrase);
    } catch (failure) {
      setProblem(failure.status === 404
        ? { text: 'Nothing is saved under those words yet. Check the spelling, or start a new setup with them.', phrase }
        : { text: failure.message });
    }
  }

  function edit(value) {
    setWords(value);
    setProblem(null);
  }

  return (
    <form onSubmit={load}>
      <p className="card-help">Use the same five words on every phone to share one setup. Anyone who knows them can change it.</p>
      <label>Passphrase
        <input value={words} onChange={event => edit(event.target.value)} placeholder="five words of your own"
          autoCapitalize="none" autoCorrect="off" autoComplete="off" spellCheck="false" maxLength={200} required />
      </label>
      {problem && <p className="form-error" role="alert">{problem.text}</p>}
      <div className="card-actions">
        {problem?.phrase
          ? <button className="primary-button" type="button" disabled={busy}
            onClick={() => onCreate(problem.phrase).catch(failure => setProblem({ text: failure.message }))}>
            <CloudUpload aria-hidden="true" /> Start new setup
          </button>
          : <button className="primary-button" disabled={busy}><CloudDownload aria-hidden="true" /> {busy ? 'Loading…' : 'Load'}</button>}
        <button className="soft-button" type="button" onClick={() => edit(makePassphrase())}>
          <Dices aria-hidden="true" /> Pick words for me
        </button>
      </div>
    </form>
  );
}

// The copies that saves replaced, to go back to one.
function Previous({ phrase, updatedAt, onRestore }) {
  const [copies, setCopies] = useState(null);
  const [problem, setProblem] = useState('');
  useEffect(() => { setCopies(null); }, [phrase, updatedAt]);

  async function show() {
    setProblem('');
    try {
      setCopies(await loadPrevious(phrase));
    } catch (failure) {
      setProblem(failure.message);
    }
  }

  return (
    <>
      <button className="text-button" type="button" onClick={copies ? () => setCopies(null) : show}>
        <History aria-hidden="true" /> {copies ? 'Hide earlier versions' : 'Earlier versions'}
      </button>
      {problem && <p className="form-error" role="alert">{problem}</p>}
      {copies?.length === 0 && <p className="card-help">None yet. Each save keeps the version it replaced, up to five.</p>}
      {copies?.length > 0 && (
        <ul className="previous-list">
          {copies.map(copy => (
            <li key={copy.updatedAt}>
              <span>{new Date(copy.updatedAt).toLocaleString(undefined, { weekday: 'short', month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit' })}
                <small>Shows: {copy.shortcuts.length} · Bookmarks: {copy.bookmarks?.length ?? 0}</small></span>
              <button className="soft-button" type="button" onClick={() => onRestore(copy)}>Restore</button>
            </li>
          ))}
        </ul>
      )}
    </>
  );
}

function ConnectedCard({ phrase, updatedAt, busy, onLoad, onSave, onForget, onRestore }) {
  const [shown, setShown] = useState(false);
  return (
    <>
      <p className="phrase">
        <span>{shown ? phrase.replaceAll('-', ' ') : '••••• ••••• ••••• ••••• •••••'}</span>
        <button className="icon-button" type="button" aria-label={shown ? 'Hide passphrase' : 'Show passphrase'}
          onClick={() => setShown(!shown)}>{shown ? <EyeOff aria-hidden="true" /> : <Eye aria-hidden="true" />}</button>
      </p>
      <div className="card-actions">
        <button className="primary-button" type="button" disabled={busy} onClick={onSave}><CloudUpload aria-hidden="true" /> Save</button>
        <button className="soft-button" type="button" disabled={busy} onClick={onLoad}><CloudDownload aria-hidden="true" /> Load</button>
        <button className="text-button" type="button" disabled={busy} onClick={onForget}>Forget on this device</button>
      </div>
      <Previous phrase={phrase} updatedAt={updatedAt} onRestore={onRestore} />
    </>
  );
}

function DeviceCard({ onMessage }) {
  const [appUpdate, setAppUpdate] = useState(null);
  useEffect(() => { newerApp().then(setAppUpdate, () => {}); }, []);
  async function run(action) {
    try {
      const text = await action();
      if (text) onMessage({ text });
    } catch (failure) {
      onMessage({ text: failure.message, error: true });
    }
  }
  return (
    <section className="side-card">
      <h2>This device</h2>
      <div className="card-actions">
        {inApp && (
          <button className="soft-button" type="button" onClick={() => run(async () => { await chooseTv(); })}>
            <Tv aria-hidden="true" /> Choose TV
          </button>
        )}
        {inApp && (
          <button className="soft-button" type="button" onClick={() => run(async () => { await pairHelper(); })}>
            <Play aria-hidden="true" /> Connect TV helper
          </button>
        )}
        <button className="soft-button" type="button"
          onClick={() => run(async () => {
            if (await updateNow()) return 'Updating…';
            const app = await newerApp();
            setAppUpdate(app);
            return app ? `Android app ${app} is ready. Tap Get app ${app}, then open the download to install it.` : 'You have the latest version.';
          })}>
          <RefreshCw aria-hidden="true" /> Check for updates
        </button>
        {appUpdate && (
          <a className="primary-button" href={apkUrl}><ArrowDownToLine aria-hidden="true" /> Get app {appUpdate}</a>
        )}
      </div>
    </section>
  );
}

// The TV helper's list of what played on the TV, newest first.
function WatchLog({ onMessage }) {
  const [entries, setEntries] = useState(null);
  const [loading, setLoading] = useState(false);

  async function load() {
    setLoading(true);
    try {
      setEntries(await getHistory());
    } catch (failure) {
      onMessage({ text: failure.message, error: true });
    } finally {
      setLoading(false);
    }
  }

  const day = time => new Date(time).toLocaleDateString(undefined, { weekday: 'long', month: 'short', day: 'numeric' });
  const days = [];
  for (const entry of entries ?? []) {
    const name = day(entry.start);
    if (days.at(-1)?.name !== name) days.push({ name, entries: [] });
    days.at(-1).entries.push(entry);
  }

  return (
    <section className="side-card" aria-labelledby="log-heading">
      <div className="card-heading">
        <h2 id="log-heading">Watch log</h2>
        <button className="soft-button" type="button" disabled={loading} onClick={load}>
          <History aria-hidden="true" /> {loading ? 'Loading…' : entries ? 'Refresh' : 'Show'}
        </button>
      </div>
      <p className="card-help">What played on the TV, kept by Toddler TV Helper on the TV.</p>
      {entries?.length === 0 && <p className="card-help">Nothing yet.</p>}
      {days.map(({ name, entries: list }) => (
        <div key={name} className="log-day">
          <h3>{name}</h3>
          <ul className="log-list">
            {list.map(entry => (
              <li key={`${entry.start}-${entry.title}`}>
                <time>{new Date(entry.start).toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' })}</time>
                <span><strong>{entry.title}</strong><small>{[entry.subtitle, appName(entry.app)].filter(Boolean).join(' · ')}</small></span>
                <small>{clock(entry.end - entry.start + 5000)}</small>
              </li>
            ))}
          </ul>
        </div>
      ))}
    </section>
  );
}

// Saved points in a title, grouped by title. The toddler taps them on the Now playing card.
function BookmarkList({ bookmarks, onChange }) {
  if (bookmarks.length === 0) return null;
  const titles = [];
  for (const mark of [...bookmarks].sort((a, b) => a.title.localeCompare(b.title) || a.ms - b.ms)) {
    const key = `${mark.app}|${mark.title}`;
    if (titles.at(-1)?.key !== key) titles.push({ key, app: mark.app, title: mark.title, marks: [] });
    titles.at(-1).marks.push(mark);
  }
  function rename(mark) {
    const label = prompt('Bookmark name', mark.label)?.trim();
    if (label) onChange(bookmarks.map(other => other === mark ? { ...mark, label: label.slice(0, 40) } : other));
  }
  return (
    <section className="side-card" aria-labelledby="bookmarks-heading">
      <h2 id="bookmarks-heading">Bookmarks</h2>
      {titles.map(({ key, app, title, marks }) => (
        <div key={key} className="log-day">
          <h3>{title} <small>{appName(app)}</small></h3>
          <ul className="log-list">
            {marks.map(mark => (
              <li key={mark.id}>
                <time>{clock(mark.ms)}</time>
                <span><strong>{mark.label}</strong></span>
                <button className="icon-button" type="button" aria-label={`Rename ${mark.label}`} onClick={() => rename(mark)}>
                  <Pencil aria-hidden="true" />
                </button>
                <button className="icon-button" type="button" aria-label={`Delete ${mark.label}`}
                  onClick={() => onChange(bookmarks.filter(other => other !== mark))}><Trash2 aria-hidden="true" /></button>
              </li>
            ))}
          </ul>
        </div>
      ))}
    </section>
  );
}

// Apps whose "Who's watching?" screen the helper cannot press by name: the remote presses OK there.
const PICKS_SELECTED = [PLEX_APP, YOUTUBE_APP];

// Who to choose when an app asks who is watching. The TV helper notes the names each app shows,
// in their order on the TV, so the parent picks from a list.
function ProfilesCard({ profiles, onChange }) {
  const [seen, setSeen] = useState({ apps: {} });
  const [note, setNote] = useState('');

  const look = () => getSeenProfiles()
    .then(answer => {
      setSeen(answer);
      setNote(answer.screen ? '' : 'Switch on the TV helper\'s screen reader so it can read the names.');
    })
    .catch(failure => setNote(failure.message));

  useEffect(() => {
    if (inApp) look();
  }, []);

  const choose = (app, name) => onChange({ ...profiles, [app]: name.replaceAll('|', '') });
  const apps = [...new Set([DISNEY_APP, ...Object.keys(seen.apps ?? {}), ...Object.keys(profiles)])]
    .filter(app => !PICKS_SELECTED.includes(app));

  const field = app => {
    const { names = [], selected = -1 } = seen.apps?.[app] ?? {};
    const chosen = profiles[app] ?? '';
    if (names.length === 0) {
      return (
        <label key={app}>{appName(app)}
          <input value={chosen} maxLength={60} placeholder="Whoever is selected"
            autoCapitalize="none" autoCorrect="off" spellCheck="false"
            onChange={event => choose(app, event.target.value)} />
        </label>
      );
    }
    const known = names.some(name => name.toLowerCase() === chosen.toLowerCase());
    return (
      <label key={app}>{appName(app)}
        <select value={known ? names.find(name => name.toLowerCase() === chosen.toLowerCase()) : chosen}
          onChange={event => choose(app, event.target.value)}>
          <option value="">Whoever is selected{selected >= 0 ? ` (${names[selected]} last time)` : ''}</option>
          {names.map((name, index) => <option key={name} value={name}>{index + 1}. {name}</option>)}
          {chosen && !known && <option value={chosen}>{chosen} (not seen on the TV)</option>}
        </select>
      </label>
    );
  };

  return (
    <section className="side-card" aria-labelledby="profiles-heading">
      <h2 id="profiles-heading">Profiles</h2>
      <p className="card-help">
        When an app asks who's watching, the TV helper picks this profile. The lists are in the order the TV shows
        them: open the app on the TV once, wait for "Who's watching?", then tap Refresh. (Plex and YouTube pick
        whoever is selected.)
      </p>
      {apps.map(field)}
      {inApp && (
        <button className="soft-button" type="button" onClick={look}><RefreshCw aria-hidden="true" /> Refresh from TV</button>
      )}
      {note && <p className="card-help">{note}</p>}
    </section>
  );
}

// A shortcut the parent finishes in the editor, from what the TV helper says is playing.
function shortcutFrom(now) {
  const link = [now.mediaUri, now.mediaId].find(value => value && isTvLink(value)) ?? '';
  const base = { id: crypto.randomUUID(), isNew: true, label: now.title.slice(0, 40), emoji: '', image: '', link, hidden: false };
  if (link) return { ...base, kind: parseYouTubeId(link) ? 'youtube' : 'link' };
  if (now.app === YOUTUBE_APP) {
    return { ...base, kind: 'youtube', hint: 'YouTube does not tell the TV which video this is. Find it on YouTube and paste its link.' };
  }
  if (now.app === PLEX_APP || now.app === 'org.xbmc.kodi') {
    return { ...base, kind: 'plex', hint: 'The TV does not say which Plex title this is. Open it at app.plex.tv and paste the address.' };
  }
  return { ...base, kind: 'link', hint: `${appName(now.app)} does not tell the TV which title this is. Paste its web address.` };
}

function App({ locked }) {
  const [items, setItems] = useState(() => readConfig().shortcuts);
  const [bookmarks, setBookmarks] = useState(() => readConfig().bookmarks);
  const [profiles, setProfiles] = useState(() => readConfig().profiles);
  const [phrase, setPhrase] = useState(getPassphrase);
  // Which saved copy the changes here started from, so a save cannot undo another phone's.
  const [basedOn, setBasedOn] = useState(() => readConfig().updatedAt ?? '');
  // The newer copy another phone saved meanwhile, until the parent chooses.
  const [conflict, setConflict] = useState(null);
  const [share, setShare] = useState(() => readShare(location.hash));
  const [dirty, setDirty] = useState(false);
  const changed = useRef(false);
  changed.current = dirty || Boolean(conflict);
  const [editing, setEditing] = useState(null);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState(null);

  useEffect(() => {
    if (!dirty) return;
    const warn = event => event.preventDefault();
    addEventListener('beforeunload', warn);
    return () => removeEventListener('beforeunload', warn);
  }, [dirty]);

  // Start from the newest copy, unless there are changes here already.
  useEffect(() => {
    if (!phrase) return;
    let stopped = false;
    loadConfig(phrase).then(latest => {
      if (!stopped && !changed.current && getPassphrase() === phrase && latest.updatedAt > (readConfig().updatedAt ?? '')) apply(latest);
    }).catch(failure => console.warn('Using the setup saved on this device:', failure));
    return () => { stopped = true; };
  }, []);

  // The Android app opens #share=… here, also while this page is already open.
  useEffect(() => {
    const read = () => setShare(previous => readShare(location.hash) ?? previous);
    addEventListener('hashchange', read);
    return () => removeEventListener('hashchange', read);
  }, []);

  useEffect(() => {
    // The editor would open on top of the PIN.
    if (!share || locked) return;
    setShare(null);
    history.replaceState(history.state, '', location.pathname);
    const found = shortcutFromShare(share);
    if (!found) {
      setMessage({ text: 'There was no link in that share that the TV can open.', error: true });
      return;
    }
    const existing = items.find(({ link }) => link === found.link);
    if (existing) setEditing({ ...existing, hint: existing.hidden ? 'You already have this one, hidden.' : 'You already have this one.' });
    else setEditing({
      ...found, id: crypto.randomUUID(), isNew: true, emoji: '', image: '', hidden: false,
      findName: !found.label, saves: !dirty
    });
  }, [share, locked]);

  useEffect(() => {
    if (!message || message.error) return;
    const timer = setTimeout(() => setMessage(null), 4000);
    return () => clearTimeout(timer);
  }, [message]);

  async function working(action) {
    setBusy(true);
    try {
      await action();
    } finally {
      setBusy(false);
    }
  }

  function remember(next) {
    setPassphrase(next);
    setPhrase(next);
  }

  function apply(config) {
    const stored = storeConfig(config);
    setItems(stored.shortcuts);
    setBookmarks(stored.bookmarks);
    setProfiles(stored.profiles);
    setBasedOn(stored.updatedAt ?? '');
    setConflict(null);
    setDirty(false);
  }

  const setup = () => ({ shortcuts: items, bookmarks, profiles });

  const load = next => working(async () => {
    const config = await loadConfig(next);
    // A second phone with its own list should not lose it by surprise.
    const own = dirty || (!phrase && readConfig().updatedAt);
    if (own && !confirm('Replace the shortcuts and bookmarks on this device with the saved setup?')) return;
    apply(config);
    remember(next);
    setMessage({ text: 'Setup loaded.' });
  });

  const create = next => working(async () => {
    apply(await saveConfig(next, setup(), ''));
    remember(next);
    setMessage({ text: 'Setup saved. Write your five words down.' });
  });

  const save = (config = setup(), from = basedOn) => working(async () => {
    if (phrase) {
      try {
        apply(await saveConfig(phrase, config, from));
      } catch (failure) {
        if (failure.status !== 409 || !failure.current) throw failure;
        setMessage(null);
        setConflict(failure.current);
        return;
      }
    } else apply({ ...config, updatedAt: new Date().toISOString() });
    setMessage({ text: phrase ? 'Saved. Other devices can take a minute to update.' : 'Saved on this device.' });
  });

  const report = promise => promise.catch(failure => setMessage({ text: failure.message, error: true }));

  function forget() {
    if (!confirm('Forget the passphrase on this device? Your shortcuts stay here, and the saved setup is kept.')) return;
    remember('');
  }

  function restore(copy) {
    if (dirty && !confirm('Replace your unsaved changes with this earlier version?')) return;
    setItems(copy.shortcuts);
    setBookmarks(copy.bookmarks ?? []);
    setProfiles(copy.profiles ?? {});
    setDirty(true);
    setMessage({ text: 'Earlier version restored. Tap Save to keep it.' });
  }

  function change(next) {
    setItems(next);
    setDirty(true);
    setMessage(null);
  }

  function changeBookmarks(next) {
    setBookmarks(next);
    setDirty(true);
    setMessage(null);
  }

  function changeProfiles(next) {
    setProfiles(next);
    setDirty(true);
  }

  function addBookmark({ app, title, ms }) {
    if (bookmarks.length >= MAX_BOOKMARKS) {
      setMessage({ text: `You can save up to ${MAX_BOOKMARKS} bookmarks.`, error: true });
      return;
    }
    const label = prompt(`Name this bookmark at ${clock(ms)}`, 'Favorite part')?.trim();
    if (!label) return;
    try {
      changeBookmarks([...bookmarks, normalizeBookmark({ id: crypto.randomUUID(), app, title, label: label.slice(0, 40), ms })]);
      setMessage({ text: 'Bookmark added. Tap Save to keep it.' });
    } catch (failure) {
      setMessage({ text: failure.message, error: true });
    }
  }

  const missing = missingDefaults(items);

  function addBuiltIn() {
    const added = missing.slice(0, MAX_SHORTCUTS - items.length);
    if (added.length === 0) {
      setMessage({ text: `The list is full at ${MAX_SHORTCUTS} shows.`, error: true });
      return;
    }
    change([...items, ...added]);
  }

  function move(index, step) {
    const next = [...items];
    [next[index], next[index + step]] = [next[index + step], next[index]];
    change(next);
  }

  function keep(shortcut) {
    const exists = items.some(({ id }) => id === shortcut.id);
    const next = exists ? items.map(item => item.id === shortcut.id ? shortcut : item) : [...items, shortcut];
    change(next);
    setEditing(null);
    // A shared link is saved at once: the parent is about to go back to the other app.
    if (editing.saves && !dirty) void report(save({ ...setup(), shortcuts: next }));
  }

  return (
    <>
      <main className="page parents-page">
        <section className="side-card" aria-labelledby="sync-heading">
          <h2 id="sync-heading">{phrase ? 'Shared setup' : 'Load or share a setup'}</h2>
          {phrase
            ? <ConnectedCard phrase={phrase} updatedAt={basedOn} busy={busy} onRestore={restore} onSave={() => report(save())} onForget={forget}
              onLoad={() => report(load(phrase))} />
            : <ConnectForm busy={busy} onLoad={load} onCreate={create} />}
        </section>

        {inApp && (
          <NowPlaying active bookmarks={bookmarks} onBookmark={addBookmark} onShortcut={now => setEditing(shortcutFrom(now))} />
        )}

        {inApp && <TimerCard onMessage={setMessage} />}

        <div className="admin-heading">
          <h1>Shows</h1>
          <button className="primary-button" type="button" onClick={() => setEditing({
            id: crypto.randomUUID(), isNew: true, label: '', emoji: '', image: '',
            link: '', hidden: false
          })}><Plus aria-hidden="true" /> Add</button>
        </div>
        {missing.length > 0 && (
          <button className="soft-button" type="button" onClick={addBuiltIn}>
            <Plus aria-hidden="true" /> Add built-in shows ({missing.length})
          </button>
        )}
        {items.length === 0 && <p className="empty">No shortcuts yet.</p>}
        <ul className="admin-list">
          {items.map((item, index) => (
            <li key={item.id} className="side-card" data-hidden={item.hidden}>
              <ShortcutPicture shortcut={item} />
              <strong>{item.label}{item.hidden && <small>Hidden</small>}</strong>
              <div className="row-actions">
                <button className="icon-button" type="button" disabled={index === 0}
                  aria-label={`Move ${item.label} up`} onClick={() => move(index, -1)}><ArrowUp aria-hidden="true" /></button>
                <button className="icon-button" type="button" disabled={index === items.length - 1}
                  aria-label={`Move ${item.label} down`} onClick={() => move(index, 1)}><ArrowDown aria-hidden="true" /></button>
                <button className="icon-button" type="button" aria-label={`${item.hidden ? 'Show' : 'Hide'} ${item.label}`}
                  onClick={() => change(items.map(other => other === item ? { ...item, hidden: !item.hidden } : other))}>
                  {item.hidden ? <EyeOff aria-hidden="true" /> : <Eye aria-hidden="true" />}
                </button>
                <button className="icon-button" type="button" aria-label={`Edit ${item.label}`}
                  onClick={() => setEditing(item)}><Pencil aria-hidden="true" /></button>
                <button className="icon-button" type="button" aria-label={`Delete ${item.label}`}
                  onClick={() => change(items.filter(other => other !== item))}><Trash2 aria-hidden="true" /></button>
              </div>
            </li>
          ))}
        </ul>

        <BookmarkList bookmarks={bookmarks} onChange={changeBookmarks} />
        <ProfilesCard profiles={profiles} onChange={changeProfiles} />
        {inApp && <WatchLog onMessage={setMessage} />}
        <PinCard onMessage={setMessage} />
        <DeviceCard onMessage={setMessage} />
      </main>
      {conflict ? (
        <div className="save-bar" role="alert">
          <p>Another phone saved changes after you loaded this setup. Keep which one?</p>
          <div className="conflict-actions">
            <button className="primary-button" type="button" disabled={busy}
              onClick={() => report(save(setup(), conflict.updatedAt))}>Mine</button>
            <button className="soft-button" type="button" disabled={busy} onClick={() => {
              apply(conflict);
              setMessage({ text: 'Loaded the other phone\'s version.' });
            }}>The other phone's</button>
          </div>
        </div>
      ) : (dirty || message) && (
        <div className="save-bar">
          <p role="status" data-error={Boolean(message?.error)}>{message?.text ?? 'You have unsaved changes.'}</p>
          {dirty && <button className="primary-button" type="button" disabled={busy} onClick={() => report(save())}>
            {busy ? 'Saving…' : 'Save'}
          </button>}
        </div>
      )}
      <BottomNav page="parents" />
      {editing && <Editor key={editing.id} shortcut={editing} onSave={keep} onClose={() => setEditing(null)} />}
    </>
  );
}

// Locking again keeps the page underneath, so unsaved changes are not lost.
function Parents() {
  const [locked, unlock] = useLock();
  const opened = useRef(false);
  opened.current ||= !locked;
  return (
    <>
      {opened.current && <App locked={locked} />}
      {locked && <PinLock onOpen={unlock} />}
    </>
  );
}

keepPages();
createRoot(document.getElementById('app')).render(<Parents />);
