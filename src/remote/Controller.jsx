import React from 'react';
import {
  ChevronDown, ChevronLeft, ChevronRight, ChevronUp, FastForward, Home, Info,
  Play, Power, Rewind, RotateCcw, Undo2, Volume1, Volume2, VolumeX
} from 'lucide-react';

function Key({ code, label, icon: Icon, tone = '', visibleLabel, send, activeKey }) {
  return (
    <button
      className={`remote-key ${tone}`}
      type="button"
      aria-label={label}
      title={label}
      data-sending={activeKey === code}
      onClick={() => send(code, label)}
    >
      {Icon && <Icon aria-hidden="true" />}
      {visibleLabel && <span>{visibleLabel}</span>}
    </button>
  );
}

export function Controller({ send, activeKey }) {
  const key = (code, label, icon, tone, visibleLabel) => (
    <Key {...{ code, label, icon, tone, visibleLabel, send, activeKey }} />
  );

  return (
    <section className="controller" aria-label="Roku buttons">
      <div className="navigation-keys">
        {key('Back', 'Back', Undo2, 'key-labeled', 'Back')}
        {key('PowerOff', 'Power off', Power, 'key-power')}
        {key('Home', 'Home', Home, 'key-labeled', 'Home')}
      </div>

      <div className="direction-pad" role="group" aria-label="Directional controls">
        {key('Up', 'Up', ChevronUp, 'key-up')}
        {key('Left', 'Left', ChevronLeft, 'key-left')}
        {key('Select', 'OK', null, 'key-ok', 'OK')}
        {key('Right', 'Right', ChevronRight, 'key-right')}
        {key('Down', 'Down', ChevronDown, 'key-down')}
      </div>

      <div className="media-keys" role="group" aria-label="Playback controls">
        {key('Rev', 'Rewind', Rewind)}
        {key('Play', 'Play or pause', Play, 'key-play')}
        {key('Fwd', 'Fast forward', FastForward)}
      </div>

      <div className="secondary-keys">
        <div className="aux-keys" role="group" aria-label="More controls">
          {key('InstantReplay', 'Replay', RotateCcw)}
          {key('Info', 'Options', Info)}
        </div>
        <div className="volume-keys" role="group" aria-label="Volume controls">
          {key('VolumeDown', 'Volume down', Volume1)}
          {key('VolumeMute', 'Mute or unmute', VolumeX)}
          {key('VolumeUp', 'Volume up', Volume2)}
        </div>
      </div>
    </section>
  );
}
