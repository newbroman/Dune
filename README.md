# Dune — a minimal text launcher for Android

> **Dune 2** (in `dune2/`, installs alongside the original and is also called *Dune* on the phone) rebuilds Dune from **hubs**: one page per area of life, each with
> Dune's own live view, a one-line summary on Home, and a hand-off row to the apps that do the job in full (*↗ last app* and
> *apps ▾*). You choose your hubs and their order in Settings › Hubs. 2.0 has **Home**, **Comms** (people-first: everyone who
> has messaged or emailed you this week, across apps, with reply / call / text / WhatsApp), **Tasks** (tasks and notes,
> by voice too), and Dune's Map, Weather, Groups, Widgets and Rozmowa pages as hubs. **Record** (2.2: Dune's own camera – photo
> and geotagged video into Pictures/Dune and Movies/Dune – an audio recorder that keeps going with the screen off, and a gallery of
> photos, videos, recordings and GPS tracks). The Map hub records **tracks** (● track; GPX to share). **Music** (2.3: what's playing in any app with cover art, progress
> and controls; play anything by name in Spotify or YouTube Music, typed or spoken; BBC radio; recently played). **Connect** (2.4: Wi-Fi and nearby networks, Bluetooth devices,
> a network scan that finds and names printers, speakers, computers and cameras with their setup pages, printer and speaker
> set-up, speed test, public IP, VPN and L14 status). **Weather** is now Dune's own forecast (now, rain in the next two
> hours, 24 hours, the week, sun and UV; widgets optional below), the **Map** finds places and gives walking, cycling and driving
> routes, and every hub's *apps ▾* list can have apps added or removed. **Claude** (your Claude projects: open one in the Claude app, its GitHub repo's last push and build, ask about it; 3.04: *code session* starts a Claude Code cloud session on a project's repo – hold to say what it should do – the Ask box switches between *chat* and *code*, and *On this phone* runs your own Termux scripts). 3.09: **App projects** – Play Console (the app, or its website), any widget (such as one Claude made for you, with your Play Store reviews), and your Claude chats and pages about your apps; add a link with *edit*, or Share › *Dune app projects*. The links stay on the phone, and in its backups. 3.10: *+ Claude widget, wide* (or *large*) goes straight to Claude's own list of the widgets you made. *edit* changes or removes links by name, and the **Claude** hub shows Claude's usage widget. 3.11: lists inside widgets scroll, and press and hold on a widget gives taller, shorter, move and remove. 3.12: Tongues, Rozmowa and the well logger no longer stay blank: Dune replaces a page Android never started or shut down, offers *try again* / *restart Dune* if that doesn't help, and coming back from full screen shows the page in its hub again. 3.13: Tongues only speaks while it's on screen (changing the lock screen picture in Settings set it talking). 3.06: *Connect* opens Termux even when Dune's own test can't reach the L14 (Tailscale split tunnelling leaving Dune out, or a slow relayed route), and *set up Termux* fully upgrades a fresh Termux first. 3.07: the L14 section is one status line (Tailscale · L14 · Termux) with *Connect*, *Disconnect* and your own commands; a step opens only when it needs attention, and SSH, Termius, Wake, set up Termux and keep Termux alive are under *details*. **Learn** (Cloze – newbroman.github.io/cloze – inside Dune with voice: fill the missing word in real Polish,
> Welsh, German and Norwegian sentences; due reviews and streak on Home). Coming: Agenda, Jobs,
> Wallet, Learn, Machines. Releases carry both `Dune.apk` and `Dune2.apk`.

Black, text-only home screen with: clock and date, weather (Open-Meteo, no API key),
notifications grouped by app, a task list, favourite apps, Termux shortcuts, and an L14 panel
(online status, warnings about its backups, services, disk and NRG jobs, SSH, Termius, Wake-on-LAN,
one-tap remote commands).

## Gestures
- **Swipe right** – your app groups, as a list of categories (tap one to see its apps); **twice** – Rozmowa, the Polish conversation app, with mic and voice (*full screen* opens it on its own, like an app; so does tapping it in My apps or Languages).
  **Swipe left** – your widgets; **twice** – the Inbox; **three times** – a map with you on it: Mapy.com
  (basic, outdoor, aerial, winter, traffic) or OpenStreetMap, contours, cycling and satellite maps from the menu, and *☀ lines* for the
  solstice, equinox, cross-quarter and lunar-standstill sunrise and sunset bearings from where you stand, as on the Spheres weather page;
  **four times** – your Weawow widgets, as large as you like.
  Home or Back returns to the middle.
- **Swipe up** (or tap *apps*) – the command bar: type to find apps, people (call / text / WhatsApp), tasks, messages and your web apps, run a command ("add task…", "navigate to…"), or ask the AI. Enter launches the top app; no match offers a web search.
- **Swipe down** on home – pulls down the notification shade. Swipe down at the top of the app list – back home.
- **Favourites** sit on the home screen as a grid of icons; long-press one to move it left or right or remove it. Web pages can be favourites too: long-press one in My apps › Add to favourites.
- **Long-press** an app – favourite / hide / move or copy to another group / app info / uninstall. Long-press a favourite – reorder or remove.
- Tap a task to tick it, long-press to delete. Tap a notification to open it, long-press to dismiss that app's.
- Tap the clock for alarms, the date for the calendar, the weather to refresh, the L14 status to recheck.
  Tap the L14's warnings to see every check, tap again to go back to just the problems.

## Home screen extras
- **Polish clock** – the date in Polish and the time in words (*osiemnasta czterdzieści jeden*). Tap to hear it.
- **Phrase of the day** – from Polish Phrase Master; moves on every third time you wake the phone. Tap to hear it, *another* for a different one, long-press to open the app.
- **Claude** – its icon sits beside the clock for one-tap access.
- **Ask Dune** – type or tap 🎤: "navigate to…", "set an alarm for 7:30", "5 minute timer", "add task…",
  "how do you say … in Polish", "play … on Spotify", "open …". Anything else offers Claude, Gemini, Google or Translate.
- **Coinbase** – your holdings and total in pounds, from a *view-only* Coinbase API key (ECDSA) stored encrypted
  on the phone. Tap to open Coinbase, long-press to refresh, *hide* to mask the figures.
- **Widgets** – "+ add a widget" puts any app's widget (Google Translate, Weawow, Maps…) on the home screen.

## Workspace
- **Inbox** (two swipes left) – messages, email and other notifications in one stream, newest first. Filter by
  Messages / Email / Other, reply in place (typed or 🎤) where the app allows it, ✕ to dismiss, and *✦ Catch me up*
  for an AI summary. Messages and emails are also kept in a 7-day log on the phone so they can still be found after
  you clear them (Settings › Dune AI › Forget the saved message history).
- **Dune AI** – anything Ask Dune can't do itself goes to an AI using your own OpenAI or OpenRouter key (stored
  encrypted): "when is Tom coming?", "what's on this week?". It can read your messages, tasks and calendar – each
  can be switched off – and nothing is sent until you ask.
- **Workspaces** – saved pairs of apps opened side by side in split screen, e.g. *Maps | Spotify*
  (Settings › Workspaces).

## Drive mode
Opens when the phone connects to your car's Bluetooth (Settings › Drive mode › choose your car), or tap *drive*.
Big buttons for Home, Navigate…, Spotify, BBC Sounds, Spheres and Messages; play/pause/skip for whatever is playing;
new messages are read aloud; *Reply* takes your answer by voice, reads it back and sends it after a few seconds unless
you cancel. The 🎤 Speak button takes any command above plus "read my messages", "reply …", "pause", "skip".

**Hands-free:** turn on *Wake word “OK Computer”* (Settings › Drive mode) and say "OK Computer" instead of tapping
Speak. It listens with [Vosk](https://alphacephei.com/vosk/), entirely offline, and only while Drive mode is on (a
notification shows when it is listening). A car or headset voice button can also open Speak: pick Dune if asked.

## Phone setup
1. Install the APK (from Releases, or over USB with `adb install -r Dune.apk`) (allow "install unknown apps" for your file manager/browser when asked).
2. Open Dune › tap "Make Dune your home app" › pick Dune.
3. Settings in Dune: allow notification access, location (or type a place), Termux permission.
   Android 13+ greys out notification access for sideloaded apps: Settings › Apps › Dune › ⋮ ›
   *Allow restricted settings*, then enable it.

### Termux (once)
Set the L14's address in Dune › Settings › L14, then tap *set up Termux* under L14 on Home (or *Set up Termux
for the L14* in Settings). Dune writes `l14/termux/l14` and `l14-setup.sh` into Termux and runs the setup: it
installs openssh, tmux, mosh and – unless the Tailscale Android app is on the phone – Tailscale for Termux,
makes an ssh key, writes `~/.ssh/config` (`Host l14`, keepalives), turns on `allow-external-apps`, and puts
the key on the L14 if it can reach it. If Termux's packages can't be updated it tries three times, then stops
and says why; run it again once that's put right. The same by hand, in Termux:
```
curl -fsSL https://raw.githubusercontent.com/newbroman/Dune/main/l14/termux/l14-setup.sh | L14_HOST=<address> bash
```
**Connect** (L14 section, or the Connect hub) then opens Termux and runs `~/bin/l14`: it takes Termux's wake
lock, checks the L14 answers, and if not brings Tailscale up – with Tailscale inside Termux it starts
`tailscaled` (userspace networking), runs `tailscale up`, opens the login link in your browser by itself and
waits; with the Tailscale app it opens the app – then connects with mosh when the L14 has `mosh-server`
(survives the phone sleeping or changing network), else ssh with keepalives, into a tmux session called
*dune* so a dropped connection comes back to the same shell. `l14 --status`, `l14 --ssh`, `l14 --login`.

*keep Termux alive* (under L14) shows the switches that stop Android killing the session: battery
optimisation off for Termux and Tailscale (Dune asks Android), Termux's *Acquire wakelock* notification
button, and – Android 12+ only, by adb, once, with the phone plugged into the L14 – the phantom process
killer:
```
adb shell "/system/bin/device_config set_sync_disabled_for_tests persistent"
adb shell "/system/bin/device_config put activity_manager max_phantom_processes 2147483647"
adb shell "settings put global settings_enable_monitor_phantom_procs false"
adb shell "dumpsys deviceidle whitelist +com.termux"
```
On the L14, for mosh: `sudo apt install -y mosh tmux` and, if ufw is on,
`sudo ufw allow in on tailscale0 to any port 60000:61000 proto udp`.

### L14 (once, on the laptop)
```
sudo apt install -y openssh-server ethtool
hostname -I                      # the IP to put in Dune settings
ip link | grep -A1 -E "^[0-9]+: (en|eth)"   # MAC (link/ether) of the wired port, for Wake
```
Wake-on-LAN only works over a wired connection with WoL enabled in the BIOS.

### L14 warnings (once, on the laptop)
The L14 panel lists what needs attention on the L14: backups (nightly USB, weekly Drive, the Drive copy,
USB drive plugged in), services (Drive mount, hydrobot, NRG ship watcher, failed units, Claude Remote
Control), the machine (disk space, on battery, updates, restart needed) and NRG jobs (last ship, report
PDF older than its sources, Water Watch overdue, dashboard publish), plus the slow findings of the
daily `l14-health` check, and the open tasks of NRG's task register (`task_lint.py`, re-run on the
L14 every 6 hours; tap the *NRG tasks* line to fold the list). It comes from `l14/l14-status.py`, a small read-only service on the L14:
```
curl -fsSL https://raw.githubusercontent.com/newbroman/Dune/main/l14/install.sh | bash
```
It prints the address, port and token to put in Dune › Settings › L14. To see the phone's warnings
away from home, put [Tailscale](https://tailscale.com) on the L14 and the phone and use the L14's
Tailscale address (100.x.y.z) as its address in Dune; no router ports are opened. The service answers
only localhost, home-network and Tailscale addresses, and only with the right token. Run
`l14-status.py` on the L14 to see the same checks in the terminal.

### Phone care: back up and tidy the phones
`l14/phone-care.py` (installed as `~/bin/phone-care` by the same `install.sh`) backs up every phone that runs
Dune 2 to Google Drive – `99 Backups/phones/<phone>/` on the rclone remote mounted at `~/Drive` – and then tidies it.
Photos, videos, downloads, documents, recordings, QField projects and WhatsApp media are copied, new and changed
files only; nothing is ever removed from the backup.
```
phone-care              # phones plugged in by USB (USB debugging on): back up, then tidy
phone-care --dry-run    # say what would happen; change nothing
phone-care status       # when each phone was last backed up
phone-care undo         # put everything in the phone's _to_delete folder back
```
Without a cable, *Settings › Phone care › Back up and tidy this phone* in Dune saves a Dune backup (tracks, map
layers and settings live inside the app), then runs `l14/termux/phone-care` in Termux: it sends what the backup
lacks to the L14 by rsync over ssh, a batch at a time, and the L14 passes it on to Drive. Termux's home goes too,
without its ssh keys. The first backup of a phone is much quicker by USB.

Tidying only ever **moves** files, into `_to_delete/<date>/` on the phone, and only once the backup holds a copy of
the same size: installers older than 14 days, `name (1).ext` copies of a file beside them, unfinished downloads,
downloads untouched for 180 days, and Dune's automatic backup zips beyond the newest three. Photos, videos and
recordings are never touched. Look through `_to_delete` and delete it yourself. Logs go to `~/logs/YYYY-MM/`;
the L14 panel in Dune shows each phone's last backup. Needs `adb`, `rclone` and `rsync` on the L14.
Tests: `python3 l14/test_phone_care.py` (a pretend phone, the real rclone and rsync).

## Building
`./gradlew assembleRelease` (JDK 17+, Android SDK 35). Every push to `main` builds the APK on
GitHub (Actions › latest run › *Dune-apk*); pushing a tag such as `v1.4` also publishes it as a
GitHub Release.

The release signing key is not in this repo. Locally, `keystore.properties` in the project root (git-ignored)
is a link to a copy in a private keys folder outside the repo, and its `storeFile` gives the full path to the
`.jks` there. On GitHub the build recreates `keystore.properties` and `app/dune-release.jks` from the secrets
`DUNE_KEYSTORE_B64` and `DUNE_KEYSTORE_PASSWORD`. If the key file is missing the build does not stop: it makes
an unsigned APK (`*-release-unsigned.apk`), which will not install. Builds signed with any other key will not
install over an existing Dune.
