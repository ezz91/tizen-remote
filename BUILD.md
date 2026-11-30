# Building Tizen Remote

`TizenRemote-<version>.apk` in this folder is the app, ready to install on an Android phone (Android 8 or newer). Each
version has its own file (1.1, 1.2, ...; what changed is in `CHANGELOG.md`): install the newest over the old one.

## Install on the phone

1. Copy the newest `TizenRemote-<version>.apk` to the phone (or download it from the chat) and open it.
2. Allow the browser or file manager to install apps when Android asks.
3. If Google Play Protect warns about an unknown app: More details, then Install anyway.
4. Open Tizen Remote on the same Wi-Fi as the TV. Pick the TV (or type its IP address), then choose Allow on the TV
   with its remote. It never asks again.

## Rebuild after a change

The same build works in two places:

- **In a Claude session:** allow `dl.google.com` (claude.ai, Settings, Capabilities, Allowed websites) and ask for the
  change. The session downloads the Android tools (about 125 MB), builds, and puts the new APK here.
- **On this PC with Claude Code:** install a JDK 17 or newer, and Android's command-line tools, then
  `sdkmanager "build-tools;36.0.0" "platforms;android-34"`. Set `ANDROID_HOME` to the SDK folder and run
  `./build.sh` from Git Bash in this folder. It ends with `Built TizenRemote-<version>.apk`. Raise `versionCode` and `versionName` in
  `app/AndroidManifest.xml` for every new version, or Android won't take it as an update.

## The signing key (important)

`tizenremote.keystore` signs the app. Its password is kept in `keystore.properties` next to `build.sh`
(`storePassword=` and `keyPassword=`; kept off GitHub), or in the `TR_STORE_PASS` and `TR_KEY_PASS` environment
variables; `build.sh` stops with a message when neither is there. Every update must be signed with this same file, or
Android refuses it and the app has to be uninstalled first (losing its pairing and settings). Keep a private backup of
it, and never share this folder publicly.

## Files

- `app/src/io/tizenremote/`: the code. `MainActivity` (the screens), `Tv` (Samsung's remote connection), `Ws` (the
  WebSocket), `Views` (touchpad, arrows, hold ring, skip strip, volume bar), `Icons`, `Ui` (colours), `Prefs`,
  `SleepReceiver`, `CallReceiver`.
- `app/AndroidManifest.xml`, `app/res/`: the app's name, icon and permissions.
- `TIZEN-REMOTE.md`: the plan. `CHANGELOG.md`: what changed in each version. `mockups/`: the designs.
