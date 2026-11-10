# TCL G10 — session report (2026-10-26)

## Device

| | |
|---|---|
| Model | TCL Smart TV (G10_4K_US_NF) |
| Build | STT2.230203.001, Android 12 (SDK 31) |
| ABI | armeabi-v7a |
| RAM | 1.8 GB |
| ADB | Wi-Fi, port 5555 |
| Boots survived | 2 (48 → 50) |

Not the G08/Android 14 profile in the catalog. Matches `docs/devices/tcl-g10.md`.

## Connection

`Wireless debugging` was absent from Developer options; **USB debugging** alone
opened `:5555`. The first connection returned `unauthorized` until Allow was
pressed on the TV with "Always allow from this computer".

## Home screen

| | |
|---|---|
| Package | `tv.dumbtv.home.glass` (built from `launcher/`, separate package) |
| Activity | `tv.dumbtv.home.glass.Home` — the bound HOME, survives reboot |
| Layout | grid, medium tiles, 16 dp radius, white focus ring |
| Glass | translucent tile fill, top sheen, hairline edge, 1.06 focus lift |
| Backdrop | dark gradient PNG, blurred by 32× downscale/upscale in `Home.blur()` |
| Inputs | **pinned bottom bar**, always visible, HDMI 1/2/3 |
| Type | **SF Pro**, loaded at runtime from the media folder |
| App names | **none** — art only, no caption under any tile |
| Focus | 1.06× scale, 12 dp elevation, 300 ms `PathInterpolator(0.22, 1, 0.36, 1)` |
| Unfocused tiles | 0.58 alpha, animated over the same 300 ms |

The release `tv.dumbtv.home` v1.5 is still installed, disabled, as instant rollback.
`tv.dumbtv.home.glass` was built with `MIN_SDK=28`, `COMPILE_SDK=34`, targetSdk 28,
and signed with `tcl/glass/release.keystore` — **keep that keystore** or the next
update must be uninstalled first.

Config: `/sdcard/Android/media/tv.dumbtv.home.glass/home.conf` (`tcl/home-glass.conf`).
Wallpaper: same folder, `wallpaper.png`.

## Disabled (17 total, was 2)

Applied with `pm disable-user --user 0`. Nothing was uninstalled.

### This session (15)

Telemetry and attribution:
`com.google.android.feedback`, `com.google.android.partnersetup`

Past first-run / unused:
`com.google.android.onetimeinitializer`, `com.tcl.initsetup`,
`com.tcl.partnercustomizer`, `com.tcl.ocean.instructions`,
`com.tcl.repairguide`, `com.tcl.UpdatePeripheral`

Platform features unused on a TV:
`com.android.dynsystem`, `com.android.managedprovisioning`,
`com.android.printspooler`, `com.android.wallpaper.livepicker`

Home screens:
`com.google.android.apps.tv.launcherx`, `com.google.android.tungsten.setupwraith`,
`tv.dumbtv.home` (kept as rollback)

### Already disabled before the session (2)

`com.amazon.amazonvideo.livingroom`, `com.netflix.ninja`

## Preserved on purpose

- **Voice / search:** `com.google.android.katniss` — enabled
- **Screensaver:** `com.google.android.apps.tv.dreamx` — enabled and now the active
  component (`…/com.google.android.apps.tv.dreamx.service.Backdrop`)
- **Remote:** `com.google.android.tv.remote.service`
- **Inputs / tuner:** `com.tcl.tv`, `com.tcl.tvinput`, `com.tcl.suspension`
- **Vendor update UI:** `com.tcl.ttvs`
- **All 19 sideloaded apps** — untouched

Not disabled from the G10 reference list: YouTube, Netflix, Prime Video, AirPlay
receivers, game bar, media player, WebView, TalkBack, phone remote, suspension.

## Resources

| Metric | Before | After |
|---|---|---|
| Free /data | 3.3 GB | 3.7 GB |
| MemAvailable | 716 MB | ~914 MB |
| Disabled packages | 2 | 17 |

`/sdcard/Download` was empty; no stray `.apk`/`.apks`/`.tmp` on internal storage.
`pm trim-caches` only acts when the target exceeds current free space — `512M` did
nothing, `8G` freed ~500 MB.

## Screensaver

Before this session `screensaver_components` pointed at
`com.google.android.backdrop` **which is not installed**, so no dream was active.
Now pointed at dreamx per the owner's choice.

## Open items

1. Tiles use 16:9 banner art, not square Apple TV icons. Square-icon rendering is a
   further `Tile.java` change (draw `item.icon` on a square glass tile).
2. Some TCL/Google tiles remain on the home screen (`TCL HOME`, `TCL CHANNEL`,
   `T-solo`, Google Play Games/Movies, Safety Guard, Quick panel). Can be hidden
   non-destructively with `apps.hide=` in `home.conf`.
3. No on-device DNS filtering (Private DNS left unset).
4. Only apps with a leanback launcher entry get a tile. The rest of the sideloaded
   apps (Spotify, VLC, Kinopoisk, VK, Stremio, …) appear only after being added with
   Options › Apps on home screen, which writes `apps.show=` to `home.conf`.
5. The SF font lives on `/sdcard`, so a factory reset or a wiped media folder drops
   the launcher back to Roboto. Re-push `fonts/font-regular.ttf` to restore it.

## Refinement pass (2026-10-26, second build)

Four changes on top of the Liquid Glass build, all in `tcl/glass/`.

### 1. Typography — SF Pro

Apple's licence does not allow bundling SF in an APK, so the launcher reads it at
runtime from its own media folder:

```
/sdcard/Android/media/tv.dumbtv.home.glass/fonts/font-regular.ttf
/sdcard/Android/media/tv.dumbtv.home.glass/fonts/font-medium.ttf   (optional)
```

`Ui.init(Context)` runs at the top of `onCreate` in `Home`, `Options` and `Input`,
before any `TextView` is built. It loads `font-regular.ttf` as the light face. If
`font-medium.ttf` is absent and the file is a **variable** font, the medium face is
instantiated from its `wght` axis at 500 (`Typeface.Builder.setFontVariationSettings`);
a static font falls back to the regular face, and with no file at all the launcher
uses `sans-serif` / `sans-serif-medium`.

On this TV the file is macOS's own `/System/Library/Fonts/SFNS.ttf` (7.9 MB,
variable, wght 100–900), pushed as `font-regular.ttf`. That is a personal copy onto
the owner's device, not a redistribution: the APK ships no font.

Verified by removing the file and comparing the ink box of the same date string:
SF 264 px wide, Roboto 270 px, and the glyph shapes differ (`5`, `6`, `M`, `y`).

Remaining typography tweaks in `Home.build()`:

| Element | Before | After |
|---|---|---|
| Clock | 52 sp LIGHT | **52 sp MEDIUM**, letter spacing −0.01 |
| Date | 15 sp MEDIUM | 15 sp MEDIUM, letter spacing +0.01 |
| Section labels | 12 sp, tracking 0.14 | 12 sp, tracking **0.10** |

### 2. No labels under tiles

`Tile` no longer draws a caption at all: `labelH`, `labelAlways` and `labelOnFocus`
were removed, the tile measures to the art height exactly, and the label branch is
gone from `onDraw`. Config is `labels=never`; the Options row still reports
"App names — Never", so the setting can be brought back later if wanted.

### 3. Centring

`Grid.onLayout` used to start every row at the left padding, which left the grid
hugging the margin. It now measures the row as `cols × tile + (cols − 1) × gap`
and centres that inside the padded width:

```java
int cols = columns(avail, cw);                       // from width, not tile count
int rowWidth = cols * cw + Math.max(0, cols - 1) * hGap;
int left = getPaddingLeft() + Math.max(0, (avail - rowWidth) / 2);
```

Because the column count comes from the width alone, the Inputs row lands on the
same grid lines as the apps. The section label follows the computed left edge
(`Grid.setOnLeft`), so "APPS" and "INPUTS" sit on the first column instead of the
raw 56 dp margin.

The Inputs row then stretches to the app grid's exact bounds. Three inputs under
four columns otherwise ended a full column short on the right, which read as
left-shifted:

```java
int rowWidth = cols * w + (cols - 1) * gap;
w = (rowWidth - (shown.size() - 1) * gap) / shown.size();
```

Measured on screen (1920 px wide): app grid and Inputs row both run **190 → 1730**,
i.e. 190 px of margin on each side.

### 4. Motion

| | Before | After |
|---|---|---|
| Focus scale | instant | 1.0 → **1.06**, 300 ms |
| Interpolator | linear | `PathInterpolator(0.22, 1, 0.36, 1)` |
| Shadow | none | **12 dp elevation** on the focused tile |
| Unfocused tiles | full opacity | **0.58**, 300 ms, same curve |

Dimming is coordinated in `Home.syncDim()` rather than per grid: exactly one tile
on screen stays lit, across both the app grid and the pinned bar, and everything
returns to full strength when focus moves to Options, Settings or nothing at all.
Fades use their own `ObjectAnimator` per view (`Tile.fade`) so a dim step never
cancels the scale animation of the tile that is gaining focus.

Verified with pixel measurements on the same tile, same scroll position:

| State | Mean luma |
|---|---|
| Focus on Options (no tile focused) | 172.6 |
| Same tile, another tile focused (0.58) | 112.7 |
| Same pair in an earlier build | 139.3 → 89.0 |

## Undo

```sh
./tcl/apply.sh --restore                          # re-enable this session's disables
adb shell pm disable-user --user 0 tv.dumbtv.home.glass
adb shell pm enable --user 0 tv.dumbtv.home       # release home back
adb shell pm enable --user 0 com.google.android.apps.tv.launcherx
adb shell pm enable --user 0 com.google.android.tungsten.setupwraith
```

Backups: `tcl/logs/backup-*`. Build tree: `tcl/glass/`. APK: `tcl/apk/`.

## Row-motion task cancelled (2026-10-26)

The "row scrolling & parallax" experiment was dropped at the owner's request and
removed from the source rather than left switched off:

- `SlideScrollView.java` and `SlideRowScroll.java` deleted.
- `Ui.SLIDE_MS`, `Tile.shift()` and the per-tile translation animators removed.
- `Home.slideToFocus()`, `depth()`, `inside()` and the `page` field removed;
  `row.scroll` is a plain `HorizontalScrollView` again and `build()` uses the
  anonymous `ScrollView` + `page` column.
- Focus transitions, the 1.06× scale, the 12 dp shadow and the 0.58 dim are
  unchanged from the refinement pass above. Vertical scrolling is the stock
  whole-row behaviour.

Rebuilt: `glass/build/dumbtv-home.apk`, 57 938 bytes (the motion build was
62 034), copied to `apk/dumbtv-home.apk`.

### Why the installed build showed the wrong layout

Not a parsing bug. The app reads its own file,
`/sdcard/Android/data/tv.dumbtv.home.glass/files/home.conf`, and merges a file
pushed into the media folder **once**, remembering it in `home.conf.applied`. The
settings on the TV had been changed to `tiles=large`, `layout=rows`,
`labels=always`, `clock=24h`, `inputs=off`, and a push of `home-glass.conf` was
ignored because the media copy had already been applied. Worse, a launcher
process still running quietly saved its in-memory values over the file, so a
push made while Home was alive could be undone seconds later.

Fix, and the procedure to use from now on:

```sh
adb push tcl/home-glass.conf /data/local/tmp/home.conf
adb shell "am force-stop tv.dumbtv.home.glass; \
  cp /data/local/tmp/home.conf /sdcard/Android/data/tv.dumbtv.home.glass/files/home.conf; \
  rm -f /sdcard/Android/data/tv.dumbtv.home.glass/files/home.conf.applied; \
  am start -n tv.dumbtv.home.glass/.Home"
```

`home-glass.conf` now also carries the tile order and hidden tile already on the
TV, so a push cannot reshuffle the owner's apps.

### Verified after the revert

| Check | Result |
|---|---|
| Layout | grid, 4 columns × 2 rows, 190 → 1730 px (same margins as the Inputs row) |
| Inputs bar | pinned, HDMI 1–3, same 190 → 1730 span |
| Labels | none |
| Clock | 12-hour, `6:19 PM`, SF Pro |
| Focus | white ring, 1.06×, tile lifted |
| Dim, same tile | 186.5 → 125.2 mean luma (0.67) |
| Dim, pinned bar | 81.0 → 58.6 and 84.0 → 61.5 |
| Focus on Options | dim resets to 1.0, focused tile returns to 1.0× |
| Options screen | reads back Grid / Medium / Never / 12-hour / Shown, SF Pro |
| Config after Options visit | unchanged (`layout=grid`, `inputs=on`) |
| `logcat -b crash` | no dumbtv entries |

## App grid focus memory (2026-10-26)

Pressing `DPAD_UP` from a tile and then `DPAD_DOWN` from Options or Settings used to
land wherever focus search pointed: the tile nearest the chip's column. Leaving
YouTube landed on File Manager, because File Manager sits under Options.

`Home` now remembers the app tile as it gains focus and gives it back on the way
down:

- `lastAppId` (package id) and `lastAppIndex`, updated from the app row's focus
  listener in `render()`.
- `Home.onKeyDown()` catches `DPAD_DOWN` while a top-bar chip has focus and calls
  `restoreAppFocus()`, which finds the tile by id, falls back to the index if that
  package is gone, and only then lets focus search do its thing.
- Recall goes through `requestFocus()`, so a remembered tile further down the page
  scrolls back to its row like any keyboard move.

Verified on the TV:

| Start | Path | Focus after DOWN |
|---|---|---|
| YouTube (col 1) | UP | YouTube |
| VK Video (col 3) | UP | VK Video |
| VK Video | UP, RIGHT (Settings), DOWN | VK Video |
| Nuvio, page scrolled to row 3 | UP ×3 to Options, DOWN | VK Video (row 1, page scrolled back) |
| cold start, first tile | UP, DOWN | YouTube |

`logcat -b crash`: no dumbtv entries. Build: 62 034 bytes, copied to
`apk/dumbtv-home.apk`.

## Persistence, four tile sizes, Bluetooth and Clear RAM (2026-10-30)

Four changes, all local: no commits, no uninstalls.

### 1. Options survive a restart

Every option was already written to `home.conf` in the app's external files dir,
so nothing new was needed for storage. What was missing was the read-back: an
in-memory `Config` could save values older than the file, undoing a push made
while Home was alive. `Config.set()` now calls `refresh()` before it touches its
map, so a value changed underneath is picked up first and never overwritten with
stale state.

Verified: set `tiles=xlarge` in Options → `am force-stop` + start → still Extra
large. Set `layout=rows`, `tiles=large`, `clock=24h`, `inputs=off` in Options →
full `adb reboot` → all four came back without touching anything.

### 2. Four tile sizes

| Options label | `home.conf` | Tile | Grid columns at 1920 px |
|---|---|---|---|
| Compact | `small` | 144 × 81 dp | 5 |
| Medium | `medium` | 180 × 101 dp | 4 (190 → 1730 px) |
| Large | `large` | 224 × 126 dp | 3 |
| Extra large | `xlarge` | 260 × 146 dp | 3 (~144 px side margins) |

`Grid` already derived the column count from the tile width and centred the rows,
so the only code change was the extra size in `Config.TILES` and its branch in
`cardSize()`. Each size was set through Options and photographed
(`report/size-*.png`).

### 3. Bluetooth

Read-only investigation first: `dumpsys bluetooth_manager` showed the stack being
switched on and off several times a day by TCL's own `com.realtek.power`
("Disabled due to APPLICATION_REQUEST by com.realtek.power"), which is a likelier
cause of a speaker dropping out than anything the launcher does. The launcher
itself never touches the stack, and Clear RAM only asks LEANBACK apps to release
background processes, so `com.android.bluetooth` is not in that set.

Applied, the safe part:

```sh
adb shell cmd deviceidle whitelist +com.android.bluetooth
```

That is the ADB-side "never battery-optimise" exemption; it survives a reboot
(`user,com.android.bluetooth,1002`). `RUN_ANY_IN_BACKGROUND` was already `allow`
and was left alone. `bluetooth_a2dp_offload_disabled=1` and
`tcl_app_settings_output_bluetooth_speaker=false` were read but not changed: the
first is usually the lower-latency path for A2DP on this SoC, the second is a TCL
app toggle whose side effects are unknown.

### 4. Clear RAM

A "Clear RAM" chip sits at the right end of the Inputs title line, aligned with
the Settings chip. With `inputs=off` a spacer keeps it on the right of the bottom
bar, so it is always one `DPAD_DOWN` from the tiles.

It walks the 33 packages that carry a LEANBACK launcher entry, skips the launcher
itself, and calls `ActivityManager.killBackgroundProcesses` on each, then reports
the difference in `MemoryInfo.availMem` after 1.2 s:
`RAM cleaned: 250 MB freed`, or `RAM cleaned: nothing to free` under 2 MB. No
root, no `am kill`, no system packages; a playing video, a music service or a
foreground input session is untouched.

Honest limit: `killBackgroundProcesses` only reaches processes Android has
already cached (adj ≥ ~900). File Manager left at adj 700 survived the press
(`am kill` from the shell does kill it), so real gains are small — 8, 18 MB in the
tests. The permission `KILL_BACKGROUND_PROCESSES` was added to the manifest and
is granted.

### Verified after a reboot

| Check | Result |
|---|---|
| Layout, tile size, clock, inputs | rows / large / 24-hour / hidden, all restored |
| Clear RAM chip | visible bottom right, `DPAD_DOWN` + OK fires it |
| Toast | "RAM cleaned: nothing to free" on a fresh boot, as expected |
| `dumbtv` log | `ram: asked 33 apps` |
| Bluetooth whitelist | `user,com.android.bluetooth,1002` after reboot |
| `logcat -b crash` | no dumbtv entries |

Build: 62 034 bytes, 4 uses-permission entries, copied to `apk/dumbtv-home.apk`.

One trap found while restoring the owner's settings: deleting
`home.conf.applied` makes the media-folder copy (`/sdcard/Android/media/…/home.conf`)
merge over the live file again, which silently reinstated `grid / medium / 12h /
inputs=on`. Leave `.applied` in place when only changing a value in the live file.

### Bluetooth: what was found, nothing changed

`com.realtek.power` is `RtkPowerService` in `/system_ext/priv-app`, a privileged
app sharing `android.uid.system`, marked `PERSISTENT`, holding `BLUETOOTH` and
`BLUETOOTH_ADMIN`, and exposing an `IHibernate` binder service. What it listens
to explains the on/off pattern:

```
Registered Receivers:
  com.realtek.persistent.apks/1000
    Action: "android.intent.action.SCREEN_OFF"
    Action: "android.intent.action.SCREEN_ON"
    Action: "realtek.intent.action.SUSPEND_CHECK"
```

So Bluetooth is switched **off when the screen goes off and on again when it
wakes**. That is standby housekeeping, not a flapping driver:

| Log | Reading |
|---|---|
| 10-27 23:30 off → 10-28 07:57 on | overnight standby |
| 10-28 09:45:54 on → 09:46:41 off | 47 s, a screen on/off cycle |
| 10-28 14:08 off → on → `RESTARTED by android` | reboot |

After the 17:29 reboot, Bluetooth came up by itself (`Enabled due to SYSTEM_BOOT
by android`), the bonded speaker `HW-BT` is `STATE_CONNECTED`, and
`A2dpOffloadEnabled: false` matches `bluetooth_a2dp_offload_disabled=1`.

Two consequences worth knowing, no change made:

1. Music over a Bluetooth speaker stops when the TV's screen sleeps:
   `screen_off_timeout` is `600000` (10 minutes). A speaker drop after ten quiet
   minutes is this, not the launcher.
2. Disabling `com.realtek.power` would take standby, hibernate and CEC behaviour
   with it, and a persistent system-uid package may refuse `pm disable-user`.
   Not attempted.

### Codec forced to SBC baseline (2026-10-30 17:41)

```sh
adb shell settings put global bluetooth_a2dp_supports_optional_codecs 0
adb shell settings get global bluetooth_a2dp_supports_optional_codecs   # 0
```

Read back as `0`, as asked. Checked before and after against the live link:

```
getSupportsOptionalCodecs: 0, getOptionalCodecsEnabled: -1
mCodecConfig: {codecName:SBC, mSampleRate:44100, mBitsPerSample:16, mChannelMode:STEREO}
mCodecsSelectableCapabilities: SBC only
```

The speaker (`AE:A2:DF:8A:9C:62`, `HW-BT`) advertises **only** SBC, so the
negotiated stream was already 44.1 kHz / 16-bit / stereo SBC before the setting
changed. The command is harmless and now locks that in for anything that reports
optional codecs later, but it cannot be the cause of the popping, because no AAC,
aptX or LDAC stream was ever negotiated on this link.

Where the crash most plausibly comes from, given `com.realtek.power` shuts
Bluetooth down on `SCREEN_OFF` and `screen_off_timeout` is 600 s: audio-only
playback over Bluetooth (Spotify) sleeps the screen after ten minutes, the stack
is switched off mid-stream, the speaker loses its link and boots its firmware —
which is exactly the "Bluetooth mode / Connected successfully" prompt. Worth
testing by keeping the screen awake during a long track; not changed without the
owner's say-so.

### Screen timeout raised, TCL packages left alone (2026-10-30 17:46)

```sh
adb shell settings get system screen_off_timeout     # 600000
adb shell settings put system screen_off_timeout 2147483647
adb shell settings get system screen_off_timeout     # 2147483647
```

That is the maximum an `int` holds, about 24.8 days, so `SCREEN_OFF` no longer
fires while audio plays. `secure screen_off_timeout` stays `null`, so only the
`system` value governs. After the write: `mWakefulness=Awake`, Bluetooth
`state: ON`, speaker still connected. `com.realtek.power` is untouched, as
required for HDMI-CEC on a future ARC extractor.

Trade-offs the household should know:

- The panel no longer sleeps on its own; the TV only turns off from the remote
  or the power button. TCL's own energy-saving timeout was already `0` (off).
- If someone changes the screen timeout in TV Settings, it overwrites this value
  and the drop comes back.
