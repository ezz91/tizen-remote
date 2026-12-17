# Tizen Remote

A phone remote for Samsung smart TVs (Tizen), made for Android. It turns the TV on from standby, opens your home screen,
switches inputs in about a second, and shows what's playing with a bar you can drag. Your phone also works as a
touchpad, a mouse or a pointer. No account, no sign-in, nothing in the cloud: the phone talks to the TV on your own
Wi-Fi.

Built to go with [Free My TV for Samsung](https://github.com/ezz91/free-my-tv-samsung) and its patched Nuvio TV, and
works with any Samsung Tizen TV (2021 and newer tested; developed on a 2023 QLED).

**Latest release: [Tizen Remote 1.0.1](https://github.com/ezz91/tizen-remote/releases/tag/v1.0.1)**

<p>
  <img src="docs/images/remote.png" width="230" alt="Remote tab: the touchpad with its four styles, Invert and Left-handed, the More buttons pill, the volume bar and Keyboard, Home, Back">
  <img src="docs/images/playing.png" width="230" alt="Playing tab: what's playing in YouTube with its picture, title, channel and a full-width seek bar, Sync with TV, a big Pause and the touchpad">
  <img src="docs/images/apps.png" width="230" alt="Apps tab: Continue on, three recent apps, pinned apps and the search for every app on the TV">
</p>

## Features

### Power
- **Turns the TV on from standby.** It wakes the TV's network, then sends the remote's own Power key. Power is only
  sent while the TV says it's in standby, so the remote can never switch the TV off by mistake.
- **See each step** under the TV's name: Waking the TV, Turning on, Opening Free My TV. A progress line runs across the
  top of the screen. If it fails: "Couldn't wake the TV · Try again".
- **Opens Free My TV** as soon as the TV can. It never opens over an app you chose first, even one you opened with the
  TV's own remote. Pressing anything in the remote, another app in front or a change of input all cancel it.
- **After turning on** (Settings): Free My TV, the last app you used, or Samsung's own home.
- **Hold Power** to turn the TV off; keep holding for the sleep timer (30, 60 or 90 minutes).

<img src="docs/images/power-on.png" width="230" alt="Power-on progress: Turning on… under the TV's name with a progress line, and a line across the top of the screen">

### Remote
- **Four touch styles**, picked with the icons on the pad:
  - **Touchpad:** swipe for the arrows, tap for OK.
  - **Arrows:** a classic round D-pad.
  - **Mouse:** the phone becomes the TV's Bluetooth mouse and keyboard.
  - **Point:** aim the phone at the screen and the gyroscope moves the pointer, with calibration, sensitivity and
    steadiness settings.
- **Invert scrolling** and **Left-handed** on every pad, big or small.
- **Arrows where the pointer isn't wanted:** in YouTube, TizenTube and TizenBrew, Mouse and Point work as the touchpad
  by themselves, since YouTube refuses a mouse pointer. Your chosen style comes back afterwards.
- **More buttons:** Numbers, Media (colour keys and playback) and TV (Source, Guide, Info, Menu, Exit) in one panel.
  The panel's Close sits exactly where More buttons was.
- **Hold Back** to close the app completely, as on Samsung's remote. A tap is one Back.
- **Keyboard:** types into the TV's search boxes, with paste and voice typing.
- **The phone's volume buttons** change the TV's volume (Remote mode). The volume bar takes a tap or a drag.
- **Lock-screen and notification controls**, and a Quick Settings tile.
- **Pause on calls:** the TV pauses when the phone rings, and Resume is one tap.
- **Instant inputs:** your HDMI inputs (a PC, a console) switch in about a second through the TV's IP Remote.

<img src="docs/images/more.png" width="230" alt="More buttons open: the Numbers, Media and TV tabs, the touchpad below and Close at the bottom">

### Playing
- **What's playing**, for Nuvio TV (with the patched build) and for YouTube (with the optional YouTube link):
  - the picture, title and episode or channel;
  - a full-width bar with the elapsed and remaining time: drag the thumb to jump;
  - **Sync with TV** keeps it in step.
- **Subtitles and Audio** open Nuvio's own menus.
- **Skip slider** and skip buttons for every other app.
- A **big Pause** that knows whether it's playing, and a mini touchpad below.

### Apps
- **Continue on:** the app you were in before Home, or Nuvio's Continue Watching with tap to play.
- **Recent:** the last three apps, never the same one as the Continue card.
- **Pinned apps:** six cards, with the TV's own icons or a letter. Hold one to change or unpin it.
- **Every app on the TV**, A to Z, with search.
- **Shortcut tiles:** three inputs or apps at the top (PC, a console, Nuvio), or hidden for more room.

### Look
- Light, dark and black themes, following the phone's own setting if you like. Seven accent colours, or your
  wallpaper's.
- Pure black while Remote mode is on, for watching in the dark.

### Privacy
- The remote only talks to your TV on your own network, and to nothing else unless you link YouTube.
- The **YouTube link** is optional. It uses YouTube's own "Link with TV code", needs no Google account, and keeps its
  keys on the phone only, never in a log.

## Requirements

- An Android phone, Android 8 or newer, on the same Wi-Fi as the TV.
- A Samsung Tizen TV. On the TV:
  - **Power On with Mobile** on, to turn it on from the phone. On 2023 TVs it's under Settings > General > Power and
    Energy Saving; on older ones it's under External Device Manager or Network > Expert Settings.
  - **IP Remote** on, for instant inputs (Settings > Connection > Network > Expert Settings).
- Bluetooth on the phone, only for Mouse and Point.

## Install

1. Download `TizenRemote-1.0.1.apk` from [Releases](https://github.com/ezz91/tizen-remote/releases/latest) on the
   phone.
2. Open it and allow installing from this source when Android asks.
3. Updates install over the previous version and keep your settings and pairing.

## First run

1. Open the app on the TV's Wi-Fi. It finds Samsung TVs on its own; pick yours.
2. The TV asks **Allow?** once: choose Allow with the TV's remote.
3. Pick your three shortcut tiles and the apps to pin. A short tour then shows the pad styles, More buttons, Playing,
   Apps, Remote mode and Power. Replay it any time in Settings > Help.
4. Optional:
   - Settings > TV > **Instant inputs** pairs the IP Remote.
   - Settings > TV > **Bluetooth mouse** pairs the phone as a mouse, once.

## YouTube link (optional)

1. On the TV, in YouTube: Settings > **Link with TV code**. The TV shows a 12-digit code.
2. In the remote: Settings > TV > **YouTube link** > Link, or the card on Playing the first time YouTube is on.
   Type the code and tap Link (spaces or dashes are fine).
3. Playing now shows the video's picture, title and channel, a bar you can drag, and a Pause that follows YouTube. The
   card's footer shows the link: ● YouTube link, ● Linked, ● Connecting…, or ● Not linked · Link.

It works with YouTube itself and with TizenTube. Unlink it in the same place.

## Nuvio TV

Tizen Remote's Nuvio features need the patched Nuvio build from
[Free My TV for Samsung's releases](https://github.com/ezz91/free-my-tv-samsung/releases): Nuvio TV 1.5.5, patched for
Tizen Remote. The patch adds:
- Red and Green for the Subtitles and Audio menus, and Yellow to hide the controls;
- pointer clicks everywhere in Nuvio;
- the link that sends what's playing and Continue Watching to the phone.

## Troubleshooting

- **The TV doesn't turn on:** check Power On with Mobile is on. Try within a minute of turning the TV off. If that
  works but later doesn't, the TV's Wi-Fi sleeps deeply; a network cable keeps it reachable.
- **Not sent: not connected:** the phone and TV must be on the same Wi-Fi. Tap the TV's name to switch or find it
  again.
- **Inputs are slow:** pair Instant inputs in Settings.
- **Something else:** Settings > Help > **Connection log** shows what the remote and the TV said to each other (errors
  and the main events).

## Versions

1.0.1 is the latest (volume in step with the TV, and an input fix); 1.0 was the first stable release. What changed in each version: [`CHANGELOG.md`](CHANGELOG.md).

## Build

See [`BUILD.md`](BUILD.md): JDK 17, the Android command-line tools (build-tools 36, platform android-34), then
`./build.sh` from Git Bash. No Gradle and no libraries. The signing key isn't in this repository.

## Licence

Proprietary. All rights reserved. This code is private and isn't licensed for use, copying or distribution.
