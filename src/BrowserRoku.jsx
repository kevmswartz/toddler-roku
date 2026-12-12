import React, { useState } from 'react';
import { Tv } from 'lucide-react';

// Connects a desktop browser straight to the Roku.
export function BrowserRoku({ problem = '', onConnected }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(problem);

  async function connect(event) {
    event.preventDefault();
    const ip = new FormData(event.currentTarget).get('ip');
    setBusy(true);
    setError('');
    try {
      await window.rokuClient.connectBrowser(ip);
      onConnected();
    } catch (failure) {
      setError(failure.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className="browser-roku" onSubmit={connect}>
      <label>Roku address
        <input name="ip" defaultValue={window.rokuClient.getBrowserIp()} placeholder="192.168.1.100"
          inputMode="decimal" autoComplete="off" required />
        <small>On the Roku: Settings → Network → About.</small>
      </label>
      {busy && <p className="form-hint" role="status">If Chrome asks about your local network, choose Allow.</p>}
      {error && <p className="form-error" role="alert">{error}</p>}
      <button className="primary-button" disabled={busy}><Tv aria-hidden="true" /> {busy ? 'Connecting…' : 'Connect'}</button>
    </form>
  );
}
