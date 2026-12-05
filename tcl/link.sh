#!/usr/bin/env bash
# Gives the TCL Home phone app its way back to this TV.
#
# The first TCL session disabled, by hand, the TCL packages behind phone pairing:
# the phone-to-TV mirroring app and the smart-link/home service the TCL Home app
# discovers and pairs with. dumbtv home does not need them, so nothing broke on the
# TV, but the phone app can no longer see or connect to it.
#
# Google's Android TV phone remote is a second path: it pairs over mDNS and TLS
# with com.google.android.tv.remote.service, which some households disabled by
# hand even though dumbtv's list protects it. TCL's own remote-key and pairing
# services are included too; they are what the physical remote and TCL Home use
# before any app is involved.
#
# This re-enables those packages and nothing else. It only touches a package that
# is actually installed and currently disabled, so it is safe to run again, and
# every line is printed. ./tcl/apply.sh no longer disables them: they are in its
# EXCLUDE list. No reboot and no app switch is needed.
#
#   ./tcl/link.sh                        # read-only: what would come back
#   ./tcl/link.sh --apply                # enable them on user 0
#   ADB_SERIAL=192.0.2.20:5555 ./tcl/link.sh --apply   (192.0.2.0/24 is the documentation range)
set -uo pipefail

ADB="${ADB:-adb}"
MODE="dry"
case "${1:-}" in
  --apply)       MODE="apply" ;;
  ""|--dry-run)  MODE="dry" ;;
  *) echo "unknown argument: $1" >&2; exit 2 ;;
esac

# Each one is here because a phone app or the remote uses it to find, pair with or
# key the TV.
PKGS="
com.google.android.tv.remote.service
com.tcl.autopair
com.tcl.globalkeyoverlay
com.tcl.magiconnectfree
com.tcl.smartlink.core
com.tcl.tv.tclhome_passive
com.tcl.usercenter
"

if [[ -z "${ADB_SERIAL:-}" ]]; then
  ADB_SERIAL="$("$ADB" devices | awk 'NR>1 && $2=="device" {print $1; exit}')"
fi
if [[ -z "${ADB_SERIAL:-}" ]]; then
  echo "STOP: no authorized device." >&2
  echo "  adb connect <tv-ip>:5555, then press Allow (with Always allow) on the TV." >&2
  exit 1
fi

sh_() { "$ADB" -s "$ADB_SERIAL" shell "$@" 2>&1 | tr -d '\r'; }

MANUF="$(sh_ getprop ro.product.manufacturer)"
if [[ "$MANUF" == *Amazon* ]]; then
  echo "STOP: this is Fire OS ($MANUF). tcl/link.sh is for the TCL Google TV only." >&2
  exit 1
fi

PRESENT="$(sh_ pm list packages | sed 's/^package://' | sort -u)"
DISABLED="$(sh_ pm list packages -d | sed 's/^package://' | sort -u)"
[[ -n "$PRESENT" ]] || { echo "STOP: pm list packages returned nothing." >&2; exit 1; }

echo "== TCL Home phone linking: $MODE =="
echo "device: $ADB_SERIAL ($MANUF)"
echo

TODO=0
for pkg in $PKGS; do
  if ! printf '%s\n' "$PRESENT" | grep -qxF "$pkg"; then
    echo "absent    $pkg  (not installed on this TV)"
    continue
  fi
  if ! printf '%s\n' "$DISABLED" | grep -qxF "$pkg"; then
    echo "on        $pkg  (already enabled)"
    continue
  fi
  if [[ "$MODE" == dry ]]; then
    echo "would enable  $pkg"
    TODO=$((TODO + 1))
    continue
  fi
  OUT="$(sh_ pm enable --user 0 "$pkg")"
  if printf '%s' "$OUT" | grep -qi "new state: enabled"; then
    echo "enabled   $pkg"
    TODO=$((TODO + 1))
  else
    echo "FAILED    $pkg: $OUT"
  fi
done

echo
if [[ "$MODE" == dry ]]; then
  echo "dry run: nothing changed. Re-run with --apply."
  exit 0
fi

if [[ "$TODO" -eq 0 ]]; then
  echo "nothing to change: the linking packages were already enabled."
else
  echo "enabled $TODO package(s)."
fi
echo
echo "No reboot is needed: reopen TCL Home (or the Google TV remote) and let it"
echo "scan again. Nothing on the TV is restarted, so a running stream keeps playing."
echo "If the phone still cannot see the TV:"
echo "  - keep the phone and the TV on the same Wi-Fi network (guest networks and"
echo "    client isolation block mDNS discovery)"
echo "  - for Google's phone remote, confirm the TV advertises"
echo "    _androidtvremote2._tcp on port 6466 and pairs on 6467; the app does not"
echo "    use ADB port 5555"
echo "  - check that com.google.android.tv.remote.service is enabled on the TV"
echo "  - if it is still stuck, send the output of"
echo "      adb -s $ADB_SERIAL logcat -d | grep -iE 'magiconnect|smartlink|tclhome|remote.service'"
