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

The speaker (BLE address redacted, `HW-BT`) advertises **only** SBC, so the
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

## Android 14 G10 recovery (2026-11-15)

This section covers the recovery after the HOME button stopped opening the glass
launcher on the Android 14 G10. It is separate from the 2026-10-26 Android 12
session above: the device, firmware and failure mode are different.

### Device

| | |
|---|---|
| Model | TCL G10 (G10_4K_GB_NF_32BIT) |
| Build | UTT2.250416.001, Android 14 (SDK 34) |
| Fingerprint | `TCL/G10_4K_GB_NF_32BIT/G10:14/UTT2.250416.001/AU02:user/release-keys` |
| Platform | `ro.board.platform=rtd6748` (the owner calls the set RTD2875P) |
| Manufacturer / brand | `TCL` / `TCL` |
| ABI | `armeabi-v7a` |
| Package / activity | `tv.dumbtv.home.glass` / `.Home` |
| Stock launcher | `com.google.android.apps.tv.launcherx/.home.HomeActivity`, installed and enabled |

The stock launcher was left installed and enabled. Nothing was disabled or
uninstalled during the recovery.

### Symptom

After a reboot, pressing HOME did nothing. The glass launcher was installed and
could be opened from Recents, but it was not fronted by HOME and its first tile
was not focused. The role holder was already
`tv.dumbtv.home.glass`; the firmware still routed HOME to the stock launcher.

### Root causes, in order

1. **Focus.** HOME created or resumed the app but left focus on Options. The
   launcher needed to focus the first tile after the first layout, without
   launching it.
2. **No Guard.** The accessibility Guard was not bound, so the stock launcher was
   never taken over. The role setting alone is not enough on this firmware.
3. **TclAppBoot.** TCL firmware refuses to bind the accessibility service until
   the app has the `AUTO_START` app-op. The firmware logged:

   ```
   [TclAppBoot]:forbid bind service ComponentInfo{tv.dumbtv.home.glass/tv.dumbtv.home.glass.Guard}
   reason: 'callee_does't_have_OP_AUTO_START_permission.'
   ```

4. **AppOps batching.** `appops set` is accepted immediately but written to disk
   asynchronously, in a batch of up to about 30 minutes. A reboot before the
   batch is written loses the grant. `adb shell appops write-settings` forces the
   write and printed `Current settings written.`
5. **Background activity launch.** On Android 14 the Guard's alarm did not fire
   in time to front the app; the launch was blocked with
   `Aborting background activity starts ... callingUidHasAnyVisibleWindow: false`.
   The alarm needs `device_config alarm_manager min_futurity 0`. The
   `SYSTEM_ALERT_WINDOW` app-op supplies the background-activity-start exemption
   (`BAL_ALLOW_SAW_PERMISSION`) used by the takeover.

### Code changes

- `Home.java`: HOME intents are marked as home intents. `focusHome()` waits for
  the first pre-draw, then focuses the first tile without launching it. The empty
  list path guards `chips.isEmpty()` and a null first item, so it focuses Options
  instead of crashing. D-pad focus within the grid and OK-to-launch are
  unchanged.
- `Guard.java`: ported the canonical stock-home takeover used by the Google TV
  build. It covers the screen with a `TYPE_ACCESSIBILITY_OVERLAY` for at most
  `COVER_MAX_MS=1500`, presses HOME, and hides the cover. The file is identical
  to the upstream guard except for the package line.
- `AndroidManifest.xml`: declared `SYSTEM_ALERT_WINDOW` with a comment explaining
  that it is required for the Guard's background launch on Android 11+.
- The temporary `Log.i("dumbtvtest", ...)` instrumentation was removed before the
  final APK was built.

Final local build:

| | |
|---|---|
| APK | `tcl/glass/build/dumbtv-home.apk` |
| APK SHA-256 | `5fa56997a9922098554fc028d10955cbf2d050b3419008715813baddd523354f` |
| Signer | `tcl/glass/release.keystore` |
| Certificate SHA-256 | `8959f6a141c5df111e117f7cbc5bfb5c9005227dd0aba6b1a4290ff2d1892c61` |
| Build | `MIN_SDK=28`, `COMPILE_SDK=34`, JDK 17, build-tools `37.0.0` |

`tcl/glass/version.env` carries no `APK_SHA256`: this fork is built from source by
its own installer, not downloaded, and a signed APK's digest changes on every build.
The canonical launcher's release metadata stays in `launcher/version.env`.

### Verified device state after the fix

Read back after the final reboot:

| Check | Value |
|---|---|
| `settings get secure accessibility_enabled` | `1` |
| `enabled_accessibility_services` | contains `tv.dumbtv.home.glass/.Guard` |
| Guard service dump | bound in the current user's section |
| `appops get ... AUTO_START` | `allow` |
| `appops get ... SYSTEM_ALERT_WINDOW` | `allow` |
| `device_config get alarm_manager min_futurity` | `0` |
| Front activity after boot | `tv.dumbtv.home.glass/.Home` |
| Focus after boot | first app tile (YouTube on this TV) |

An earlier reading of `min_futurity` was null. The final pass read `0` before and
after the reboot, so this build is treated as persistent; the installer still
verifies the value because a firmware update can reset DeviceConfig.

### Behavior verification

The following were checked on the TV, not inferred from the code:

| Flow | Result |
|---|---|
| HOME from YouTube, warm | DumbTV front in ~0.95–1.37 s; YouTube tile focused; YouTube not relaunched |
| HOME from a cold start | DumbTV front in ~2–3 s; first tile focused |
| D-pad within the grid | Focus moves without launching |
| OK on a focused tile | App launches; HOME returns to DumbTV |
| HOME five times quickly | Same task, no duplicate launches, first tile still focused |
| Empty app list | Options focused; no crash |
| Reboot | Guard bound, DumbTV front, first tile focused |

### Typography and assets restored

The recovery briefly left the launcher without the SF Pro face. It was restored
from macOS's own `/System/Library/Fonts/SFNS.ttf`:

```sh
adb push /System/Library/Fonts/SFNS.ttf \
  /sdcard/Android/media/tv.dumbtv.home.glass/fonts/font-regular.ttf
```

Verified by measuring the same date string: 285 px with SF, 295 px with Roboto.
The config (`tcl/home-glass.conf`) and wallpaper (`tcl/apk/wallpaper.png`) were
also restored to
`/sdcard/Android/media/tv.dumbtv.home.glass/`. No font, wallpaper or config
change is part of the installer.

### Installer changes (`tcl/glass/install.sh`)

The glass installer had been copied from the canonical launcher and did not work
for this package. It now:

- defaults to **build from source** and always installs the glass APK signed with
  `tcl/glass/release.keystore`; the published release asset is the canonical
  `tv.dumbtv.home` package, not `tv.dumbtv.home.glass`;
- sources `../../scripts/home.sh` and `../../scripts/accessibility.sh` from the
  repository root instead of the wrong `../scripts/` paths;
- detects TCL from `ro.product.manufacturer` and applies the vendor app-ops only
  there;
- grants `AUTO_START` and `SYSTEM_ALERT_WINDOW` with `appops get` first, then
  `appops set`, then a read-back check; failure to reach `allow` stops the
  install;
- calls `appops write-settings`, requires the confirmation text, and stops if it
  fails, so the grants survive a reboot;
- starts the app once before binding Guard, because Android will not bind a
  stopped app's accessibility service;
- sets and verifies `alarm_manager min_futurity=0` on TCL before binding Guard;
- skips the duplicate post-bind `start_home` on TCL (the pre-bind start already
  did it);
- reports the TclAppBoot refusal in the bind-failure diagnostic;
- attempts the battery-optimization whitelist best-effort and continues with a
  note if the vendor refuses it;
- on `--undo`, resets the two TCL app-ops, flushes them best-effort, restores the
  stock launcher as HOME when present, and leaves all packages installed.

`--build` is still accepted as an alias for the default. There is no automatic
reboot. The installer does not disable the stock launcher or uninstall any app.

### Installer review and validation

- `bash -n` passes for every shell script under `scripts/`, `tcl/` and
  `tcl/glass/`.
- `git diff --check` passes.
- `tcl/glass/release-check.sh --manifest` reports `manifest consistent`.
- `catalog/validate.py` reports 32 valid device files.
- `appops write-settings` is the verified persistence switch on this firmware;
  the installer refuses to continue if it does not print a confirmation.
- Command ordering was reviewed: install → TCL app-ops → futurity → Guard bind →
  diagnostic → front check.
- `shellcheck` is not installed on this machine, so the script was reviewed by
  hand and with `bash -n` only.
- Glass host tests (`FocusColorTest`, `RecentTest`, `MeterTest`) pass with the
  package rewrite. The root Python suite was run with a 45 s bound; it stopped
  making progress in `tests/test_appdata.py` `ConfirmTest` and was killed. Those
  tests exercise `scripts/appdata.sh`, not this installer, so no glass test
  failed.

### Remaining manual steps

The hardened installer was run on 2026-11-15; the installation and pre-reboot
results are in the next section. Reboot persistence is the remaining check, and
it requires the owner's approval. After approval, reboot and read back the
AppOps, `min_futurity`, Guard binding, front activity and first-tile focus. If
the installer stops, it prints the failing step; do not add packages or vendor
settings to work around it.

### Limits and assumptions

- The TclAppBoot and AppOps behavior is verified on this Android 14 G10 firmware.
  Another TCL model or firmware may use a different component name or app-op; the
  installer detects TCL by manufacturer, not by model.
- `ro.board.platform` reports `rtd6748`; the owner's RTD2875P name is a retail or
  platform-family label, not the value Android exposes.
- The glass build's `minSdk` is 28, so the installer's legacy SDK 25 branch is
  not reachable for this APK. It is left in place for the canonical package.
- `--undo` resets the app-ops best-effort; it cannot guarantee a flush if the TV
  is disconnected or refuses `write-settings`.
- `tcl/glass/README.md` now documents the build-from-source installer and the
  TCL-specific requirements.
- No package, signing key, wallpaper, font or config value was changed as part of
  the installer work.

## Installer run and pre-reboot verification (2026-11-15)

### Target and baseline

Exactly one ADB target was connected. It was identified before any change:

| | |
|---|---|
| Manufacturer / brand | TCL / TCL |
| Device | G10 |
| Android / SDK | 14 / 34 |
| Platform | `rtd6748` |
| Glass package | `tv.dumbtv.home.glass`, version 1.5, code 6 |
| Stock launcher | `com.google.android.apps.tv.launcherx`, enabled |
| Guard before install | bound |
| `AUTO_START` before install | `allow` |
| `SYSTEM_ALERT_WINDOW` before install | `allow` |
| `min_futurity` before install | `null` |

The null `min_futurity` is why the install had to set and read it back again; the
previous session's value was not present at the start of this run.

### Installer audit

The complete `tcl/glass/install.sh` was reviewed before running it. No installer
code change was needed in this pass.

- It installs only `tv.dumbtv.home.glass`, built from `tcl/glass/` and signed with
  `tcl/glass/release.keystore`.
- It does not run as root, remount `/system`, disable or uninstall any package.
- It grants TCL `AUTO_START` and `SYSTEM_ALERT_WINDOW` before binding Guard,
  reads both back, and requires `appops write-settings` to confirm the write.
- It starts the app before Guard binding and verifies the TCL-only
  `min_futurity=0` value.
- It preserves other accessibility services and reports a failed Guard bind.
- `--undo` restores the stock HOME activity when it is installed and leaves all
  packages installed.
- If multiple devices were connected, the installer would need `ADB_SERIAL`;
  this run had exactly one target.

### Installation result

Command:

```sh
./tcl/glass/install.sh
```

Captured at `/tmp/dumbtv-install-20261115.log` (not committed).

| Step | Result |
|---|---|
| Source build | **Passed**; 4 deprecation warnings, no errors |
| APK | 62,034 bytes, 5 `uses-permission` entries |
| Install | **Passed**; `tv.dumbtv.home.glass` updated |
| AUTO_START | **Passed**; `allow` |
| SYSTEM_ALERT_WINDOW | **Passed**; `allow` |
| AppOps flush | **Passed**; `Current settings written.` |
| `min_futurity` | **Passed**; `0` |
| Accessibility | **Passed**; Guard in enabled services |
| Guard bind | **Passed**; bound in the accessibility dump |
| Front window | `tv.dumbtv.home.glass/.Home` |

The capture wrapper printed a zsh `read-only variable: status` message *after*
the installer's final `front window` line. The installer itself completed; this
was only the wrapper's attempt to print its exit status.

The rebuild produced a new local APK SHA-256:

```text
aac4b858275a1303058f935bdbaa24dd9119ac99c0219e99a9e6af9843bfbe51
```

The installed APK was pulled back and has the same SHA-256. Its signer is still
`CN=dumbtv home`, certificate SHA-256
`8959f6a141c5df111e117f7cbc5bfb5c9005227dd0aba6b1a4290ff2d1892c61`,
version 1.5 / code 6. The source and signing key were not changed; the rebuild
hash differs from the earlier local build because the APK was rebuilt.

### Read-back after install

| Check | Actual value |
|---|---|
| `appops get ... AUTO_START` | `allow` |
| `appops get ... SYSTEM_ALERT_WINDOW` | `allow` |
| `device_config get alarm_manager min_futurity` | `0` |
| `settings get secure accessibility_enabled` | `1` |
| `enabled_accessibility_services` | `tv.dumbtv.home.glass/tv.dumbtv.home.glass.Guard` |
| Guard dump | `Bound services: ... label=dumbtv home button` |
| Current focus | `tv.dumbtv.home.glass/tv.dumbtv.home.glass.Home` |
| Stock launcher enabled | `com.google.android.apps.tv.launcherx` |
| Disabled DumbTV/stock packages | none |
| Installed signature | `8959f6...2c61` |

Android still resolves the plain HOME intent to
`com.google.android.apps.tv.launcherx/.home.HomeActivity`, which is expected on
this firmware. The Guard is the takeover path; the role/preferred-activity
setting alone is not enough.

### Pre-reboot HOME behavior

Tests were run on the TV and checked with `dumpsys window`,
`uiautomator dump` focus nodes, and activity/recents dumps.

| Test | Actual result | Status |
|---|---|---|
| HOME from YouTube | Front became Glass; YouTube tile focused; YouTube was foreground before | **Passed** |
| HOME focus | First app tile focused | **Passed** |
| HOME does not launch the first app | Glass remained front; focus stayed on YouTube | **Passed** |
| D-pad left/right | YouTube → TelecomTV → YouTube, no launch | **Passed** |
| D-pad up/down | YouTube → Options → YouTube | **Passed** |
| OK | YouTube launched; HOME returned to Glass with YouTube focused | **Passed** |
| Rapid HOME ×5 | One Glass home task, no duplicate home task; YouTube focused | **Passed** |
| Empty app list, Inputs row visible | HDMI 1 focused, no crash | **Different from the table's expected Options** |
| Empty app list and Inputs hidden | Options focused, no crash | **Passed** |
| Cold start | Not tested before reboot | **Not tested** |

The empty-list result follows the existing `focusFirst` order: first app tile,
otherwise first Inputs tile, otherwise the first chip. With the app list empty
but the Inputs row still on, HDMI 1 receives focus. Options receives focus only
when both the app list and Inputs row are empty. `Home.java` was not changed.

The cold-start attempt with `am kill` did not stop the app because Guard is a
bound accessibility service; the process stayed alive. A true cold start needs
the approved reboot.

The temporary empty-list test changed `home.conf`; the original file was pushed
back and verified byte-for-byte:

```text
13a6e8badf9b4587802c31c1232bc394a237decb2754b501646cf8044f9348ba
```

After restore, HOME focused YouTube again.

### Stock launcher and preservation

- `com.google.android.apps.tv.launcherx` remains installed and enabled.
- No package was disabled or uninstalled by the installer.
- No root, remount, firmware or `/system` write was used.
- Package identity, signing key, wallpaper, font and normal config were left
  unchanged.
- The appops and `min_futurity` values are currently set; their survival across a
  reboot is **not yet tested**.

### Remaining gate

Reboot persistence is the only remaining verification: AppOps, `min_futurity`,
automatic Guard binding, Glass as the foreground HOME interface, first-tile focus,
and the stock launcher. The TV has **not** been rebooted. Reboot requires explicit
owner approval.

---

## Second session (2026-11-15) — guard pre-emption, version bump, bloatware disable

After the reboot the owner confirmed the stock launcher briefly flashed before
DumbTV appeared. This section covers the fix, the bloatware audit, and all
changes made in the follow-up.

### Root cause of the flash

The Guard creates a `TYPE_ACCESSIBILITY_OVERLAY` in `onServiceConnected` but
keeps it **GONE** until a `WINDOW_STATE_CHANGED` event matches a stock home
screen. On cold boot the stock launcher draws before the Guard receives the
event, causing a visible flash (≈ 100–300 ms).

### Fix — pre-emptive cover on service bind

`Guard.onServiceConnected()` now calls `cover()` and `launchWhenCovered()`
immediately after creating the overlay, rather than waiting for an accessibility
event. This makes the overlay visible before the stock launcher can finish
rendering. On warm HOME presses the existing event-driven path still handles
the takeover.

Built and installed as v1.5.1 / code 7, signed with `tcl/glass/release.keystore`.

| Build | Value |
|-------|-------|
| APK | `tcl/glass/build/dumbtv-home.apk` |
| Version | 1.5.1 (code 7) |
| Size | 62 034 bytes |
| Signer | `tcl/glass/release.keystore` (SHA‑256 `8959f6…2c61`) |
| MIN_SDK | 28 |
| COMPILE_SDK | 34 |
| Build-tools | 37.0.0 |

After install: AUTO_START allow, SYSTEM_ALERT_WINDOW allow, min_futurity 0,
Guard bound, DumbTV foreground. All values were already set (the build-only
change did not affect permissions).

### Reboot persistence verification (owner‑approved)

The TV was rebooted. Post‑reboot read-back:

| Check | Value |
|---|---|
| `appops get … AUTO_START` | `allow` |
| `appops get … SYSTEM_ALERT_WINDOW` | `allow` |
| `device_config get alarm_manager min_futurity` | `0` |
| `accessibility_enabled` | `1` |
| `enabled_accessibility_services` | contains `tv.dumbtv.home.glass/.Guard` |
| Guard bound dump | `Bound services: … label=dumbtv home button` |
| Front activity after HOME | `tv.dumbtv.home.glass/.Home` |
| Stock launcher | `com.google.android.apps.tv.launcherx` — installed and enabled |
| Disabled packages | 32 (see below) |

All AppOp grants, min_futurity and Guard binding survived the reboot. The stock
launcher flash was reduced but not eliminated (the Guard cannot bind before
Android has started the accessibility manager). The owner accepted this
behaviour.

### Bloatware — disabled packages (32 total)

After an inventory of all 175 packages on the device, the owner approved
disabling the following groups. All operations are `pm disable-user --user 0`,
reversible with `pm enable <pkg>`.

#### Group 1 — Google / platform junk (6)

| Package | Purpose |
|---------|---------|
| `com.android.printspooler` | Print service (no printer) |
| `com.android.dynsystem` | Dynamic System Updates (developer tool) |
| `com.android.managedprovisioning` | Enterprise / MDM enrolment |
| `com.android.wallpaperbackup` | Wallpaper backup (no Google backup on this TV) |
| `com.google.android.feedback` | Crash / usage reporting |
| `com.google.android.partnersetup` | Google partner telemetry |

#### Group 2 — TCL bloatware (23)

| Package | Purpose |
|---------|---------|
| `com.tcl.initsetup` | First-run setup wizard |
| `com.tcl.partnercustomizer` | Launcher theming (uses stock launcher) |
| `com.tcl.ocean.instructions` | User manual PDF viewer |
| `com.tcl.repairguide` | Repair guide QR |
| `com.tcl.useragreement` | EULA |
| `com.tcl.esticker` | Stickers feature |
| `com.tcl.exhibit` | Promotional showcase |
| `com.tcl.messagebox` | Promotional messaging |
| `com.tcl.dashboard` | TCL content feed |
| `com.tcl.tv.tclhome_passive` | Background home content |
| `com.tcl.waterfall.overseas` | Content recommendation feed |
| `com.tcl.smartalexa` | Alexa voice integration |
| `com.tcl.gamebar` | Game overlay bar |
| `com.tcl.hotelmenu` | Hotel / retail mode |
| `com.tcl.interactive` | Interactive overlay |
| `com.tcl.suspension` | Quick‑panel sidebar |
| `tv.samba.ssm.ui` | **Samba TV** ACR / ad tracking |
| `com.tcl.magiconnectfree` | Phone‑to‑TV mirroring |
| `com.tcl.UpdatePeripheral` | USB accessory firmware updater |
| `com.tcl.usercenter` | TCL account centre |
| `com.tcl.ui_mediaCenter` | TCL media player |
| `com.tcl.ttvs` | Vendor update UI |
| `com.tcl.t_solo` | Unknown content service |

Preserved from this group: `com.tcl.channelplus` (TCL Live / FAST channels),
`com.tcl.tv` (TIF LiveTV — antenna tuner app),
`com.tcl.tvinput` (TIF TV Input — tuner HAL).

#### Group 3 — Streaming apps (3)

| Package | Purpose |
|---------|---------|
| `com.google.android.play.games` | Google Play Games |
| `com.netflix.ninja` | Netflix |
| `com.amazon.amazonvideo.livingroom` | Amazon Prime Video |

Kept: `com.google.android.youtube.tv`, `com.google.android.youtube.tvmusic`.

### Reversibility

All 32 disables are `pm disable-user --user 0`. To restore everything:

```sh
for pkg in \
  com.android.printspooler com.android.dynsystem \
  com.android.managedprovisioning com.android.wallpaperbackup \
  com.google.android.feedback com.google.android.partnersetup \
  com.tcl.initsetup com.tcl.partnercustomizer \
  com.tcl.ocean.instructions com.tcl.repairguide \
  com.tcl.useragreement com.tcl.esticker com.tcl.exhibit \
  com.tcl.messagebox com.tcl.dashboard \
  com.tcl.tv.tclhome_passive com.tcl.waterfall.overseas \
  com.tcl.smartalexa com.tcl.gamebar com.tcl.hotelmenu \
  com.tcl.interactive com.tcl.suspension tv.samba.ssm.ui \
  com.tcl.magiconnectfree com.tcl.UpdatePeripheral \
  com.tcl.usercenter com.tcl.ui_mediaCenter com.tcl.ttvs \
  com.tcl.t_solo \
  com.google.android.play.games com.netflix.ninja \
  com.amazon.amazonvideo.livingroom; do
  adb shell pm enable --user 0 "$pkg"
done
```

### Kept packages

- TalkBack, Google TTS, TCL HearAid — not running, zero RAM, 76 MB disk total
  (negligible). Kept per the owner's preference.
- All Realtek hardware services (power, display, energy mode, HW config,
  mDNS, dongle detect, HDMI/HDCP) — untouched.
- Bluetooth, Wi‑Fi, input, remote, keyboard, Miracast, AirPlay — all enabled.
- Stock launcher — installed and enabled as recovery.
- Channel Plus, TIF LiveTV, TIF TV Input — preserved for live TV and FAST channels.

### Remaining limits

1. The stock launcher still flashes briefly on cold boot (≈ 100 ms, accepted).
2. `min_futurity=0` may be reset by a firmware update.
3. The pre-emptive cover fix only helps cold boot; warm HOME presses already
   worked via the event-driven path.
4. No on-device DNS filtering.
5. Square-icon tile rendering is a future `Tile.java` change.

### UI polish (2026-11-15, second build)

| Change | Description |
|--------|-------------|
| **Date size & colour** | Increased from 15 sp `MUTED` to **18 sp `TEXT`** for better readability on the TV |
| **Capitalised date** | Each word in the date string now starts with an uppercase letter (e.g. "Yakshanba, 15-Noyabr" instead of "yakshanba, 15-noyabr") |
| **Locale adaptation** | Registered for `ACTION_LOCALE_CHANGED` — the date format updates immediately when the system language changes |
| **Bottom bar** | Replaced the solid `0x40000000` background with a **top-to-bottom gradient** (transparent → semi‑black) + a subtle top highlight line |
| **Clear RAM chip** | Reduced to **12 sp** with a distinct darker idle background (`0x20000000`), making it visually separate from the Options/Settings navigation chips |

All changes are in `Home.java`. Rebuilt as the same 1.5.1 / code 7, no permission or behaviour impact.

## Version history

| Version | Code | Date | Changes |
|---------|------|------|---------|
| 1.5 | 6 | 2026-10-26 | Refinement pass (SF Pro, no labels, centring, motion) + persistence fix |
| 1.5.1 | 7 | 2026-11-15 | Pre-emptive Guard cover on cold boot, UI polish, bloatware disable |

---

## Fourth session (2026-12-14) — 1.7.0 judged on the panel, then 1.7.1

The TV was reachable for the whole session, so every new feature was looked at on the
panel instead of only built. That found four bugs in scripts and one in the app that the
unit tests had no way to catch.

### What was verified on the TV, with a measurement

| Feature | Check | Result |
|---|---|---|
| Pinned order | TV's `apps.order` still begins `com.tcl.tv`; row shows YouTube, TelecomTV, TV | pins override the order, as designed |
| Golden-hour tint | same sky patch, `weather=off` vs `on` | `R−B` `−2.1` → `+21.1` |
| Night dim | clock moved to 23:06, veil off vs on | clock luma 58.6 → 39.4; tiles 0.82× |
| Text `large` / `xlarge` | screenshots at both | bigger, clock clears the top-bar buttons |
| Wallpaper wobble | pixel offset between two focus positions | off `dx=0`; on `dx=12` |
| Test pattern | held BACK on the owner's remote | opened at 17:28:42, closed 17:28:45 |
| Crash notes | `am crash` ×4 | app recovered by itself; last 3 kept, newest first |
| Self-repair | wiped `enabled_accessibility_services`, fired the CHECK broadcast | setting restored, accessibility on, Guard bound, no reboot |

### Bugs found only because the hardware was reachable

1. `check.sh` treated `pm disable-user` (`enabled=3`, `DISABLED_USER`) as "still enabled",
   and failed a correctly disabled launcher every run. It now decides from
   `pm list packages -d`.
2. `check.sh` looked for the self-check alarm as `act=…`; the real token is
   `tag=*alarm*:…CHECK`. An unanchored match also hit the other package's `CHECK_FILTER`.
3. `state.sh --set` compared the result against `tcl/state/home.conf` instead of the TV's
   own copy, so it silently refused to write whenever the two disagreed.
4. `choices.py --apply` rewrote only the first of a repeated key. `Config` reads the last,
   so a duplicate key made the edit appear to work and change nothing.
5. `Crash.java` kept four entries, not three: the count included the new entry *and* let
   `KEEP` old ones through.
6. `state.sh` derived TCL's place in the row from `apps.order`, so `STATE.md` claimed
   "first" while the panel showed third. It now applies the pins first.

### Removed at the owner's request — 1.7.1

Being able to see the result changed two decisions. In the owner's words: "I don't need
the day/night dim/warmness, they look ugly."

| Removed | Evidence it was the right call |
|---|---|
| The sunrise/sunset tint on the wallpaper | warm sky measured `R−B +21.1`; the wallpaper is a daylight photograph and the tint fought it |
| The night dim (30% darker after 22:00) | at 23:34, after the removal, the screen is exactly as bright as at 17:34 |

Both were **deleted from the source** — `Sun.java`, `Night.java`, the `night` choice, the
wash view and their tests — not left at `off`. A rejected look should not be one Options
tap away from coming back.

Wobble was tried and **kept on**; text size was tried and left at `normal`.

### Build

| | |
|---|---|
| Version | 1.7.1 (code 18) |
| APK | 934 864 bytes, 6 uses-permission entries |
| Signer | `tcl/glass/release.keystore` |
| Unit tests | 242, all passing |
| `./tcl/check.sh` | 9 ok, 0 warnings, exit 0 |
| Settings comparison | `--check` and `--diff` clean; `choices.py --check` agrees |

`choices.py --check` gained its missing direction: a row in `docs/home-settings.md` for a
setting the app no longer has is now a failure. That is what let the `night` row outlive
the setting.
