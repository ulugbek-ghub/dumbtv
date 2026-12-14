#!/usr/bin/env bash
# One command that answers "is this TV still set up?" — instead of four commands and a
# memory of what "good" looks like.
#
#   ./tcl/check.sh
#   ADB_SERIAL=192.0.2.10:5555 ./tcl/check.sh     (192.0.2.0/24 is the documentation range)
#
# It reads and prints; it never writes a setting, a package or a file on the TV. Every line
# is `ok`, `warn` or `FAIL`, and a warning names the one command that fixes it.
#
# Exit 0 when nothing failed, 1 when something did. Warnings do not fail the run: a newer
# source than the installed build, or a screen override that is deliberate, is not a fault.
set -uo pipefail

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ADB="${ADB:-adb}"
PKG=tv.dumbtv.home.glass
DUP=tv.dumbtv.home
TVPKG=com.tcl.tv
MEDIA="/sdcard/Android/media/$PKG"
LOCAL="$REPO/tcl/state"
FAILS=0
WARNS=0

die() { printf 'STOP: %s\n' "$*" >&2; exit 2; }
row() {  # row <ok|warn|FAIL> <what> <detail>
  case "$1" in
    FAIL) FAILS=$((FAILS + 1)) ;;
    warn) WARNS=$((WARNS + 1)) ;;
  esac
  printf '%-4s  %-38s %s\n' "$1" "$2" "$3"
}

# --- connection --------------------------------------------------------------
command -v "$ADB" >/dev/null || die "adb not found in PATH"
"$ADB" start-server >/dev/null 2>&1
if [[ -z "${ADB_SERIAL:-}" ]]; then
  ADB_SERIAL="$("$ADB" devices | awk 'NR>1 && $2=="device" {print $1; exit}')"
  [[ -n "$ADB_SERIAL" ]] || die "no authorized device:
  adb connect <tv-ip>:5555
If 'adb devices' shows 'unauthorized', a person presses Allow on the TV."
fi
dev() { "$ADB" -s "$ADB_SERIAL" shell "$@" 2>&1 | tr -d '\r'; }
[[ -n "$(dev getprop ro.build.version.sdk)" ]] || die "device $ADB_SERIAL is not answering"
if [[ "$(dev getprop ro.product.manufacturer)" == *Amazon* ]]; then
  die "this is a Fire TV. Its own check is ./scripts/verify.sh."
fi

MODEL="$(dev getprop ro.product.model)"
SDK="$(dev getprop ro.build.version.sdk)"
INSTALLED="$(dev dumpsys package "$PKG" | sed -n 's/^ *versionName=//p' | head -1)"
SOURCE="$(sed -n 's/^VERSION_NAME=//p' "$REPO/tcl/glass/version.env" 2>/dev/null | head -1)"
printf 'dumbtv home on %s  ·  installed %s  ·  source %s  ·  SDK %s\n\n' \
  "${MODEL:-this TV}" "${INSTALLED:-not installed}" "${SOURCE:-?}" "$SDK"

# --- 1. is it running, and is HOME pointing at it ----------------------------
FRONT="$(dev dumpsys activity activities | sed -n 's/.*mResumedActivity.*u0 \(.*\)}.*/\1/p' | head -1)"
if [[ "$FRONT" == "$PKG/"* ]]; then
  row ok "the home screen is running" "$FRONT"
elif [[ -n "$(dev pidof "$PKG")" ]]; then
  row ok "the home screen is running" "in the background (pid $(dev pidof "$PKG"))"
else
  row warn "the home screen is not running" "open it once: adb shell am start -n $PKG/.Home"
fi

GUARD="$PKG/$PKG.Guard"
SERVICES="$(dev settings get secure enabled_accessibility_services)"
case ":$SERVICES:" in
  *":$GUARD:"*)
    row ok "HOME opens dumbtv home" "the Guard service is bound" ;;
  *"tv.dumbtv.home/.Guard"*)
    row FAIL "HOME opens the wrong dumbtv" "the plain launcher took it over; run ./tcl/glass/install.sh" ;;
  *)
    row FAIL "HOME is not taken over" "no Guard in enabled_accessibility_services; run ./tcl/glass/install.sh" ;;
esac

# --- 2. can it repair itself without anyone visiting ------------------------
if dev dumpsys package "$PKG" | grep -q 'WRITE_SECURE_SETTINGS: granted=true'; then
  row ok "it may repair its own HOME setting" "WRITE_SECURE_SETTINGS granted"
else
  row FAIL "it cannot repair HOME by itself" "the grant is missing; run ./tcl/glass/install.sh"
fi

# The alarm is identified by its tag, which `dumpsys alarm` prints as
# `tag=*alarm*:tv.dumbtv.home.glass.CHECK`. The plain launcher's CHECK_FILTER is a
# different alarm and must not match, so the whole package-qualified name is searched.
# Anchored at the end of the line: an unanchored search for "...glass.CHECK" also matches
# "...glass.CHECK_FILTER", which is a different alarm.
ALARM_LINE="$(dev dumpsys alarm | grep -E "tag=.*:${PKG//./\\.}\\.CHECK$" | head -1)"
if [[ -n "$ALARM_LINE" ]]; then
  INTERVAL="$(dev dumpsys alarm | grep -A 1 -E "tag=.*:${PKG//./\\.}\\.CHECK$" \
    | sed -n 's/.*repeatInterval=\([0-9]*\).*/\1/p' | head -1)"
  if [[ "$INTERVAL" == 21600000 ]]; then
    row ok "the six-hour self-check is armed" "repeatInterval=6h, inexact, no wake-up"
  else
    row warn "the self-check alarm is armed at the wrong interval" "repeatInterval=${INTERVAL:-unknown}, expected 21600000"
  fi
else
  row warn "the six-hour self-check is not armed" "it arms on the next start of the home screen"
fi

DUPSTATE="$(dev dumpsys package "$DUP" | sed -n 's/.*User 0:.*enabled=\([0-9]*\).*/\1/p' | head -1)"
# `pm list packages <name>` matches substrings, so the line is compared whole: the glass
# package contains the plain one as a prefix, and a count would never be zero.
if ! dev pm list packages "$DUP" | grep -qx "package:$DUP"; then
  row ok "the old launcher is not installed" "nothing else can take HOME"
elif dev pm list packages -d | grep -qx "package:$DUP"; then
  # `pm disable-user` records DISABLED_USER (enabled=3), not DISABLED (2). Both mean off;
  # only DEFAULT (0) and ENABLED (1) mean it can still claim HOME. The disabled list is
  # what a person would check, so it decides.
  row ok "the old launcher is switched off" "$DUP is in pm list packages -d (enabled=$DUPSTATE)"
elif [[ "$DUPSTATE" == 2 || "$DUPSTATE" == 3 ]]; then
  row ok "the old launcher is switched off" "$DUP enabled=$DUPSTATE, not in the -d list"
else
  row FAIL "the old launcher is still enabled" "run ./tcl/glass/install.sh (it switches it off)"
fi

# --- 3. the settings the TV runs, against the copy in this repo -------------
if [[ ! -f "$LOCAL/home.conf" ]]; then
  row warn "no saved settings to compare" "run ./tcl/state.sh once to save them"
else
  tmp="$(mktemp "${TMPDIR:-/tmp}/dumbtv-check.XXXXXX")"
  dev "cat $MEDIA/home.conf" > "$tmp"
  if [[ ! -s "$tmp" ]]; then
    # The app heals a missing file from home.conf.good; an empty read here means the
    # folder or the app is gone, which is a different problem from a changed setting.
    row FAIL "the TV has no readable home.conf" "reinstall with ./tcl/glass/install.sh"
  elif diff="$(python3 "$REPO/tcl/glass/confdiff.py" "$LOCAL/home.conf" "$tmp" 2>&1)"; then
    if printf '%s\n' "$diff" | grep -q 'agree on every setting'; then
      row ok "the settings match tcl/state/home.conf" "every key agrees; see ./tcl/state.sh --diff"
    else
      first="$(printf '%s\n' "$diff" | head -1)"
      row warn "the TV's settings differ from the repo" "$first  ·  ./tcl/state.sh --diff"
    fi
  else
    row warn "the settings could not be compared" "run ./tcl/state.sh --diff"
  fi
  rm -f "$tmp"
fi

# --- 4. what would explain "it just went black" -----------------------------
CRASH="$(dev "cat $MEDIA/crash.txt 2>/dev/null")"
if [[ -z "$CRASH" ]]; then
  row ok "no crash has been recorded" "$MEDIA/crash.txt is empty or absent"
else
  WHEN="$(printf '%s\n' "$CRASH" | sed -n 's/^=== \(.*\)  v.*/\1/p' | head -1)"
  WHAT="$(printf '%s\n' "$CRASH" | sed -n '2p' | cut -c1-70)"
  row warn "the home screen crashed" "${WHEN:-unknown time}: $WHAT  ·  adb shell cat $MEDIA/crash.txt"
fi

# --- 5. the TV itself --------------------------------------------------------
if dev pm list packages "$TVPKG" | grep -qx "package:$TVPKG"; then
  row ok "the live TV app is installed" "$TVPKG $(dev dumpsys package "$TVPKG" | sed -n 's/^ *versionName=//p' | head -1)"
else
  row FAIL "the live TV app is missing" "the TV button and the DTV tuner need $TVPKG"
fi

PHYSICAL="$(dev wm size | sed -n 's/^Physical size: //p')"
OVERRIDE="$(dev wm size | sed -n 's/^Override size: //p')"
if [[ -n "$OVERRIDE" ]]; then
  row ok "the screen override is in place" "$OVERRIDE on a ${PHYSICAL:-?} panel — deliberate, do not clear"
else
  row warn "no screen override" "the panel runs at ${PHYSICAL:-?}; tiles may be small"
fi

echo
if [[ $FAILS -gt 0 ]]; then
  printf '%d failed, %d warned. The fix is named on each failed line.\n' "$FAILS" "$WARNS"
  exit 1
fi
if [[ $WARNS -gt 0 ]]; then
  printf 'all checks passed, %d warning(s) — none of them stops the TV working.\n' "$WARNS"
  exit 0
fi
printf 'all checks passed.\n'
