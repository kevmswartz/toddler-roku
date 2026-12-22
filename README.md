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

While the TV opens a show, the remote covers the list with its picture and "Starting". It closes when
the TV helper reports the show playing. If the helper cannot confirm that in time, it offers
**Try again**. Without the helper, or for links it cannot judge, it just closes
(`src/remote/starting.js`).

The remote also works without internet, as long as the phone and TV share the Wi-Fi. After one visit
online, a service worker (`src/sw.js`, filled in by `vite.config.mjs`) keeps both pages and the shows'
pictures on the phone. Saving a shared setup still needs internet, and so do shows that stream. When
the Wi-Fi has no internet, Android moves apps to mobile data, so the app ties its TV connections to
the Wi-Fi (`HomeWifi.kt`).

**Parent PIN** on the Parents page makes it ask for four digits when it opens, and again after a
minute away. Each phone has its own. The five words of a shared setup remove a forgotten one.

Each save says which copy it started from. If another phone has saved since, the Worker refuses and
the Parents page asks which to keep. The last five replaced copies are under **Earlier versions**.

Sharing a link to **Add to Toddler TV** from another Android app, such as YouTube, opens the Parents
page with a new shortcut filled in (`#share=…`, read by `src/share.js`).

Each shortcut is a web link, such as a YouTube video or a Disney+ title. The TV opens it with
whichever app claims it, so that app has to be installed and signed in.
If the TV says it is off, a shortcut turns it on first (Power, and only then, so it never turns a
TV off) and waits for it to wake. A TV that is on gets Wake Up, which closes the screensaver (a show
opened behind it plays with only its sound) and does nothing else.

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

## TV helper (what's playing, seek bar, start times)

The remote protocol can't say what is playing or move playback, so a second small app,
**Toddler TV Helper** (`android/tvhelper/`), runs on the TV itself. It reads the TV's media sessions
and answers the phone app on port 6480. Every request is signed with a code the TV shows, so
nothing else on the Wi-Fi can use it.

Build it the same way as the phone app:

```bash
cd android
./gradlew :tvhelper:assembleRelease :tvhelper:testDebugUnitTest
apksigner sign --ks ~/.android/debug.keystore --ks-pass pass:android --out toddler-tv-helper.apk tvhelper/build/outputs/apk/release/tvhelper-release-unsigned.apk
```

Set it up once:

1. On the TV, turn on Developer options and network debugging (Settings > System > About, press
   Android TV OS build seven times, then Developer options).
2. From the computer: `adb connect <tv-ip>`, then `adb install toddler-tv-helper.apk`.
3. Give it media access (Google TV has no screen for this):
   `adb shell cmd notification allow_listener com.eli.toddlertv.helper/com.eli.toddlertv.helper.MediaWatcher`
4. Switch on its screen reader, which lets it choose a profile on "Who's watching?", close pop-ups,
   answer "Are you still watching?" and open apps by name:
   `adb shell settings put secure enabled_accessibility_services com.eli.toddlertv.helper/com.eli.toddlertv.helper.ScreenWatcher`
   then `adb shell settings put secure accessibility_enabled 1`.
5. Open **Toddler TV Helper** on the TV. It says Ready and shows a code.
6. On the phone, hold **Parents**, tap **Connect TV helper** and type the code.

The helper also sends cover art for the Now playing card (on the main screen, the remote and the
Parents page) and keeps a watch log on the TV, which the Parents page shows. Parents can bookmark a
point in what is playing; the bookmark shows on the card while that title plays and jumps there when
tapped, in apps that allow seeking (YouTube, Disney+ and Kodi do, the Plex app does not). Bookmarks and the
profile to choose in each app are saved with the shortcuts. Shortcut links of the form
`app:<package>` open an app by name, through the helper.

Whenever an app shows "Who's watching?", the helper's screen reader notes the profile names in their
order on the TV (top row first, left to right) and which one was selected. The Parents page offers
them as a drop-down per app, so the parent chooses a name instead of typing it. Apps that draw
their own screen (YouTube, Kodi) show the screen reader nothing, and Plex ignores its presses, so
those keep picking whoever is selected.

Google TV can put its own "Choose a profile" screen over a show a moment after the TV wakes. For half a
minute after something is opened, the screen reader watches for that and opens the show again on top
(`ProfileChooser.kt`). This needs helper 1.5.0.

**Timer on the TV** on the Parents page counts down in the corner of the TV, over the video, and can
pause it at the end. If the app ignores the pause (Plex does), the TV goes to its home screen. The
helper draws it as an accessibility overlay, so it needs the screen reader (step 4) and helper 1.4.0.

The remote then shows the title, play or pause, and a seek bar when an app allows seeking. A
shortcut's **Start at** time works for any app that publishes a seekable media session. Plex opens
the title's page and does not play by itself, and it ignores seeking from the helper. So for Plex
links the phone presses OK (it picks the profile on the profile picker, plays a new title and resumes
a part-watched one) until the helper reports Plex playing, at most three times. If Plex resumed part
way, the phone presses Back, then Right and OK: the restart button beside Resume. In the Plex app,
titles always start from the beginning.

### Plex through Kodi

With [Kodi](https://kodi.tv) and the PlexKodiConnect add-on on the TV, the helper plays Plex
shortcuts in Kodi instead, using the item number in the shortcut's Plex link. Kodi starts a title by
name, reports where it is, and jumps when asked, so Plex shortcuts get a Start at time and bookmarks
work. A show plays on from the episode after the last one watched, and the helper starts each next one when the last ends (up to 50; a Kodi playlist of PlexKodiConnect
episodes crashes Kodi). Stopping an episode early, or playing something else, ends the run. PlexKodiConnect
drops play requests sent while it is starting, so the helper waits for its `plex_authenticated` flag. Without
Kodi (or with an older helper) the phone falls back to the Plex app.

After the TV has slept, that flag is still set, but PlexKodiConnect waits ten seconds after Kodi wakes,
marks the server offline and checks it again. A title asked for before that is over fails with "Playback
failed". So after a sleep the helper waits for Kodi to say it woke and for those seconds to pass, which
makes the first Plex title take about 20 seconds. It then checks that the title plays, and if not,
closes the message and asks again, up to three times (`KodiStart.kt`). It never asks while Kodi is still
working on a request, because a second one crashes Kodi.

The helper talks to Kodi on its JSON-RPC port 9090, which only answers apps on the TV itself and
needs no password (Kodi's "Allow remote control from applications on this system", on by default).
PlexKodiConnect jumps to where Plex last left a title; the helper asks it not to (`resume=0` in its
play address) and jumps back if it does anyway. To set up Kodi:

1. Install Kodi from the TV's app store.
2. In Kodi, turn on Settings > System > Add-ons > Unknown sources.
3. In Settings > File manager > Add source, add `https://croneter.github.io/pkc-source/`.
4. In Add-ons > Install from zip file, choose that source and the `Kodi-Omega.STABLE` zip (for Kodi 21).
5. In Add-ons > Install from repository > PlexKodiConnect, install PlexKodiConnect, restart Kodi and
   sign in at plex.tv/link. It then copies the Plex library into Kodi.

Disney+ opened from closed asks "Who's watching?". The helper's screen reader chooses the profile
chosen on the Parents page, or the one already selected, and closes pop-ups such as film adverts
(which open with Watch Trailer selected). For a title's link, the phone presses OK as a backup, as
for YouTube, but waits while the helper's own press takes effect. Disney+ resumes a part-watched
title where it was left, so the helper moves a title's link back to the beginning (or to its Start at
time) once it plays. Disney+ can jump to where it was left a few seconds after it starts, so for
the first half minute the phone also checks and moves it back again, unless someone on that phone moves
it first, such as with a bookmark. The presses and waits for each app are in `TitleStarter.kt`.

The Plex app answers the screen reader's presses but ignores them, so it gets remote presses only. YouTube
draws its own screen, which the screen reader cannot see.

YouTube opened from closed shows its account picker with the last account chosen, and plays the video
once it is picked. So for YouTube links the phone presses OK the same way, until the helper reports
YouTube playing; when YouTube was already open, the video plays at once and nothing is pressed.

## Pair with a TV

Put the phone on the same Wi-Fi as the TV, hold **Parents**, tap **Choose TV**, pick the TV and type
the six-character code it shows. Each phone pairs on its own, and several can use the TV at once.

If the TV gets a new address, the app searches the Wi-Fi for the TV with the same certificate and
carries on (`TvFinder.kt`).

The TV keeps one pairing per certificate name. Before app 2.4.0 every phone's certificate was named
"Toddler Remote", so pairing one phone made the TV forget another. Now a phone the TV does not know
gets a certificate with a name of its own before it pairs; a phone that still works keeps its pairing.

To check the protocol code against a real TV from a computer, see `talksToARealTv` in
`android/app/src/test/`.
