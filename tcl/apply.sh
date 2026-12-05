#!/usr/bin/env bash
# TCL Google TV / Android TV pass for dumbtv.
#
# dumbtv's own scripts refuse Android TV, so this drives the same steps by hand:
#   disable (never uninstall) verified ad/telemetry packages, keep a hard exclusion
#   list, back up first, and log every command.
#
# Safety model, following AGENTS.md:
#   - dry run unless --apply
#   - only packages that are BOTH in data/androidtv/packages.txt AND on the TV
#   - never-disable.txt + this script's EXCLUDE list always win
#   - no writes to /system, no factory reset, no uninstall
#
# Written for bash 3.2 (macOS default): no mapfile, no empty-array expansion.
#
# Usage:
#   ./tcl/apply.sh                 # read-only: shows exactly what would change
#   ./tcl/apply.sh --apply         # disable the plan on user 0
#   ./tcl/apply.sh --restore       # re-enable everything this script recorded
#   ADB_SERIAL=192.0.2.10:5555 ./tcl/apply.sh    (192.0.2.0/24 is the documentation range)
set -uo pipefail

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ADB="${ADB:-adb}"
MODE="dry"
case "${1:-}" in
  --apply)   MODE="apply" ;;
  --restore) MODE="restore" ;;
  ""|--dry-run) MODE="dry" ;;
  *) echo "unknown argument: $1" >&2; exit 2 ;;
esac

# Packages that must never be disabled on this TV, on top of data/androidtv/never-disable.txt.
# Each one is here because a documented session lost a feature without it.
EXCLUDE="
com.google.android.katniss
com.google.android.googlequicksearchbox
com.google.android.leanbacklauncher
com.google.android.apps.tv.dreamx
com.google.android.backdrop
com.android.dreams.basic
com.android.dreams.phototable
com.tcl.tv
com.tcl.tvinput
com.tcl.tv.settings
com.tcl.tv.remote
com.tcl.tv.voice
com.tcl.tv.screensaver
com.tcl.screensaver
com.tcl.picture
com.mediatek.wwtv.tvcenter
com.mediatek.tvinput
com.mediatek.tv.service
# Phone remote and phone-app linking. Disabling these is what stopped the phone from
# pairing; ./tcl/link.sh puts them back, and this list keeps a later --apply from
# taking them away.
com.google.android.tv.remote.service
com.tcl.autopair
com.tcl.globalkeyoverlay
com.tcl.magiconnectfree
com.tcl.smartlink.core
com.tcl.tv.tclhome_passive
com.tcl.usercenter
"

LOGDIR="$REPO/tcl/logs"
mkdir -p "$LOGDIR"
LOG="$LOGDIR/$(date +%Y%m%d-%H%M%S)-$MODE.log"
STATE="$LOGDIR/disabled.txt"
# Original values of the settings this script changes, one `global key value` per line,
# so --restore can put them back. Kept in tcl/logs/ like disabled.txt.
SETTINGS_STATE="$LOGDIR/settings-changed.txt"

say() { printf '%s\n' "$*" | tee -a "$LOG"; }
die() { say "STOP: $*"; exit 1; }

# adbs <args...> -- always targets one device once the serial is known.
adbs() { "$ADB" -s "$ADB_SERIAL" "$@" 2>&1; }

# --- 1. connection -----------------------------------------------------------
say "== dumbtv TCL pass: $MODE =="

if [[ -z "${ADB_SERIAL:-}" ]]; then
  printf '$ adb devices\n' | tee -a "$LOG"
  "$ADB" devices | tee -a "$LOG"
  ADB_SERIAL="$("$ADB" devices | awk 'NR>1 && $2=="device" {print $1; exit}')"
  [[ -n "$ADB_SERIAL" ]] || die "no authorized device. Pair first:
  adb pair <ip>:<pairing-port>      # 6-digit code shown on the TV
  adb connect <ip>:<connect-port>
If 'adb devices' shows 'unauthorized', a person must press Allow on the TV."
fi
say "device: $ADB_SERIAL"

MANUF="$(adbs shell getprop ro.product.manufacturer | tr -d '\r')"
SDK="$(adbs shell getprop ro.build.version.sdk | tr -d '\r')"
MODEL="$(adbs shell getprop ro.product.model | tr -d '\r')"
if [[ "$MANUF" == *Amazon* ]]; then
  die "this is Fire OS. Use dumbtv's own ./scripts/all.sh instead of this file."
fi
say "manufacturer=$MANUF sdk=$SDK model=$MODEL"
say "platform: Android TV / Google TV"

# --- 2. current state --------------------------------------------------------
PRESENT="$(adbs shell pm list packages | sed 's/^package://' | tr -d '\r' | sort -u)"
[[ -n "$PRESENT" ]] || die "pm list packages returned nothing"

# --- 3b. Bluetooth speakers stay connected -----------------------------------
# On this TCL build the firmware's RtkDisplayMonitor toggles Bluetooth off by itself
# (APPLICATION_REQUEST) whenever the display layer or video state changes, which drops
# a connected A2DP speaker and leaves it off. Every one of those disables lines up with
# an audio-focus abandon. The TV only treats Bluetooth as a real audio output, and stops
# switching the radio off, when these say so. Settings only: no package is touched.
#
# Verified on a G10 (Android 14) on 2026-12-05: settings were
#   output_bluetooth_speaker=false, bluetooth_audio_only=false
# and the speaker dropped roughly every 30-70 min. After both were set to true the
# route stayed on bt_a2dp.
BT_SETTINGS="
global tcl_app_settings_output_bluetooth_speaker true
global tcl_app_settings_bluetooth_audio_only true
"
say ""
say "== bluetooth speaker =="
if [[ "$MODE" != "dry" ]]; then : > "$SETTINGS_STATE"; fi
printf '%s\n' "$BT_SETTINGS" | sed '/^$/d' | while IFS=' ' read -r ns key want; do
  [[ -z "$key" ]] && continue
  cur="$(adbs shell settings get "$ns" "$key" | tr -d '\r')"
  if [[ "$MODE" == "dry" ]]; then
    printf '  %s %s: %s -> %s\n' "$ns" "$key" "${cur:-null}" "$want"
    continue
  fi
  if [[ "$cur" == "$want" ]]; then
    say "  $key already $want"
    continue
  fi
  # Record what it was, once, so --restore puts the TV back as it was found.
  if [[ -z "$(grep -F " $key " "$SETTINGS_STATE" 2>/dev/null)" ]]; then
    printf '%s %s %s\n' "$ns" "$key" "${cur:-null}" >> "$SETTINGS_STATE"
  fi
  printf '$ adb shell settings put %s %s %s\n' "$ns" "$key" "$want" | tee -a "$LOG"
  adbs shell settings put "$ns" "$key" "$want" | tee -a "$LOG"
  got="$(adbs shell settings get "$ns" "$key" | tr -d '\r')"
  if [[ "$got" == "$want" ]]; then
    say "  $key = $got"
  else
    say "SUSPECT: $key is '$got', wanted '$want' -- stop and report this line"
  fi
done

# --- 3c. the package plan -----------------------------------------------------
# Strip comments and trim edges, but KEEP newlines: collapsing them would merge the
# whole list into one token, which silently defeats the exclusion checks.
clean_list() {
  sed 's/#.*//' "$1" | tr -d '\r' \
    | sed 's/^[[:space:]]*//; s/[[:space:]]*$//' | grep -v '^$'
}
NEVER="$(clean_list "$REPO/data/androidtv/never-disable.txt")"
CANDIDATES="$(clean_list "$REPO/data/androidtv/packages.txt")"
# Device-specific additions, e.g. tcl/candidates.txt for this G10. Optional.
if [[ -f "$REPO/tcl/candidates.txt" ]]; then
  CANDIDATES="$CANDIDATES
$(clean_list "$REPO/tcl/candidates.txt")"
fi
# Feedback and partnersetup appear in both files; dedupe so each is acted on once.
CANDIDATES="$(printf '%s\n' "$CANDIDATES" | awk 'NF && !seen[$0]++')"

is_excluded() {
  local p="$1" x
  for x in $NEVER $EXCLUDE; do [[ "$p" == "$x" ]] && return 0; done
  return 1
}

PLAN=""; KEPT=""; ABSENT=""
for p in $CANDIDATES; do
  if ! printf '%s\n' "$PRESENT" | grep -qxF "$p"; then
    ABSENT="$ABSENT$p
"
  elif is_excluded "$p"; then
    KEPT="$KEPT$p
"
  else
    PLAN="$PLAN$p
"
  fi
done

say ""
say "== plan =="
say "to disable:"
printf '%s' "$PLAN" | sed '/^$/d; s/^/  /' | tee -a "$LOG"
say "kept by exclusion list:"
printf '%s' "$KEPT" | sed '/^$/d; s/^/  /' | tee -a "$LOG"
say "absent on this TV (normal):"
printf '%s' "$ABSENT" | sed '/^$/d; s/^/  /' | tee -a "$LOG"

if [[ -z "$(printf '%s' "$PLAN" | sed '/^$/d')" ]]; then
  say "nothing to do."
fi

if [[ "$MODE" == "dry" ]]; then
  say ""
  say "dry run: nothing changed. Re-run with --apply."
  exit 0
fi

# --- 4. restore --------------------------------------------------------------
if [[ "$MODE" == "restore" ]]; then
  if [[ -f "$SETTINGS_STATE" ]]; then
    while IFS=' ' read -r ns key val; do
      [[ -z "$key" ]] && continue
      say "settings put $ns $key $val"
      adbs shell settings put "$ns" "$key" "$val" | tee -a "$LOG"
    done < "$SETTINGS_STATE"
  fi
  [[ -f "$STATE" ]] || die "no $STATE to restore from"
  while IFS= read -r p; do
    [[ -z "$p" ]] && continue
    say "enabling $p"
    adbs shell pm enable --user 0 "$p" | tee -a "$LOG"
  done < "$STATE"
  say "restore done. Reboot the TV."
  exit 0
fi

# --- 5. backup ---------------------------------------------------------------
BACKUP="$LOGDIR/backup-$(date +%Y%m%d-%H%M%S)"
mkdir -p "$BACKUP"
adbs shell pm list packages -d > "$BACKUP/disabled-before.txt"
adbs shell dumpsys package > "$BACKUP/dumpsys-package.txt"
"$ADB" -s "$ADB_SERIAL" pull /sdcard/Android/media/tv.dumbtv.home/home.conf "$BACKUP/home.conf" >/dev/null 2>&1
say "backup: $BACKUP"

# --- 6. apply, one package at a time ----------------------------------------
: > "$STATE"
for p in $PLAN; do
  [[ -z "$p" ]] && continue
  printf '$ adb shell pm disable-user --user 0 %s\n' "$p" | tee -a "$LOG"
  OUT="$(adbs shell pm disable-user --user 0 "$p")"
  printf '%s\n' "$OUT" | tee -a "$LOG"
  if printf '%s' "$OUT" | grep -qi "disabled-user"; then
    printf '%s\n' "$p" >> "$STATE"
  elif printf '%s' "$OUT" | grep -qi "protected\|not allowed\|SecurityException"; then
    say "PROTECTED: $p (normal; leave it)"
  else
    say "SUSPECT: $p -- stop and report this line, do not work around it"
  fi
done

# --- 8. settle before reboot -------------------------------------------------
say ""
say "waiting 40s so the disabled state is written to disk (low-RAM sets lose it otherwise)"
sleep 40
say "reboot when ready: adb -s $ADB_SERIAL reboot"
say "after reboot confirm: home screen, Inputs row, remote mic, screensaver, your apps"
say "log: $LOG"
