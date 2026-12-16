import React, { useEffect, useRef, useState } from 'react';
import { LockKeyhole, LockKeyholeOpen } from 'lucide-react';
import { normalizePassphrase } from '../../shared/passphrase.js';
import { getPassphrase } from '../config.js';

const PIN_KEY = 'troku_pin';
const PIN = /^\d{4}$/;
// Long enough to copy a link from another app without being asked again.
const AWAY_MS = 60000;

// Kept as it is: four digits could be guessed from a hash just as fast. It stops a child, not a thief.
const getPin = () => localStorage.getItem(PIN_KEY) ?? '';
const digits = event => event.target.value.replace(/\D/g, '').slice(0, 4);

/** Whether the Parents page is locked: at first when there is a PIN, and again after a minute away. */
export function useLock() {
  const [locked, setLocked] = useState(() => Boolean(getPin()));

  useEffect(() => {
    let leftAt = 0;
    const lock = () => { if (getPin()) setLocked(true); };
    function away() {
      if (document.hidden) leftAt = Date.now();
      else if (leftAt && Date.now() - leftAt >= AWAY_MS) lock();
    }
    // The Back button can bring back the page as it was left.
    const restored = event => { if (event.persisted) lock(); };
    document.addEventListener('visibilitychange', away);
    addEventListener('pageshow', restored);
    return () => {
      document.removeEventListener('visibilitychange', away);
      removeEventListener('pageshow', restored);
    };
  }, []);

  return [locked, () => setLocked(false)];
}

/** Covers the page until someone types the PIN. */
export function PinLock({ onOpen }) {
  const dialog = useRef(null);
  const [value, setValue] = useState('');
  const [error, setError] = useState('');
  const [forgot, setForgot] = useState(false);
  const phrase = getPassphrase();

  useEffect(() => { dialog.current.showModal(); }, []);

  function type(event) {
    const next = digits(event);
    setError('');
    if (next.length < 4) return setValue(next);
    if (next === getPin()) return onOpen();
    setValue('');
    setError('That is not the PIN.');
  }

  function useWords(event) {
    event.preventDefault();
    if (normalizePassphrase(new FormData(event.target).get('words')) !== phrase) {
      setError('Those are not the five words of this setup.');
      return;
    }
    localStorage.removeItem(PIN_KEY);
    onOpen();
  }

  return (
    // closedby keeps Escape from closing it. An older browser ignores that, so open it again.
    <dialog ref={dialog} className="pin-lock" closedby="none" aria-labelledby="pin-heading"
      onCancel={event => event.preventDefault()} onClose={() => dialog.current?.showModal()}>
      <LockKeyhole aria-hidden="true" />
      <h1 id="pin-heading">Parents only</h1>
      {!forgot && (
        <label>PIN
          <input className="pin-input" value={value} onChange={type} inputMode="numeric" autoComplete="off" autoFocus />
        </label>
      )}
      {forgot && phrase && (
        <form onSubmit={useWords}>
          <label>Your five words
            <input name="words" autoCapitalize="none" autoCorrect="off" autoComplete="off" spellCheck="false" required autoFocus />
          </label>
          <button className="primary-button">Remove PIN</button>
        </form>
      )}
      {forgot && !phrase && (
        <p className="card-help">
          Without a shared setup, the only way in is to clear this app's storage in the phone's settings.
          That also removes the shows saved here, and you choose the TV again.
        </p>
      )}
      {error && <p className="form-error" role="alert">{error}</p>}
      {!forgot && <button className="text-button" type="button" onClick={() => { setForgot(true); setError(''); }}>Forgot the PIN?</button>}
      <a className="text-button" href="/">Back to shows</a>
    </dialog>
  );
}

/** Sets or removes the PIN. */
export function PinCard({ onMessage }) {
  const [pin, setPin] = useState(getPin);
  const [value, setValue] = useState('');

  function save(event) {
    event.preventDefault();
    if (!PIN.test(value)) return;
    localStorage.setItem(PIN_KEY, value);
    setPin(value);
    setValue('');
    onMessage({ text: 'PIN set on this phone.' });
  }

  function remove() {
    localStorage.removeItem(PIN_KEY);
    setPin('');
    onMessage({ text: 'PIN removed.' });
  }

  return (
    <section className="side-card" aria-labelledby="pin-card-heading">
      <h2 id="pin-card-heading">Parent PIN</h2>
      {pin ? (
        <>
          <p className="card-help">This page asks for your PIN on this phone.</p>
          <div className="card-actions">
            <button className="soft-button" type="button" onClick={remove}><LockKeyholeOpen aria-hidden="true" /> Remove PIN</button>
          </div>
        </>
      ) : (
        <form onSubmit={save}>
          <p className="card-help">For when holding Parents no longer stops your kid. Each phone has its own.</p>
          <label>Four digits
            <input value={value} onChange={event => setValue(digits(event))} inputMode="numeric" pattern="\d{4}"
              title="Four digits" autoComplete="off" required />
          </label>
          <div className="card-actions">
            <button className="primary-button"><LockKeyhole aria-hidden="true" /> Set PIN</button>
          </div>
        </form>
      )}
    </section>
  );
}
