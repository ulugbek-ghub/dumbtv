# tcl/ — the TCL Google TV set

dumbtv's own scripts (`scripts/`) drive Fire OS. This folder is the same work done by hand
on the household's TCL G10: Android TV, SDK 34, 4K panel driven at 1920x1080.

**Read [state/STATE.md](state/STATE.md) before changing anything on that TV.** It records
what is already done — the home screen's Options, the app row order, the wallpaper, the
TCL settings, the packages already dealt with, and the fixes already made — so a new
session does not start from zero. The same file is on the TV at `/sdcard/dumbtv/STATE.md`:

```sh
adb shell cat /sdcard/dumbtv/STATE.md
```

## What is here

| | |
|---|---|
| `state/` | the capture: `STATE.md`, `DECISIONS.md`, the live `home.conf`, the wallpaper, `settings.txt`, `packages-disabled.txt` |
| `state.sh` | writes that capture — to this folder and to `/sdcard/dumbtv/` on the TV; also `--check`, `--diff`, `--set`, `--restore` |
| `check.sh` | the one check: a pass/fail table for the TV, read-only |
| `apply.sh` | the TCL-only extra: Bluetooth-speaker settings and the pairing packages, on top of the shared package pass |
| `link.sh` | re-enables only the TCL/Google phone-pairing packages an earlier session had disabled |
| `glass/` | the launcher: source, build, install, release check, host tests |
| `home-glass.conf` | hand-maintained launcher config; `state/home.conf` is the live copy |
| `REPORT.md` | the session history, from the first build to the latest pass |
| `logs/`, `report/`, `apk/` | run logs, screenshots and older APKs (git-ignored) |

## Commands

```sh
./scripts/androidtv.sh --dry-run   # the package pass for this set; changes nothing
./scripts/androidtv.sh             # asks, then disables the listed ones
./scripts/androidtv.sh --restore   # re-enable exactly what it disabled

./tcl/check.sh                  # is the TV still set up? one table, changes nothing
./tcl/state.sh                  # capture this TV's state (read-only on the TV)
./tcl/state.sh --check          # does the TV still match state/?
./tcl/state.sh --diff           # the same, in words: "dim: the TV shows 60%, the file says 40%"
./tcl/state.sh --set dim=60     # change one setting: validated, backed up, applied, restarted
./tcl/state.sh --restore        # put home.conf and the wallpaper back, then restart home

./tcl/glass/build.sh            # build the launcher from source
./tcl/glass/install.sh          # build, install, take over HOME
./tcl/glass/install.sh --undo   # hand HOME back to the stock launcher
./tcl/glass/release-check.sh    # version, package and manifest checks

./tcl/apply.sh                  # the TCL-only extra (Bluetooth speaker settings)
./tcl/apply.sh --apply          # apply it on user 0
```

`ADB_SERIAL=<ip>:5555` picks the TV when several are attached. The scripts refuse Fire OS
and refuse a TV that is not answering, rather than guessing.

`--set` reads its list of legal values out of `glass/src/.../Config.java` through
`glass/choices.py`, so it cannot offer a value the installed build would ignore, and an
unknown key is refused instead of written. Every write keeps the previous file —
`state/backups/home.conf.<stamp>` here and `home.conf.bak.<stamp>` beside the live file on the
TV — so `--restore` can be run twice without harm. `python3 glass/choices.py --check` is the
test that the docs, the config files and the code still agree; it runs in CI.

**Why a value is what it is** lives in [state/DECISIONS.md](state/DECISIONS.md), not in a
session log. Read it before changing a setting that looks wrong.

## Hard rules for this set

The rules in the root [AGENTS.md](../AGENTS.md) still apply: never write to `/system`,
never factory-reset, never uninstall or disable a package the owner did not name. Two more
that came out of this TV:

- Keep `glass/release.keystore`. It signs the installed launcher; without it the next
  update needs an uninstall first, which loses the app's settings.
- Never `am force-stop tv.dumbtv.home.glass`. The HOME takeover is the Guard service, and a
  force stop clears `enabled_accessibility_services` to null, which hands HOME back to
  Google's launcher for good. Since glass 1.6.0 the app writes it back when it starts or
  resumes, so the fix is to open the app once — but do not stop it on purpose.
- `tcl_sys_tv_input_current_device_id` and `_last_device_id` are outputs of TCL's TV app,
  not inputs. `settings put` is overwritten the moment the app starts.
