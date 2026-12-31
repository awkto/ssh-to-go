# ssh-to-go Android

Native Android client for [ssh-to-go](../README.md).

- **Sessions**: favourites on top, or grouped by status (needs you, working, idle, offloaded), as a list or as thumbnails of their screens, with search, filters and sorting. Sessions that need you carry a badge. Icons and colours are those set on the web, and can be changed from the session's menu. Hold a session, or tap ⋮, for rename, tags, duplicate, offload, kill and more.
- **Terminal**: swipe sideways between open sessions; pull the top bar down to go back to the page you came from; tap the title for the list of open ones. Recently opened ones show at once: the last five stay connected, and ten keep their text. Has a key bar for Esc, Ctrl, arrows and paste.
- **New session**: presets for Claude, OpenCode and Codex. Starts on the default host from Settings, else on the one last used.
- **Hosts** and **Settings**, including several servers.

Thumbnails need server v1.43 or later, and the name of the running program v1.45. Everything else works with older servers.

## Why a native app

The web UI works fine on desktop and is mostly OK on mobile *except* the terminal — touch IME on WebView is unreliable and tmux mouse-mode scroll feels jerky line-by-line. The native app fixes that by:

- Rendering its own scrollback with finger-tracking + momentum scroll (does **not** forward swipes to tmux).
- Custom `InputConnection` with no extracted-text mode, no autocorrect, plus an Esc/Ctrl/Tab/arrows accessory bar above the keyboard.
- Sessions open and resume with the soft keyboard closed. Tap plain terminal text or the keyboard button to type. In normal scrollback mode the keyboard reduces the visible area without resizing tmux. Full-screen apps still resize to fit.
- Tabbed multi-terminal so you can flip between sessions without swapping browser tabs / native terminals.

The backend stays the same — the app talks to `/api/...` and `/ws/{host}/{session}?mouse=off` exactly like a second client to your existing ssh-to-go server.

## Building locally

Requires JDK 17 and Android SDK (Android Studio bundles both).

```bash
# One-time: generate the gradle wrapper (not committed)
cd android
gradle wrapper --gradle-version 8.9
./gradlew :app:assembleDebug

# APK lands at android/app/build/outputs/apk/debug/app-debug.apk
```

If you have Android Studio, just open the `android/` folder.

## CI

`.github/workflows/android.yml` builds a debug-signed APK on:
- push of an `android-v*` tag (attached to the corresponding GitHub release)
- manual `workflow_dispatch`

CI uses `gradle/actions/setup-gradle` so no wrapper jar is required in the repo.

## Code layout

- `ui/home`: the three tabs and their sheets. `SessionList.kt` and `Agents.kt` hold the logic without UI and are covered by `gradle :app:testDebugUnitTest`.
- `terminal`: the terminal screen, key bar and the WebSocket session.
- `net`, `data`: the API and what the app remembers.

## Third-party code

`android/libraries/terminal-emulator/` and `android/libraries/terminal-view/` are
derived from the Termux app (GPLv3, https://github.com/termux/termux-app). The
local PTY transport has been removed; bytes are piped through OkHttp's
WebSocket against ssh-to-go's `/ws` relay instead. License: GPLv3 — compatible
with ssh-to-go's AGPLv3.
