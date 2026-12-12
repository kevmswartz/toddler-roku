# CLAUDE.md

Toddler-friendly Google TV remote. See `README.md` for layout, commands, deploying and pairing.

- `shared/` is used by both the pages and the Worker: change shortcut rules there.
- Saved setups made by the Roku version (`appId`/`contentId`) are converted to links when loaded
  (`linkFromRoku` in `shared/shortcuts.js`).
- The page talks to the Android app through `window.TvBridge` (`src/tvClient.js` and
  `TvBridge.kt`). Keep the key names in the two in step.
- `TvProtocol.kt` has no Android imports, so JVM unit tests can run it against a real TV.
- The protocol cannot report playback position and does not reliably report the app on screen.
- `troku` names (Worker, localStorage keys, brand) are kept so the hosted address and saved data
  carry over.
