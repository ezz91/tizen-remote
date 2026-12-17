# Tizen Remote: changes

## 1.0.1 (17 December 2026)

Volume in step with the TV, and a fix for inputs refused while the TV was on. Untested on the TV.

- Fixed: tapping an input tile (PC, PS5) could say "Not sent: not connected to the TV" while the TV was plainly on and
  the Bluetooth mouse and touch worked. The cause: the remote counted the TV as off and never looked again. A
  "standby" read once (the TV's server can say so for a moment while it starts, and the input check every 9 s asks
  it) or a dropped remote channel left it there, and the tiles were refused on that alone, though inputs and apps go
  through IP Control, the local channel and the TV's server, which don't need that channel. Now:
  - any answer from the TV counts as on: the remote channel (8001/8002), IP Control, the volume, the TV's volume
    events, the Bluetooth mouse connecting. One while the remote counts the TV as off makes it check and reconnect;
  - before refusing a press, the TV's server is asked once (1 s): if it says on, the remote reconnects and the press
    goes ahead (inputs, apps, Home and the volume at once; keys once the channel is back, up to 3 s). Only no
    answer, or "standby", refuses, with the reason ("the TV isn't answering", "the TV is in standby");
  - the Connection log says what the remote's idea of the TV came from when it refuses ("… refused: the TV says
    standby (state OFF (from 8001 said standby), last answer: IP Control 40 s ago)") or goes ahead anyway.
- Volume in step with the TV:
  - the TV's own volume events (its media renderer's RenderingControl LastChange, as Home Assistant does): the phone
    listens for them while the app is on screen, renews before they run out and cancels on leaving. Logged once
    ("Volume events: subscribed" or "not subscribed (…)"); without them nothing changes but the reads below;
  - the level is also read every 5 s while the app is on screen, and 0.3 s after any change: the bar, −/+, the
    phone's buttons, Mute and two-finger swipes on the touchpad;
  - −/+, the phone's volume buttons and the lock-screen buttons set an exact level only while the level is fresh
    (read, set or heard within 3 s, or kept current by the TV's events); otherwise they send the TV's volume keys, so
    an old number can't make the sound jump;
  - a number that may be out of date (no events and nothing read for 6 s) dims, with the bar's fill;
  - where IP Control says the sound goes to a soundbar, ARC, optical or Bluetooth, the bar says "Soundbar" and the
    buttons send the volume keys only. The output IP Control reports is logged once (its name differs by model).
- The phone's volume buttons in Remote mode work while the remote reconnects, not only once connected.

## 1.0 (5 December 2026)

The first stable release, after the 0.23 betas and their test rounds on a 2023 Samsung (Tizen 7). Since 0.23-beta.20:

- Faster power-on. The TV's own server is asked from the first moment, every 0.4 s, while the wake packets go
  (before, it was asked only after 4 s of packets, then once a second). KEY_POWER goes on the first "standby" answer,
  and never to a TV that says "on".
- Free My TV after turning on comes up sooner, and never over your choice. As soon as the TV has been sent Power, the
  remote asks for it every 0.5 s until it's in front, instead of once, 2.5 s after reconnecting. It's left alone, and
  nothing is opened, if:
  - anything is pressed in the remote;
  - another app the remote knows is in front, including one opened with the TV's own remote (the apps on the home bar,
    the players, YouTube, recent and pinned apps);
  - the TV's input changes;
  - 20 s pass after the TV is on.
  If the TV opened it itself (Autorun Last App), nothing is sent. Fixed: a power-on that didn't finish connecting could
  open Free My TV much later, the next time the remote reconnected.
- Settings > TV > After turning on: Free My TV (the default), the last app used, or Samsung's home.
- The power-on steps show under the TV's name: "Waking the TV…", "Turning on…", "Opening Free My TV…". A thin line under
  them and across the top of the screen shows the progress, and an arc turns round the Power button. If it fails, the
  line reads "Couldn't wake the TV · Try again" (tap to try again). Tap while waking to stop.
- Hold Back (the bottom bar's) for 0.8 s to close the app, as holding Back on Samsung's remote does: Back is held on the
  TV, with a short buzz. A tap is still one Back.
- Playing: the separate "Linked with YouTube" box above the card is gone (the touchpad gets the room back). The link's
  state is in the card's footer instead: "● YouTube link" while a video plays, "● Linked", "● Connecting…", or
  "● Not linked · Link" (tap to link). An app's name shows once, as the title. With the link and nothing playing, the
  card says "Play something on the TV to see it here".
- The tour mentions the YouTube link, the power-on steps and holding Back.

## 0.23-beta.20 (2 December 2026)

The test build for 1.0. The YouTube link works on the TV since beta.19.

- One now-playing card for Nuvio, YouTube and every other app (rebuilt the same day under the same version, on
  request): the picture (one size, 88 × 50) with the title and its line beside it, up to two lines each
  and nothing else there; the bar across the card's whole inner width with the elapsed and remaining times under its
  two ends (tabular figures), or with Sync off the skip slider; a footer under a thin line with the source on the
  left ("YouTube link" tag, "Nuvio" or the app's name) and "Sync with TV" on the right. Holding the card shows the
  whole title. In the first beta.20 build, Sync sat beside the title and cut it and the channel to one short line,
  and the bar had wide gaps to the times. Nuvio's line no longer ends in "· Nuvio" (it's in the footer).
- More buttons: with the sheet open, the touchpad sits between the sheet and Close, so Close is where More buttons
  was (at the bottom, above the volume) and nothing jumps between Numbers, Media and TV.
- Recent leaves out the app the Continue card shows and fills its three places with the next ones.

## 0.23-beta.19 (2 December 2026)

Fixes from the first test of the 1.0 candidate. Untested on the TV.

- YouTube link: the root cause isn't proven (nothing in the code was plainly wrong, and the phone's log will tell),
  but three likely ones are fixed. A "nowPlaying" without a "state" was taken as "not started" and hidden: it now
  counts as playing, and the card shows for any state but "ended". The answer is read line by line as pyytlounge
  does, instead of counting characters, which a title with emoji threw off. The long poll and commands no longer send
  the device id (pyytlounge's subscribe doesn't). Each stage is in the Connection log, with HTTP codes only:
  pairing, token refresh, bind, every event type once, "now playing parsed", "asked for what's playing". While
  YouTube is on the TV and nothing has come yet, Playing shows the link's own status ("Connecting…", "Connected.
  Play something…", "Couldn't connect (HTTP n)"). Settings says "Linked to <TV>" or "Not linked".
- In YouTube, TizenTube and TizenBrew, Mouse and Point work as the touchpad (swipes are arrows, a tap is OK) and send
  no mouse movement: YouTube shows "cursor not available" for a Bluetooth mouse. A hint says so; the style picked
  comes back when the app is left.
- Recent: back to named pills (icon and name), the last 3 apps, newest first, the Continue app included. Apps the
  remote sees on the TV by itself are added too.
- The YouTube code card: while typing the code it's all Playing shows, so the keyboard never covers it; the
  keyboard's Done links; spaces and dashes are fine.
- Remote mode toggled on and off quickly no longer leaves its notification: the background service follows the last
  choice (a start still on its way stops itself), and the toggle is applied once the taps settle. A new toast
  replaces the old one instead of queueing.
- Calibration: a sweep under 12°, over 80°, or with the phone going back and forth is refused and the old value kept;
  a good one asks before it's used. New: Reset calibration.
- Settings: "Reset … to default" at the end of each section, and ten taps on the version line (from 5: "n taps away")
  offer a factory reset: settings, pins, recents, calibration, the YouTube link and the saved TVs all go, and the app
  starts again at its first screen (the TV asks to allow the phone again).
- New: Look > Show shortcut tiles (on by default); off, the top row goes and the rest moves up.

## 0.23-beta.18 (2 December 2026)

The 1.0 candidate. Untested on the TV.

- Blank Recent icon and pinned tile: names and ids are now cleaned of invisible characters and spaces of every kind
  (a no-break space made a name look blank), an app with no usable name shows the TV's name for it, a known name or
  its id, Free My TV is named even though the TV's list leaves it out, and an app's name from one list is no longer
  lost when another list has it blank. Stored entries are cleaned when read: no blank ids, each app once in Recent,
  a pinned app pinned twice shows once.
- Recent is a row of round icons, no names: a tap opens the app, holding shows its name. An app without an icon shows
  its first letter in a circle (pinned tiles and the Continue card too), never a blank play icon.
- Volume slider back: the bar was dead and empty until the TV's level had been read, and right after connecting or
  waking the TV's media renderer often doesn't answer yet. The track always shows; tap or drag sets the volume even
  before the level is known; the level is asked again after 2, 4, 8… s and on every tab change and return to the app;
  "TV off" stays when it's off. The renderer's address is only kept once the TV described itself.
- YouTube link (optional, Settings > YouTube link, or the card on Playing the first time YouTube is on the TV): YouTube's
  own "Link with TV code", no account. Once linked, Playing shows the video's thumbnail, title and channel with
  "Linked with YouTube", the bar in step with the TV (drag to jump, Sync with TV), and Pause through YouTube itself.
  It shows whichever app runs YouTube (the official app, TizenTube, TizenBrew). Not now / Don't ask again; Unlink in
  Settings. Tokens stay on the phone and never go in the log; any failure just means no YouTube card.
- Removed for 1.0: Settings > Help > Wake test (with Standby key), Test Nuvio link, the Bluetooth wake setting and its
  Bluetooth reports, the unused home-screen widget code, six unused icons, unused settings (point speed, hints, the
  time the app was left). The power-on itself is unchanged (network wake, KEY_POWER from standby).
- Quieter Connection log: no more every TV message, every key sent, pointer and edge-scroll measurements or the Nuvio
  link's routine replies; errors and the main events stay.
- Volume checks stop when the app goes to the background.

## 0.23-beta.17 (2 December 2026)

- Power-on from standby. The beta.16 Wake test log showed the Q80C's network answering "standby" 4.4 s after it was
  turned off, then ignoring a minute of wake packets. Now, whenever the TV says "standby", the remote opens its remote
  channel (8002, with our token) and sends KEY_POWER once, as samsungtvws and Home Assistant do, then asks until the
  TV says "on", sending the key again at most every 5 s. Wake packets and knocks go only while the TV doesn't answer
  at all. Only "on" counts as success (or no PowerState, on TVs that don't report one), and KEY_POWER is never sent
  to a TV that says "on". Logged as "standby → sent KEY_POWER" and "on after X s".
- A TV in standby no longer counts as connected: the input check every 9 s asks the TV's server first, and a
  "standby" answer drops the connection, so a Power tap wakes it rather than sending a turn-off.
- IP Control's getTVStates: after 3 failures in a row it's asked only every 60 s until it answers again, and the
  failure is logged once instead of every 9 s. It's also not asked while the TV is in standby.
- Wake test: new "Standby key" that only sends KEY_POWER to a TV in standby (and waits up to 20 s for "on").

## 0.23-beta.16 (2 December 2026)

- Power-on, as Samsung's own Smart View SDK does it: a 60 s window. Packets every 300 ms for 4 s, then every second;
  every 2 s a knock on the TV's server (8001) and on its remote channel (8002, with our token), since connecting to
  a TV in standby is itself what wakes it. It stops as soon as the TV answers. While it waits the header says
  "Waking the TV… (tap to stop)", and a tap there stops it. The Connection log gives the time the TV first
  answered, counted from the tap. The Power On with Mobile hint comes after 30 s.
- The Wake test's network wake runs the same 60 s window, and the test has a tip about trying within 30 s of turning
  the TV off.
- Bluetooth wake is off by default now (the test TV only wakes for its own remote over Bluetooth); the setting stays.

## 0.23-beta.15 (1 December 2026)

Power-on, every way that needs no account. Untested on the TV.

- Network wake checked: the packet is right (6 × 0xFF, then the TV's MAC 16 times, 102 bytes), MACs are read in any
  form and only ever the TV's own (from its server and IP Control, kept while it's on). Found: the socket wasn't tied
  to Wi-Fi, so with mobile data or a VPN as the phone's default the packets could leave the wrong way. It's bound to
  the Wi-Fi network now. Every send of the first round is logged (MAC, address, port, sent or failed), then a count.
- Bluetooth wake: the phone, already the TV's Bluetooth mouse, asks the TV to connect and sends System Wake Up and
  Consumer Power. Two small collections added to the mouse's description; Settings > Bluetooth wake turns them off
  again if the TV stops taking the mouse.
- IP Control power-on (with the pairing for Instant inputs), logged; the TV's IP Control may be off while it's off.
- Power runs all three. Settings > Help > Wake test runs one at a time and says whether the TV answered in 15 s.

## 0.23-beta.14 (1 December 2026)

- Apps, the Continue card: it was drawn once, often before Nuvio's link or the TV's app names had answered, and
  nothing drew it again (only the Playing tab listened to Nuvio). Now Apps listens too and the card is drawn again
  whenever Nuvio's "now" or Continue Watching list, or the TV's app list, arrives. While Nuvio plays: PLAYING NOW ·
  NUVIO with the poster, title, "S1 · E1 · title · 23 min left" and a progress bar; a tap opens Playing. Otherwise
  Nuvio's Continue Watching, or the app before Home with its name and icon (the names the tiles use). With nothing
  to show there's no card, and a card that fails to draw is left out (and logged), never half-drawn.
- Pinned tiles: names are cleaned of invisible characters; with no name left, the TV's or a known name, else the
  app's id. The Connection log says what a nameless pin holds ("Pinned tile n: stored id …"). Holding a pinned tile
  offers Change app and Unpin.

## 0.23-beta.13 (1 December 2026)

- Playing with Nuvio, Sync off: the bar becomes the skip slider (« », and the dot that rests in the middle: drag it
  to skip further, it springs back). No position, no times, nothing sent to jump. Sync sits beside the bar.
- Sync on: a tap on the bar no longer jumps. Only the thumb can be dragged (a move under 8dp counts as nothing), the
  time shows in a bubble, and the jump is sent when you let go.
- Switches are plain to see: on is a white knob on the accent colour, off a grey knob on a grey track.

## 0.23-beta.12 (1 December 2026)

Fixes from the beta.11 test. Untested on the TV.

- Crash going from Playing to Apps: leaving Playing closed the Nuvio link on the main thread, and closing a WebSocket
  writes a last frame to the network, which Android refuses on the main thread (the app was stopped). It's closed
  in the background now. The tab switch also catches a failure in any one part and writes it to the Connection log.
- Power couldn't turn the TV on: a tap woke the TV only when the remote already knew it was off, but since beta.6
  it stays connected in the background, so after the TV went off it often still looked connected and the tap only
  said "Hold to turn the TV off". Now a tap asks the TV itself and wakes it unless it's really on. Waking is
  sturdier: every MAC the TV has given (Wi-Fi and wired, from its own server and IP Control, kept while it's on), to
  the Wi-Fi's own broadcast, 255.255.255.255, the TV's network and the TV itself, ports 9 and 7, every 300 ms for 4 s
  then every second, with Wi-Fi's multicast lock held; the Connection log lists the MACs and addresses. "TV is on"
  when it answers; after 15 s a hint about Power On with Mobile.
- Apps: the touchpad is 170 tall, with the list scrolling above it.
- Pinned tiles saved without a name show the TV's name for the app, a known one, or its id; holding one offers
  Change app and Unpin.
- With the TV off the volume bar says "TV off" instead of an empty "VOLUME".

## 0.23-beta.11 (1 December 2026)

With Nuvio build `NuvioTV-Tizen-1.5.2-titles-tracks-click-3.wgt`. Untested on the TV.

- Playing, layout 2: a card at the top. With Nuvio playing (its link sends what's playing about once a second):
  the poster, the title, "S1 · E1 · Pilot · Nuvio", and a seek bar with the time gone, the time left and a small
  Sync with TV switch; the bar moves on smoothly between Nuvio's messages; drag it (a bubble shows the time) and let
  go to jump there. Sync is remembered. Other apps: their icon and name, "This app doesn't share what's playing",
  and the skip slider in the bar's place.
- One row under it: Subtitles, skip back, the big Pause, skip forward, Audio; Subtitles and Audio only with Nuvio in
  front. Show/Hide and OK / Skip intro are gone. The touchpad takes all the room left.
- The mini touchpads (Playing, Apps, under More buttons) have three style icons: Touchpad, Arrows (the OK circle,
  hold to repeat) and Pointer (tap again for the gyro). Invert and Left-handed are the big pad's.
- Tour: the Playing step and the mini pad icons.

## 0.23-beta.10 (1 December 2026)

- Scroll strips back on the mini pads (Playing, Apps, under More buttons): in Mouse and Pointer styles they now
  always use the mouse pad with both strips. Since beta.6 they fell back to the plain touchpad (no strips) whenever
  the Bluetooth mouse wasn't connected at that moment; now the hint says "Bluetooth mouse not connected" instead.
  The strip lines are a little easier to see. The big pad is unchanged (its strips show; its cover still explains
  when the mouse isn't connected).
- Left-handed applies to the mini pads too: their side strip and style icons move to the left. Invert already
  applied to every pad (one setting); both icons stay on the big pad.
- "Gyro on" / "Gyro off" shows as a small pill near the top of the mini pad that was tapped, for 1.2 s, instead of a
  toast over the volume bar.

## 0.23-beta.9 (1 December 2026)

- More buttons, redesigned: one raised card in place of the pad, with Numbers | Media | TV at its top (the last one
  used opens next time). Its height is always the Numbers tab's, so the Close pill under it and the touchpad under
  that stay put when switching tabs. Numbers: a tall CH rocker, the number pad (1–9, Pre-CH, 0, Teletext) and List,
  Mute, Exit. Media: the four colour keys (dark keys with a coloured bar) and Subtitles, Rewind, Stop, Play, Pause,
  Fast-forward. TV: Source, Guide, Info and Menu, 2×2. One key style throughout; Close stays at the bottom. The
  touchpad under it takes all the room left (at least 140; on a small screen the number keys shrink to 24 first).

- Point mode sends at a steady rate: the gyro only adds to the carry, and a sender sends what's there 125 times a
  second (one report each, split only over ±127, the rest carried). It used to send one report per gyro sample, up to
  500 a second. On lift the sender stops first, what wasn't sent is dropped, then the 100 ms undo.
- Point mode is more precise when slow: ×0.55 up to about 9°/s, rising smoothly to ×1 at about 40°/s, then the mild
  flick boost (up to ×1.35). Applied after the tremor zone; calibration still measures the raw turn.
- Warm gyro: with Point chosen and the app in front, the gyroscope and gravity stay on, so they're settled when the
  thumb lands; with the thumb up nothing is sent or carried. Off when the app goes to the background, the style
  changes or the gyro is turned off. The first 150 ms after the thumb lands are still skipped.
- Tour: the card's words scroll (at most 35% of the screen) with the count, title, Skip and Next always on screen,
  and the card is never placed off-screen (over a tall highlight, 16dp in from the top or bottom). Step 1 is shorter.

## 0.23-beta.8 (1 December 2026)

Fixes from the beta.7 test. Untested on the TV.

- Hints: short, at most two lines, centred inside the pad (between the scroll strips, 16dp from each side, "…" if
  still too long). Touchpad: "Slide to move · Tap for OK". Mouse: "Slide to move · Tap to click" / "Two fingers to
  scroll". Point: "Hold your thumb down and aim" / "Lift, then tap to click". The same on the mini pad.
- Mini pad: the Pointer icon is the mouse while the gyro is off and the phone while it's on (with the green dot).
  In Mouse and Point styles it has slim scroll strips that fit inside it (right, or left when left-handed, and along
  the bottom), with the hint above the bottom one; two fingers scroll too.
- Subtitles and Audio greyed out in Nuvio: the TV's input (IP Control) stays on the last HDMI while an app runs, so
  when the "which app is in front" check missed Nuvio, the remote took the TV to be on PC, greyed the buttons and
  switched them off. Now an HDMI answer is checked against Nuvio's link first (Nuvio wins), the buttons are only
  greyed on a confirmed input and never switched off, a tap checks again, and in Nuvio they send Red and Green.
- Point mode: steadier. The phone's roll around its pointing axis is taken out (only turning moves sideways, only
  tilting moves up and down); a still zone against tremor that fades in (5°/s at High); the 1€ filter steadier when
  slow; the first 150 ms after the thumb lands are skipped; when the thumb lifts, the last 100 ms of movement are
  taken back and moves still on their way are dropped, so a click lands where you aimed. Settings: Steadiness (Low,
  Medium, High; High by default). Calibration and sensitivity stay.

## 0.23-beta.7 (1 December 2026)

Round 4 of the design. Untested on the TV.

- Big pad: the four style icons as before (Touchpad, Arrows, Mouse, Point). Where the Invert chip was, two small icon
  toggles with an "on" highlight: Invert scrolling (Mouse and Point) and Left-handed (the scroll strip, the style
  icons and Back move to the left). The hint line stays: "Slide to move · Tap to click / Hold for OK · Two fingers to
  scroll" (or what Holding still is set to; the touchpad and Point have their own line).
- Mini touchpad: a clean surface (no scroll strips or their marks), a hint line at the bottom, and two icons:
  Touchpad and Pointer (the Bluetooth mouse). Pointer again turns the gyro on or off ("Gyro on"/"Gyro off", a
  small green dot while it's on): the same Mouse/Point setting as the big pad.
- Apps search: while typing, only the header, the search box and the results show (Continue, Recent, Pinned, the
  mini touchpad, the volume and bottom bars hide); they come back when the keyboard closes.
- Recent: apps only, ones really opened from the remote or seen on the TV; inputs never. Plain filled pills with the
  app's icon. Earlier entries are cleared once.
- Top tiles: holding one opens Change input or app, Rename, and Use the TV's name. A name of your own is kept per tile
  and per input or app (swapping away and back keeps it), on the lock-screen controls too; long names end in "…".
- Tour: the first step explains the style icons, Invert, Left-handed and the mini pad's Pointer and gyro.

## 0.23-beta.6 (1 December 2026)

With Nuvio build `NuvioTV-Tizen-1.5.2-titles-tracks-click-2.wgt`. Untested on the TV.

- Compact: source tray 52 (tiles 40), tabs 40, Playing's pause 84, Subtitles/Audio 48, skip box about 80 (skip
  buttons 40), Show/Hide and OK/Skip intro 42, volume bar 46 (mute 32 in a 40 touch area), Keyboard/Home/Back 48
  with the icon beside the word.
- Mini touchpad above the volume bar: on Playing (it fills the space left) and on Apps (110, under the scrolling
  list), and under the open More buttons sheet (100, between the Close pill and the volume). One finger, the same
  touch engine as the Remote pad in the current style (Mouse and Point fall back to the touchpad until the
  Bluetooth mouse is connected), and in its corner the four style icons, which change the style everywhere.
  Settings > Mini touchpad turns it off. The More buttons sheet is shorter (keys 44, numbers 30, colour keys in a
  40 touch row).
- Point mode, like a laser pointer: the gyroscope read against gravity (turning left and right is around the real
  vertical however the phone is tilted or held), a fixed angle across the screen (30°, or what Settings > Calibrate
  pointing measures), a mild boost only for fast flicks, the 1€ filter against the hand's tremor, the sensors on
  a thread of their own at the phone's fastest rate. Settings: Point sensitivity (60 to 150%) and Recentre on touch
  (off by default). Shake to recentre stays.
- Edge scroll only scrolls up and down; it never sends Left/Right arrows (they opened Nuvio's side menu). Two-finger
  scrolling sends a sideways arrow only when the movement is at least twice as much sideways as up-down. A held
  key's release from the touchpad is queued too.
- Hide sends Yellow when Nuvio is on the TV (our build hides its controls on Yellow, only if they're showing).
- Continue on: with Nuvio as the app before Home, Nuvio's own Continue Watching through the link: CONTINUE WATCHING ·
  NUVIO, the title, "S2 · E4 · 23 min left", a thin progress bar and the poster. A tap plays it (Nuvio opens first
  if it isn't on the TV, and the remote waits up to 12 s for its link). The last item is kept, so the card shows
  even with Nuvio closed; without the link it's the app card as before.
- Staying connected: while Remote mode is on, the remote runs as a foreground service (the controls notification),
  so the TV connection and the Bluetooth mouse stay up with another app in front. It lets go after Settings > Remote
  mode > Stay connected (15 min to 2 hours, 1 hour by default), when Remote mode goes off, or when the TV turns off.

## 0.23-beta.5 (1 December 2026)

Fixes for the pointer clicking and moving by itself (beta.4 test, with the -click Nuvio build).

- Point mode never holds OK: the thumb rests on the pad by design, and a slow start held OK on the TV, which repeated
  it on whatever was under the pointer. In Mouse mode a still finger holds after 0.9 s (was 0.5 s). Settings >
  Holding still has a third choice, Nothing.
- A held key's Release is never dropped: while the connection is down it waits and goes out as soon as it's back
  (1.22 dropped it, and the TV kept OK held, repeating after the finger was up). Keys still held are released when
  the app goes to the background. Presses and other keys keep 1.22's rule (not sent late).
- Edge scroll stops the moment the finger lifts (it used to go on for up to 60 steps).

## 0.23-beta.4 (1 December 2026)

- Settings > Help > Test Nuvio link: with our Nuvio build `NuvioTV-Tizen-1.5.2-titles-tracks-click.wgt` open on the
  TV, the remote joins Samsung's app-to-app channel `io.tizenremote.nuvio` (ws on port 8001, then wss on 8002), sends
  a ping and shows "Nuvio link works: <screen> · <title>", or why not (can't connect, the TV refused, no reply within
  5 s). Every step goes in the Connection log ("Nuvio link: …"). Only a test: nothing else uses the link yet.
- The same Nuvio build makes the pointer click and hover everywhere in Nuvio (player controls and menus, sources,
  details), not only on its Home screen.

## 0.23-beta.3 (1 December 2026)

- Subtitles and Audio in Nuvio: with "On the TV" showing Nuvio TV, Subtitles sends Red and Audio sends Green, which
  our Nuvio build `NuvioTV-Tizen-1.5.2-titles-tracks.wgt` turns into its own subtitle and audio-track menus (a second
  press closes the menu, as Back does). More buttons' Subtitles does the same. Other apps keep opening the player's
  controls. Needs that Nuvio build on the TV; with an older one, Red and Green do nothing in Nuvio.

## 0.23-beta.2 (1 December 2026)

Fixes from the first test of 0.23-beta.1. Untested on the TV.

- Pointer speed: the code from finger (or phone) to the mouse reports is the same as 0.22's, and no speed setting
  changed. What 0.23 added around it: the More buttons pill sat on the pad with a coloured shadow (redrawn with the pad
  on every move), and the Apps tab (Continue card, Recent, pinned, the A to Z list) was rebuilt behind the pad each
  time the remote checked what's on the TV. The pill is now off the pad with no shadow, and the Apps tab is built only
  while it shows. The Connection log now says, every 2 s of moving, how many moves and counts the phone sent
  ("pointer: …"), so the next test shows whether the phone or the TV is the slow part.
- More buttons: a compact pill (36dp) under the pad, centred above the volume bar; nothing covers the pad. While the
  sheet is open it reads "Close" with a down arrow and closes it; swipe down and Back still do.
- Volume bar: mute is its own round button, with a gap and a thin line before −. Its icon shows the state: speaker
  with waves when the sound is on, with a cross (red) when muted. Flipped on each Mute press (here, in More buttons and
  on the lock screen) and read from the TV with the volume (UPnP GetMute); a volume change asks the TV again, so an
  unmute by the TV shows. The lock-screen Mute turns red while muted.
- Playing: "Show controls" is a compact Show | Hide button. Show sends the same key as before and reads Hide for 5 s
  (most players hide their controls by themselves); Hide only sets the word back, since the remote can't see the
  controls and Back could leave the player.
- Subtitles and Audio never send the TV's caption key (it opened the TV's Caption settings). No app here takes a key
  for its subtitle or audio menu (Nuvio has the menus, on screen only), so both open the player's controls to pick the
  track there. On an HDMI input both are greyed out. More buttons' Subtitles does the same.

## 0.23-beta.1 (1 December 2026)

The redesign. Untested on the TV.

- One bottom bar under all three tabs: the volume (the speaker mutes, − and + step it), then Keyboard | Home | Back.
  Playing's own Back and volume row is gone.
- Remote: the four pad styles and Invert as before. A "More buttons" pill at the bottom of the pad (tap, or swipe it
  up) opens a sheet over the pad: Source, Guide, Info, Menu; channel up and down, the numbers, PRE-CH and TTX; List,
  Mute, Exit; the four colour keys; Subtitles, Stop, Play, Pause. Swipe down on its handle (or Back) to close it.
- Playing: the big pause in the middle with Subtitles and Audio either side. The skip box: round rewind and forward
  (no numbers: apps skip by their own amount), and a slider between them: drag the dot to skip further, faster the
  further it goes; it springs back to the middle on release.
- Apps, one scrolling page: a Continue on card for the app before Home (its glow takes the app icon's colour, with
  how long ago), Recent as up to 4 small pills on one line, up to 6 pinned apps as identical cards (anything already
  in the top bar left out; hold to change; "Pin an app" fills a free slot), and all the TV's apps A to Z with a
  search field. The separate "All apps on the TV" row is gone.
- The header says what's on the TV: "On the TV: <name>".
- Settings, Look: Light, Dark or Black (pure black); Black while Remote mode is on; Follow the phone; the accent colour
  (blue, violet, teal, green, amber, red, pink, or Match my wallpaper on Android 12 and newer), with a small preview.
  "Auto" from before becomes Dark with Follow the phone on.
- A press that can't reach the TV gives a short buzz and "Not sent".
- First run, only for a fresh install (no saved TV): Find your TV; Choose Allow on your TV (a drawing of the TV's
  question, the Power On with Mobile tip, "Waiting for the TV…"); Your top three (inputs with the names the TV gives
  them, and its apps); Pin your apps (up to 6); then a 6-step tour over the real screens, which Settings > Replay tour
  shows again. A fresh install starts with no owner-specific tiles or settings (HDMI 1 to 3, then YouTube, Netflix
  and Prime Video until picked), doesn't assume Free My TV is on the TV, and doesn't look for the test TV's model
  name over Bluetooth. Installs that already had a TV keep everything and skip all of this.
- Wording: Instant inputs no longer names PC and PS5.

## 0.22-beta.1 (1 December 2026)

Versions now count from 0.x until a stable 1.0; betas are untested builds. (Built first as 1.22, same fixes.)

- Find your TV: the address box no longer suggests one, and Connect with it empty asks for the address.

Fixes from the code review of 1.21 (30 November 2026).

- Open TV: the 30 seconds of wake packets are now timed by the clock. A TV in standby answers at once ("standby"),
  so 1.21's 30 rounds were over in about 6 seconds and it gave up too early. The new-address search starts after 15 s.
- Volume after the TV gets a new address: the volume address is looked up again for the new one (1.21 kept sending
  to the old address until the app was closed fully).
- Lock-screen and notification buttons: each press is kept open until its key has gone out to the TV (well under a
  second when connected, 5 seconds at most), so Android can't close the app before it's sent.
- Presses while the connection is down: only plain key presses and typed text wait for it (up to 6 s, as before).
  Held keys (hold OK), mouse moves, Power and input keys are dropped instead of arriving seconds late; the log says
  "not sent (no connection): …".
- Instant inputs (IP Control): one "refused" answer from the TV no longer drops the pairing; only a second one in a
  row does. The log says which happened.

## 1.21 (18 November 2026)

After the TV had been off overnight: Open TV didn't wake it, the TV asked Allow again, and Home opened Samsung's home.

- Home: one unanswered question to the TV (it was still starting up) marked Free My TV as not installed, so Home went
  to Samsung's home from then on. Now that takes three misses in a row on separate connections, and if Free My TV
  doesn't open, Home falls back to Samsung's home instead of doing nothing. This version marks it installed again on
  the next connection.
- Allow again: a refusal of the saved permission no longer drops it at once. The remote keeps it and tries again in
  4 seconds; only a second refusal in a row drops it. The log says which happened ("TV refused the saved
  permission", "Connected with the saved permission", "New permission from the TV").
- Open TV: wake packets every second for up to 30 seconds (was every 3 seconds for 20), and halfway the remote looks
  for the TV at a new address in case the router changed it overnight. The log shows "Wake: …" lines and whether the
  TV is on Wi-Fi or a cable.
- "On the TV now" with the TV's own remote: a switch to an HDMI input is now taken as it is. 1.19 asked the apps
  first, and one still reporting itself "visible" behind the input was marked instead. The log says "TV input now: …".

## 1.20 (17 November 2026)

- Lock-screen and notification buttons answer at once, quick presses included. 1.18 and 1.19 held each press open
  for 9 seconds, and Android waits for that before delivering the next one, so several presses arrived seconds late.
  Volume presses add up from the level last read (kept 20 seconds) instead of reading the TV each time.
- Removed: the home-screen widget (it looked broken) and the picture mode per source (the TV didn't change mode).
  Remove the widget from the home screen if it's still there.

## 1.19 (17 November 2026)

- Notification and lock screen: the everyday controls only (volume down and up, mute, play/pause, Home), so a source
  is never changed by accident. Pulled down: Back as well, and the first three tiles under "Sources". The tiles are
  whatever that TV's first three are, so it works on any TV (HDMI 1 to 3 on a TV without PS5, Nuvio or Free My TV);
  Home is Samsung's own home on a TV without Free My TV.
- Widget redesigned: the TV's name (opens the remote) with Home and the remote at the top; Back, volume, play/pause
  and mute as big buttons; the three sources as small outlined chips at the bottom.
- Picture mode: reads the TV's current mode first. On a PC input or while HDR plays the TV names its modes with a
  suffix ("StandardPC", "StandardHDR") and refuses the plain name: the remote then sends the name with that suffix.
  Calls to IP Control go one at a time (the TV drops overlapping ones). Set 3 seconds after an input opens. The log
  says "IP Control: picture now …, wanted …" and what the TV reports afterwards.
- Picture modes are in a list of their own: Settings, Picture, Picture mode per source.
- "On the TV now" follows the TV's own remote while the app is open (the input is checked every 9 seconds).
- A thin line between the tabs and the pad again, inside the one border.

## 1.18 (17 November 2026)

- Lock-screen and notification controls: when the app goes away with the TV on, a silent notification holds your
  first three tiles (PC, PS5, Nuvio), volume down and up, and play/pause; pulled down, also mute and Home. It shows on
  the lock screen, goes when the TV is turned off from the phone, and after 4 hours. Settings, On the phone, turns it
  off. Android asks once for notifications.
- Home-screen widget (4 x 2, in the style of Samsung's own): the first three tiles, then volume, play/pause, Home and
  the app. Settings, On the phone, Add puts it on the home screen.
- Quick Settings tile "TV remote": opens the remote from the pull-down panel. Settings, On the phone, Add.
- The input on the TV: with Instant inputs paired, when no app is in front the remote asks the TV which input it's
  on (IP Control's getTVStates) and marks that tile "On the TV now". The Connection log shows "TV states: input …,
  picture …".
- Picture mode per input or app: Settings, Picture: Keep as is, Standard, Dynamic, Movie or Filmmaker Mode for each
  tile, set through IP Control a moment after it opens from the phone (the widget and lock screen too). The command's
  parameter name isn't published: the log says "IP Control: picture … ok" or what the TV answered. PS5 games get
  Game Mode by themselves (the TV's Auto Game Mode).
- One way to open tiles for the app, the widget and the lock screen alike (IP Control, the local channel, then Free
  My TV, then the TV's HDMI key).

## 1.17 (17 November 2026)

- One border round the tabs and the pad together (no line between them), as one block apart from the apps tray.

## 1.16 (17 November 2026)

- Remote screen: the tabs and the pad are one block (no gap, one colour), set apart from the apps tray above.
- Keyboard screen: the text field's writing is smaller and plain, with a short placeholder.
- Edge scroll left and up (right and down worked in 1.15): at those edges the cursor sat on Nuvio's side bar and top
  bar, which took the arrows and the wheel. The first step now moves the cursor back in a little, then scrolls.

## 1.15 (17 November 2026)

- Keyboard screen compact: one-line title, the explanation as the text field's placeholder, shorter Paste / Speak /
  Clear: the mouse pad gets most of the room above the phone's keyboard.
- More space between the apps tray and the tabs.

## 1.14 (17 November 2026)

- Point mode: holding OK is a touch of its own. Point at the item, lift the thumb, put it down again and keep the
  phone still: OK is held. Stopping on a title while pointing no longer holds it (1.11 to 1.13 did). Tremor
  (under about 14 degrees a second) doesn't count as moving.
- PC, PS5 and Nuvio sit in a tray of their own, set apart from the tabs and the pad by colour and space.
- Edge scroll sideways: the side bands are wider (12% of the screen), and a push across nearly the whole screen
  counts as reaching that edge. The Connection log says when the cursor enters an edge band and when scrolling
  starts ("edge band: right (cursor about …)", "edge scroll: armed right").

## 1.13 (17 November 2026)

- Typing: the phone is now a Bluetooth mouse only, by default (Settings > Bluetooth keyboard turns the keyboard back
  on). With the keyboard, the TV took the phone for a physical keyboard set to Arabic and converted typed text by
  that layout, even text sent through its own keyboard (SmartThings' typing too). Without it, the TV's own keyboard
  takes the phone's text letter for letter, English or Arabic. If the TV still treats the phone as a keyboard, remove
  the phone from the TV's Bluetooth list and pair it again (it now pairs as a mouse).
- The keyboard screen has a mouse pad under the text box: move and click on the TV while typing.
- All apps: an app the TV lists under two ids (WATCH IT, MBC Shahid) shows once, with its icon, by name.

## 1.12 (17 November 2026)

- PC, PS5 and Nuvio sit above the tabs (Remote, Playing, Apps), so the tabs are between them and the pad: a tap
  meant for the pad's mode buttons can't open an app by mistake.
- Settings rebuilt as grouped cards (TV, Remote mode, Buttons and volume, Touchpad mouse and pointing, Look, Help):
  short names, one grey line under each, switches on the right, choices showing their value and opening a short
  list. "Keep the screen on" is one row (Off, 5, 10, 30 min). Invert scrolling is in Settings too.
- Edge scroll left and right: the push towards the edge is measured over time, not per message (Point mode's many
  small moves never added up sideways in 1.11).

## 1.11 (17 November 2026)

- Typing: whenever the TV's own keyboard is open (Nuvio's search), text goes through the TV's text route, which
  types the exact letters. Bluetooth typing follows the TV's keyboard layout and gave Arabic letters for English
  keys ("the dark" came out as "فاث يشقن").
- Connection: coming back to the app checks the connection with a ping and reconnects at once if the TV has let
  it go; a ping every 20 s keeps it from going idle.
- Point mode steadier: slow movements are smoothed much more (a hand's tremor), quick ones stay quick. Holding OK
  goes by the phone being nearly still for 0.7 s, however the cursor drifted on the way.
- Edge scroll tolerates a shaky hand: the edge counts within 8% of it, small moves don't stop the scrolling,
  moving back out of the edge does (or a click). Up to 60 steps.
- App logos kept in the remote (Netflix, Prime Video, YouTube, Nuvio, Apple TV, Spotify, Plex, Crunchyroll, Max),
  for when the TV doesn't hand over its own icons.

## 1.10 (17 November 2026)

- Instant inputs through Samsung's IP Control (the TV's "IP Remote" setting, HTTPS JSON-RPC on port 1516, the way
  installers' control systems switch Samsung TVs): Settings > "Instant inputs: pair with the TV's IP Remote", Allow
  on the TV once. PC and PS5 then try it first (`inputSourceControl`), before the TV's local channel and Free My TV.
  The log says "IP Control: HDMI3 ok in … ms" or why not.
- An Invert button at the pad's top corner (Mouse and Point modes): scrolling the other way round.

## 1.9 (17 November 2026)

- The mouse no longer stays on "Starting the mouse…" after coming back to the app: if the phone's Bluetooth service
  let it go meanwhile, it starts over by itself. When the TV drops the mouse, the remote asks it to connect again.
- Taken out again: starting the TV's channel app from 1.8 (the TV's server doesn't know it: "unknown", "start
  refused"), which only added 2 s before the Free My TV route.

## 1.8 (17 November 2026)

- PC and PS5: tried starting the TV's channel app (mobilebff) when the switch got no answer; the TV refused it
  (removed in 1.9).
- Connection: stays connected to the TV and as a mouse for 3 minutes after leaving the app or turning the screen off,
  so coming back is instant. A dropped connection comes back by itself at once (then up to 3 more tries) before the
  banner shows, and presses made while it reconnects are sent once it's back (up to 6 s old).
- The screen no longer jumps to Playing by itself: it stays on the tab last used. The pad's own automatic switch
  (Mouse or Touchpad by app) never happens while the pad was used in the last 8 s.
- Edge scroll: the cursor pushed to an edge of the screen and kept there for 0.7 s scrolls that way, slowly (up and
  down with the wheel, left and right with the arrow keys); any move or click stops it. Settings > Mouse.
- Two-finger slides and the bottom strip sideways: sent as the arrow keys (the TV ignores sideways scrolling).
- Point mode: pointing at an item and then keeping the phone still for 0.7 s holds OK on it (1.6 and 1.7 gave up
  on the hold once the phone had moved), and the cursor stays put while held.

## 1.7 (17 November 2026)

- PC and PS5 switch straight to the input in about a second, also from inside Nuvio. (The direct switch failed while
  Free My TV was watching for Home on the same channel; Free My TV's build of 17 November, afternoon, no longer does.)
- When the TV doesn't answer the direct switch within 1.5 s, the remote goes through Free My TV at once instead of
  waiting 6 to 9 s for the TV's lists first. Only the latest PC or PS5 press acts: pressing again doesn't stack routes.
- The Connection log shows how long the TV took ("ok in 640 ms", "no answer in 1500 ms").
- "Teach the way to an input" removed: inputs open only through the TV's own channel, Free My TV, or the TV's HDMI key.

## 1.6 (17 November 2026)

- Point mode, the fourth pad button (Touchpad | Arrows | Mouse | Point): with the thumb on the pad, turning the
  phone (held like a remote, screen up) moves the cursor, through the phone's gyroscope. Lift the thumb and it stops.
  Tap = click; thumb down and the phone kept still for 0.6 s = hold OK; two fingers scroll, two-finger tap = right
  click. Two quick shakes bring the cursor back to about the middle. Settings > Mouse > Point speed. The sensor runs
  only while the thumb is down (the shake watch only while Point is chosen). Apps that follow a cursor switch to Point
  instead of Mouse when Point was the last one picked.
- Saved TVs: tap the TV's name at the top (or Settings > TVs) to switch, add or remove one. Each keeps its own pairing,
  tiles, recent apps, Bluetooth mouse connection and the way to its inputs; the first one is the one paired before, as before.
- TVs without Free My TV (the remote checks): Home opens Samsung's own home, and new TVs start with HDMI 1 to 3,
  YouTube, Netflix and Prime Video as tiles.
- The TV's own app list and icons: the home screen's apps, with their icons, from the TV's local channel; they show
  in the tiles and in All apps. Inputs still called "HDMI n" take the TV's name for them (a console's, over HDMI-CEC).
  An app the TV's server won't open is opened through its home-screen tile.
- Inputs on any TV, by the fastest way that works there: the local channel; Free My TV (where installed); a way taught once
  through the TV's source list (Settings > Teach the way to an input); else the TV's HDMI key (TVs before 2021).
- The on-screen − and + move the volume by the same step as the phone's buttons (5 by default).

## 1.5 (17 November 2026)

- Mouse: two fingers slide to scroll any way (as the strips do, following the fingers) and a two-finger tap is a
  right click.
- Mouse: holding still for half a second now holds OK, as the TV's own remote does (Nuvio opens a title's menu), on
  whatever the cursor is over; let go to release. Settings > Mouse > "Holding still on the mouse pad" switches back to
  dragging.
- PC and PS5: the input's id is remembered from the first switch, so later ones go straight to it (the TV's list
  took up to 3 s to answer the first time on the test TV (a Q80C)). A TV that switched this way before is asked again even
  after a moment it didn't answer (it was busy), instead of falling back to Free My TV until the app is reopened.
- Tested on the test TV (a Q80C) (1.4's log): the TV's local channel switches to HDMI 3 directly, with `launch.app` on its
  home-screen tile the first time and `launch.extsource` after.

## 1.4 (17 November 2026)

- PC and PS5 switch straight to HDMI 3 and 4 through the TV's local SmartThings channel
  (`com.samsung.tv.mobilebff`: `get.extsources` and `launch.extsource`, else the home screen's input tile with
  `launch.app`), found by the Home Assistant samsungtv_smart project. No pairing, no Free My TV step. Settings >
  Connection log shows each step ("input channel: …"). When the TV doesn't answer it, the remote uses the route below.
- Otherwise PC and PS5 open by sending the port's number (3 or 4) once Free My TV is up, which Free My TV (17 November build)
  turns into that input wherever its focus is. Pressing OK on the first tile opened Nuvio when the focus was still
  on Nuvio. Waits 0.65 s for Free My TV to come to the front.
- The volume number and the TV follow the slider as it moves (it used to change only on letting go).
- The phone's volume buttons move the TV's volume 5 a press (Settings: 1, 2, 5 or 10), set in one go when the TV's
  level is known. Volume changes are sent one at a time, newest first, so quick presses or a quick slide never land
  out of order.

## 1.3 (17 November 2026)

- Scrolling follows the thumb: down scrolls down, right scrolls right (1.2 had both the other way).
- PC and PS5 open quicker: the remote asks every 0.25 s whether Free My TV is up and waits 0.45 s (was 0.4 s and 0.7 s).
- The auto-switch's checks of which app is on the TV run on their own, so they never hold up opening an app or input.
- A mode picked by hand holds until the TV changes app, also when the mouse reconnects.
- Bluetooth turned off or on from the phone's quick settings is picked up while the app is open.
- Says so when another app on the phone already uses Bluetooth as a mouse or keyboard (only one can).
- When the TV asks for text while the Bluetooth keyboard was typing, the TV's own text request takes over cleanly.
- Leaving and reopening the app quickly no longer leaves an old Bluetooth registration behind.

## 1.2 (17 November 2026)

- Mouse mode replaces Pointer: the phone becomes a real Bluetooth mouse and keyboard for the TV (paired once in the
  TV's Bluetooth settings, then it connects by itself while the app is open). Apps that follow a mouse (Free My TV,
  Nuvio, the browser) now click what the cursor is on.
- One thumb: slide to move (quick slides go further), tap to click, keep still half a second to hold the button and
  drag (a strong vibration says it's held), lift to let go. No right-click.
- Scrolling: a strip on the thumb-side edge scrolls up and down (a flick keeps going), the bottom strip sideways.
- Switches by itself (Settings > Mouse): Mouse when Free My TV, Nuvio or the browser is on the TV and the mouse is
  connected, back to the touchpad (or arrows, whichever was used last) for streaming apps. Picking a mode by hand
  holds until the TV changes app.
- Keyboard types through the Bluetooth keyboard when it's connected (into the text box selected on the TV); letters
  a US keyboard can't type, and text the TV asks for itself, still go through the TV's own text request.
- Bottom row is now Keyboard | Home | Back; Settings > Left-handed flips it and moves the scroll strip to the left.
- Mouse speed setting; Settings > Pair the phone with the TV explains the pairing.
- The volume bar is a little shorter in Mouse mode, so the pad reaches further down.

## 1.1 (17 November 2026)

- Apps and Home now open through the TV's own server (port 8001), which the test TV (a Q80C) accepts; the remote channel's
  launch request did nothing there. Store apps go by their Smart Hub number.
- PC and PS5: the TV ignored the HDMI keys, so the remote opens Free My TV and picks its PC or PS5 tile.
- All apps: the TV doesn't hand the phone its full list, so it shows the apps the TV confirms from a list of known
  ones (the test TV's, and common store apps).
- Pointer: a tap now presses OK on what the cursor points at (the TV refused pointer clicks, "cursor not available").
- Settings > Connection log: what the TV answered, for testing.
- Button labels centred under their icons; tab icons sit next to their names.

## 1.0 (17 November 2026), first build

- Three screens: Remote (PC, PS5, Nuvio; touchpad, round arrows or pointer; volume; Back, Home, Keyboard), Playing
  (pause, skip, drag to skip further, show controls, OK / skip intro) and Apps (six tiles with the TV's own icons,
  Recent with "Continue <app>", All apps with search). Swipe between Playing and Apps.
- Home opens Free My TV directly; hold it (2 s, settable) for Samsung's home.
- Power: hold 1.5 s to turn off, keep holding to 3 s for the sleep timer (30, 60, 90 min). When the TV is off, a tap
  turns it on (Wi-Fi wake-up) and opens Free My TV.
- Remote mode toggle: back gesture = TV Back, volume buttons = TV volume, screen stays on (10 min after the last touch
  by default; off as soon as the TV turns off).
- Keyboard: opens by itself when the TV asks for text; paste, paste suggestion, voice typing.
- Settings: Remote mode's features, keep-screen-on time, pause on calls (with a Resume notification), hold time,
  touchpad speed, vibration, theme (auto, light, dark), open the TV's settings, change TV.
- Opens on Playing when a film or video app is on the TV. Finds the TV on the Wi-Fi, and again after its address
  changes. Connected only while the app is open.

To check on the TV in the first test round: see "To check on the TV" in TIZEN-REMOTE.md.
