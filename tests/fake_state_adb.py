#!/usr/bin/env python3
"""A pretend Android TV for tcl/state.sh: answers the handful of adb commands that script
runs, backed by a folder that stands in for /sdcard, and logs every command.

Only what state.sh needs — getprop, wm, settings, dumpsys package, pm list, cat/ls/cp/rm,
am start and push. Anything else is answered with an empty success, which is what a real
adb does for a command whose output nobody reads.

FAKE_TV_ROOT is the fake /sdcard, FAKE_TV_LOG the command log.
"""
import json
import os
import shutil
import sys
from pathlib import Path

ROOT = Path(os.environ["FAKE_TV_ROOT"])
LOG = Path(os.environ["FAKE_TV_LOG"])
PKG = "tv.dumbtv.home.glass"
MEDIA = f"/sdcard/Android/media/{PKG}"

# Optional overrides, so a test can present a TV that is not healthy: what is in the
# accessibility list, whether the secure-settings grant exists, whether the alarm is armed,
# whether the duplicate launcher is enabled, and what is in crash.txt.
STATE = json.loads(Path(os.environ["FAKE_TV_STATE"]).read_text()) \
    if os.environ.get("FAKE_TV_STATE") else {}

PROPS = {
    "ro.product.manufacturer": "TCL",
    "ro.product.model": "Smart TV Pro",
    "ro.product.device": "TCL_G10",
    "ro.build.version.sdk": "34",
    "ro.build.id": "UTTG.230901.001",
    "sys.scan.state": "idle",
}
SECURE = {
    "enabled_accessibility_services": STATE.get(
        "services", f"{PKG}/{PKG}.Guard"),
    "tcl_sys_tv_input_current_device_id": "21",
    "tcl_sys_tv_input_last_device_id": "2",
}
VERSIONS = {PKG: "1.7.0", "com.tcl.tv": "8.2.1"}
TIMEOUT = "timeout: failed to run command"


def note(line):
    with LOG.open("a") as fh:
        fh.write(line + "\n")


def path_of(device_path):
    # ROOT stands in for /sdcard, so that prefix is the mount, not a folder inside it.
    for prefix in ("/sdcard/", "/sdcard"):
        if device_path.startswith(prefix):
            return ROOT / device_path[len(prefix):].lstrip("/")
    return ROOT / device_path.lstrip("/")


def run(cmd):
    if not cmd:
        return
    if cmd.startswith("getprop "):
        print(PROPS.get(cmd.split(" ", 1)[1], ""))
        return
    if cmd == "wm size":
        print("Physical size: 3840x2160")
        print("Override size: 1920x1080")
        return
    if cmd == "wm density":
        print("Physical density: 320")
        return
    if cmd.startswith("settings get secure "):
        print(SECURE.get(cmd.split(" ", 3)[3], "null"))
        return
    if cmd.startswith("dumpsys package "):
        name = cmd.split(" ", 2)[2]
        version = VERSIONS.get(name)
        if version:
            print(f"    versionName={version}")
        if name == PKG and STATE.get("grant", True):
            print("    grantedPermissions:")
            print("      android.permission.WRITE_SECURE_SETTINGS: granted=true")
        if name == "tv.dumbtv.home":
            # The duplicate launcher: installed but switched off by install.sh.
            # 3 is DISABLED_USER, which is what `pm disable-user` records — the real value
            # on this set, and the one that caught a real bug in check.sh.
            enabled = STATE.get("duplicate_enabled", 3)
            print("    User 0: ceDataInode=1 installed=true hidden=false suspended=false "
                  f"stopped=true enabled={enabled}")
        return
    if cmd.startswith("dumpsys activity"):
        # The shape `dumpsys activity activities` prints on Android 14, which is what
        # check.sh parses to tell "in front" from "running in the background".
        print("  mResumedActivity: ActivityRecord{1a2b3c u0 "
              + PKG + "/" + PKG + ".Home t12}")
        return
    if cmd.startswith("pidof "):
        print("4242" if cmd.split(" ", 1)[1] == PKG else "")
        return
    if cmd == "dumpsys alarm":
        # The real shape, copied from the TCL set: the alarm is found by its tag, and the
        # interval is what tells a six-hour check from any other alarm the app owns.
        print("    ELAPSED #21: Alarm{7 type 3 tv.dumbtv.home.glass}")
        if STATE.get("alarm", True):
            print("      tag=*alarm*:" + PKG + ".CHECK")
            print("      type=ELAPSED window=+4h30m0s0ms repeatInterval="
                  + str(STATE.get("alarm_interval", 21600000)) + " count=0 flags=0x8")
        else:
            print("      tag=*alarm*:" + PKG + ".CHECK_FILTER")
            print("      type=ELAPSED window=+1h0m0s0ms repeatInterval=0 count=0 flags=0x8")
        print("      operation=PendingIntent{9: PendingIntentRecord{8 " + PKG + "}}")
        return
    if cmd == "pm list packages -d":
        # Before the name form below: "-d" would otherwise be read as a package name.
        # Only what is actually disabled, so the "old launcher is off" line is decided by
        # this list the way it is on a real TV.
        if STATE.get("duplicate_enabled", 3) in (2, 3):
            print("package:tv.dumbtv.home")
        return
    if cmd.startswith("pm list packages "):
        wanted = cmd.split(" ", 3)[3] if len(cmd.split(" ", 3)) > 3 else ""
        if wanted in (PKG, "com.tcl.tv", "tv.dumbtv.home"):
            print(f"package:{wanted}")
        return
    if cmd == "pm list packages":
        for name in (PKG, "com.tcl.tv", "tv.dumbtv.home"):
            print(f"package:{name}")
        return
    if cmd.startswith("dumpsys tv_input") or cmd.startswith("content query"):
        return
    if cmd.startswith("cat "):
        target = path_of(cmd.split(" ", 1)[1])
        if target.name == "crash.txt" and STATE.get("crash"):
            sys.stdout.write(STATE["crash"])
            return
        if target.is_file():
            sys.stdout.write(target.read_text(encoding="utf-8"))
        return
    if cmd.startswith("ls "):
        target = path_of(cmd.rsplit(" ", 1)[1])
        if target.is_dir():
            for entry in sorted(target.iterdir()):
                print(entry.name)
        return
    if cmd.startswith("mkdir -p "):
        for part in cmd[len("mkdir -p "):].split():
            path_of(part).mkdir(parents=True, exist_ok=True)
        return
    if cmd.startswith("rm -f "):
        for part in cmd[len("rm -f "):].split():
            target = path_of(part)
            if target.is_file():
                target.unlink()
        return
    if cmd.startswith("cp "):
        parts = [p for p in cmd[len("cp "):].split() if not p.startswith("2>")]
        if len(parts) == 2:
            source, target = path_of(parts[0]), path_of(parts[1])
            if source.is_file():
                target.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(source, target)
        return
    # am start, and anything else whose output nobody reads.


args = sys.argv[1:]
if args == ["start-server"]:
    sys.exit(0)
if args[:1] == ["devices"]:
    print("List of devices attached")
    print("192.0.2.10:5555\tdevice")
    sys.exit(0)
if args[:1] == ["-s"]:
    args = args[2:]
if args[:1] == ["push"]:
    note("push " + args[2])
    target = path_of(args[2])
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(args[1], target)
    print(f"{args[1]}: 1 file pushed. 0 files skipped.")
    sys.exit(0)
if args[:1] != ["shell"] or len(args) < 2:
    sys.exit(91)

command = " ".join(args[1:])
note(command)
for segment in command.split(";"):
    segment = segment.strip()
    for tail in (" 2>/dev/null", " 2>&1", " 2> /dev/null"):
        if segment.endswith(tail):
            segment = segment[: -len(tail)]
    # Pipelines are only the backup prune; the test does not read their result.
    if segment and "|" not in segment:
        run(segment)
