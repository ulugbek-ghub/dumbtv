#!/usr/bin/env bash
# The Android TV and Google TV pass.
#
# dumbtv began on Fire OS, where the package lists in data/fireos/ are Amazon's and can
# be disabled by name. On an Android TV set there is no single vendor to enumerate: a
# Sony ships Google's packages, a Philips adds its own, a Vestel adds others, and the
# names that carry ads differ per brand. This script takes the conservative path:
#
#   - it only disables a package that is BOTH in data/androidtv/packages.txt AND on
#     this TV, so a name from another brand is reported as absent and nothing happens
#   - never-disable.txt wins, and so does a brand list (never-disable-<brand>.txt)
#   - nothing is ever uninstalled, and nothing in /system is written
#   - a package this repo once disabled that the TV now needs is switched back on
#   - every change is recorded, and --restore undoes exactly that
#
# Settings are not applied blind. data/androidtv/settings.txt is empty until a key has
# been checked on a real set; an empty list means this pass leaves settings alone.
#
# Usage:
#   ./scripts/androidtv.sh                 # shows the plan, then asks before changing
#   ./scripts/androidtv.sh --dry-run       # shows the plan and changes nothing
#   ./scripts/androidtv.sh -y              # no question
#   ./scripts/androidtv.sh --restore       # re-enable everything this script disabled
#   ADB_SERIAL=192.0.2.10:5555 ./scripts/androidtv.sh    (192.0.2.0/24 is the docs range)
set -uo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

MODE=apply
for a in "$@"; do
  case $a in
    --restore) MODE=restore ;;
  esac
done
if [[ $MODE == restore ]]; then
  # parse_flags does not know --restore; it is removed here so -y and --dry-run still work.
  rest=()
  for a in "$@"; do [[ $a != --restore ]] && rest+=("$a"); done
  parse_flags "${rest[@]+"${rest[@]}"}"
else
  parse_flags "$@"
fi

need_device
load_conf

ATV="$DATA/androidtv"
RECORD="$REPORT/androidtv-disabled.txt"

# --- 1. is this a TV this pass can work on? ----------------------------------
if is_fireos; then
  die "this is Amazon Fire OS. Use ./scripts/all.sh, which has the exact lists for it
       (Android TV names like com.google.android.tvlauncher do not exist on a Fire TV)."
fi

# A phone with adb would pass every other check, and disabling a system package there is
# a different risk than on a TV that has one job. Require the leanback feature, or one of
# the two TV launchers, or the TV settings app.
features=$(dev 'pm list features' | tr -d '\r')
packages=$(dev 'pm list packages' | tr -d '\r' | sed -n 's/^package://p')
[[ -n $packages ]] || die "device $SERIAL returned no packages — is ADB debugging still on?"

tvish=0
grep -qx 'feature:android.software.leanback' <<<"$features" && tvish=1
for p in com.google.android.tvlauncher com.google.android.apps.tv.launcherx \
         com.android.tv.settings com.google.android.tungsten.setupwraith; do
  grep -qx "$p" <<<"$packages" && tvish=1
done
[[ $tvish == 1 ]] || die "this does not look like an Android TV or Google TV set
       (no leanback feature and no TV launcher). Nothing was changed."

brand=$(dev1 getprop ro.product.brand | tr 'A-Z' 'a-z' | tr -c 'a-z0-9' ' ')
family=$(printf '%s' "${brand%% *}")
[[ -n $family ]] || family=$(dev1 getprop ro.product.manufacturer | tr 'A-Z' 'a-z' | tr -c 'a-z0-9' ' ' | sed 's/ *$//')
[[ -n $family ]] || family=unknown
family=${family// /}

fos() { :; }                       # lib.sh's fire-os data lookup is not used here

cleanup_list() { list_of "$ATV/packages.txt" | awk '{print $1}'; }
never_files() {
  printf '%s\n' "$ATV/never-disable.txt"
  [[ -f "$ATV/never-disable-$family.txt" ]] && printf '%s\n' "$ATV/never-disable-$family.txt"
  return 0
}
# A for-loop over never_files would split the path on the space in a checkout path; the
# while-read keeps each file name whole.
never_list() {
  local f
  while IFS= read -r f; do
    [[ -f $f ]] || continue
    list_of "$f" | awk '{print $1}'
  done < <(never_files)
}
protected_list() { list_of "$ATV/protected.txt" | awk '{print $1}'; }

in_never() {
  printf '%s\n' "$(never_list)" | grep -qx "$1"
}
in_protected() { printf '%s\n' "$(protected_list)" | grep -qx "$1"; }

# Packages this TV needs that are switched off — by an older dumbtv run, or by the set
# itself. Fire OS had the same problem with Prime Video; nothing turned them back on.
needed_off() {
  local off
  off=$(dev 'pm list packages -d' | tr -d '\r' | sed -n 's/^package://p')
  printf '%s\n' "$(never_list)" | grep -xF -f <(printf '%s\n' "$off") || true
}

step "platform"
note "device     $SERIAL, Android $(dev1 getprop ro.build.version.release) (sdk $SDK)"
note "brand      ${family}"
note "lists      ${ATV#$ROOT/}/ (self-checked against this device)"
[[ -f "$ATV/never-disable-$family.txt" ]] && note "brand list ${ATV#$ROOT/}/never-disable-$family.txt" || true

# --- 2. restore ---------------------------------------------------------------
if [[ $MODE == restore ]]; then
  if [[ ! -f $RECORD ]]; then
    note "no record of anything this script disabled: nothing to undo"
    exit 0
  fi
  step "re-enable"
  if [[ $DRY_RUN == 0 ]]; then
    confirm "Re-enable the $(grep -c . "$RECORD") packages ./scripts/androidtv.sh disabled?" ||
      { note "nothing done"; exit 0; }
  fi
  n=0
  while read -r p; do
    [[ -n $p ]] || continue
    present "$p" || { note "$p  absent"; continue; }
    acmd pm enable --user 0 "$p" >/dev/null 2>&1
    n=$((n + 1))
    note "$p  enabled again"
  done < "$RECORD"
  if [[ $DRY_RUN == 0 ]]; then
    mv "$RECORD" "$RECORD.done" 2>/dev/null || rm -f "$RECORD"
    note "restored $n packages; this did not touch settings, the filter or the launcher"
  else
    note "dry-run: nothing was changed"
  fi
  exit 0
fi

# --- 3. packages the set needs, switched off ----------------------------------
step "packages this TV needs"
needed=$(needed_off)
if [[ -z $needed ]]; then
  note "none of them is off"
else
  for p in $needed; do
    if [[ $DRY_RUN == 1 ]]; then note "$p  would be enabled again"
    else acmd pm enable --user 0 "$p" >/dev/null 2>&1; note "$p  enabled again"; fi
  done
fi

# --- 4. the plan --------------------------------------------------------------
plan=()
step "plan"
for p in $(cleanup_list); do
  if in_never "$p"; then note "$p  SKIP (never-disable list)"; continue; fi
  in_protected "$p" && { note "$p  SKIP (protected list)"; continue; }
  keep_pkg "$p" && { note "$p  SKIP (keep list)"; continue; }
  present "$p" || { note "$p  absent"; continue; }
  is_system "$p" || { note "$p  SKIP (not a system app)"; continue; }
  plan+=("$p")
  note "$p  would be disabled"
done
note "${#plan[@]} package(s) to disable on this set"

if [[ ${#plan[@]} == 0 ]]; then
  note "nothing to do: this TV has none of the packages, or all of them are kept"
  exit 0
fi
if [[ $DRY_RUN == 1 ]]; then
  note "dry-run: nothing was changed"
  exit 0
fi
confirm "Disable ${#plan[@]} ad and telemetry package(s) on $SERIAL? Your apps are not touched." ||
  die "cancelled"

# --- 5. apply -----------------------------------------------------------------
mkdir -p "$REPORT"
log="$REPORT/androidtv.txt"
: > "$log"
step "disable"
down=0
for p in "${plan[@]}"; do
  # `pm disable-user` is refused outright for protected packages (a plain "Cannot disable
  # a protected package"). That is a fact about the package, not a failure of this run.
  out=$(dev "pm disable-user --user 0 $p" | tr -d '\r')
  case $out in
    *"new state: disabled"*)
      printf '%s\n' "$p" >> "$RECORD"
      down=$((down + 1)); note "$p  disabled" ;;
    *protected*|*Security\ exception*|*"not allowed"*)
      note "$p  PROTECTED (the vendor refuses; the DNS filter covers what it uploads)" ;;
    *"Unknown package"*|*"not installed"*)
      note "$p  absent" ;;
    *)
      note "$p  SUSPECT: ${out:-no output}"
      printf '%s\n' "$p  SUSPECT: $out" >> "$log" ;;
  esac
  printf '%s %s\n' "$p" "$out" >> "$log"
done

if [[ -f $RECORD ]]; then
  sort -u "$RECORD" -o "$RECORD"
fi

# Settings stay untouched until data/androidtv/settings.txt names a key verified on a real
# set: a wrong key is a no-op at best, and a wrong value on the wrong TV is worse than
# nothing. The Fire OS keys in data/fireos/settings.txt are Amazon-only.
if list_of "$ATV/settings.txt" | grep -q .; then
  step "settings"
  while read -r ns key value; do
    [[ -n $ns && -n $key ]] || continue
    acmd settings put "$ns" "$key" "$value" >/dev/null 2>&1
    note "$ns/$key = $value"
  done < <(list_of "$ATV/settings.txt" | awk '{print $1, $2, $3}')
fi

step "done"
note "$down disabled, recorded in ${RECORD#$ROOT/} (git-ignored)"
note "undo with ./scripts/androidtv.sh --restore"
note "the TV keeps working; reboot it once so the changes settle"
