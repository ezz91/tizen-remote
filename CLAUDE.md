# Tizen Remote: notes for Claude Code

Our own Android remote for a Samsung Q80C. Read with `../CLAUDE.local.md` (the rules there apply here too).
What it does: `TIZEN-REMOTE.md`. What changed per version: `CHANGELOG.md`. Build details: `BUILD.md`.

## Build

- No Gradle. `build.sh` runs aapt2, javac, d8, zipalign and apksigner directly. Run it from Git Bash in this folder.
- Needs JDK 17+, Android SDK build-tools **36.0.0** (34's d8 breaks on recent JDK 21) and platform android-34, with
  `ANDROID_HOME` set. Check what's installed first; install only what's missing.
- Every version: raise `versionCode` and `versionName` in `app/AndroidManifest.xml`, add a dated entry at the top of
  `CHANGELOG.md`, update the status line in `TIZEN-REMOTE.md`. Output must end `Built TizenRemote-<version>.apk`.
- `tizenremote.keystore` signs every update. Never move, replace, print or commit it; a different key forces an
  uninstall and loses pairing.

## Code map (`app/src/io/tizenremote/`)

- `MainActivity`: screens, tiles, pad modes (Touchpad | Arrows | Mouse | Point), Home logic.
- `Tv`: the TV connection (Samsung's WebSocket remote, local channel `com.samsung.tv.mobilebff`, IP Control on
  HTTPS 1516 with `createAccessToken`, wake packets, `hasFmt` check, token handling). `Ws`: WebSocket.
- `Gena`: the TV's volume events (UPnP GENA on RenderingControl, a small listener on the phone).
- `Lounge`: the optional YouTube link (YouTube's "Link with TV code" lounge API; tokens on the phone only, never logged).
- `Actions`: lock-screen, notification and Quick Settings actions. `Views`, `Icons`, `Ui`: drawing. `Prefs`: settings.

## Testing

- Never connect to the TV or phone from here. The owner installs the APK and sends screenshots of the in-app Connection
  log. Write log lines that say plainly what happened ("Wake: …", "TV input now: …", "refused …").
- Current version 1.0.1 (17 Dec 2026); 1.0 (5 Dec 2026) was the first stable release. Later versions: 1.x; test builds as 1.x-beta.n. Open tests are in the reference doc's Open items.
