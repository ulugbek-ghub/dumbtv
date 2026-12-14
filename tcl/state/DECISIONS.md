# Why the settings are what they are

Read this before changing a value. It is not a list of the settings — that is
[`docs/home-settings.md`](../../docs/home-settings.md) — it is the reason behind each one.

The reason exists because it has already gone wrong. Three times, a value that had been chosen
here was "corrected" to the build's default by a later pass that saw only a number it did not
recognise: `labels=always` became `focus`, `inputs=off` became `on`, and an `apps.order` that
the household had put in place was reshuffled by a pushed default file. None of those were
crashes. Each one looked like an improvement from the outside.

The rule, in one line: **if a value has a row below, it was chosen. Do not reset it to a
default unless the owner asks.**

## The values on this TV

Live copy: `/sdcard/Android/media/tv.dumbtv.home.glass/home.conf`, mirrored in
[`home.conf`](home.conf). Anything not in this table is at the build default and has no
reason worth writing down.

| Setting | Value | Why | Changing it costs |
|---|---|---|---|
| `accent` | `white` | The tile art and the wallpaper already carry the colour. A coloured focus ring read as a second accent on top of a photograph — especially under the weather wash. | The focus ring stops matching the clock and the section labels, which are white. |
| `tiles` | `large` | The panel is driven at 1920×1080 (see below), so "large" is the size a banner is readable from the sofa. `xlarge` is 260 dp wide, which drops the row to three tiles and starts to crop wide art. | `medium` restores the old four-across grid, and the art becomes postage stamps at this distance. |
| `layout` | `rows` | One gliding row plus the inputs bar. The grid wraps into two rows and puts the second one under the bottom bar. | With `grid`, `xlarge` tiles leave almost no margin and the second row is hard to reach with the D-pad. |
| `order` | `custom` | The household opens the same five apps. `recent` re-sorts between visits, which defeats `apps.pinned` as a fixed starting point. | The row reshuffles itself; the three pinned tiles keep their places but everything after them moves. |
| `apps.pinned` | YouTube, `uz.telecom.telecomtv`, `com.tcl.tv` | The three the household starts from, in that order. TCL's live TV app is **third** on purpose — the owner asked for it there after it spent a session first. A pin outranks `apps.order` and cannot be moved or hidden from the TV. | Unpinning is the only way to move one; do it only when asked. See the note below. |
| `labels` | `focus` | The art is the label, as on tvOS. A name under every tile turns a shelf of posters into a list. `focus` keeps a rename visible without that. | `always` is the version that was reverted before; `never` makes a renamed tile unknowable. |
| `clock` | `auto` | Follows the TV's own 12/24-hour setting, so it can never disagree with the TV app. | `24h` was set for a session; it drifts from the rest of the TV. |
| `memory` | `off` | The free-memory chip was removed. A readout that frees nothing is a number on a screen that only invites worry, and this TV has little RAM to spare. | The chip comes back under the clock. |
| `inputs` | `off` | Nobody switches HDMI inputs on this set — the TV app and the tuner are what is used. The bar was a permanent empty shelf above the tile row. | With HDMI devices connected later, turn it back on rather than editing the layout. |
| `switch` | `auto` | Whatever the TV itself does best; there is no reason to force one. | — |
| `background` | `image` | The 4K wallpaper is the entire visual idea of this home screen, and the reason `wallpaper.webp` is kept in this folder and restored byte for byte. | `black` was an option while the picture was being chosen. It removes the reason `dim` exists. |
| `dim` | `40` | This panel is bright and the wallpaper is a bright daylight photo. 40% is the point where the clock still reads against the sky and the tiles still read against the snow. It is the floor, not the whole story: night adds 22 to it (see `night`). | `60` looks muddy in daylight; `20` loses the clock over the bright half of the picture. Judge it with the clock over the photo, not with an empty screen. |
| `rotate` | `off` | One picture, chosen and judged on the panel. Rotation was tried and pulled in images nobody had looked at at this size. | A different photo every visit or every hour. Only if the owner asks for it. |
| `lock` | `off` | No children in the house, and the lock hides Options — which is where every setting is reached. | Turning it on means holding ⋯ for three seconds to get back in. |
| `garland` | `on` | The household wants the December decoration. Out of season the date overrules this setting, so it is not a thing to remember in January. | `off` removes it this year; the season rule still applies. |
| `weather` | `on` | The owner asked for the weather line and for the light on the wallpaper. `weather.lat` / `weather.lon` are the household's own coordinates, set in the file and deliberately not compiled in. | `off` also removes the sunrise/sunset wash, which shares the same call. |
| `apps.hide` | `com.vectorunit.purple.googleplay` | An installed game with no leanback banner: it shows as a grey rectangle in the row. Hidden from the row, still installed and still launched from the TV's own app list. | It reappears as a blank tile. |
| `text`, `night`, `wobble` | absent | **New in 1.7.0 and not yet judged on the panel.** Absent means the default: normal text, no night dim, still wallpaper. Do not enable one "because it exists" — they are there for the owner to try from Options. | See the note below. |

Two of the rows above are the ones that keep getting "fixed":

- **TCL's live TV app is third, not first.** The owner reversed the earlier choice in plain
  words. `apps.pinned` is what makes it stick: a pin is stronger than `apps.order`, and a
  pinned tile cannot be moved or hidden from the TV, so a reinstall or a pushed default file
  cannot put it back first.
- **`inputs=off` is not an oversight.** The bar was removed on purpose. The Inputs screen is
  still one press away through Options.

## Choices that are in the build, not the file

| Decision | Why |
|---|---|
| HOME is held by the `Guard` accessibility service, not by the HOME role | On Google TV the package manager resolves HOME to `launcherx` whatever `set-home-activity` says. The Guard is the only thing that actually puts this app in front. Remove it and HOME silently reverts. |
| Never `am force-stop tv.dumbtv.home.glass` | On this firmware a force stop clears `enabled_accessibility_services` to null, and the app that would repair it is the one that was stopped. This is how "dumbtv home lost every fix" happened — twice. Use `am start` instead; the app re-arms the Guard on start and on resume, and `BootReceiver` re-arms it at boot, after an update, and every six hours. |
| The display is overridden to 1920×1080 on a 4K panel | Deliberate. It is what keeps the launcher, the tile art and the settings screens at a readable size. Clearing it makes everything half as large. |
| `tv.dumbtv.home` (the published build) is disabled | It has no TV tile and no TV button, and it can claim HOME. `tcl/glass/install.sh` switches it off and strips its Guard from the accessibility list on every run. |
| The four top-bar glyphs are hand-drawn filled paths | This panel's GPU thins strokes at 1 dp. Stock Material outline paths came out grey and uneven. Replacing them with stock icons is a regression, not a cleanup. |
| The TV button and the Bluetooth button have their own handlers | `KEYCODE_TV` opens TCL's tuner; `android.settings.BLUETOOTH_SETTINGS` has **no handler at all** on this set, so the button goes to the accessories page instead. Without both, two remote buttons do nothing. |
| 32 packages are disabled, each one named in `packages-disabled.txt` | Every entry was chosen and checked. Do not add to that list without asking, and never uninstall: disable only, so it can be undone. |
| `glass/release.keystore` is kept | It signs the installed app. Without it the next update needs an uninstall first, which loses the settings folder. |

## New in 1.7.0, not yet seen on the TV

The owner is away and the panel is unreachable, so these three are built, tested on the
computer and left at their defaults. They are listed so nobody mistakes "present in Options"
for "approved by the owner":

| Setting | Default | What it does | What to check when someone is home |
|---|---|---|---|
| `text` | `normal` | `large` / `xlarge` scale the clock, date and weather by 1.18 / 1.4, and the tile names with them. Tiles do not resize, so nothing re-flows. | At `xlarge`, the clock still fits beside the top-bar buttons on a long date. |
| `night` | `off` | In the window (`22-07` and so on), `dim` rises by 22 to a maximum of 80 and a 15% veil covers the whole screen, so the clock dims too. Clears itself at the end of the window with no reboot. | That `dim=40` plus the veil is still readable, not murky, in a dark room. |
| `wobble` | `off` | About 10 dp of parallax on the wallpaper against the focus, with the picture scaled to 1.03 so no edge shows. Skipped entirely when the system's animation scale is 0. | That it reads as depth and not as a shaky picture on this panel. If it looks cheap, leave it off — it is off for that reason. |

## Changing something

From the TV: **Options** (the ⋯ button). From a computer:
`./tcl/state.sh --set dim=60` — it validates against the code, backs up the previous file on
both ends, and restarts the home screen. Nothing else needs to be edited.

When a value here changes on purpose, change its row. A reason that lives only in a session
log is a reason the next agent will not find.
