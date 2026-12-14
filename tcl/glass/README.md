# DumbTV Glass

DumbTV Glass is the glass-styled DumbTV home screen, packaged as
`tv.dumbtv.home.glass` and built from `tcl/glass/`. It shows apps and HDMI inputs,
takes over the HOME key with an accessibility Guard, and leaves the stock launcher
installed and enabled.

It is a plain Java Android launcher. It has no ads, no recommended rows, no
account and no update checks. It declares `INTERNET` only for the optional weather
line, `SYSTEM_ALERT_WINDOW` for the background HOME launch, and the legacy usage
and task permissions capped at SDK 27 for the Fire OS 6 Keeper, which the Glass
build does not reach. `RECEIVE_BOOT_COMPLETED` is **not** capped here, unlike the
Fire OS launcher: on this set HOME is held by the accessibility Guard, and a power
cut that wipes it has to be repaired at boot with nobody at the TV. The old Clear
RAM button and its `KILL_BACKGROUND_PROCESSES` permission were removed, because a
launcher that kills other apps is a launcher that fights the TV.

## Compatibility

Verified on this television:

| | |
|---|---|
| Manufacturer / brand | TCL / TCL |
| Device | G10 (`G10_4K_GB_NF_32BIT`) |
| Android | 14, SDK 34 |
| Platform | `ro.board.platform=rtd6748` |
| Package / activity | `tv.dumbtv.home.glass` / `.Home` |
| Stock launcher | `com.google.android.apps.tv.launcherx/.home.HomeActivity` |

The owner's RTD2875P name is the retail/platform-family label; Android reports
`rtd6748`. Other TCL models and firmware are not verified. TclAppBoot and the
app-op names are firmware-specific, so treat this document as a TCL G10 Android 14
guide, not a universal Android TV installer.

The stock launcher stays installed and enabled. DumbTV Glass does not disable
packages, use root, remount partitions, write `/system`, or change the signing key.

## Requirements

- A TCL G10 with ADB debugging enabled.
- `adb` from Android platform-tools.
- The TV and computer on the same network.
- JDK 17 and an Android SDK with `platforms;android-34` and build-tools for a
  source build.

Connect over Wi-Fi:

```sh
adb connect <tv-ip>:5555
adb devices
```

A person must accept `Allow USB debugging?` on the TV, with `Always allow` ticked.
An `unauthorized` line means the prompt is still waiting. Do not retry in a loop.

Before installing, identify the target:

```sh
adb shell getprop ro.product.manufacturer   # TCL
adb shell getprop ro.product.device         # G10
adb shell getprop ro.build.version.sdk      # 34
```

If `adb devices` lists more than one device, do not guess: set `ADB_SERIAL` to the
TV's serial or address and run the installer with that variable.

## Install

```sh
./tcl/glass/install.sh
```

This is a **build-from-source** installer. It runs `build.sh`, then installs
`build/dumbtv-home.apk` signed with `tcl/glass/release.keystore`. The published
`dumbtv-home.apk` release is the canonical `tv.dumbtv.home` package, not the Glass
package, so this installer does not download it. `--build` is accepted as an alias
for the default.

The installer:

1. Builds and installs `tv.dumbtv.home.glass` in place. It does not uninstall or
   disable the stock launcher.
2. Asks Android to prefer `tv.dumbtv.home.glass/.Home` for HOME. This is
   best-effort; the Guard is what makes HOME work on this firmware.
3. On a TCL TV, starts the app once so it is not in Android's stopped state.
4. Grants and verifies `AUTO_START=allow` and `SYSTEM_ALERT_WINDOW=allow`, then
   flushes AppOps with `appops write-settings`.
5. Sets `device_config alarm_manager min_futurity=0` on Android 12+ (the legacy
   `settings global alarm_manager_constants` on older builds), then verifies it on
   TCL.
6. Adds `tv.dumbtv.home.glass/.Guard` to the enabled accessibility services while
   preserving any other service, and verifies that the TV actually bound it.
7. Starts the launcher and prints the accessibility and front-window state.

Any failed critical step stops the installer with the failing operation. It does
not reboot the TV.

## TCL-specific permissions

### AUTO_START

TCL's TclAppBoot refuses to bind an accessibility service until the app has the
`AUTO_START` app-op. The firmware log looks like:

```text
[TclAppBoot]:forbid bind service ComponentInfo{tv.dumbtv.home.glass/tv.dumbtv.home.glass.Guard}
reason: 'callee_does't_have_OP_AUTO_START_permission.'
```

The installer grants it with `adb shell appops set tv.dumbtv.home.glass AUTO_START
allow` and reads it back. It only applies this on devices whose
`ro.product.manufacturer` contains `TCL` (case-insensitive). On another
manufacturer it prints a note and skips the TCL app-ops; that path is not verified
for Glass.

### SYSTEM_ALERT_WINDOW

Android 11 and later refuse a background activity start unless the app is exempt.
The Guard's alarm launch needs the `SYSTEM_ALERT_WINDOW` app-op for that
exemption. The app already declares the permission; the installer grants the
app-op and verifies it.

### Why appops write-settings is required

`appops set` updates AppOps in memory, but Android may write the changes to disk
in a batch up to about 30 minutes later. A reboot before that batch is written
loses the grants. The installer runs:

```sh
adb shell appops write-settings
```

and requires the confirmation (`Current settings written.`) before continuing.
Without this, AUTO_START or SYSTEM_ALERT_WINDOW can appear to work and then be
gone after the next boot.

### min_futurity

Android normally delays an alarm by several seconds. `min_futurity=0` lets the
Guard's alarm fire immediately so it can front DumbTV before the stock launcher
settles. On Android 12+ this is a DeviceConfig value:

```sh
adb shell device_config get alarm_manager min_futurity
```

The expected value is `0`. The installer saves a previous non-zero value and
restores it on `--undo`. It verifies the value on TCL before binding Guard; if the
read-back is not `0`, it stops instead of falling back to a delayed HOME.

## How HOME works on the TCL G10

The firmware resolves HOME to `com.google.android.apps.tv.launcherx` even when the
Android HOME role names `tv.dumbtv.home.glass`. The role alone is not enough.

1. `Guard` is an accessibility service. At cold boot it pre-emptively covers the
   screen and launches DumbTV before the stock launcher can draw. On warm HOME
   presses it watches window-state changes and does not read screen content.
2. When the stock launcher appears, Guard covers it with a
   `TYPE_ACCESSIBILITY_OVERLAY` for at most 1.5 s, presses HOME, and hides the
   cover. The overlay has no surface while idle.
3. The actual app launch comes from an alarm. That is why `min_futurity=0` and the
   `SYSTEM_ALERT_WINDOW` exemption are required.
4. HOME opens DumbTV with the first app tile focused and **does not launch** that
   app. OK launches the focused app. HOME after an app returns to DumbTV and
   focuses the first app again.

The Guard only handles HOME; it does not intercept other remote keys. In
particular it does **not** request key filtering (`flagRequestFilterKeyEvents`).
On TCL firmware, merely binding an accessibility service that filters keys makes
a held Volume key step once instead of ramping, and a single tap can move two
steps; the TV's own volume handling recovers as soon as key filtering is off.
That is why HOME is caught from the stock launcher's window event rather than
from the key itself. The cost is a brief stock-launcher frame on a warm HOME; the
volume ramp is worth more than hiding that frame. The stock launcher remains
installed and enabled underneath it.

## Verify after installation

Use the actual package name printed by the installer
(`tv.dumbtv.home.glass` here):

```sh
PKG=tv.dumbtv.home.glass

adb shell appops get "$PKG" AUTO_START
adb shell appops get "$PKG" SYSTEM_ALERT_WINDOW
adb shell device_config get alarm_manager min_futurity
adb shell settings get secure accessibility_enabled
adb shell settings get secure enabled_accessibility_services
adb shell dumpsys accessibility | grep -A20 "Bound services"
adb shell dumpsys window | grep -m1 mCurrentFocus
```

Do not treat a successful command exit status as proof. Read the values:

- Both AppOps should say `allow`.
- `min_futurity` should read `0`.
- `enabled_accessibility_services` should contain
  `tv.dumbtv.home.glass/tv.dumbtv.home.glass.Guard`.
- `Bound services` should include the Guard, labelled `dumbtv home button (glass)`:
  the `(glass)` keeps it distinct from the main launcher's Guard, so a TV with both
  installed still names one service.
- The current focus should be `tv.dumbtv.home.glass/.Home` after HOME.
- `adb shell pm list packages -e` should still list
  `com.google.android.apps.tv.launcherx`.

The installer prints the same evidence at the end of a successful run.

## Using it

| Remote | Does |
|---|---|
| OK | open the focused app or input |
| D-pad | move focus; holding `<` or `>` glides the row under the focus; HOME refocuses the first tile |
| Hold OK, or Menu | Move, Rename, Hide, App info |
| Up from the top row | Wi-Fi, Bluetooth, Options and Settings |
| `<` `>` on the top bar | step across the four buttons |
| TV on the remote | TCL's live TV screen, on the tuner once channels are scanned |
| Back on the home screen | jump to the first tile |
| Back on an input | back to the home screen |
| Hold Back for 2.5 s | the test pattern: colour bars, grey ramp, overscan border, pixel grid |
| Back on the test pattern | back to the home screen |

The app row is a single horizontal strip in the default `layout=rows` (set in
`home-glass.conf`). The focused tile is kept centered, and every focus move,
including the key-repeat while `<` or `>` is held, retargets one continuous
glide instead of jumping a card at a time. The focus edge, fill wash and soft
glow fade in together, and unfocused tiles step back so the focused one is the
only lit surface. `layout=grid` still works, with whole-row vertical scrolling.

The top bar is four round buttons, left to right: Wi-Fi, Bluetooth, Options and
Settings. Options is three dots and Wi-Fi is three arcs over a dot, both drawn the
way Apple draws them. They are white glyphs on the bar, and the one the remote is
on gets a black disc with a hairline edge, so the mark itself never changes colour.
Wi-Fi opens the TV's network screen. Bluetooth opens the accessories screen
(`com.android.tv.settings.ACCESSORIES_CONNECTED_DEVICES`), which is the page that
carries the Bluetooth switch and the paired remote on sets whose shell has no
handler for `android.settings.BLUETOOTH_SETTINGS` at all; both fall back to the
settings page when a set has neither. The remote's TV button opens TCL's live TV
screen on the input it last used, so with channels scanned it lands on the tuner
rather than on HDMI. With Child lock on, the four are hidden.

Options cycles with D-pad or OK. The settings file is:

```text
/sdcard/Android/media/tv.dumbtv.home.glass/home.conf
```

Wallpaper and fonts live in the same media folder:

```text
/sdcard/Android/media/tv.dumbtv.home.glass/wallpaper.png
/sdcard/Android/media/tv.dumbtv.home.glass/fonts/font-regular.ttf
```

A default 3840x2160 snow-mountain wallpaper ships inside the APK, so Background ›
Image file shows a finished picture before anything is pushed. It is decoded at
the screen's own resolution, so a 4K panel gets the full image and a 1080p panel
does not carry a 4K bitmap. A file in the media folder replaces it. Either way
the picture stays crisp and is drawn under three scrims (top, bottom and left
edge) rather than a flat dim, so the clock and the pinned Inputs bar always have
something dark to sit on while the middle keeps its colour.

From 1 December to 10 January a Christmas garland hangs over the top edge: pine
sprays, holly, berries and baubles with wrapped ribbons and lit bulbs that
twinkle and sway. It is a decoration, not a control — it never takes the focus —
and the page's top padding grows while it is up so the clock and the first row
stay clear of it. Options › Christmas garland hides it early. The date decides
on its own too: it is off from 11 January whatever the setting says, read from
the TV's own clock on every tick, so nobody has to remember.

The installer does not overwrite them. SF Pro is read from the media folder at
runtime and is not bundled in the APK. A factory reset or a wiped media folder
removes it; re-push the owner's copy to restore it.

### The clock in the wallpaper

Weather is off by default and needs `weather.lat` / `weather.lon` in the settings
file. When it is on, the same Open-Meteo call that fills the weather line also
carries `is_day` and the day's `sunrise` / `sunset`, and those tint the wallpaper:
warm for 45 minutes either side of sunrise and sunset, cool at night, nothing in
daylight. It costs no second request and no second timer, and the tint is one
stored colour, rewritten only when the phase changes. Without a reading the clock
alone still gives day and night, so a TV that has not reached the network looks
right anyway.

### Night, text size and movement

Three settings that change the screen rather than the layout, all in Options:

- **Night dim** (`night=22-07` and so on) adds 22 points to Image dim inside the
  window, to a maximum of 80, and lays a 15% veil over the whole screen. The veil
  is what dims the clock and the tiles as well; a background dim alone cannot,
  because the background may be black. The hour is read on every tick, so the
  window opens and closes without a reboot or an alarm.
- **Text size** (`text=large|xlarge`) scales the clock, date, weather, section
  titles and tile names by 1.18 or 1.4. Tiles keep their size, so nothing
  re-flows.
- **Wallpaper movement** (`wobble=on`) offsets the picture by up to 10 dp against
  the focus, with the wallpaper scaled to 1.03 so no edge can show. It is off by
  default, and it is skipped entirely when the system's animation scale is 0.

A tile listed in `apps.pinned` is always in that position, whatever `apps.order`
says, and cannot be moved or hidden from the tile menu. Pins are the fix for an
order that used to drift after a reinstall or a pushed default file.

### When it goes wrong

`crash.txt` in the media folder holds the last three uncaught exceptions, newest
first: time, version, thread, message and stack. It is written inside the handler,
before the process dies, so a black screen leaves its own explanation behind.
`home.conf.good` is the last settings file that read back cleanly, restored only
if `home.conf` disappears. `home.conf.bak.<stamp>` is what the previous change
replaced.

The home screen also repairs its own HOME takeover: on start, on resume, at boot,
after an update, and on a six-hourly inexact alarm. Nothing is scheduled while the
Guard is already bound, so the alarm costs a settings read, not a wake-up.

## Undo

```sh
./tcl/glass/install.sh --undo
```

The undo path:

- force-stops `tv.dumbtv.home.glass`;
- resets `GET_USAGE_STATS`, `AUTO_START` and `SYSTEM_ALERT_WINDOW` for the package
  and flushes AppOps best-effort;
- restores the previous `min_futurity` value;
- removes the Guard from the enabled accessibility services without removing other
  services;
- removes the package from the device-idle whitelist;
- if `com.google.android.apps.tv.launcherx` is installed, asks Android to prefer
  its `.home.HomeActivity` for HOME and starts HOME.

It does **not** uninstall DumbTV Glass, the stock launcher, or any other package,
and it does not factory-reset the TV. To remove the app itself:

```sh
adb uninstall tv.dumbtv.home.glass
```

If the stock launcher is missing, `--undo` cannot restore it; do not disable the
stock launcher to work around that.

## Build and signing

```sh
./tcl/glass/build.sh
```

`build.sh` uses JDK 17, `MIN_SDK=28`, `COMPILE_SDK=34`, and the SDK's newest
build-tools. It runs aapt2, javac, d8, zipalign and apksigner directly; there is
no Gradle. On this TV the build used build-tools 37.0.0.

The default signing key is `tcl/glass/release.keystore` (alias `home`). Keep it:
Android will not update an installed package whose key differs.
`DUMBTV_KEYSTORE` and `DUMBTV_KEYPASS` can override the defaults; leave them
unset for the normal Glass build.

`version.env` records the canonical `tv.dumbtv.home` release hash. The locally
built Glass APK has a different SHA-256 and the Glass installer does not verify
that hash. Do not copy the canonical release hash into a Glass release note.

## Troubleshooting

| Symptom | What to do |
|---|---|
| `unauthorized` | Accept the debugging prompt on the TV with `Always allow`; do not retry in a loop. |
| `no TV connected` or more than one device | Run `adb devices`, then set `ADB_SERIAL` to the one TV. Do not guess. |
| Build fails | Check JDK 17 and `platforms;android-34`/build-tools; read `build.sh`'s error. |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | The installed app was signed with another key. Use `tcl/glass/release.keystore`; replacing it means uninstalling and losing in-app settings. |
| `AUTO_START` not `allow` | TclAppBoot will refuse the Guard. Re-check the app-op and `appops write-settings`; do not disable other TCL packages. |
| Guard did not bind | Check `accessibility_enabled`, the enabled services list, and logcat for `TclAppBoot` or `A11yAuthorizer`. The installer prints the failing hint. |
| HOME still opens the stock launcher | Check that Guard is bound and that `SYSTEM_ALERT_WINDOW`/`AUTO_START` are `allow`. Re-run the installer; do not disable the stock launcher. |
| `min_futurity` is not `0` | The installer stops. Check `device_config get alarm_manager min_futurity`; do not bypass it with a delayed HOME. |
| HOME works, then the stock launcher shows | A firmware update or a lost AppOps batch reset the grants. Re-run the installer, then reboot only with the owner's approval. |
| Holding Volume moves one step; a tap moves two | Another accessibility service is filtering keys. Check `dumpsys accessibility`; its `flagRequestFilterKeyEvents` services are the cause. Do not add that flag back to the Guard. |
| The phone remote or TCL Home app cannot see the TV | Re-enable the linking packages with `./tcl/link.sh --apply`; it covers the TCL discovery packages and `com.google.android.tv.remote.service`. |
| TV is asleep during install | Press a button on the remote. `start_home` prints a note if it cannot draw in time. |
| An app stopped working after the install | This installer changes no app packages. Check the app's own update/login state before changing system packages. |

For low-level diagnosis:

```sh
adb logcat -d -b all | grep -E "TclAppBoot|A11yAuthorizer|dumbtv|Guard"
```

The old `dumbtvtest` debug tag was removed before the final build.

## Files

| File | What it is |
|---|---|
| `src/.../Home.java` | home screen, clock, Apps and Inputs rows, focus |
| `src/.../Guard.java` | accessibility HOME takeover — pre-emptively covers on cold boot; no key filtering, so TCL Volume ramps |
| `src/.../Keeper.java` | legacy Fire OS 6 takeover code; not reached by the Glass build |
| `src/.../Config.java` | reads and writes `home.conf` |
| `src/.../Ui.java` | shared colours, type and sizes |
| `build.sh` | source build and signing |
| `install.sh` | build/install, TCL AppOps, Guard, `--undo` |
| `version.env` | canonical release version/hash metadata |
| `tests/` | host-side FocusColor, Recent and Meter tests |

## Scope

The installer and the HOME takeover were verified on the TCL G10 profile above.
Other TCL models, other Android TV vendors, and Fire OS builds are not guaranteed
by this README. Do not describe unverified behavior as working. When reporting a
result, separate what was read back from the TV, what was observed on screen, and
what still needs a physical remote check.
