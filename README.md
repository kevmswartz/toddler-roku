# Toddler Phone Control

> A family-friendly Roku remote control with curated kid-mode, built on Tauri 2 for desktop and Android.

Toddler Phone Control lets caregivers create a safe TV experience for preschoolers. Kids get bright, simple buttons for approved content, while advanced settings stay locked behind a PIN. Run it on an old phone, tablet, or PC—no cloud required.

[![Built with Tauri](https://img.shields.io/badge/Tauri-2.0-blue)](https://tauri.app/)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](https://opensource.org/licenses/MIT)

## Hosted remote for Android

The standalone project in `android/` loads this UI from a stable HTTPS origin
and sends Roku button presses and playback-status requests over local Wi-Fi.
The Android bridge supports the remote keys, playback status and shortcuts.

- **Remote** (`src/remote/`): the page the kids use. Tap **Remote** in the bottom bar
  (or swipe up on it) for the Roku buttons.
- **Parents** (`src/admin/`, served at `/admin`; hold **Parents** in the bottom bar): edit the
  shows and load or save them with a passphrase.
- **Backend** (`worker/`): a Cloudflare Worker that serves both pages and keeps
  saved setups in Workers KV. Roku commands never go through it.

Each passphrase (at least five words, stored in the browser's local storage) has its own setup.
Anyone who knows the words can load and change it. Only a hash of the passphrase reaches KV.

In a desktop Chrome or Edge tab, the hosted page sends commands straight to the Roku. Enter the
Roku's address under **Parents → This device** and allow local network access when asked. The
browser can't read the Roku's replies, so playback status and the seek bar need the Android app.

Open copies of the app compare their build with `/version.json` and reload after a deploy.

### Develop and deploy the UI

The hosted remote uses React and Vite. Open **Parents → Classic
controls** for favorites, the content editor and parental settings.

1. Run `npm ci` with Node.js 22 or newer.
2. Set `ROKU_IP=192.168.1.100` in `.env.local` using your Roku's IPv4 address.
   Run `npm run dev` and open the localhost URL shown by Vite.
3. To work on saved setups locally, run `npm run dev:api` alongside `npm run dev`. Vite
   forwards `/api` to it.
4. Sign in with `npx wrangler login`, then run `npm run deploy`. Keep the same HTTPS origin for
   future deployments, because the Android app is built for it.
5. Build the APK with that origin and attach it to a GitHub Release as
   `toddler-roku-remote.apk`. Set `ROKU_ANDROID_RELEASE_REPO=kevmswartz/Troku` when
   building the site to show an **Android app** download button.

### Build and test on a Samsung phone

Open `android/` in Android Studio. Use JDK 17 or later and install Android SDK
36. Set `rokuRemoteOrigin` in `android/gradle.properties` to your deployed HTTPS
origin, or pass it on the command line from `android/` as shown below.

```powershell
.\gradlew.bat assembleDebug "-ProkuRemoteOrigin=https://remote.example.com"
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

1. Connect the phone and Roku to the same Wi-Fi. On the Roku, set **Settings →
   System → Advanced system settings → Control by mobile apps** to **Enabled**.
2. Open **Toddler Roku Remote**, tap **Scan**, then choose a Roku.
   To switch later, hold **Parents** and tap **Choose Roku**. You can also enter the address shown
   under **Settings → Network → About** on the Roku.
3. Tap **Home** and confirm the Roku shows its home screen. Start a video, then
   open **Remote** to check the playback status.

The project targets Android SDK 36. When moving to SDK 37 or newer, declare and
request [Android's local network permission](https://developer.android.com/privacy-and-security/local-network-permission)
before sending Roku requests. UI deploys reach the app by themselves.
Rebuild the APK for changes to the native bridge or HTTPS origin.

---

## ✨ Features

### For Kids
- **Bright, Simple Interface** - Large emoji buttons designed for toddlers
- **Curated Content** - Only shows approved apps and channels
- **Magic Time** - Built-in timer with celebration animations
- **Text-to-Speech** - Fun voice messages and encouragement
- **Celebration Animations** - Fireworks and confetti for positive reinforcement

### For Parents
- **PIN-Protected Settings** - Advanced controls locked behind PIN (default: `1234`)
- **Macro System** - Create bedtime routines that chain actions together
- **Local Network Only** - No internet required, no privacy concerns
- **Multi-Platform** - Desktop (Windows/macOS/Linux) and Android
- **Smart Home Integration** - Control Govee lights alongside TV
- **Remote Updates** - Optional cloud config for updates without rebuilding

### Technical Features
- **Full Roku Control** - Complete Roku External Control Protocol (ECP) support
- **Native Bridges** - Bypass browser CORS with Rust backend
- **Offline First** - Works without internet, bundled defaults always available
- **Zero Telemetry** - Completely private, no tracking or analytics

---

## 🚀 Quick Start

### Prerequisites

**Required:**
- [Node.js 18+](https://nodejs.org/)
- [Rust](https://rustup.rs/) (via rustup)
- npm (included with Node.js)

**For Android builds:**
- [Android Studio](https://developer.android.com/studio) with SDK/NDK
- Java 17+

### Installation

```bash
# Clone the repository
git clone https://github.com/kevmswartz/toddler-phone-control.git
cd toddler-phone-control

# Install dependencies
npm install

# Build the bundled Tauri frontend
npm run build:classic

# Run in development mode
npm run tauri:dev
```

### First Launch Setup

1. App opens with bundled default content
2. Click the ⚙️ gear icon (top right) and **hold for 2 seconds**
3. Enter PIN: `1234`
4. Navigate to "Connection" section
5. Enter your Roku's IP address
   - Find it: Roku Settings → Network → About
6. Click "Save" and start controlling your Roku!

---

## 📱 Platforms

### Desktop
Build native executables for Windows, macOS, and Linux:

```bash
npm run tauri:build
```

**Output locations:**
- Windows: `src-tauri/target/release/roku-control.exe`
- macOS: `src-tauri/target/release/bundle/macos/roku-control.app`
- Linux: `src-tauri/target/release/bundle/appimage/roku-control.AppImage`

### Android

#### First-time Android Setup (Windows)
```bash
./scripts/setup-android-env.ps1
```

#### Build APK
```bash
# Development (unsigned)
npm run android:build

# Production (signed - requires keystore)
./scripts/build-release-artifacts.ps1
```

**Output:** `src-tauri/gen/android/app/build/outputs/apk/`

---

## 🏗️ Architecture

### Hybrid Tauri Application

```
┌─────────────────────────────────────┐
│   Frontend (WebView)                │
│   • Vanilla JavaScript (app.js)    │
│   • HTML + Tailwind CSS             │
│   • Canvas Confetti animations      │
└──────────────┬──────────────────────┘
               │ Tauri Bridge
               │ window.__TAURI__.invoke()
┌──────────────▼──────────────────────┐
│   Backend (Rust)                    │
│   • Roku HTTP Bridge (reqwest)     │
│   • Govee UDP Bridge (LAN)         │
│   • Roomsense BLE Bridge            │
└─────────────────────────────────────┘
```

### Project Structure

```
toddler-phone-control/
├── app.js                         # Frontend logic (206KB)
├── index.html                     # Main UI
├── styles/
│   └── tailwind.css              # Tailwind source
├── public/
│   ├── config/
│   │   ├── button-types.json     # Handler documentation
│   │   └── toddler/
│   │       ├── default.json      # Bundled kid buttons
│   │       └── custom.json       # Local override (gitignored)
│   └── *.webp, *.png             # Image assets
├── src-tauri/
│   ├── src/
│   │   ├── main.rs               # Entry point
│   │   ├── lib.rs                # Tauri setup & command registration
│   │   ├── error.rs              # Error handling
│   │   └── bridges/              # Native protocol bridges
│   │       ├── roku.rs           # Roku ECP (HTTP)
│   │       ├── govee.rs          # Govee lights (UDP)
│   │       └── roomsense.rs      # BLE device discovery
│   ├── Cargo.toml                # Rust dependencies
│   └── tauri.conf.json           # Tauri configuration
├── scripts/
│   ├── build.js                  # Custom frontend build
│   ├── toddler-content-cli.js    # Content management CLI
│   └── build-release-artifacts.ps1 # Production build
├── netlify/                       # Optional cloud config hosting
│   ├── functions/                # Serverless API
│   └── public/                   # Landing page
├── dist/                         # Build output (gitignored)
├── CLAUDE.md                     # Developer/contributor guide
└── README.md                     # This file
```

---

## ⚠️ Code Quality & Technical Debt

**Current Codebase Health: 4/10** (functional but requires immediate attention)

### Critical Issues Requiring Action

1. **🔴 CRITICAL: Modular Refactoring Not Integrated**
   - A complete, tested refactoring exists in `src/` (3,680 lines) but is **not being used**
   - The old monolithic `app.js` (5,887 lines) is still running
   - **Result:** Two codebases to maintain, wasted effort, contributor confusion
   - **Fix:** Integrate modular code immediately (12-16 hours estimated)

2. **🔴 CRITICAL: Hardcoded PIN Security**
   - PIN `1234` is hardcoded in client-side JavaScript
   - **Not actual security** - easily bypassed via DevTools
   - **Honest disclosure:** This is "toddler protection, not teenage protection"
   - Consider this client-side protection only, use device-level controls for real security

3. **🔴 CRITICAL: Certificate Validation Disabled**
   - Rust HTTP client uses `danger_accept_invalid_certs(true)`
   - Vulnerable to MITM attacks on local network
   - **Fix:** Remove or make conditional (likely unnecessary for HTTP-only Roku)

4. **🟠 HIGH: No CI/CD Pipeline**
   - Zero automated testing, no build verification
   - Manual testing only - regressions go unnoticed
   - **Fix:** Add GitHub Actions workflow (4 hours)

5. **🟠 HIGH: Minimal Test Coverage**
   - Only 3 test files (covering the unused modular code)
   - 0% coverage for the active `app.js` (5,887 lines)
   - **Fix:** Integrate modules first (gets 80% coverage), then add integration tests

### Positive Aspects

- ✅ **Excellent refactoring work completed** - Clean modules with tests exist
- ✅ **Outstanding documentation** - CODEBASE_AUDIT.md, REFACTORING_SUMMARY.md, CLAUDE.md
- ✅ **Sound architecture** - Tauri backend is lean and well-designed
- ✅ **Works reliably** - Families successfully using in production

### For New Contributors

**Important gotchas:**

1. **Two codebases exist:** `app.js` (active) and `src/` (inactive but better)
2. **No hot reload:** Must run `npm run build` before Tauri commands
3. **No TypeScript:** Vanilla JavaScript throughout
4. **Large files:** `app.js` is 5,887 lines, `index.html` is 1,320 lines
5. **Browser vs. Native:** Some features only work in Tauri (Roku/Govee bridges)

**Recommended reading order:**
1. This README (overview)
2. `claude-review.md` (comprehensive code review)
3. `CLAUDE.md` (developer guide)
4. `CODEBASE_AUDIT.md` (technical debt analysis)

### Quick Wins for Contributors

High-impact improvements that are relatively quick:

- [ ] Integrate modular code from `src/` into `app.js` (12-16 hours)
- [ ] Add CI/CD pipeline (4 hours)
- [ ] Add ESLint + Prettier (2 hours)
- [ ] Fix certificate validation (30 minutes)
- [ ] Add global error handler (30 minutes)

**Full review:** See `claude-review.md` for detailed findings, severity ratings, and step-by-step remediation plans.

---

## 🎮 Usage

### Four Fixed Tabs

The app has four always-visible tabs:

1. **🎮 Remote** - Standard Roku controls (navigation, back, home, etc.)
2. **📺 Roku Rooms** - App launcher + Quick Launch content grid
3. **💡 Lights** - Govee smart light controls (on/off, brightness, color)
4. **⏱️ Magic Time** - Timer, text-to-speech, celebration animations

All advanced settings are behind the ⚙️ gear button + 2-second hold + PIN.

### Content System

**Content Loading Priority:**
1. **Remote URL** (if configured) - Always fetches fresh, no caching
2. **Local Custom** (`public/config/toddler/custom.json`) - For local testing
3. **Bundled Default** (`public/config/toddler/default.json`) - Ships with app

**Benefits:**
- Always fresh content from remote URLs
- Works offline with bundled defaults
- Easy local development (no cache issues)

### Managing Content

#### Option 1: Netlify Admin UI (Recommended)
Use the web-based admin interface to manage all content:
- Add/edit buttons with visual forms
- Upload images directly
- Configure settings remotely
- See changes instantly in the app

See `netlify/README.md` for setup and usage.

#### Option 2: Manual Editing

Edit `public/config/toddler/default.json` locally:

```json
{
  "specialButtons": [
    {
      "id": "disneyButton",
      "emoji": "🧚",
      "label": "Disney+",
      "appId": "291097",
      "appName": "Disney+",
      "category": "kidMode-content",
      "zone": "quick",
      "thumbnail": "https://cdn.example.com/disney.webp"
    }
  ],
  "quickLaunch": [
    {
      "id": "babyShark",
      "label": "Baby Shark",
      "type": "youtube",
      "videoId": "XqZsoesa55w",
      "thumbnail": "https://img.youtube.com/vi/XqZsoesa55w/maxresdefault.jpg"
    }
  ]
}
```

**Available Handlers:** See `public/config/button-types.json` for full list
- `sendKey` - Roku remote key press
- `launchApp` - Launch Roku channel
- `runMacro` - Execute saved macro
- `startToddlerTimer` - Countdown timer
- `speakTts` - Text-to-speech
- `startFireworksShow` - Celebration animation
- `goveeTogglePower` - Toggle Govee lights
- And more...

### Macros

Create multi-step routines in Advanced Settings:

**Example "Bedtime Routine" macro:**
1. Press Home key
2. Wait 1 second
3. Launch Disney+
4. Turn off Govee lights
5. Play celebration animation

Macros are stored in `localStorage` as JSON and can include:
- Roku key presses
- App launches
- Delays/waits
- Light controls
- TTS messages

---

## ⚙️ Configuration

### Changing the PIN

Edit `app.js` line 3:
```javascript
const PIN_CODE = '1234'; // Change to your desired PIN
```

Rebuild after changing: `npm run build`

### Remote Content Management via Netlify

Update content, images, and settings without rebuilding the app:

**Setup:**
1. Deploy this repo to Netlify (already configured via `netlify.toml`)
2. Set your 5-word passphrase as environment variable `CONFIG_PASSPHRASE`
3. Upload your config via the Netlify admin UI or API
4. In app settings, set remote URL: `https://toddler-roku.netlify.app/api/config`

**Features:**
- 🎨 Upload images directly to Netlify Blobs
- 📝 Edit buttons and content via web UI
- 🔢 Set PIN remotely
- 📺 Configure Roku/Govee settings
- 💾 Changes sync automatically to all devices

**Benefits:**
- Update content anytime without rebuilding app
- Manage images in the cloud (smaller app size)
- Works offline with bundled fallback
- Perfect for families with changing needs
- Free on Netlify's generous free tier

See `netlify/README.md` for complete setup guide.

### Govee Lights Setup

1. In app settings, enter your Govee device's local IP
2. Ensure Govee light is on the same LAN
3. Uses UDP port 4003 (Govee LAN API)
4. Supports: H60A1 and compatible models

---

## 🛠️ Development

### Build Commands

```bash
# Frontend build
npm run build              # Build the hosted React remote and classic controls
npm run build:classic      # Build the bundled Tauri frontend
npm run dev                # Vite dev server with the local Roku proxy

# Desktop development
npm run tauri:dev          # Launch Tauri in dev mode

# Production builds
npm run tauri:build        # Desktop executable
npm run android:build      # Android APK
```

### Custom Build Process

Vite builds the hosted remote. The classic build script (`scripts/build.js`) does:
1. Cleans `dist/` directory
2. Compiles Tailwind CSS from `styles/tailwind.css`
3. Copies the classic HTML and JavaScript
4. Copies vendor files (canvas-confetti)
5. Copies `public/` directory recursively

Tauri runs `npm run build:classic` to prepare its bundled frontend in `dist/`.

### Adding New Tauri Commands

1. Create/edit bridge in `src-tauri/src/bridges/`
2. Add `#[tauri::command]` attribute
3. Use `tauri::State` for shared state if needed
4. Register in `src-tauri/src/lib.rs` → `invoke_handler!` macro
5. Return `Result<T, String>` (errors auto-convert to JS)

**Example:**
```rust
#[tauri::command]
async fn roku_get(url: String) -> Result<String, String> {
    // Implementation
    Ok(response_body)
}
```

Register:
```rust
.invoke_handler(tauri::generate_handler![
    roku_get,
    roku_post,
    // ... other commands
])
```

### Testing

```bash
# Rust tests
cd src-tauri
cargo test

# Rust linting
cargo clippy

# Type checking
cargo check
```

**Manual Testing Checklist:**
- [ ] All 4 tabs render correctly
- [ ] Kid buttons load from config
- [ ] Roku controls work (requires real Roku)
- [ ] PIN protection works (gear + hold + `1234`)
- [ ] Settings persist after restart
- [ ] Macros execute correctly
- [ ] Timer/TTS/Fireworks work
- [ ] Govee lights toggle (if available)

---

## 🌐 Network Protocols

### Roku External Control Protocol (ECP)

The app communicates with Roku via HTTP on port 8060:

```
Base URL: http://{ROKU_IP}:8060

POST /keypress/{Key}              # Press remote key (e.g., Home, Up, Select)
POST /launch/{appId}              # Launch channel/app
POST /launch/{appId}?contentID={id}  # Deep link to content
GET  /query/device-info           # Device information (XML)
GET  /query/active-app            # Currently running app (XML)
```

### Govee LAN Protocol

Govee lights use UDP JSON commands on port 4003:

```json
{
  "msg": {
    "cmd": "turn",
    "data": {
      "value": 1  // 0=off, 1=on
    }
  }
}
```

Other commands:
- `brightness` - Set brightness (1-100)
- `colorwc` - Set RGB color + brightness

---

## 🔒 Security & Privacy

### Local Network Only
- All Roku/Govee communication is LAN-only
- No internet required for core functionality
- No cloud dependencies

### No Telemetry
- Completely offline application
- No analytics or tracking
- No data collection

### PIN Protection
- Default PIN: `1234` (changeable in code)
- Protects all advanced settings
- Kid mode is locked down and safe

### Offline-First
- Works without internet connection
- Bundled defaults always available
- Remote URLs are optional enhancement

**Security Note:** The PIN is currently hardcoded in `app.js`. For production use, consider implementing a hashed PIN stored in settings.

---

## 📚 Additional Documentation

- **`CLAUDE.md`** - Comprehensive developer guide with architecture details
- **`CODEBASE_AUDIT.md`** - Health analysis and refactoring roadmap
- **`netlify/README.md`** - Netlify deployment, admin UI, and API docs
- **`public/config/button-types.json`** - Handler function reference

---

## 🐛 Troubleshooting

### Build Issues

**"Cannot find module 'tailwindcss/lib/cli.js'"**
```bash
npm install
```

**"button-types.json not found"**
```bash
npm run build  # Copies config files to dist/
```

### Runtime Issues

**"Command not found" in console**
- Ensure command is registered in `src-tauri/src/lib.rs`
- Check command name matches exactly in `invoke()` call

**CORS errors when controlling Roku**
- Running in browser instead of Tauri
- Use `npm run tauri:dev` instead of opening `index.html` directly
- Tauri's Rust bridge bypasses CORS

**Content not loading**
- Check browser console for fetch errors
- Verify paths in `default.json` are correct
- For remote URLs, ensure server has CORS enabled

**Images not showing**
- Local images: Use `/public/filename.webp`
- CDN images: Use full URL `https://cdn.com/filename.webp`
- Check browser console for 404 errors

### Android Issues

**"SDK not found"**
```bash
# Windows
./scripts/setup-android-env.ps1

# Manual setup
setx ANDROID_HOME "C:\Users\YourName\AppData\Local\Android\Sdk"
setx JAVA_HOME "C:\Program Files\Java\jdk-17"
```

**App crashes on Android**
- Check `adb logcat` for errors
- Verify all Tauri commands are registered
- Test in dev mode first: `npm run tauri:dev` on desktop

### Network Issues

**Can't connect to Roku**
- Verify Roku IP address (Settings → Network → About)
- Ensure device is on same network
- Test with browser: `http://{ROKU_IP}:8060/query/device-info`

**Govee lights not responding**
- Check Govee device local IP
- Ensure on same LAN
- Verify device supports LAN control (H60A1 and compatible)

---

## 🤝 Contributing

This is primarily a family project, but suggestions are welcome!

**Before submitting PRs:**
1. Read `CLAUDE.md` for developer guidelines
2. Test on both desktop and Android (if possible)
3. Ensure build completes: `npm run build && npm run tauri:build`
4. Keep the simple, single-family-app philosophy
5. No telemetry or cloud dependencies

---

## 📄 License

[MIT License](LICENSE)

---

## 🙏 Acknowledgments

**Built with:**
- [Tauri](https://tauri.app/) - Rust-powered desktop/mobile apps
- [Tailwind CSS](https://tailwindcss.com/) - Utility-first CSS
- [canvas-confetti](https://github.com/catdad/canvas-confetti) - Celebration animations
- Roku External Control Protocol
- Govee LAN API

---

## 📞 Support

- **Issues:** [GitHub Issues](https://github.com/kevmswartz/toddler-phone-control/issues)
- **Discussions:** [GitHub Discussions](https://github.com/kevmswartz/toddler-phone-control/discussions)

---

**Built with ❤️ for families who want safe, simple TV control for toddlers.**

*So your kid can tap the Baby Shark button without accidentally ordering HBO. Enjoy the calm.* 🎵
