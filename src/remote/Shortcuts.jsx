import React from 'react';
import { launchPath } from '../../shared/shortcuts.js';
import { ShortcutPicture } from '../ShortcutPicture.jsx';

export function Shortcuts({ shortcuts, launch, launching }) {
  const shown = shortcuts.filter(({ hidden }) => !hidden);
  if (shown.length === 0) return <p className="empty">No shows yet. Hold Parents to add some.</p>;
  return (
    <div className="shortcut-grid">
      {shown.map(shortcut => (
        <button
          key={shortcut.id}
          className="shortcut"
          type="button"
          data-sending={launching === shortcut.id}
          onClick={() => launch(shortcut.id, shortcut.label, launchPath(shortcut))}
        >
          <ShortcutPicture shortcut={shortcut} />
          <span className="shortcut-label">{shortcut.label}</span>
        </button>
      ))}
    </div>
  );
}
