import React, { useRef, useState } from 'react';
import { Gamepad2, Shapes, UsersRound } from 'lucide-react';

const HOLD_MS = 1200;

// Parents must hold the button, so a toddler's tap doesn't open the settings.
function ParentsButton({ current, onTap }) {
  const timer = useRef(0);
  const [holding, setHolding] = useState(false);

  function stop() {
    clearTimeout(timer.current);
    setHolding(false);
  }

  function start() {
    stop();
    setHolding(true);
    timer.current = setTimeout(() => {
      setHolding(false);
      location.assign('/admin');
    }, HOLD_MS);
  }

  return (
    <button type="button" aria-current={current ? 'page' : undefined} data-holding={holding}
      aria-label={current ? 'Parents' : 'Parents, press and hold'}
      onPointerDown={current ? undefined : start} onPointerUp={stop} onPointerLeave={stop} onPointerCancel={stop}
      onContextMenu={event => event.preventDefault()}
      onClick={event => {
        if (current) return;
        // Keyboards and screen readers click without a pointer.
        if (event.detail === 0) location.assign('/admin');
        else onTap();
      }}>
      <UsersRound aria-hidden="true" /><span>Parents</span>
    </button>
  );
}

export function BottomNav({ page, onRemote, onParentsTap }) {
  const home = page === 'home';
  return (
    <nav className="bottom-nav" aria-label="Main">
      <a href="/" aria-current={home ? 'page' : undefined}
        onClick={home ? event => { event.preventDefault(); scrollTo({ top: 0, behavior: 'smooth' }); } : undefined}>
        <Shapes aria-hidden="true" /><span>Shows</span>
      </a>
      <a href="/#remote" className="nav-remote"
        onClick={home ? event => { event.preventDefault(); onRemote(); } : undefined}>
        <span className="nav-bubble"><Gamepad2 aria-hidden="true" /></span><span>Remote</span>
      </a>
      <ParentsButton current={page === 'parents'} onTap={onParentsTap} />
    </nav>
  );
}
