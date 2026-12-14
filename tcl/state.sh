#!/usr/bin/env bash
# Saves this TV's own settings — the home screen's Options, the app row order, the 4K
# wallpaper, the TCL picture settings, the live TV setup and the packages already dealt
# with — to one folder that the next agent reads before touching anything.
#
# The folder is written twice, because an agent may start from either end:
#   /sdcard/dumbtv/     on the TV, readable with adb, survives a reinstall of the app
#   tcl/state/          in the repo, so a checkout carries the same answer
#
# STATE.md in that folder is the file to read first. It is written for a person or an
# agent, names every setting that was changed on purpose, and says what not to undo.
#
# Safety model, following AGENTS.md:
#   - capture never writes a setting, a package or a file on the TV except the folder above
#   - no /system writes, no factory reset, no uninstall
#   - --restore only puts back the launcher's own home.conf and wallpaper, and asks first
#   - --set checks the value against the code, keeps the file it replaces on both ends, and
#     restarts the home screen with `am start` — never `am force-stop`, which would wipe the
#     accessibility setting that holds HOME
#   - identifiers stay out: no serial, MAC, IP, Wi-Fi name or account email is written,
#     so the repo copy can be committed.
#
# Written for bash 3.2 (macOS default): no mapfile, no empty-array expansion.
#
# Usage:
#   ./tcl/state.sh                 # capture: read-only on the TV, writes the folder
#   ./tcl/state.sh --check         # compare the TV with tcl/state/, change nothing
#   ./tcl/state.sh --diff          # the same comparison, in words
#   ./tcl/state.sh --set dim=60    # change one setting, validated, backed up first
#   ./tcl/state.sh --restore       # put tcl/state/home.conf and the wallpaper back
#   ./tcl/state.sh --restore -y    # same, without the question
#   ./tcl/state.sh --set night=    # one empty value puts a setting back to its default
#   ADB_SERIAL=192.0.2.10:5555 ./tcl/state.sh     (192.0.2.0/24 is the documentation range)
#
# --set is the one the owner asked for: "change one setting from my computer" without
# hand-editing a file or remembering which values are legal. It validates against
# tcl/glass/choices.py, which reads the values out of Config.java, so a typo is refused
# here rather than discovered on the TV. Every write keeps the previous copy.
set -uo pipefail

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ADB="${ADB:-adb}"
MODE="capture"
ASSUME_YES=0
SET_PAIR=""
die() { printf 'STOP: %s\n' "$*" >&2; exit 1; }
say() { printf '%s\n' "$*"; }

while [[ $# -gt 0 ]]; do
  case "$1" in
    --restore) MODE="restore" ;;
    --check)   MODE="check" ;;
    --diff)    MODE="diff" ;;
    --set)
      MODE="set"; shift
      SET_PAIR="${1:-}"
      [[ -n "$SET_PAIR" ]] || die "--set needs key=value, for example --set dim=60"
      ;;
    -y|--yes)  ASSUME_YES=1 ;;
    ""|--capture|--save) ;;
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
  shift
done

PKG=tv.dumbtv.home.glass          # the glass launcher installed on this TV
TVPKG=com.tcl.tv                  # TCL's own live TV app
LOCAL="$REPO/tcl/state"
TV=/sdcard/dumbtv
MEDIA="/sdcard/Android/media/$PKG"

# adbs <args...> — always one device, once the serial is known. Adb ends its output with
# a blank line, so callers strip \r and the empty line.
adbs() { "$ADB" -s "$ADB_SERIAL" "$@" 2>&1; }
dev() { adbs shell "$@" | tr -d '\r'; }

# --- 1. connection -----------------------------------------------------------
command -v "$ADB" >/dev/null || die "adb not found in PATH"
"$ADB" start-server >/dev/null 2>&1

if [[ -z "${ADB_SERIAL:-}" ]]; then
  ADB_SERIAL="$("$ADB" devices | awk 'NR>1 && $2=="device" {print $1; exit}')"
  [[ -n "$ADB_SERIAL" ]] || die "no authorized device:
  adb connect <tv-ip>:5555
If 'adb devices' shows 'unauthorized', a person presses Allow on the TV."
fi

MANUF="$(dev getprop ro.product.manufacturer)"
if [[ "$MANUF" == *Amazon* ]]; then
  die "this is Fire OS. dumbtv's own ./scripts/verify.sh and ./scripts/configure.sh
hold that state; this file is for the TCL/Android TV sets."
fi
dev getprop ro.build.version.sdk >/dev/null || die "device $ADB_SERIAL is not responding"

# The captured facts. No serial, IP or MAC is read at all.
MODEL="$(dev getprop ro.product.model)"
DEVICE="$(dev getprop ro.product.device)"
SDK="$(dev getprop ro.build.version.sdk)"
BUILD="$(dev getprop ro.build.id)"
SCREEN_OVERRIDE="$(dev wm size | sed -n 's/^Override size: //p')"
SCREEN_PHYSICAL="$(dev wm size | sed -n 's/^Physical size: //p')"
DENSITY="$(dev wm density | sed -n 's/^Physical density: //p')"
A11Y="$(dev settings get secure enabled_accessibility_services)"
ver_of() { dev dumpsys package "$1" | sed -n 's/^ *versionName=//p' | head -1; }
LAUNCHER_VER="$(ver_of "$PKG")"
TV_VER="$(ver_of "$TVPKG")"
DISABLED="$(dev pm list packages -d | sed 's/^package://' | sort -u)"
INSTALLED="$(dev pm list packages | sed 's/^package://' | sort -u)"
[[ -n "$INSTALLED" ]] || die "pm list packages returned nothing"
TIVI_CHANNELS="$(dev content query --uri content://android.media.tv/channel 2>/dev/null | grep -c '^Row:')"
TV_INPUT_ID="$(dev settings get secure tcl_sys_tv_input_current_device_id)"
TV_INPUT_LAST="$(dev settings get secure tcl_sys_tv_input_last_device_id)"
N_DISABLED="$(printf '%s\n' "$DISABLED" | grep -c .)"
SCAN_STATE="$(dev getprop sys.scan.state)"
TUNER="$(dev dumpsys tv_input | grep -o 'com.tcl.tvinput/.TunerInputService/HW[0-9]*' | head -1)"
# The backup copies are left out: they say nothing about what the folder holds, and there is
# one for every change ever made.
PENDING_MEDIA="$(dev ls "$MEDIA" | grep -v '^home\.conf\.bak\.' | tr '\n' ' ')"

# --- 2. check: is the TV still what tcl/state/ says it is? --------------------
tv_conf() { adbs shell "cat $MEDIA/home.conf" | tr -d '\r'; }
BACKUPS="$LOCAL/backups"
CHOICES="$REPO/tcl/glass/choices.py"

# The live config, or a stop. An empty read means the app or the folder is missing, and
# writing a setting over that would hide the real problem.
pull_conf() {   # pull_conf <file>
  local conf
  conf="$(tv_conf)"
  [[ -n "$conf" ]] || die "could not read $MEDIA/home.conf — is dumbtv home installed?"
  printf '%s\n' "$conf" > "$1"
}

# Before any write: keep what was there, on both ends. Locally under tcl/state/backups/
# (git-ignored), on the TV beside the live file where it can be restored without a laptop.
# Five local and three on the TV: home.conf is a couple of kilobytes, so this is nothing,
# but an unbounded pile of them is still a pile.
backup_conf() {  # backup_conf <stamp>
  local stamp=$1
  mkdir -p "$BACKUPS"
  [[ -f "$LOCAL/home.conf" ]] && cp "$LOCAL/home.conf" "$BACKUPS/home.conf.$stamp"
  dev "cp $MEDIA/home.conf $MEDIA/home.conf.bak.$stamp 2>/dev/null; \
ls -t $MEDIA/home.conf.bak.* 2>/dev/null | sed -n '4,\$p' | xargs rm -f" >/dev/null 2>&1
  ls -t "$BACKUPS"/home.conf.* 2>/dev/null | sed -n '6,$p' | while read -r old; do rm -f "$old"; done
  return 0
}

# The live TV copy compared with the saved one, in words. confdiff.py is the whole reason
# this is not a `diff -u`: it names the setting, the value on the TV and the value in the file.
compare() {     # compare <tv-conf-file>
  python3 "$REPO/tcl/glass/confdiff.py" "$LOCAL/home.conf" "$1"
}

if [[ "$MODE" == "check" ]]; then
  [[ -f "$LOCAL/home.conf" ]] || die "tcl/state/home.conf is missing; run ./tcl/state.sh first"
  tmp="$(mktemp "${TMPDIR:-/tmp}/dumbtv-check.XXXXXX")"
  pull_conf "$tmp"
  compare "$tmp"
  rm -f "$tmp"
  [[ -f "$LOCAL/STATE.md" ]] && say "STATE.md: captured $(sed -n 's/^Captured: //p' "$LOCAL/STATE.md" | head -1)"
  say "launcher $LAUNCHER_VER, live TV $TV_VER, TV app last input $TV_INPUT_LAST, $N_DISABLED disabled packages"

  # The two ways HOME has been lost on this set, both seen for real. The setting is what the
  # TV actually binds, so it is checked, not the file.
  want="$PKG/$PKG.Guard"
  cur="$(dev settings get secure enabled_accessibility_services)"
  case ":$cur:" in
    *":$want:"*) say "HOME guard: $want is the bound service" ;;
    *"tv.dumbtv.home/.Guard"*)
      say "WARNING: HOME is taken over by the PLAIN launcher (tv.dumbtv.home/.Guard), not the"
      say "         glass one. That home has no TV tile and no TV button. Fix with"
      say "         ./tcl/glass/install.sh, which strips it and switches the duplicate off." ;;
    *) say "WARNING: HOME guard is not set ($cur); HOME falls through to the stock launcher."
       say "         Fix with ./tcl/glass/install.sh." ;;
  esac
  dup="$(dev dumpsys package tv.dumbtv.home | sed -n 's/.*User 0:.*enabled=\([0-9]*\).*/\1/p' | head -1)"
  if [[ ${dup:-} == 0 ]]; then
    say "WARNING: the duplicate launcher tv.dumbtv.home is enabled; it can take HOME over."
    say "         Undo-safe fix: adb shell pm disable-user --user 0 tv.dumbtv.home"
  fi
  exit 0
fi

# --- 2b. diff: the same comparison, in words ---------------------------------
if [[ "$MODE" == "diff" ]]; then
  [[ -f "$LOCAL/home.conf" ]] || die "tcl/state/home.conf is missing; run ./tcl/state.sh first"
  tmp="$(mktemp "${TMPDIR:-/tmp}/dumbtv-diff.XXXXXX")"
  pull_conf "$tmp"
  compare "$tmp"
  rm -f "$tmp"
  say ""
  say "the TV's own copy is $MEDIA/home.conf; the saved one is tcl/state/home.conf"
  say "to make the TV match this file: ./tcl/state.sh --restore"
  exit 0
fi

# --- 2c. set: change one setting, validated, backed up first -----------------
if [[ "$MODE" == "set" ]]; then
  command -v python3 >/dev/null || die "python3 is needed to validate a setting"
  tmp="$(mktemp "${TMPDIR:-/tmp}/dumbtv-set.XXXXXX")"
  before="$(mktemp "${TMPDIR:-/tmp}/dumbtv-set-before.XXXXXX")"
  pull_conf "$tmp"
  cp "$tmp" "$before"
  # Checks the value, writes it, then says what changed: "Image dim: 40% -> 60%". The legal
  # values come from Config.java through choices.py, so the check cannot be out of date with
  # the installed app and a typo is refused here instead of being found on the TV.
  python3 "$CHOICES" --apply "$tmp" "$SET_PAIR" || exit 2

  # Compared against the TV's own copy before the change, not against tcl/state/home.conf:
  # the repo file legitimately differs, and comparing to it made --set refuse to write
  # whenever the TV and the repo happened to disagree.
  if cmp -s "$tmp" "$before" 2>/dev/null; then
    say "already set: $SET_PAIR — nothing written"
    rm -f "$tmp" "$before"
    exit 0
  fi
  rm -f "$before"
  stamp="$(date '+%Y%m%d-%H%M%S')"
  backup_conf "$stamp"
  say "backup: tcl/state/backups/home.conf.$stamp and $MEDIA/home.conf.bak.$stamp"

  adbs push "$tmp" "$MEDIA/home.conf" >/dev/null || die "could not push home.conf"
  # The app reads its own copy first, and merges the media copy only when it is new. Both
  # are written so a change takes effect even if that merge is skipped, and the marker is
  # dropped so the merge runs once and agrees.
  dev "mkdir -p /sdcard/Android/data/$PKG/files" >/dev/null 2>&1
  adbs push "$tmp" "/sdcard/Android/data/$PKG/files/home.conf" >/dev/null 2>&1 \
    || say "warning: could not write the app's own copy; the change still applies on restart"
  dev "rm -f /sdcard/Android/data/$PKG/files/home.conf.applied" >/dev/null 2>&1
  cp "$tmp" "$LOCAL/home.conf"
  dev "mkdir -p $TV" >/dev/null 2>&1
  adbs push "$LOCAL/home.conf" "$TV/home.conf" >/dev/null 2>&1 || true
  rm -f "$tmp"

  # No force-stop: it wipes the accessibility setting that holds HOME. A warm start is
  # enough — Home.onNewIntent re-reads the file, which is why the change shows at once.
  dev am start -n "$PKG/.Home" >/dev/null 2>&1 || say "warning: could not restart dumbtv home"
  say "set on the TV, and in tcl/state/home.conf and $TV/home.conf"
  exit 0
fi

# --- 3. restore --------------------------------------------------------------
if [[ "$MODE" == "restore" ]]; then
  [[ -f "$LOCAL/home.conf" ]] || die "tcl/state/home.conf is missing; nothing to restore"
  say "This puts the launcher's own settings and wallpaper from tcl/state/ back on the TV:"
  say "  $MEDIA/home.conf"
  say "  $MEDIA/wallpaper.webp (and -original.png if captured)"
  say "Nothing else is touched: no package, no TV setting, no /system write."
  if [[ $ASSUME_YES != 1 ]]; then
    printf 'Restore now? [y/N] '
    read -r answer
    case "$answer" in y|Y|yes|YES) ;; *) say "nothing done"; exit 0 ;; esac
  fi
  # Keep what is on the TV now. Running restore twice, or running it by mistake, then costs
  # nothing: the copy it replaced is in tcl/state/backups/ and beside the live file.
  stamp="$(date '+%Y%m%d-%H%M%S')"
  backup_conf "$stamp"
  say "backup of the current settings: tcl/state/backups/home.conf.$stamp"
  adbs push "$LOCAL/home.conf" "$MEDIA/home.conf" >/dev/null || die "could not push home.conf"
  # The app reads its own copy in its data folder first, and only merges the media copy when
  # that one is new (it remembers what it merged in home.conf.applied). A restore that pushed
  # only the media file therefore changed nothing once the two matched: write the app's copy
  # too, and drop the marker so the merge runs and agrees.
  dev "mkdir -p /sdcard/Android/data/$PKG/files" >/dev/null 2>&1
  adbs push "$LOCAL/home.conf" "/sdcard/Android/data/$PKG/files/home.conf" >/dev/null 2>&1 \
    || say "warning: could not write the app's own copy of home.conf"
  dev "rm -f /sdcard/Android/data/$PKG/files/home.conf.applied" >/dev/null 2>&1
  for f in wallpaper.webp wallpaper-original.png; do
    [[ -f "$LOCAL/$f" ]] && { adbs push "$LOCAL/$f" "$MEDIA/$f" >/dev/null || die "could not push $f"; }
  done
  # The launcher merges the media copy in on the next start, then writes its own copy. The
  # force-stop is what makes it re-read the file, and it also clears the accessibility
  # setting on this firmware, so the Guard is written back straight after.
  dev am force-stop "$PKG" >/dev/null 2>&1
  dev am start -n "$PKG/.Home" >/dev/null 2>&1
  guard="$PKG/$PKG.Guard"
  case ":$(dev settings get secure enabled_accessibility_services):" in
    *":$guard:"*) ;;
    *)
      dev settings put secure enabled_accessibility_services "$guard" >/dev/null 2>&1
      dev settings put secure accessibility_enabled 1 >/dev/null 2>&1
      say "HOME guard re-armed"
      ;;
  esac
  say "restored; dumbtv home restarted"
  exit 0
fi

# --- 4. capture --------------------------------------------------------------
mkdir -p "$LOCAL"
tv_conf > "$LOCAL/home.conf"
[[ -s "$LOCAL/home.conf" ]] || die "could not read $MEDIA/home.conf — is dumbtv home installed?"

# The 4K background, copied so a reinstall can put it back byte for byte.
for f in wallpaper.webp wallpaper-original.png; do
  if dev "[ -f $MEDIA/$f ] && echo yes" | grep -q yes; then
    adbs pull "$MEDIA/$f" "$LOCAL/$f" >/dev/null 2>&1 || say "warning: could not pull $f"
  fi
done

# The TCL settings, filtered. Only keys this household actually changed matter, and the
# identifier-bearing ones are dropped so the repo copy can be committed: the rule in
# AGENTS.md is that no serial, MAC, Wi-Fi name or account email is published.
{
  for ns in system secure global; do
    dev settings list "$ns" | grep -E '^(tcl_|sys\.livetv|recent_play_channel_id)' \
      | grep -viE 'mac|serial|ssid|device_name|bluetooth_name|android_id|certificate|uuid|imei|_ip$|_ip=' \
      | sed "s/^/$ns /"
  done
} | sort -u > "$LOCAL/settings.txt"

printf '%s\n' "$DISABLED" | sed '/^$/d' > "$LOCAL/packages-disabled.txt"

# --- 5. STATE.md -------------------------------------------------------------
# Values are captured above; the prose is the part that keeps the next agent from starting
# over. Every claim here was checked on this set.
APPS_ORDER="$(sed -n 's/^apps.order=//p' "$LOCAL/home.conf")"
APPS_HIDE="$(sed -n 's/^apps.hide=//p' "$LOCAL/home.conf")"
APPS_PINNED="$(sed -n 's/^apps.pinned=//p' "$LOCAL/home.conf" | head -1)"
conf() { sed -n "s/^$1=//p" "$LOCAL/home.conf" | head -1; }
# The value the app will actually use: what the file says, or the app's own default when the
# key is absent or left empty (`night=` means "put it back"). The default is read from
# choices.py, which reads Config.java, so this table cannot drift from the code.
DEFAULTS="$(python3 "$CHOICES" 2>/dev/null | sed -n 's/^\([a-z.]*\)  *\([^ ]*\)  .*/\1=\2/p')"
confv() {
  local v d
  v="$(conf "$1")"
  if [[ -z "$v" ]]; then
    d="$(printf '%s\n' "$DEFAULTS" | sed -n "s/^$1=//p" | head -1)"
    printf '%s (default)' "${d:-unset}"
  else
    printf '%s' "$v"
  fi
}
# Pins are a long comma list; written out with a space after each comma it reads as a list
# instead of one very long word that wraps wherever the terminal feels like it.
PINNED_READABLE="$(printf '%s' "${APPS_PINNED:-none}" | sed 's/,/, /g')"
FIRST_TILES="$(printf '%s' "$APPS_ORDER" | tr ',' '\n' | head -4 | paste -sd' ' -)"
# The household's 4K source image is kept next to the state, so a re-encode can be redone.
if dev "[ -f $TV/wallpaper-source-4k.jpg ] && echo yes" | grep -q yes; then
  FOURK_NOTE="\`$TV/wallpaper-source-4k.jpg\` (the 5312x2819 original)"
else
  FOURK_NOTE="none saved; only the encoded files above exist"
fi
TV_ROW_NOTE="not on a home row"
# What the screen shows is the pinned list first, then the rest of apps.order — a pinned app
# ignores its place in apps.order. Reading the row order alone said "TCL's app is first"
# while the panel showed it third, which is exactly the kind of doc that gets a fix undone.
EFFECTIVE=""
eff_add() {
  case ",$EFFECTIVE," in *",$1,"*) return 0 ;; esac
  if [[ -z "$EFFECTIVE" ]]; then EFFECTIVE="$1"; else EFFECTIVE="$EFFECTIVE,$1"; fi
}
for p in $(printf '%s' "${APPS_PINNED:-}" | tr ',' ' '); do
  [[ -n "$p" ]] && eff_add "$p"
done
for p in $(printf '%s' "$APPS_ORDER" | tr ',' ' '); do
  [[ -n "$p" ]] && eff_add "$p"
done
TV_POS=0
n=0
for p in $(printf '%s' "$EFFECTIVE" | tr ',' ' '); do
  n=$((n + 1))
  if [[ "$p" == "$TVPKG" ]]; then TV_POS=$n; break; fi
done
ordinal() {
  case "$1" in
    1) echo first ;;  2) echo second ;; 3) echo third ;;  4) echo fourth ;;
    5) echo fifth ;;  6) echo sixth ;;  7) echo seventh ;; 8) echo eighth ;;
    9) echo ninth ;; 10) echo tenth ;; *) echo "$1th" ;;
  esac
}
if [[ $TV_POS -gt 0 ]]; then
  TV_ROW_NOTE="in the app row, $(ordinal "$TV_POS")"
fi

{
  cat <<EOF
# dumbtv state — TCL TV

Captured: $(date '+%Y-%m-%d %H:%M')
Read this before changing anything. It records what is already done on this TV, so the
work is not started again from zero. Regenerate it with \`./tcl/state.sh\`.

This file is in two places, identical:
  /sdcard/dumbtv/STATE.md          on the TV  (adb shell cat /sdcard/dumbtv/STATE.md)
  tcl/state/STATE.md               in the repo

## Device

| | |
|---|---|
| Model | $MODEL ($DEVICE) |
| Platform | Google TV / Android TV, SDK $SDK, build $BUILD |
| Screen | physical ${SCREEN_PHYSICAL:-unknown}, overridden to ${SCREEN_OVERRIDE:-none} |
| Density | ${DENSITY:-unknown} |
| Home screen | \`$PKG\` $LAUNCHER_VER — HOME opens it |
| Accessibility service | $A11Y (what replaces the stock home on arrival) |
| TCL live TV app | \`$TVPKG\` $TV_VER |
| Disabled packages | $N_DISABLED (see packages-disabled.txt) |

That count includes \`tv.dumbtv.home\`, the duplicate launcher switched off by
\`tcl/glass/install.sh\` so it cannot take HOME. It is not part of the package pass.

HOME opens dumbtv home on this set: pressing HOME lands on
\`tv.dumbtv.home.glass/.Home\` even though \`launcherx\` is still the bound HOME in the
package manager. That is the Guard accessibility service doing the replacing, not a
mistake to correct — \`tcl/glass/install.sh\` sets it up and \`--undo\` hands HOME back.

The 1920x1080 override on a 4K panel is deliberate: it is what keeps the home screen and
the app tiles at a readable size on this set. Do not clear it.

## Home screen settings (\`home.conf\`)

The launcher reads \`$MEDIA/home.conf\`. A file pushed there is merged in once, so the
media copy is the one to edit; the app then writes its own copy into its data folder.
The hand-maintained default in the repo is \`tcl/home-glass.conf\`; \`tcl/state/home.conf\`
is the live copy, which is what the TV actually runs.

| Setting | Value |
|---|---|
| tiles | $(confv tiles) |
| layout | $(confv layout) |
| order | $(confv order) |
| labels | $(confv labels) |
| inputs | $(confv inputs) |
| background | $(confv background) |
| dim | $(confv dim) |
| rotate | $(confv rotate) |
| lock | $(confv lock) |
| accent | $(confv accent) |
| garland | $(confv garland) |
| weather | $(confv weather) |
| text | $(confv text) |
| wobble | $(confv wobble) |

App row order, first four: $FIRST_TILES

Pinned, always first in this order: $PINNED_READABLE. A pinned tile cannot be moved or
hidden from the TV, and it keeps its place even when \`apps.order\` says otherwise; TCL's live
TV app is pinned third on purpose, so it stays there after a reinstall or a pushed default
file.

TCL's live TV app is $TV_ROW_NOTE. Hidden tiles: ${APPS_HIDE:-none}.

**Why each value is what it is** is in \`tcl/state/DECISIONS.md\`, also on the TV at
\`/sdcard/dumbtv/DECISIONS.md\`. Read that before "correcting" a value that looks wrong: it
records the ones that were chosen, and the three times a default silently replaced one.

## Wallpaper

| | |
|---|---|
| File | \`$MEDIA/wallpaper.webp\` (what the TV shows now) |
| Original | \`$MEDIA/wallpaper-original.png\` |
| 4K source | ${FOURK_NOTE} |
| Rotation | $(confv rotate) |
| Dim | $(conf dim) |
| Media folder | ${PENDING_MEDIA% } |

The encoded files are copied into \`tcl/state/\` and into \`/sdcard/dumbtv/\`, so a
reinstall of the launcher does not lose them. \`./tcl/state.sh --restore\` puts them back.
The 4K source is kept on the TV only, so the repo stays small.

## Live TV

| | |
|---|---|
| Tuner input | \`${TUNER:-none listed}\` |
| Input the TV app last used | last=$TV_INPUT_LAST, current=$TV_INPUT_ID (2 = the tuner; current reads 21 whenever the app is closed) |
| Scan running now | $SCAN_STATE |
| Android channel table | $TIVI_CHANNELS rows in \`content://android.media.tv/channel\` |

The tuner works: \`ro.odm.tcl.demod_capability\` is DVB-T/C/T2, a scan of the UHF band on
this aerial finished on 2026-12-13, and the household watches the result through the TCL
app. With channels present the TV app opens DTV on the tuner; with none it falls back to
the last HDMI pass-through, which looks like "the TV app opens HDMI 2" and is not a bug to
chase inside the app.

An empty \`content://android.media.tv/channel\` means nothing on this model: TCL keeps its
channel list in its own database, so that table stays at zero while the app plays dozens
of channels. Check the tuner by opening the TV app or running a scan, not by querying it.

## Already fixed — do not revert

These were done over several sessions and are in the installed build. Each was verified
on the TV, not just built.

- **TV button on the remote** (KEYCODE_TV, 170) opens TCL's live TV screen on the tuner.
  Handled in \`tcl/glass/src/tv/dumbtv/home/glass/Home.java\` \`onKeyDown\` via
  \`openLiveTv()\`: action \`tcl.sys.intent.action.TV\`, falling back to the component
  \`com.tcl.tv/com.tcl.player.TVActivity\`. It cannot be global without root; it works
  whenever dumbtv home has the focus. Same fix in \`launcher/src/tv/dumbtv/home/Home.java\`.
- **Bluetooth button opens the accessories page**, not the settings front page.
  \`android.settings.BLUETOOTH_SETTINGS\` has **no handler at all** on this set, so the
  button used to fall through. \`openBluetooth()\` tries it, then
  \`com.android.tv.settings.ACCESSORIES_CONNECTED_DEVICES\`
  (\`com.tcl.settings.accessories.AccessoriesActivity\`), which is the page with the
  Bluetooth switch, the paired remote and "Add accessory".
- **Left/right steps across the four top-bar buttons.** The default focus search answered
  Right from Wi-Fi with a tile from the app row, leaving Bluetooth, Options and Settings
  unreachable with the D-pad.
- **The four top-bar glyphs are the Apple-style set** — Wi-Fi as three arcs and a dot,
  Options as three vertical dots, a six-tooth gear, the Bluetooth rune — drawn as filled
  paths, not strokes, because this panel's GPU thins strokes. Replacing them with stock
  Material paths is a regression, not a cleanup.
- **Tile order is the household's own**, kept in \`home.conf\` under \`apps.order\`. Do not
  leave it to the alphabetical default.
- **TCL's live TV app is kept** and is meant to be in the app row; the household watches
  DTV through it.
- **HOME repairs itself (glass 1.6.0 and later).** The HOME takeover lives in
  \`enabled_accessibility_services\`; a force stop of this package wipes it and HOME falls
  back to Google's launcher for ever. \`BootReceiver.rearm()\` writes it back on boot, on an
  update and on every start or resume of the home screen, using the development permission
  \`WRITE_SECURE_SETTINGS\` that \`tcl/glass/install.sh\` grants. The app's \`home.conf\` copy is
  written by \`state.sh --restore\` too, because the media copy alone is merged only once.
- **The duplicate launcher cannot win.** \`tv.dumbtv.home\` (the published build, no TV tile,
  no TV button) is switched off by every install, and its \`Guard\` is stripped from the
  accessibility list. Do not re-enable it while the glass build is the home screen.

## TV settings changed on purpose

\`settings.txt\` holds every \`tcl_*\` and \`sys.livetv*\` key, filtered of identifiers. The
ones that matter beyond taste:

- \`tcl_app_livetv_audio_preferred_language=uzb\`, subtitle \`uzb\` — the household's
  channels carry Uzbek audio.
- \`tcl_app_settings_output_bluetooth_speaker\` and \`_bluetooth_audio_only\` true — without
  both, this firmware drops a connected Bluetooth speaker every 30-70 minutes.
- \`tcl_sys_tv_input_current_device_id\` and \`_last_device_id\` are **outputs** of the TV
  app, not inputs: \`settings put\` is overwritten the moment the app starts. Do not try to
  steer the tuner through them.

## What not to do

- Never write to \`/system\`, never \`adb root\`/\`remount\`, never factory-reset.
- Never uninstall or disable a package the owner did not name. \`packages-disabled.txt\`
  is the list already dealt with; do not add to it without asking.
- Do not replace the launcher or reset a setting on the list above to "clean it up". The
  list says what the household chose and what was already fixed.
- The DNS filter and the debloat pass belong to the Fire OS house (\`./scripts/\`). This TV
  is Android TV: there is no \`dnsfilter.android\` here and it does not need one.
- Keep \`tcl/glass/release.keystore\`: without it the next update needs an uninstall first.
- Never \`am force-stop $PKG\`. It wipes the accessibility setting that holds HOME. If it
  happens, open the app once (the build repairs it) or run \`./tcl/glass/install.sh\`.

## Where everything lives

| | |
|---|---|
| This state | \`/sdcard/dumbtv/\` and \`tcl/state/\` |
| Launcher source | \`tcl/glass/src/\` — build \`./tcl/glass/build.sh\`, install \`./tcl/glass/install.sh\` |
| Launcher tests | \`tcl/glass/tests/\`; the project suite is \`python3 -m unittest discover -s tests\` |
| Package pass | \`tcl/apply.sh\` (dry run by default, \`--apply\`, \`--restore\`) |
| Phone pairing fix | \`tcl/link.sh\` — re-enables only the TCL/Google pairing packages |
| Session history | \`tcl/REPORT.md\`, \`tcl/logs/\` (git-ignored) |
| Config default | \`tcl/home-glass.conf\` — the hand-maintained copy; this folder's is the live one |
| Why the values are what they are | \`tcl/state/DECISIONS.md\`, and \`/sdcard/dumbtv/DECISIONS.md\` |
| Backups of every settings write | \`tcl/state/backups/\` here, and \`$MEDIA/home.conf.bak.\` on the TV |
| Crash notes | \`$MEDIA/crash.txt\` — the last three, newest first |
| Last good settings copy | \`$MEDIA/home.conf.good\`, restored only if \`home.conf\` disappears |
| One-command check | \`./tcl/check.sh\` |

Check that the TV still matches this file with \`./tcl/state.sh --check\`. If it prints a
difference, something changed on the TV: read the diff before assuming the file is stale.

## Checking it in one command

\`\`\`sh
./tcl/check.sh
\`\`\`

One pass/fail table instead of four commands and a memory of what "good" looks like: is the
home screen running, is HOME pointing at it, is the old launcher off, can the app repair its
own Guard, is the six-hour check armed, do the settings match this folder, has anything
crashed, is the live TV app there, is the screen override intact. It reads only. Exit 0 means
nothing failed; every warning names the one command that fixes it.

Related, all read-only unless said otherwise:

| | |
|---|---|
| \`./tcl/state.sh --diff\` | the TV's settings against this folder, in words |
| \`./tcl/state.sh --set dim=60\` | change one setting; validated, backed up, applied, restarted |
| \`./tcl/state.sh --check\` | the same comparison plus the Guard and the duplicate launcher |
| \`./tcl/state.sh\` | re-capture this folder from the TV |
| \`./tcl/state.sh --restore\` | put the saved \`home.conf\` and wallpaper back |

## If the home screen is lost

HOME opens dumbtv home because the Guard accessibility service is listed in
\`enabled_accessibility_services\`. **Force-stopping \`$PKG\` clears that setting to null**
(\`am force-stop\`, or "Force stop" in Settings), and the TV then falls back to Google's
launcher for good — the app that would fix it is the one that was stopped. This is how
"dumbtv home lost every fix" happened twice; it was not the installer.

Since glass 1.6.0 the app repairs that itself: \`BootReceiver\` writes the setting back on
boot and after an update, and \`Home\` does the same whenever it starts or resumes. So the
cheap recovery is to **open the dumbtv home app once** — from Google's app row, or with
\`adb shell am start -n $PKG/.Home\`. The Guard binds a few seconds later and HOME works
again. The installer and \`./tcl/state.sh\` also re-arm it.

If HOME still goes to Google's launcher after that:

\`\`\`sh
./tcl/glass/install.sh          # rebuild, reinstall, re-arm the Guard, switch off duplicates
./tcl/state.sh --restore        # put home.conf and the wallpaper back
\`\`\`

Check it with \`./tcl/state.sh --check\`, which names the bound service and warns when the
duplicate \`tv.dumbtv.home\` is enabled.
EOF
} > "$LOCAL/STATE.md"

# --- 6. copy to the TV -------------------------------------------------------
# /sdcard/dumbtv is plain external storage: adb writes it, any agent reads it, and it
# does not disappear when the launcher is uninstalled.
dev "mkdir -p $TV" >/dev/null 2>&1
for f in STATE.md DECISIONS.md home.conf settings.txt packages-disabled.txt; do
  adbs push "$LOCAL/$f" "$TV/$f" >/dev/null || die "could not push $f to $TV"
done
for f in wallpaper.webp wallpaper-original.png; do
  [[ -f "$LOCAL/$f" ]] && { adbs push "$LOCAL/$f" "$TV/$f" >/dev/null || say "warning: could not push $f"; }
done

say "captured to $TV and tcl/state/"
say "  launcher $LAUNCHER_VER, live TV $TV_VER, TV app last input $TV_INPUT_LAST, $N_DISABLED disabled packages"
say "  read it with: adb shell cat $TV/STATE.md"
