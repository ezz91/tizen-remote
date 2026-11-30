# Tizen Remote

An Android phone remote for Samsung smart TVs (Tizen, 2021 and newer tested), made to go with the Free My TV home
screen. One-handed, fast, and built around what you actually reach for: your inputs, your apps, and the touchpad.

## Features

- **Touchpad remote:** swipe for the arrows, tap for OK, hold to keep moving or to hold OK. Double-tap to
  play/pause, two fingers for volume. Or switch to classic round arrows.
- **Mouse mode:** the phone becomes a real Bluetooth mouse and keyboard for the TV. Slide to move, tap to click,
  scroll strips along the edges, and it switches back to the touchpad by itself when a streaming app is in front.
- **One-tap inputs:** buttons for your HDMI inputs (for example PC and PS5), switched in about a second through the
  TV's own IP control, with fallbacks when that isn't available. The input that's on the TV now is marked.
- **Apps:** your favourite apps as cards with the TV's own icons, recent apps (including "Continue" the one you were
  in), and every app on the TV, A to Z, with search.
- **Home opens Free My TV** directly. Hold Home to go to Samsung's own home instead.
- **Playing screen:** large play/pause, skip back and forward, a drag strip to skip further, and Skip intro.
- **Keyboard:** opens by itself when the TV asks for text, types as you go, with paste and voice typing. Special
  modes type on YouTube's and Netflix's own on-screen keyboards.
- **Volume bar** that shows the TV's real level when the TV allows it.
- **Everywhere on the phone:** controls on the lock screen and in the notifications, and a Quick Settings tile.
- **Power:** turns the TV on with wake packets, and finds it again if the router gave it a new address.
- **Connection log** in the settings, to see what the remote and the TV said to each other.

## Install

Android 8 or newer. Install the latest `TizenRemote-<version>.apk` on the phone, open it on the same Wi-Fi as the
TV, pick the TV, and choose Allow on the TV once.

## Build

See [`BUILD.md`](BUILD.md): JDK 17, the Android command-line tools (build-tools 36, platform android-34), then
`./build.sh` from Git Bash. No Gradle and no libraries. The signing key isn't in this repository.

## Files

- `app/src/io/tizenremote/`: the code.
- `app/AndroidManifest.xml`, `app/res/`: the app's name, icon and permissions.
- `CHANGELOG.md`: what changed in each version. `TIZEN-REMOTE.md`: the design plan. `mockups/`: the designs.

## Licence

All rights reserved. This code is private and not licensed for use, copying or distribution.
