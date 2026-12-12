import React, { useState } from 'react';
import { shortcutImage } from '../shared/shortcuts.js';

// Falls back to the emoji when there is no picture or it fails to load.
export function ShortcutPicture({ shortcut }) {
  const src = shortcutImage(shortcut);
  const [failed, setFailed] = useState('');
  return (
    <span className="shortcut-picture" aria-hidden="true">
      {src && failed !== src
        ? <img src={src} alt="" loading="lazy" draggable="false" referrerPolicy="no-referrer" onError={() => setFailed(src)} />
        : <span>{shortcut.emoji || '📺'}</span>}
    </span>
  );
}
