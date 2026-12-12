# Toddler TV Remote (Troku)

A toddler-friendly remote for Google TV: big pictures for approved shows, a simple remote behind a
tap, and a parent page behind a press-and-hold.

The Roku version of this project is on the `master` branch (tag `roku-final`).

## How it fits together

- **Remote** (`src/remote/`): the page the kids use. Tap **Remote** in the bottom bar (or swipe up
  on it) for the TV buttons.
- **Parents** (`src/admin/`, served at `/admin`; hold **Parents**): edit the shows, share them with
  a passphrase and choose the TV.
- **Backend** (`worker/`): a Cloudflare Worker that serves both pages and keeps saved setups in
  Workers KV. TV commands never go through it.
- **Android app** (`android/`): shows the hosted pages and talks to the TV over Wi-Fi using the
  Android TV Remote protocol (the one the Google TV phone app uses).

Buttons and shows work only in the Android app. A web page cannot open the certificate-based
connection the TV needs, so in a desktop browser you can edit shows but not control the TV.

Each shortcut is a web link, such as a YouTube video or a Disney+ title. The TV opens it with
whichever app claims it, so that app has to be installed and signed in.

## Develop

Needs Node.js 22 or newer.

```bash
npm ci
npm run dev        # pages with hot reload
npm run dev:api    # also run this to work on saved setups
npm test
```

## Deploy

```bash
npx wrangler login
npm run deploy
```

This publishes the `troku-tv` Worker, with its own saved setups. The Roku remote stays on `troku`.

## Build and release the Android app

The app loads the hosted pages from `tvRemoteOrigin` in `android/gradle.properties`, so page changes
reach it on deploy. Rebuild it only for native changes.

```bash
cd android
./gradlew assembleRelease testDebugUnitTest
apksigner sign --ks ~/.android/debug.keystore --ks-pass pass:android --out toddler-tv-remote.apk app/build/outputs/apk/release/app-release-unsigned.apk
```

Attach `toddler-tv-remote.apk` to a new GitHub Release. The page's **Android app** button downloads
it from the latest release of `ANDROID_RELEASE_REPO` (in `.env`). Raise `versionCode` for each
release. Every release must be signed with the same key, or phones cannot update in place.

## Pair with a TV

Put the phone on the same Wi-Fi as the TV, hold **Parents**, tap **Choose TV**, pick the TV and type
the six-character code it shows.

To check the protocol code against a real TV from a computer, see `talksToARealTv` in
`android/app/src/test/`.
