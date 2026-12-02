# Tizen Remote: plan

An Android phone remote for a Samsung Q80C (2023, Tizen 7), made to go with Free My TV.
Its Home button opens Free My TV directly, so Samsung's home never shows in between.
Mockups: the `mockups` folder next to this file (number 6 is the latest layout).

Status: version 0.23-beta.20 built on 2 December 2026 (`TizenRemote-0.23-beta.20.apk`, the test build for 1.0: YouTube link working, one now-playing card; YouTube link, volume slider back, Recent as icons, test tools removed; KEY_POWER to a TV in standby, 60 s wake window with knocks; the redesign with the first test's fixes and Nuvio's track menus on Red and Green; 0.22-beta.1 has the fixes alone; versions count from 0.x until a stable 1.0, betas are untested; Mouse mode since 1.2, see `CHANGELOG.md` and `BUILD.md`); its test round on the TV still to do (1.21 and 1.17's too: tabs and pad border, keyboard text, edge scroll left and up).

## Screens

A switch at the top (and a swipe left or right) moves between three screens. The header has the TV's name, the
**Remote mode** toggle, the **gear** (settings) and **power**.

### Remote
Top to bottom, by how often each is reached:
1. **PC, PS5, Nuvio:** three equal buttons, icon left, name right. The one on the TV now has a blue edge.
2. **Touchpad** filling the middle, with a small switch in its corner: touchpad, round arrows, pointer.
   - Swipe = arrow keys; tap = OK; hold a swipe = keep moving; hold still = hold OK.
   - Double-tap = play/pause; two fingers up or down = volume.
   - A ripple under the finger and a short vibration for each move.
   - Arrows: the classic round pad with OK in the middle.
   - Pointer: a cursor on the TV (only apps made for a mouse react: Free My TV, the browser); it switches back to
     the touchpad when a streaming app is in front.
3. **Volume** bar (the TV's level, if the TV lets the phone read it; else − and + buttons).
4. **Back, Home, Keyboard** at the very bottom, under the thumb. **Home** opens Free My TV. Holding Home for the
   time set in the settings (2 s by default) opens Samsung's own home, with a ring filling while held.

### Playing
- Large pause, back and forward (each app's own skip step, labelled with the real number once checked).
- A drag strip to skip further: the further you drag, the faster it skips.
- **Show controls** (brings up the player's bar) and **OK / Skip intro**.
- Back and volume.

### Apps
- Six equal dark cards in two columns: icon left (the TV's own app icons; a screen and a game controller for PC
  and PS5), name right, a small detail line ("HDMI 3", "On the TV now"). Hold a card to change it.
- **Recent:** the first chip is **Continue \<app\>** (the app you were in before Home), then the last few others.
- **All apps on the TV:** every installed app, A to Z, with search and a letter strip.

### Keyboard
- Opens by itself when a search box opens on the TV (apps that use the TV's own keyboard, such as Nuvio); the
  Keyboard button opens it by hand otherwise.
- What you type shows on the TV as you type; Enter searches.
- Paste, voice typing (the phone's microphone), and a **Paste "…"?** suggestion when the phone has text copied.
- YouTube and Netflix draw their own on-screen keyboards: a YouTube mode and a Netflix mode type by moving across
  those keyboards, very fast (as other remote apps do).

## Version 1.2, Mouse mode (agreed and built 17 November 2026)

Pointer mode is replaced. The TV only draws the remote channel's cursor over apps: they never see it, and the TV
refuses its clicks ("cursor not available"). Instead the phone becomes a real Bluetooth mouse and keyboard (Android's
HID device profile, Android 9 and newer), paired once in the TV's Bluetooth settings.

- One thumb: slide to move, with acceleration (slow = precise, a flick crosses the screen); tap = click; press and
  keep still for half a second = hold the button (vibration), move to drag, lift to let go.
- No right-click (left out; can come back later if needed).
- Scrolling: a strip along the pad's thumb-side edge (up and down, flick to keep scrolling) and a thin strip along
  its bottom edge (sideways), each marked with a faint line. Left-handed setting moves the strip and flips the row.
- Switches by itself: Touchpad when a streaming app is on the TV (they ignore a mouse), Mouse for Free My TV, Nuvio,
  the browser. A setting turns this off.
- Vibration: a tick per click, a stronger one when a hold starts, a soft tick while scrolling.
- The pad reaches further down in Mouse mode; the Keyboard button types through the Bluetooth keyboard.
- Bottom row becomes Keyboard | Home | Back (Back under a right thumb); the left-handed setting flips it.
- Works where apps accept a mouse (Free My TV, Nuvio, the browser, the TV's menus); not in Netflix, Prime and the like.
- Needs the phone to support the HID device profile: the app checks on start and says so.

## Header controls

- **Power** needs a hold, so a stray tap doesn't turn the TV off:
  - tap: a hint, "hold to turn off";
  - hold 1.5 s: ring fills, vibration; let go now and the TV turns off;
  - keep holding to 3 s: second vibration, the **sleep timer** opens instead (30, 60, 90 min), nothing turns off.
  - When the TV is off, power turns it on (Wi-Fi wake-up) and goes straight to Free My TV.
- **Remote mode** (one toggle, blue when on): switches on together whatever the settings include, by default:
  phone back gesture = TV Back, phone volume buttons = TV volume, screen stays on. It switches itself off when the
  TV turns off.
- **Gear:** the settings below.

## Settings (gear)

- Phone back gesture = TV Back: on/off
- Phone volume buttons = TV volume: on/off
- Keep screen on: off / 5 / 10 / 30 min after the last touch (10 by default); lets go as soon as the TV turns off
  or the connection drops
- Pause when the phone rings, offer to resume after the call: on/off
- Which of these Remote mode switches on
- Hold Home for Samsung's home: 2 / 3 / 5 s
- Touchpad speed
- Theme: auto / light / dark
- Vibration: on/off
- Phone icon shortcuts (see below): choose the four
- Open TV settings (on the TV)

## Smart behaviour

- Stays on the tab last used (1.8; it used to open on **Playing** when a streaming app was on the TV).
- Disconnects when you leave the app and reconnects at once when you come back (no battery drain).
- Finds the TV on the Wi-Fi by itself, and again if the router gives it a new address.
- First run: finds the TV, the TV asks "Allow?" once, and a reminder to turn on the TV's "Power on with mobile".

## First build, and later

**First build:** the three screens, keyboard (automatic, paste, voice, paste suggestion), touchpad, arrows,
pointer, Home and the hold for Samsung's home, power hold and sleep timer, wake into Free My TV, Remote mode and the
settings, keep screen on, pause on calls, open on the right screen, Continue \<app\>, finding the TV, light and dark
theme, vibration.

**Later:** phone notification and lock-screen controls, Quick Settings tile, home-screen widget, phone icon
shortcuts (Home, PC, Nuvio, Pause by default), Share to TV (YouTube links), YouTube and Netflix typing modes if they
need more work than expected.

**Future option:** PC and PS5 opened directly through Samsung's SmartThings service (its "switch input" command),
instead of through Free My TV's shelf. Needs the test TV in a SmartThings account, a one-time sign-in from the remote,
renewing access (SmartThings' keys expire) and the internet; about 1 to 2 s. Chosen for later on 17 November 2026,
after testing the Free My TV route.

**Not now:** controlling the PC itself (mouse, keyboard, media keys on the PC: a separate future project with a
small helper program on the PC), larger buttons and screen-reader labels.

## To check on the TV during the first test round

- Pairing on port 8002 and the token kept.
- Each player's keys: skip step, show controls, skip intro (Nuvio, TizenTube, Netflix, Prime, Disney+, Apple TV),
  and pause and skip on the PS5 through the TV's HDMI link (Anynet+).
- Reading the volume level.
- Which apps open the TV's own keyboard (automatic phone keyboard).
- Pointer in Free My TV and the browser.
- Switching to HDMI 3 and 4 directly (HDMI keys), else through Free My TV.
- Share to TV with TizenTube.

## Technical notes (for whoever builds it)

- Android, Java, minSdk 26, targetSdk 34, no Gradle and no libraries, built like Free My TV's own Android app
  (`build.sh`). Needs a JDK 17 or newer and the Android SDK (build-tools 36.0.0, platform android-34): build-tools 34's
  d8 fails on classes from recent JDK 21 updates.
- Samsung's remote connection: `wss://<TV>:8002/api/v2/channels/samsung.remote.control?name=<base64 name>&token=<t>`
  (the TV's certificate is self-signed: trust it for that address only). The first connect makes the TV ask
  "Allow?"; the answer's `ms.channel.connect` carries the token to keep.
  - Keys: `ms.remote.control`, `TypeOfRemote: SendRemoteKey`, `Cmd: Click` (or `Press` and `Release` for holds),
    `DataOfCmd: KEY_UP`, `KEY_ENTER`, `KEY_RETURN`, `KEY_HOME`, `KEY_VOLUP`, `KEY_PLAY`, `KEY_PAUSE`, `KEY_FF`,
    `KEY_REWIND`, `KEY_POWER`, `KEY_MENU`, `KEY_HDMI3` and so on.
  - Text: `TypeOfRemote: SendInputString` (base64 text); the TV announces its keyboard with `ms.remote.imeStart`
    and closes it with `ms.remote.imeEnd`.
  - Apps: `ms.channel.emit` with `ed.installedApp.get` (the list), `ed.apps.launch`, `ed.apps.icon`. On the test TV (a Q80C)
    (first test) none of these got an answer or did anything: apps open with `POST http://<TV>:8001/api/v2/applications/<id>`
    (Smart Hub number for store apps, Tizen id for the others), and All apps lists the known ids the TV confirms.
  - Keys, volume (UPnP on 9197), pointer and the touchpad worked in the first test.
  - Pointer: `TypeOfRemote: ProcessMouseDevice`, `Cmd: Move` with `Position` `{x, y, Time: "0"}` (relative), and
    `LeftClick`.
  - Text replaces or adds? Sent as the whole text so far on each change: check on the TV that it doesn't double up.
  - PC and PS5 send `KEY_HDMI3` and `KEY_HDMI4`; if the TV ignores those, Free My TV can take an "open input" request
    from the remote instead (a small Free My TV change).
- `GET http://<TV>:8001/api/v2/` gives the TV's details (model, Wi-Fi MAC for the wake-up packet);
  `GET http://<TV>:8001/api/v2/applications/<id>` says whether an app is on screen (`visible`).
- App ids on the test TV: Free My TV `FreeMyTVio.FreeMyTV`; Nuvio TV `NuvioTV001.NuvioTV`; TizenTube
  `xvvl3S1TT1.TizenTubeStandalone`; Netflix `org.tizen.netflix-app` (Smart Hub `3201907018807`); Prime Video
  `org.tizen.primevideo` (Smart Hub `3201910019365`); Disney+ `DiON6xZMEA.disneyplus`.
- Name: "Tizen Remote" is fine for a private app; Tizen is a trademark, so a public release would need another name.
