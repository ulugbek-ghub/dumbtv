# The settings file

Everything about the home screen lives in one plain `key=value` file, `home.conf`. It is the
whole export/import story: no database, no hidden state, no second place to look.

There are two copies of it, and the app reads the first one that exists:

| Where | Who writes it |
|---|---|
| `/sdcard/Android/data/tv.dumbtv.home.glass/files/home.conf` | the app itself, when a setting changes on the TV |
| `/sdcard/Android/media/tv.dumbtv.home.glass/home.conf` | you, or `adb push`; merged in once |

A push into the media folder is noticed and merged on the next start, then written back to the
first path. That is why editing the media copy is the supported way in: it always wins once.

On the TV, Options (the ⋯ button) edits the same file, key by key, with the remote. Neither
route is privileged: there is no hidden setting that only one of them can reach.

- From the TV: **Options**
- From a computer: [`tcl/state.sh --set`](../tcl/README.md) — validates the value first
- By hand: `adb pull`, edit, `adb push`, restart the app

This page is generated from the code and checked against it: `./tcl/glass/choices.py --check`
fails if a setting exists in one place and not the other. Do not hand-edit a table here without
running it.

## Settings

Every one of these is in Options, in this order, and can be set in the file by its key.

| Key | Default | Values | What it does |
|---|---|---|---|
| `accent` | `blue` | `white` `blue` `cyan` `green` `amber` `red` `pink` `violet` | Focus ring, inner glow and the Small caps of a section. A hex colour (`#FF8800`) is also accepted, but only in the file: the remote steps through the named ones. |
| `tiles` | `medium` | `small` `medium` `large` `xlarge` | Tile size. A bigger tile shows bigger art, which is the cheapest readability win there is. |
| `layout` | `rows` | `rows` `grid` | One gliding row, or a grid that wraps. The Inputs bar is pinned either way. |
| `order` | `custom` | `custom` `recent` | The app row follows your order, or the apps you opened last. Recently used ignores `apps.order` while it is on. |
| `labels` | `focus` | `focus` `always` `never` | The app's name on the tile: only while it has the focus, always, or never. The art is the label at rest. |
| `text` | `normal` | `normal` `large` `xlarge` | Clock, date, weather, section titles and tile names. Tiles themselves keep their size, so nothing re-flows. |
| `clock` | `auto` | `auto` `24h` `12h` | Follow the system's 12/24-hour setting, or force one. |
| `weather` | `off` | `off` `on` | The weather line under the date, plus the light on the wallpaper. Needs `weather.lat` and `weather.lon`. |
| `memory` | `off` | `off` `on` | A free-memory meter under the date. A readout only: it frees nothing. |
| `inputs` | `on` | `on` `off` | The pinned HDMI/AV bar across the bottom. |
| `switch` | `auto` | `auto` `tv` `home` | What opens an HDMI input: the TV's own app, or the launcher's built-in screen. |
| `background` | `black` | `black` `graphite` `midnight` `image` `adaptive` `adaptive-tint` | A flat colour, a picture from `wallpapers/`, a solid colour taken from the focused app's icon, or the picture tinted by that colour. |
| `dim` | `40` | `0` `20` `40` `60` `80` | How far the picture is darkened under the scrims, in percent. |
| `night` | `off` | `off` `21-06` `22-07` `23-08` | In that window, `dim` goes up by 22 points (to 80 at most) and the whole screen gets a 15% veil. Clears itself in the morning. |
| `rotate` | `off` | `off` `visit` `hourly` `daily` `daytime` | Which wallpaper shows: one, a different one each time you come home, each hour, each day, or by time of day. |
| `wobble` | `off` | `off` `on` | A few pixels of parallax on the wallpaper as the focus moves. Off by default: it is the effect most likely to look cheap on a TV GPU. |
| `lock` | `off` | `off` `on` | Hides Options and Settings from the home screen and turns off the tile menu. Hold ⋯ Menu for three seconds to get back in. |
| `garland` | `on` | `on` `off` | The Christmas decoration, from 1 December to 10 January. Out of season the date overrules this setting, so nobody has to remember to turn it off. |

## Free-form keys

Not a fixed list of values, so Options does not offer them. All are comma-separated where noted.

| Key | What it is |
|---|---|
| `apps.order` | The app row order, a comma-separated list of package names. Rewritten when a tile is moved, and by `Options › Reset order`. |
| `apps.pinned` | Tiles that are always first, in this order, whatever `apps.order` says. A pinned tile cannot be moved or hidden from the TV. This is what keeps TCL's live TV app third. |
| `apps.hide` | Packages hidden from the app row. Anything not a TV app is hidden by default and listed in `apps.show` instead. |
| `apps.show` | Non-TV apps (a phone-installed app with no leanback banner) that are allowed in the app row. |
| `inputs.order` | The inputs bar order, by TV input id. |
| `inputs.hide` | Inputs hidden from the bar. |
| `weather.lat` | Latitude for Open-Meteo. Empty means no weather, even with `weather=on`. |
| `weather.lon` | Longitude for Open-Meteo. |
| `wallpaper.offset` | Which wallpaper in the pool is showing. Steps forward on `Options › Next wallpaper`. |

Also legal: `name.<id>`, a display name for one tile, written by `Rename` and removed by
`Original`.

## Things that are not settings

- **The last weather reading** lives in `weather.txt` next to the file. It exists so a TV that
  boots before its Wi-Fi still shows yesterday's temperature, and it is rewritten only when the
  rounded reading changes.
- **The last good copy of the settings** is `home.conf.good`. It is only read when `home.conf`
  has gone missing, which is how a wiped data folder stops meaning a blank home screen.
- **Crash notes** are in `crash.txt`, the last three, newest first.

## Why a value is what it is

The values above are defaults. This household's own choices, and the reasons for them, are in
[`tcl/state/DECISIONS.md`](../tcl/state/DECISIONS.md). Read that before "fixing" a setting that
looks odd.
