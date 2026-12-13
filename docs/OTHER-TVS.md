# Which TVs this works on

Whether a TV can be cleaned up comes down to one question: does it let its owner
run commands on it, without root and without opening the case?

| Platform | Disable vendor apps | Replace the home screen | On-device DNS filter | Status |
|---|---|---|---|---|
| **Fire OS 5** (Android 5.1, e.g. Fire TV Stick 2nd gen) | no, `pm disable-user` is refused | no, the launcher needs Android 7.1 | yes, privacy settings work too | not supported: the scripts stop on it (issue #42) |
| **Fire OS 6** (2017–2018 devices) | yes, some are protected | yes, `Keeper` + usage stats | yes | tested on a Stick 4K (AFTMM); own lists in `data/fireos6/` |
| **Fire OS 7** (Android 9) | yes, some are protected | yes, accessibility `Guard` | yes | **tested end to end, what this repo was built on** |
| **Fire OS 8** (Android 11) | yes, protected list differs | yes, accessibility `Guard` (launcher 1.2 and later) | yes, with one step in the app | tested end to end on a Fire TV Edition television (AFTOLCBC82), plus four stick reports |
| **Android TV / Google TV** (Sony, TCL, Philips, Hisense, Xiaomi, onn…) | yes: `./scripts/androidtv.sh` disables the listed ones on your TV and `--restore` undoes it | yes, dumbtv home (installed from `tcl/glass/`) | yes, Private DNS or a local-VPN app | nine devices done by hand in the catalog; the package pass is now a script, verified on a TCL G10 |
| **Samsung Tizen** | store apps only | no | no | a wall without root |
| **LG webOS** | no | no | no | dev mode installs apps, nothing else |
| **Roku TV** (TCL/Hisense/Sharp) | no | no | no | control API only |
| **Hisense VIDAA** | no | no | no | control API only |
| **Vizio SmartCast** | no | no | no | control API only |
| **Panasonic My Home Screen** | no | no | no | closed, no dev path |
| **Philips Saphi** (cheap sets) | no | no | no | control API only |

Blocking at the network works on every one of them, including the closed ones:
point the TV's DNS at a blocker such as Pi-hole or AdGuard Home and it stops
reaching the vendor's ad and telemetry servers.

## Fire OS

This is the platform the scripts in `scripts/` are written for.

Run `scripts/preflight.sh`, then `scripts/debloat.sh --dry-run`, then for real.
`PROTECTED` lines tell you what to add to `data/fireos/protected.txt` (Fire OS 7
and 8) or `data/fireos6/protected.txt` (Fire OS 6). Anything `absent` is not on
that device. Package names and protections change between releases, and
televisions carry panel, tuner and backlight packages that sticks do not.

**Fire TV Edition televisions** (Onida, Toshiba, JVC, Insignia, Croma — an
integrated panel, not a stick) expose the same ADB shell and behave the same way.
Two differences: they carry extra panel, tuner and live-TV packages, which are on
the never-disable list, and on some of them Developer Options sits under Settings ›
Device & Software instead of My Fire TV.

## Android TV and Google TV

Same shell, same `pm disable-user`, different targets. `scripts/androidtv.sh` is the
pass for these sets:

```sh
./scripts/androidtv.sh --dry-run    # what it would disable on this TV; changes nothing
./scripts/androidtv.sh              # shows the plan, then asks
./scripts/androidtv.sh --restore    # re-enable everything it disabled
```

It is built to be wrong-safe on a platform with no single vendor. It only disables a
package that is **both** in `data/androidtv/packages.txt` and on your TV, so a name
from another brand is reported `absent` and nothing happens. `never-disable.txt` wins,
and so does `never-disable-<brand>.txt` (there is one for TCL). It never uninstalls and
never writes to `/system`. Anything the vendor refuses shows as `PROTECTED`, which is
expected. Every change is recorded in `report/androidtv-disabled.txt` (git-ignored) so
`--restore` undoes exactly that, and a package the TV needs that an older run disabled
is switched back on before anything else happens.

Re-run `--dry-run` after a firmware update: names change, and a package that was
absent on your model last year may exist now.

A list of your own: `./scripts/discover.sh` is read-only, lists the installed
packages and flags the ones whose names look like ads or analytics. Check each one by
disabling it, rebooting, and confirming the home screen, inputs, remote and apps still
work before you add it to `data/androidtv/packages.txt`.

- **Developer options is hidden until you unlock it.** Open About
  (Settings › Device Preferences › About on Android TV, Settings › System ›
  About on Google TV), highlight **Build** and press OK until the TV says you
  are a developer. Seven presses on most sets, five on a OnePlus Y Series, so
  count the message, not the presses. Developer options then appears next to
  About; turn on USB debugging there.
- **Telemetry is Google's.** Swap the Amazon lists for a Google tracker list, or
  keep the Amazon one only if Amazon apps are installed.
- **`cmd package set-home-activity` is not enough.** It prints `Success` and is
  then ignored, because HOME is resolved by intent-filter priority and the stock
  launcher ships `android:priority=2` against a sideloaded launcher's `0`.
  The tool that does work is `./tcl/glass/install.sh`: it builds dumbtv home
  (`tv.dumbtv.home.glass`) from source, binds it to HOME, and takes the HOME key over
  with an accessibility Guard that replaces Google's launcher when it arrives — the
  same mechanism on Fire OS, no root, and it leaves the stock launcher installed as
  the fallback. Verified on a TCL G10 (Android 14); it uses plain Android APIs and
  skips the TCL-only app-ops on other brands, but no other brand has been tested.
  Check the version in `tcl/glass/version.env`, then `./tcl/glass/install.sh --undo`
  hands HOME back.
  Disabling the stock launcher instead (`com.google.android.tvlauncher` on older
  builds, `com.google.android.apps.tv.launcherx` on newer ones) also works and is what
  the nine catalog devices did by hand — but with nothing to fall back to when the
  Guard is unbound, HOME goes nowhere. If you do it, read the `setupwraith` trap below
  first.
- **Play Protect holds `adb install`.** The TV asks whether to install an app
  "built for an older version of Android" and the command waits until someone
  answers on the remote. Press Install anyway. dumbtv home targets sdk 28 on
  purpose: at 30, Android 11's package visibility rules would hide the
  installed apps from it.
- **Wait before rebooting.** On low-memory sets `pm disable-user` prints
  `disabled-user` but the state is saved later, and an `adb reboot` sent a few
  seconds after it brings the package back. Give it about 40 seconds (seen on a
  OnePlus Y Series with 900 MB of RAM).
- **Google TV trap:** `com.google.android.tungsten.setupwraith` also answers HOME
  (`.MainActivity` priority 4, `.RecoveryActivity` priority 1) and can crash-loop
  `system_server` if you disable `launcherx` alone. Disable the whole
  `setupwraith` package too. On some builds (a TCL G05 is reported) neither
  disable survives a reboot.
- **Private DNS is usually enough**: `settings put global private_dns_mode hostname`
  plus a filtering DoT resolver, with no app to keep alive. Use personalDNSfilter
  only if you need a custom host list. Some builds have no Private DNS screen
  in Settings (a OnePlus Y Series is one), so only adb can switch it off again
  if the resolver ever stops answering.
- Fire OS settings keys (`amz_limit_ad_tracking` and friends) do nothing here.
- A few China-market TCL sets refuse to install any third-party launcher at all.
- **A key-filtering accessibility service costs the volume ramp on TCL.** If a
  service declares `flagRequestFilterKeyEvents`, a held Volume key moves one step
  per press on Android 11 and 14 TCL builds, and a tap can move two steps; the TV
  ramps again as soon as that service is unbound. That is why dumbtv home's TCL
  Guard does not request key filtering. Do not "fix" it by adding the flag back.
- **Phone remote and voice need `com.google.android.tv.remote.service`.** Google's
  phone remote discovers `_androidtvremote2._tcp` and pairs on TLS ports 6467/6466
  (not ADB 5555); TCL's own Home app also needs its discovery packages. A TV
  cleaned by hand may have these off. On a TCL set, `./tcl/link.sh --apply`
  re-enables them without a reboot or an app switch.

`data/androidtv/packages.txt` holds the entries verified on real hardware (an onn 4K
Pro and a Philips 24NA), `data/androidtv/never-disable-tcl.txt` the TCL packages that
must stay on, and `catalog/devices/androidtv-*.yaml` records nine devices. A package
that is not in the list is never touched, so a set with none of them is a no-op.

For Android TV and Google TV, [Gathin23/cleanyourtv](https://github.com/Gathin23/cleanyourtv)
has tested lists for 200+ models and its own launcher. Also see
[seun-novodev/android-tv-debloat-toolkit](https://github.com/seun-novodev/android-tv-debloat-toolkit).

## Samsung Tizen

Different tool (`sdb` on port 26101, not ADB on 5555) and the walls are real:

- Developer Mode (Smart Hub → Apps → **12345** → Host PC IP → reboot) gives
  **no shell and no root**: `sdb capability` reports `intershell_support: disabled`
  and `sdbd_rootperm: disabled`. The usable verbs are app list, app uninstall and
  push — there is no way to change a setting, repoint HOME, or disable a service.
- `sdb uninstall` does remove store and carrier apps. It cannot touch the
  `org.tizen.*` / `com.samsung.*` packages, which is where the ads, ACR and
  telemetry live — and removing the wrong one takes the home screen with it.
- So: **no launcher replacement, no ad removal, no on-device DNS.**
- What does work, from the remote: `Settings → General → Smart Features → Autorun
  Smart Hub OFF` and `Autorun Last App OFF`, so the TV boots to the last input
  instead of the ad-laden hub.
- The real "dumb panel" answer is **hospitality mode**: with the TV on, press
  **Mute → 1 → 1 → 9 → Enter**, then set the power-on source and lock the inputs.
  A Samsung that boots straight into HDMI with no network attached is a
  completely private TV.

Details and the sdb capability dump:
[ardazeytin/samsung-tizen-tv-debloat](https://github.com/ardazeytin/samsung-tizen-tv-debloat).

## LG webOS

- Dev Mode (from the Content Store) + `ares` CLI over SSH on 9922 installs and
  runs IPK apps. That is all it does: no shell, no disabling preinstalled apps,
  no home-screen change, no DNS.
- Everything else — screensaver control, telemetry off, a custom home — is in the
  root-only column of [webosbrew.org/rooting](https://www.webosbrew.org/rooting/),
  and the home screen is a signed read-only Flutter app.
- Root existed for years (`faultmanager`, `dejavuln`, `mvpd`) but as of
  2025-08 the current firmware for webOS 5/6/7/9 is patched
  ([patch status](https://github.com/throwaway96/faultmanager-autoroot#patch-status)).
  On an up-to-date set, assume no root.
- The practical answer is **hotel mode**: hold the Settings button ~5 s, enter
  **1105**, then set `Power On Status` to a fixed input or `Last Input`.

## Roku TV

Developer mode exists (Home ×3, Up ×2, Right-Left-Right-Left-Right) and the ECP
REST API is on port 8060, but both are for **your own app**: ECP is query and
control (`query/device-info`, `keypress`, `launch`, `input`, `exit-app`) with no
command to disable, uninstall or repoint anything. Roku OS 14.1+ also gates ECP
behind "Control by mobile apps".
[ECP reference](https://developer.roku.com/docs/developer-program/debugging/external-control-api.md).

What is worth doing: `Settings → System → Power → Power on` = last input, and DNS
blocking at the router.

## Hisense VIDAA

No ADB. Older firmware exposes Chrome DevTools on port 9223; newer sets expose an
MQTT broker on 36669 for remote control. Both are control surfaces. Web apps can
be installed by DNS-spoofing `vidaahub.com` ([trialuser/vidaa-appstore](https://github.com/trialuser/vidaa-appstore)).
That installs apps; it does not remove any.

Hidden menus: service menu via Settings → Sound → Advanced Audio Settings →
highlight Balance → **1969** (works on some models only), and a separate hotel
mode menu on many sets. A ready-made DNS list exists:
[ipanalytics/Hisense-VIDAA-DNS-Clean-TV-Blocklist](https://github.com/ipanalytics/Hisense-VIDAA-DNS-Clean-TV-Blocklist).

## Vizio SmartCast

Local HTTPS API on port 7345, PIN-paired, discovered over SSDP. Power, volume,
keypress, input switching, app launch and settings read/write — nothing that
disables an app or replaces a launcher
([exiva/Vizio_SmartCast_API](https://github.com/exiva/Vizio_SmartCast_API)).

## Panasonic and Philips Saphi

Panasonic's My Home Screen is a closed continuation of Firefox OS with no ADB, no
developer mode and no LAN control API. Panasonic moved its 2024+ TVs to Fire OS,
so those get the Fire OS answer instead.

Philips' cheap sets run Saphi, reachable only through the JointSpace API on port
1925 (power, Ambilight, remote keys, input, app launch). Philips sets running
Google TV are standard Android TV and are fully covered above.

## The option that always works

Feed the TV over HDMI from something you control — a Raspberry Pi with
LibreELEC/Kodi, a cheap Amlogic box with CoreELEC, or any Android TV box — and
never connect the TV to a network. The TV becomes a monitor: no firmware
fighting, no OTA risk, nothing to re-apply after an update.

## What we are working on

1. **Android TV in the scripts.** The package list has started; `debloat.sh` and
   `launcher.sh` still only run on Fire OS.
2. **Launcher takeover on Android TV** by disabling the stock launcher, so dumbtv
   home works there the way it does on Fire OS.
3. **A `dumb-panel.sh` script** that sets the vendor's own boot-to-HDMI option
   where it exists (Samsung hospitality, LG installer menu, VIDAA hotel mode) and
   tells you the remote sequence on models where it does not.
4. **Samsung `sdb` uninstall lists** that are safe — store and carrier apps only,
   with the never-remove list enforced — if contributors with Tizen sets want it.
5. **Root paths** are out of scope on purpose. Where they exist they are
   per-build, temporary, and patched within weeks; a repo that depends on them
   stops working silently.

## Claims this repository will not make

- "ADB works on Samsung." It does not — Tizen uses `sdb`, and retail firmware
  gives no shell.
- "`set-home-activity` replaces the launcher." It is ignored on Fire OS (the
  launcher is protected) and on Android TV (the stock launcher has a higher
  priority). On Android TV the stock launcher has to be disabled.
- "Dev mode on webOS/Roku lets you disable things." It installs your own app.
- "On-device DNS filtering works everywhere." It needs an Android-style local VPN
  or Private DNS, so: Fire OS and Android TV only. Everywhere else the filter
  lives on your router.
- "You can remove the operating system." See `WHY-NOT-REPLACE-OS.md`.
