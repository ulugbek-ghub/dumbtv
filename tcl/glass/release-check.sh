#!/usr/bin/env bash
# Checks that the glass launcher's version fields agree with the APK on disk.
#
# The glass build is NOT the main launcher's release: it is a separate package
# (tv.dumbtv.home.glass), signed with tcl/glass/release.keystore, and it is never
# downloaded. tcl/glass/install.sh always builds it from the checked-out source. So
# there is no GitHub release to look up and no published digest to compare against:
# a rebuilt APK's signature changes on every build, and only its version fields are
# stable enough to check.
#
#   ./tcl/glass/release-check.sh            version.env + the built APK, if present
#   ./tcl/glass/release-check.sh --manifest version.env only (used by CI)
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

mode=${1:-all}
case $mode in
  all|--manifest) ;;
  *) echo "usage: $0 [--manifest]" >&2; exit 2 ;;
esac

fail=0
ok()  { printf '  ok    %s\n' "$*"; }
bad() { printf '  FAIL  %s\n' "$*"; fail=1; }

[[ -f version.env ]] || { echo "error: tcl/glass/version.env missing" >&2; exit 1; }
# shellcheck disable=SC1091
source version.env
echo "version $VERSION"

# 1.5.1 is a real release of this fork; accepting only <major>.<minor> rejected it.
[[ $VERSION =~ ^[0-9]+\.[0-9]+(\.[0-9]+)?$ ]] || bad "VERSION '$VERSION' is not <major>.<minor>[.<patch>]"
[[ $VERSION_NAME == "$VERSION" ]] || bad "VERSION_NAME '$VERSION_NAME' is not VERSION '$VERSION'"
[[ $VERSION_CODE =~ ^[0-9]+$ ]] || bad "VERSION_CODE '$VERSION_CODE' is not a number"
grep -q 'version.env' install.sh || bad "install.sh does not source version.env"
grep -q 'version.env' build.sh   || bad "build.sh does not source version.env"

if [[ $mode == --manifest ]]; then
  [[ $fail == 0 ]] && echo "manifest consistent"
  exit $fail
fi

# --- the built APK ----------------------------------------------------------
# Both fields reach the APK through build.sh's aapt2 link, so reading them back from
# the APK is what proves the build used this version.env and not a stale one.
APK=build/dumbtv-home.apk
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [[ -z $SDK ]]; then
  for d in /opt/homebrew/share/android-commandlinetools "$HOME/Library/Android/sdk"; do
    if [[ -d $d/build-tools ]]; then SDK=$d; break; fi
  done
fi
if [[ ! -f $APK ]]; then
  echo "  note  $APK not built, skipping (run ./build.sh)"
else
  BT=$(find "$SDK/build-tools" -mindepth 1 -maxdepth 1 \
        -type d 2>/dev/null | sort -V | tail -1 || true)
  AAPT=${BT:+$BT/aapt2}
  [[ -n $AAPT && -x $AAPT ]] || { echo "  note  no aapt2 found, skipping the APK checks"; AAPT=; }
  if [[ -n $AAPT ]]; then
    dump=$("$AAPT" dump badging "$APK" 2>/dev/null || true)
    pkg=$(printf '%s\n' "$dump" | sed -nE "s/^package: name='([^']+)'.*/\1/p")
    code=$(printf '%s\n' "$dump" | sed -nE "s/^package:.* versionCode='([^']+)'.*/\1/p")
    name=$(printf '%s\n' "$dump" | sed -nE "s/^package:.* versionName='([^']+)'.*/\1/p")
    [[ $pkg == tv.dumbtv.home.glass ]] \
      && ok "$APK is $pkg" \
      || bad "$APK is '${pkg:-unreadable}', expected tv.dumbtv.home.glass"
    [[ $code == "$VERSION_CODE" ]] \
      && ok "versionCode $code" \
      || bad "versionCode '${code:-?}', version.env says $VERSION_CODE — rebuild"
    [[ $name == "$VERSION_NAME" ]] \
      && ok "versionName $name" \
      || bad "versionName '${name:-?}', version.env says $VERSION_NAME — rebuild"
  fi
fi

if [[ $fail == 0 ]]; then
  echo "release consistent"
else
  echo
  echo "fix: edit tcl/glass/version.env (VERSION, VERSION_NAME and VERSION_CODE together),"
  echo "     then ./tcl/glass/build.sh. The installer builds from source, so there is no"
  echo "     uploaded APK to update."
fi
exit $fail
