#!/usr/bin/env bash
# Installs the TCL/glass dumbtv home on the TV and gives it the HOME button.
#   ./tcl/glass/install.sh            build from source, install, take over HOME
#   ./tcl/glass/install.sh --build    same as the default (kept for compatibility)
#   ./tcl/glass/install.sh --undo     hand HOME back to the stock launcher
# Pick the device with ADB_SERIAL when more than one is connected.
#
# The published release is the canonical tv.dumbtv.home APK, not this
# tv.dumbtv.home.glass package, so this installer always builds the glass APK from
# the checked-out source with tcl/glass/release.keystore.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

# shellcheck disable=SC1091
source version.env

PKG=tv.dumbtv.home.glass
GUARD=$PKG/$PKG.Guard
# Must match res/values/strings.xml guard_label: dumpsys names a service by its label,
# and scripts/accessibility.sh matches on it. The "(glass)" keeps it apart from the
# published launcher, so a TV with both installed names one service.
GUARD_LABEL='dumbtv home button (glass)'
OLD_GUARD=com.spocky.projengmenu/com.spocky.projengmenu.services.ProjectivyAccessibilityService
# The published launcher (launcher/, package tv.dumbtv.home) carries a Guard of its own. When
# both are installed, whichever installer ran last wins at HOME, and the plain one has no TV
# tile and no TV button — it looks like dumbtv home has lost every fix. It is stripped here so
# re-running this installer always puts the glass one back in front.
PLAIN_GUARD=tv.dumbtv.home/.Guard
ADB=${ADB:-adb}

adb_() { "$ADB" ${ADB_SERIAL:+-s "$ADB_SERIAL"} "$@"; }
sh_() { adb_ shell "$@" </dev/null; }
installed() { sh_ pm path "$1" 2>/dev/null | grep -q '^package:'; }
# shellcheck disable=SC1091
source ../../scripts/home.sh

mode=build
case ${1:-} in
  ""|--build) mode=build ;;
  --undo) mode=undo ;;
  *) echo "usage: $0 [--build | --undo]" >&2; exit 2 ;;
esac

command -v "$ADB" >/dev/null || { echo "error: adb not found — install Android platform-tools" >&2; exit 1; }
state=$(adb_ get-state 2>/dev/null || true)
[[ $state == device ]] || { echo "error: no TV connected (adb connect <tv-ip>:5555; set ADB_SERIAL if several)" >&2; exit 1; }

dev_sdk=$(sh_ getprop ro.build.version.sdk | tr -d '\r')
case $dev_sdk in ''|*[!0-9]*) dev_sdk=28 ;; esac

# TclAppBoot is TCL firmware. Do not apply its app-ops to another vendor's TV.
manufacturer=$(sh_ getprop ro.product.manufacturer | tr -d '\r')
tcl=0
case $(printf '%s' "$manufacturer" | tr '[:upper:]' '[:lower:]') in
  *tcl*) tcl=1 ;;
esac

# Fire OS 6's `settings` command silently drops writes to enabled_accessibility_services
# (exit code 0, value unchanged); the settings content provider still takes them.
put_secure() {
  local got
  sh_ settings put secure "$1" "${2:-\"\"}"
  got=$(sh_ settings get secure "$1" | tr -d '\r')
  [[ $got == "$2" || ( -z $2 && $got == null ) ]] && return 0
  sh_ content insert --uri content://settings/secure --bind "name:s:$1" --bind "value:s:$2"
}

# Puts $1 (or nothing) in place of any launcher's service, keeping every other service.
set_guard() {
  local cur
  orig=$(sh_ settings get secure enabled_accessibility_services | tr -d '\r')
  [[ $orig == null ]] && orig=
  cur=$(printf '%s' "$orig" | tr ':' '\n' | { grep -vxF -e "$GUARD" -e "$PKG/.Guard" -e "$OLD_GUARD" -e "$PLAIN_GUARD" -e '' || true; } | paste -sd: -)
  if [[ -n ${1:-} ]]; then cur=${cur:+$cur:}$1; fi
  # Clearing first makes the accessibility manager rebind a service whose process died. The
  # other services live only in $orig meanwhile: if this is cut short, the trap puts them back.
  trap 'put_secure enabled_accessibility_services "$orig" || true' EXIT
  trap 'exit 130' INT TERM
  put_secure enabled_accessibility_services ""
  sleep 1
  if [[ -n $cur ]]; then
    put_secure enabled_accessibility_services "$cur"
    put_secure accessibility_enabled 1
  else
    put_secure accessibility_enabled 0
  fi
  trap - EXIT INT TERM
}

# TCL's TclAppBoot refuses to bind an accessibility service until the app has the
# AUTO_START app-op. Android 11+ also refuses the Guard's alarm launch unless the app
# is exempt (SYSTEM_ALERT_WINDOW). AppOps writes are batched for up to 30 minutes, so
# flush them: a reboot before the batch is written loses the grants.
grant_appop() {
  local op=$1 got
  got=$(sh_ appops get "$PKG" "$op" 2>/dev/null | tr -d '\r') || true
  if [[ $got == *": allow"* ]]; then
    printf 'appops: %-22s allow (already)\n' "$op"
    return 0
  fi
  sh_ appops set "$PKG" "$op" allow >/dev/null || {
    echo "error: could not grant $op to $PKG" >&2
    exit 1
  }
  got=$(sh_ appops get "$PKG" "$op" 2>/dev/null | tr -d '\r') || true
  [[ $got == *": allow"* ]] || {
    echo "error: $op is not allow after setting it (${got:-no value})" >&2
    exit 1
  }
  printf 'appops: %-22s allow\n' "$op"
}

flush_appops() {
  local out
  out=$(sh_ appops write-settings 2>&1) || {
    echo "error: appops write-settings failed: ${out:-no reason given}" >&2
    exit 1
  }
  case $out in
    *ritten*) printf 'appops: %s\n' "$out" ;;
    *) echo "error: appops write-settings did not confirm the write: ${out:-no output}" >&2
       exit 1 ;;
  esac
}

# HOME is held by enabled_accessibility_services, and `am force-stop $PKG` (or a force stop
# from Settings) clears that setting to null on this firmware. The Guard is then gone and the
# TV falls back to Google's launcher for good, because the app that would put it back is
# stopped. BootReceiver re-writes the setting on boot, on an update and when the home screen
# starts; the write needs WRITE_SECURE_SETTINGS, which is a development permission `pm grant`
# can give a sideloaded app. A TV or build that refuses it loses nothing: the installer still
# sets the Guard, and this line says what to do after a force stop.
grant_write_secure() {
  local perm=android.permission.WRITE_SECURE_SETTINGS got
  sh_ pm grant "$PKG" "$perm" >/dev/null 2>&1 || true
  got=$(sh_ dumpsys package "$PKG" | tr -d '\r' | grep -c "$perm: granted=true" || true)
  if [[ ${got:-0} -gt 0 ]]; then
    printf 'permission: %s granted (HOME repairs itself after a force stop)\n' WRITE_SECURE_SETTINGS
  else
    echo "note: WRITE_SECURE_SETTINGS not granted; if HOME ever goes back to the stock launcher,"
    echo "      run this installer again — it re-arms it."
  fi
}

if [[ $mode == undo ]]; then
  # force-stop also keeps the Fire OS 6 Keeper from restarting at the next boot.
  sh_ am force-stop $PKG >/dev/null 2>&1 || true
  sh_ appops set $PKG GET_USAGE_STATS default >/dev/null 2>&1 || true
  sh_ pm revoke $PKG android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1 || true
  if [[ $tcl == 1 ]]; then
    sh_ appops set $PKG AUTO_START default >/dev/null 2>&1 || true
    sh_ appops set $PKG SYSTEM_ALERT_WINDOW default >/dev/null 2>&1 || true
    sh_ appops write-settings >/dev/null 2>&1 \
      || echo "note: could not flush the AppOps resets; they will not survive a reboot" >&2
  fi
  set_futurity off
  set_guard ""
  sh_ dumpsys deviceidle whitelist -$PKG >/dev/null 2>&1 || true
  if installed com.google.android.apps.tv.launcherx; then
    sh_ cmd package set-home-activity com.google.android.apps.tv.launcherx/.home.HomeActivity >/dev/null 2>&1 || true
  fi
  sh_ am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1 || true
  echo "HOME handed back to the stock launcher (dumbtv home stays installed: adb uninstall $PKG)"
  exit 0
fi

build_apk() {
  echo "building dumbtv home $VERSION from source"
  ./build.sh || { echo "error: build failed; fix the build before installing" >&2; exit 1; }
  APK=build/dumbtv-home.apk
}

# adb ends its output with a blank line, so take the line that carries the result
# while keeping the full output for the failure message.
install_apk() {
  out=$(adb_ install -r "$APK" 2>&1) || true
  result=$(printf '%s\n' "$out" | grep -m1 -E 'Success|Failure|failed' || true)
}

build_apk
install_apk
case $result in
  *Success*) ;;
  *INSTALL_FAILED_UPDATE_INCOMPATIBLE*)
    echo "error: the installed dumbtv home was signed with a different key." >&2
    echo "  this installer signs with tcl/glass/release.keystore, so an APK built with" >&2
    echo "  another key cannot be updated in place. Replacing it means uninstalling it" >&2
    echo "  (adb uninstall $PKG), which deletes its settings." >&2
    exit 1 ;;
  *) echo "error: adb install failed: $(printf '%s\n' "$out" | tail -1)" >&2; exit 1 ;;
esac
echo "installed $PKG"

sh_ dumpsys deviceidle whitelist +$PKG >/dev/null \
  || echo "note: could not whitelist $PKG from battery optimization" >&2

# Fire OS 6.7 refuses third-party accessibility services (A11yAuthorizer), so the Guard
# cannot bind there. Keeper watches Amazon's home through UsageStats and calls
# moveTaskToFront instead, which is not subject to the 5 s app-switch delay.
if [[ $dev_sdk -lt 28 ]]; then
  set_guard ""
  sh_ appops set $PKG GET_USAGE_STATS allow
  start_home $PKG/.Home
  sleep 3
  if ! grep -q 'isForeground=true' <<<"$(sh_ dumpsys activity services $PKG 2>/dev/null)"; then
    echo "error: the Fire OS 6 home keeper did not start ($PKG/.Keeper)" >&2
    exit 1
  fi
  # Right after the start nothing may be resumed yet, and a single empty read stopped
  # the whole pass on a TV where the home screen was fine.
  for _ in 1 2 3 4 5 6 7 8 9 10; do
    front=$(sh_ dumpsys activity activities | grep -m1 'ResumedActivity: ' || true)
    [[ $front == *"$PKG"* ]] && break
    sleep 1
  done
  if [[ -z $front ]]; then
    echo "note: could not read which app is in front; ./scripts/verify.sh checks the Keeper"
  elif [[ $front != *"$PKG"* ]]; then
    echo "error: dumbtv home is installed but not in front ($front)" >&2
    exit 1
  fi
  echo "home: dumbtv (Keeper, no accessibility; sdk $dev_sdk)"
  exit 0
fi

sh_ cmd package set-home-activity $PKG/.Home >/dev/null 2>&1 || true
grant_write_secure

# The published launcher (launcher/, package tv.dumbtv.home) is a different home screen with
# no TV tile and no TV button. Installed next to this one it can take HOME over, and then
# "the fixes are gone". It stays installed as a rollback but is switched off, so it cannot.
if [[ $PKG != tv.dumbtv.home ]] && installed tv.dumbtv.home; then
  # enabled=0 is the default (on); 2, 3 and 4 are the disabled states.
  dupstate=$(sh_ dumpsys package tv.dumbtv.home | tr -d '\r' | sed -n 's/.*User 0:.*enabled=\([0-9]*\).*/\1/p' | head -1)
  if [[ ${dupstate:-0} == 0 ]] && sh_ pm disable-user --user 0 tv.dumbtv.home >/dev/null 2>&1; then
    echo "duplicate: tv.dumbtv.home switched off (it would take HOME; undo with: adb shell pm enable --user 0 tv.dumbtv.home)"
  fi
fi

if [[ $tcl == 1 ]]; then
  # A freshly installed package is stopped; Android will not bind a stopped app's
  # accessibility service. Start it once, then grant the app-ops TclAppBoot and the
  # alarm-based Guard launch need.
  start_home $PKG/.Home
  grant_appop AUTO_START
  grant_appop SYSTEM_ALERT_WINDOW
  flush_appops
else
  echo "note: $manufacturer is not TCL; skipping the TCL AUTO_START/SYSTEM_ALERT_WINDOW grants" >&2
fi

set_futurity on
if [[ $tcl == 1 ]]; then
  futurity=$(if [[ $dev_sdk -ge 31 ]]; then config_futurity get; else constants_futurity get; fi)
  [[ $futurity == 0 ]] || {
    echo "error: alarm min_futurity is '${futurity:-unset}', expected 0; HOME would be blocked or delayed" >&2
    exit 1
  }
  printf 'alarm: min_futurity=0\n'
fi

set_guard $GUARD
sleep 2
# The setting alone proves nothing: the TV decides whether the service is bound. Fire OS
# 6.7's A11yAuthorizer refuses services from packages Amazon does not trust; TCL's
# TclAppBoot refuses a service without AUTO_START. The dump names the service by its
# label, not its package, so match the label inside the current user's bound-services
# section (same parser verify.sh uses). Right after a fresh install a Fire TV Cube took
# about 8 s to bind it.
source ../../scripts/accessibility.sh
user=$(sh_ am get-current-user | tr -d '\r')
bound=0
for _ in $(seq 1 15); do
  if sh_ dumpsys accessibility | guard_bound "${user:-0}" "$GUARD_LABEL"; then bound=1; break; fi
  sleep 1
done
if [[ $bound == 0 ]]; then
  echo "error: the TV did not bind the HOME guard ($GUARD)." >&2
  denied=$(sh_ logcat -d -b all | grep A11yAuthorizer | grep -c "$PKG" || true)
  if [[ ${denied:-0} -gt 0 ]]; then
    echo "  this build only runs accessibility services Amazon trusts (FireOSFwk A11yAuthorizer)," >&2
    echo "  so HOME cannot be taken over here. dumbtv home stays installed as a normal app;" >&2
    echo "  remove it with: adb uninstall $PKG" >&2
  fi
  tcl_denied=$(sh_ logcat -d -b all | grep -c "TclAppBoot.*$PKG" || true)
  if [[ ${tcl_denied:-0} -gt 0 ]]; then
    echo "  TCL's TclAppBoot refused the service; check that AUTO_START is allow for $PKG." >&2
  fi
  set_futurity off
  set_guard ""
  exit 1
fi
if [[ $tcl != 1 ]]; then
  start_home $PKG/.Home
fi
if installed com.spocky.projengmenu; then
  echo "note: Projectivy is still installed but no longer used — adb uninstall com.spocky.projengmenu"
fi

sleep 2
printf 'accessibility: %s\n' "$(sh_ settings get secure enabled_accessibility_services)"
printf 'front window:  %s\n' "$(sh_ dumpsys window | grep -m1 mCurrentFocus | sed 's/.* u0 //; s/}$//')"
