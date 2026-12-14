# dumbtv state — TCL TV

Captured: 2026-12-13 23:23
Read this before changing anything. It records what is already done on this TV, so the
work is not started again from zero. Regenerate it with `./tcl/state.sh`.

This file is in two places, identical:
  /sdcard/dumbtv/STATE.md          on the TV  (adb shell cat /sdcard/dumbtv/STATE.md)
  tcl/state/STATE.md               in the repo

## Device

| | |
|---|---|
| Model | Smart TV (G10) |
| Platform | Google TV / Android TV, SDK 34, build UTT2.250416.001 |
| Screen | physical 3840x2160, overridden to 1920x1080 |
| Density | 320 |
| Home screen | `tv.dumbtv.home.glass` 1.6.0 — HOME opens it |
| Accessibility service | tv.dumbtv.home.glass/tv.dumbtv.home.glass.Guard (what replaces the stock home on arrival) |
| TCL live TV app | `com.tcl.tv` 3.19.00_30d302d_260610 |
| Disabled packages | 32 (see packages-disabled.txt) |

**1.7.0 is built and waiting in this repo, not yet on the TV** (the panel was unreachable
when it was written). It adds the night dim, the sunrise/sunset light on the wallpaper, a
bigger-text option, the wallpaper wobble, a test pattern on a held BACK, crash notes, and a
six-hour self-repair. It keeps every setting above. Install it with `./tcl/glass/install.sh`
while someone is at the TV; `1.6.0` stays installed and working until then.

That count includes `tv.dumbtv.home`, the duplicate launcher switched off by
`tcl/glass/install.sh` so it cannot take HOME. It is not part of the package pass.

HOME opens dumbtv home on this set: pressing HOME lands on
`tv.dumbtv.home.glass/.Home` even though `launcherx` is still the bound HOME in the
package manager. That is the Guard accessibility service doing the replacing, not a
mistake to correct — `tcl/glass/install.sh` sets it up and `--undo` hands HOME back.

The 1920x1080 override on a 4K panel is deliberate: it is what keeps the home screen and
the app tiles at a readable size on this set. Do not clear it.

## Home screen settings (`home.conf`)

The launcher reads `/sdcard/Android/media/tv.dumbtv.home.glass/home.conf`. A file pushed there is merged in once, so the
media copy is the one to edit; the app then writes its own copy into its data folder.
The hand-maintained default in the repo is `tcl/home-glass.conf`; `tcl/state/home.conf`
is the live copy, which is what the TV actually runs.

| Setting | Value |
|---|---|
| tiles | large |
| layout | rows |
| order | custom |
| labels | focus |
| inputs | off |
| background | image |
| dim | 40 |
| rotate | off |
| lock | off |
| accent | white |
| garland | on |
| weather | on |
| text | normal (default) |
| night | off (default) |
| wobble | off (default) |

App row order, first four: com.tcl.tv com.google.android.youtube.tv uz.telecom.telecomtv com.vk.tv

Pinned, always first in this order: com.google.android.youtube.tv, uz.telecom.telecomtv,
com.tcl.tv. A pinned tile cannot be moved or hidden from the TV; TCL's live TV app is pinned
third on purpose, so it stays there after a reinstall or a pushed default file.

TCL's live TV app is in the app row, third. Hidden tiles: com.vectorunit.purple.googleplay.

**Why each value is what it is** is in `tcl/state/DECISIONS.md`, also on the TV at
`/sdcard/dumbtv/DECISIONS.md`. Read that before "correcting" a value that looks wrong: it
records the ones that were chosen, and the three times a default silently replaced one.

## Wallpaper

| | |
|---|---|
| File | `/sdcard/Android/media/tv.dumbtv.home.glass/wallpaper.webp` (what the TV shows now) |
| Original | `/sdcard/Android/media/tv.dumbtv.home.glass/wallpaper-original.png` |
| 4K source | `/sdcard/dumbtv/wallpaper-source-4k.jpg` (the 5312x2819 original) |
| Rotation | off |
| Dim | 40 |
| Media folder | fonts home.conf wallpaper-original.png wallpaper.webp wallpapers |

The encoded files are copied into `tcl/state/` and into `/sdcard/dumbtv/`, so a
reinstall of the launcher does not lose them. `./tcl/state.sh --restore` puts them back.
The 4K source is kept on the TV only, so the repo stays small.

## Live TV

| | |
|---|---|
| Tuner input | `com.tcl.tvinput/.TunerInputService/HW2` |
| Input the TV app last used | last=2, current=2 (2 = the tuner; current reads 21 whenever the app is closed) |
| Scan running now | off |
| Android channel table | 0 rows in `content://android.media.tv/channel` |

The tuner works: `ro.odm.tcl.demod_capability` is DVB-T/C/T2, a scan of the UHF band on
this aerial finished on 2026-12-13, and the household watches the result through the TCL
app. With channels present the TV app opens DTV on the tuner; with none it falls back to
the last HDMI pass-through, which looks like "the TV app opens HDMI 2" and is not a bug to
chase inside the app.

An empty `content://android.media.tv/channel` means nothing on this model: TCL keeps its
channel list in its own database, so that table stays at zero while the app plays dozens
of channels. Check the tuner by opening the TV app or running a scan, not by querying it.

## Already fixed — do not revert

These were done over several sessions and are in the installed build. Each was verified
on the TV, not just built.

- **TV button on the remote** (KEYCODE_TV, 170) opens TCL's live TV screen on the tuner.
  Handled in `tcl/glass/src/tv/dumbtv/home/glass/Home.java` `onKeyDown` via
  `openLiveTv()`: action `tcl.sys.intent.action.TV`, falling back to the component
  `com.tcl.tv/com.tcl.player.TVActivity`. It cannot be global without root; it works
  whenever dumbtv home has the focus. Same fix in `launcher/src/tv/dumbtv/home/Home.java`.
- **Bluetooth button opens the accessories page**, not the settings front page.
  `android.settings.BLUETOOTH_SETTINGS` has **no handler at all** on this set, so the
  button used to fall through. `openBluetooth()` tries it, then
  `com.android.tv.settings.ACCESSORIES_CONNECTED_DEVICES`
  (`com.tcl.settings.accessories.AccessoriesActivity`), which is the page with the
  Bluetooth switch, the paired remote and "Add accessory".
- **Left/right steps across the four top-bar buttons.** The default focus search answered
  Right from Wi-Fi with a tile from the app row, leaving Bluetooth, Options and Settings
  unreachable with the D-pad.
- **The four top-bar glyphs are the Apple-style set** — Wi-Fi as three arcs and a dot,
  Options as three vertical dots, a six-tooth gear, the Bluetooth rune — drawn as filled
  paths, not strokes, because this panel's GPU thins strokes. Replacing them with stock
  Material paths is a regression, not a cleanup.
- **Tile order is the household's own**, kept in `home.conf` under `apps.order`. Do not
  leave it to the alphabetical default.
- **TCL's live TV app is kept** and is meant to be in the app row; the household watches
  DTV through it.
- **HOME repairs itself (glass 1.6.0 and later).** The HOME takeover lives in
  `enabled_accessibility_services`; a force stop of this package wipes it and HOME falls
  back to Google's launcher for ever. `BootReceiver.rearm()` writes it back on boot, on an
  update and on every start or resume of the home screen, using the development permission
  `WRITE_SECURE_SETTINGS` that `tcl/glass/install.sh` grants. The app's `home.conf` copy is
  written by `state.sh --restore` too, because the media copy alone is merged only once.
- **The duplicate launcher cannot win.** `tv.dumbtv.home` (the published build, no TV tile,
  no TV button) is switched off by every install, and its `Guard` is stripped from the
  accessibility list. Do not re-enable it while the glass build is the home screen.

## TV settings changed on purpose

`settings.txt` holds every `tcl_*` and `sys.livetv*` key, filtered of identifiers. The
ones that matter beyond taste:

- `tcl_app_livetv_audio_preferred_language=uzb`, subtitle `uzb` — the household's
  channels carry Uzbek audio.
- `tcl_app_settings_output_bluetooth_speaker` and `_bluetooth_audio_only` true — without
  both, this firmware drops a connected Bluetooth speaker every 30-70 minutes.
- `tcl_sys_tv_input_current_device_id` and `_last_device_id` are **outputs** of the TV
  app, not inputs: `settings put` is overwritten the moment the app starts. Do not try to
  steer the tuner through them.

## What not to do

- Never write to `/system`, never `adb root`/`remount`, never factory-reset.
- Never uninstall or disable a package the owner did not name. `packages-disabled.txt`
  is the list already dealt with; do not add to it without asking.
- Do not replace the launcher or reset a setting on the list above to "clean it up". The
  list says what the household chose and what was already fixed.
- The DNS filter and the debloat pass belong to the Fire OS house (`./scripts/`). This TV
  is Android TV: there is no `dnsfilter.android` here and it does not need one.
- Keep `tcl/glass/release.keystore`: without it the next update needs an uninstall first.
- Never `am force-stop tv.dumbtv.home.glass`. It wipes the accessibility setting that holds HOME. If it
  happens, open the app once (the build repairs it) or run `./tcl/glass/install.sh`.

## Where everything lives

| | |
|---|---|
| This state | `/sdcard/dumbtv/` and `tcl/state/` |
| Launcher source | `tcl/glass/src/` — build `./tcl/glass/build.sh`, install `./tcl/glass/install.sh` |
| Launcher tests | `tcl/glass/tests/`; the project suite is `python3 -m unittest discover -s tests` |
| Package pass | `tcl/apply.sh` (dry run by default, `--apply`, `--restore`) |
| Phone pairing fix | `tcl/link.sh` — re-enables only the TCL/Google pairing packages |
| Session history | `tcl/REPORT.md`, `tcl/logs/` (git-ignored) |
| Config default | `tcl/home-glass.conf` — the hand-maintained copy; this folder's is the live one |
| Why the values are what they are | `tcl/state/DECISIONS.md`, and `/sdcard/dumbtv/DECISIONS.md` |
| Backups of every settings write | `tcl/state/backups/` here, and `<media>/home.conf.bak.` on the TV |
| Crash notes | `<media>/crash.txt` — the last three, newest first |
| Last good settings copy | `<media>/home.conf.good`, restored only if `home.conf` disappears |
| One-command check | `./tcl/check.sh` |

Check that the TV still matches this file with `./tcl/state.sh --check`. If it prints a
difference, something changed on the TV: read the diff before assuming the file is stale.

## Checking it in one command

```sh
./tcl/check.sh
```

One pass/fail table instead of four commands and a memory of what "good" looks like: is the
home screen running, is HOME pointing at it, is the old launcher off, can the app repair its
own Guard, is the six-hour check armed, do the settings match this folder, has anything
crashed, is the live TV app there, is the screen override intact. It reads only. Exit 0 means
nothing failed; every warning names the one command that fixes it.

Related, all read-only unless said otherwise:

| | |
|---|---|
| `./tcl/state.sh --diff` | the TV's settings against this folder, in words |
| `./tcl/state.sh --set dim=60` | change one setting; validated, backed up, applied, restarted |
| `./tcl/state.sh --check` | the same comparison plus the Guard and the duplicate launcher |
| `./tcl/state.sh` | re-capture this folder from the TV |
| `./tcl/state.sh --restore` | put the saved `home.conf` and wallpaper back |

## If the home screen is lost

HOME opens dumbtv home because the Guard accessibility service is listed in
`enabled_accessibility_services`. **Force-stopping `tv.dumbtv.home.glass` clears that setting to null**
(`am force-stop`, or "Force stop" in Settings), and the TV then falls back to Google's
launcher for good — the app that would fix it is the one that was stopped. This is how
"dumbtv home lost every fix" happened twice; it was not the installer.

Since glass 1.6.0 the app repairs that itself: `BootReceiver` writes the setting back on
boot and after an update, and `Home` does the same whenever it starts or resumes. So the
cheap recovery is to **open the dumbtv home app once** — from Google's app row, or with
`adb shell am start -n tv.dumbtv.home.glass/.Home`. The Guard binds a few seconds later and HOME works
again. The installer and `./tcl/state.sh` also re-arm it.

If HOME still goes to Google's launcher after that:

```sh
./tcl/glass/install.sh          # rebuild, reinstall, re-arm the Guard, switch off duplicates
./tcl/state.sh --restore        # put home.conf and the wallpaper back
```

Check it with `./tcl/state.sh --check`, which names the bound service and warns when the
duplicate `tv.dumbtv.home` is enabled.
