#!/usr/bin/env bash
# Read-only parser for the bound-service section of dumpsys accessibility.
# Android 9 calls it "services"; newer Android calls it "Bound services".
# AOSP prints the service label, not its component, in these sections. Right after the
# APK is updated, Android 9 prints the class name in place of the label until the
# resources load, so that form counts as bound too. Enabled components are
# checked separately by verify.sh. This is a health check, not an identity proof.
# Return 0 = bound, 1 = a recognized empty/other-service section, 2 = unknown.
#
# guard_bound <user> [label]
#   <user>   the user id whose section to read
#   [label]  the service label to look for, default "dumbtv home button"
#
# The label is a parameter because there are two launchers with two labels: the
# published one ("dumbtv home button") and the TCL glass fork ("dumbtv home button
# (glass)"). Hardcoding one meant the fork's own installer could never see its
# service bind, and on a failed check it cleared accessibility — turning a healthy
# guard off.
guard_bound() {
  local label=${2:-dumbtv home button}
  awk -v wanted="$1" -v label="$label" '
    /User state\[/ { user = ""; inside = 0 }
    /attributes:\{id=[0-9]+[,}]/ {
      id = $0
      sub(/^.*attributes:\{id=/, "", id)
      sub(/[,}].*$/, "", id)
      user = id
    }
    user == wanted && /^[[:space:]]*(Bound services|services):[[:space:]]*\{/ {
      inside = 1
      sub(/^[^{]*\{/, "")
    }
    inside {
      # Never accept a similarly named service or a label in Enabled/Binding.
      # Match the exact label followed by the comma AOSP prints, so "(glass)" and
      # any other suffix cannot pass as the installed one.
      if (index($0, "Service[label=" label ",")) found = 1
      if (index($0, "Service[label=tv.dumbtv.home.Guard,")) found = 1
      if (index($0, "Service[label=tv.dumbtv.home.glass.Guard,")) found = 1
      if (index($0, "}")) { seen = 1; inside = 0 }
    }
    END { if (!seen || inside) exit 2; exit (found ? 0 : 1) }
  '
}
