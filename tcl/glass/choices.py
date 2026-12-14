#!/usr/bin/env python3
"""The settings list, read out of Config.java instead of remembered.

Two things need to know which keys exist and what they accept: the docs, which drift, and
`tcl/state.sh --set`, which has to refuse a typo instead of writing it. Both read this file,
and both read it from the code, so there is no third copy to fall out of date.

    ./tcl/glass/choices.py            # one line per setting, for a terminal
    ./tcl/glass/choices.py --json     # machine-readable, used by state.sh
    ./tcl/glass/choices.py --check    # exit 1 if the docs and the config files disagree
    ./tcl/glass/choices.py --validate dim=60        # is this a value this build knows?
    ./tcl/glass/choices.py --apply home.conf dim=60 # check it, then write it, and say so

The check fails on any of:
  - a Choice that is declared but missing from the CHOICES array (it would be invisible)
  - a default that is not one of the values
  - a key or a value the docs do not mention
  - a key in tcl/home-glass.conf or tcl/state/home.conf that no setting defines

No third-party imports and no build step: it is a regex over one file that has a stable shape.
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CONFIG = ROOT / "tcl" / "glass" / "src" / "tv" / "dumbtv" / "home" / "glass" / "Config.java"
DOCS = ROOT / "docs" / "home-settings.md"
CONFS = [ROOT / "tcl" / "home-glass.conf", ROOT / "tcl" / "state" / "home.conf"]

# Keys that are not a Choice: free-form lists and the two coordinate keys. Kept here because
# they are part of the file format, which the docs also describe.
FREE = {
    "apps.order": "the app row order, a comma-separated list of package names",
    "apps.pinned": "tiles that are always first, in this order",
    "apps.hide": "packages hidden from the app row",
    "apps.show": "non-TV apps shown in the app row",
    "inputs.order": "the inputs bar order",
    "inputs.hide": "inputs hidden from the bar",
    "weather.lat": "latitude for Open-Meteo; empty means no weather",
    "weather.lon": "longitude for Open-Meteo",
    "wallpaper.offset": "which wallpaper shows; Next wallpaper steps it",
}
# Written by the app itself, never by hand; still legal in the file.
INTERNAL = {"wallpaper.offset"}
PREFIXES = ("name.",)


def parse_config(text):
    """Every `new Choice(...)` in Config.java, in the order they are declared."""
    choices = []
    for match in re.finditer(r"new Choice\(", text):
        start = match.end()
        depth, i = 1, start
        while i < len(text) and depth:
            if text[i] == "(":
                depth += 1
            elif text[i] == ")":
                depth -= 1
            i += 1
        body = text[start:i - 1]
        head = body.split("new String[]")[0]
        fixed = re.findall(r'"([^"]*)"', head)
        arrays = re.findall(r"new String\[\]\s*\{([^}]*)\}", body)
        if len(fixed) < 3 or len(arrays) < 2:
            raise SystemExit("choices.py: could not read a Choice out of Config.java — "
                             "was the declaration reshaped?")
        # The field name sits just before `new Choice(`, so the window has to stop there.
        window = text[max(0, match.start() - 160):match.start()]
        name = re.search(r"static final Choice (\w+) =\s*$", window)
        choices.append({
            "field": name.group(1) if name else "",
            "key": fixed[0],
            "title": fixed[1],
            "fallback": fixed[2],
            "values": re.findall(r'"([^"]*)"', arrays[0]),
            "names": re.findall(r'"([^"]*)"', arrays[1]),
        })
    return choices


def choices_array(text):
    match = re.search(r"static final Choice\[\] CHOICES = \{([^}]*)\}", text)
    if not match:
        raise SystemExit("choices.py: no CHOICES array in Config.java")
    return [part.strip() for part in match.group(1).split(",") if part.strip()]


def key_allowed(key):
    if any(key.startswith(p) for p in PREFIXES):
        return True
    return key in FREE or key in INTERNAL


def read_conf_keys(path):
    keys = []
    if not path.is_file():
        return keys
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        keys.append(line.split("=", 1)[0].strip())
    return keys


def doc_rows(text):
    """`key` -> the single markdown row that documents it."""
    rows = {}
    for line in text.splitlines():
        for key in re.findall(r"`([a-z][a-z0-9.]*)`", line):
            if line.lstrip().startswith("|"):
                rows.setdefault(key, "")
                rows[key] += line
    return rows


def doc_keys(text):
    """The settings a table row documents: the first cell only.

    `doc_rows` keys on every backticked word in a row, because a value has to be found in its
    row. That makes it useless for asking the reverse question — "is this row's setting still
    in the app?" — since it would answer with `blue`, `medium` and `off` as well.
    """
    keys = set()
    for line in text.splitlines():
        if not line.lstrip().startswith("|"):
            continue
        cells = line.strip().strip("|").split("|")
        first = cells[0] if cells else ""
        m = re.fullmatch(r"\s*`([a-z][a-z0-9.]*)`\s*", first)
        if m:
            keys.add(m.group(1))
    return keys


def check():
    text = CONFIG.read_text(encoding="utf-8")
    choices = parse_config(text)
    listed = choices_array(text)
    problems = []

    by_key = {c["key"]: c for c in choices}
    for c in choices:
        if c["field"] not in listed:
            problems.append(f"{c['key']}: declared as {c['field']} but not in CHOICES, so it "
                            f"never appears in Options")
        if c["fallback"] not in c["values"]:
            problems.append(f"{c['key']}: default '{c['fallback']}' is not one of "
                            f"{c['values']}")
        if len(c["values"]) != len(c["names"]):
            problems.append(f"{c['key']}: {len(c['values'])} values but {len(c['names'])} names")

    if not DOCS.is_file():
        problems.append(f"{DOCS.relative_to(ROOT)} is missing")
    else:
        doc = DOCS.read_text(encoding="utf-8")
        rows = doc_rows(doc)
        for c in choices:
            row = rows.get(c["key"])
            if row is None:
                problems.append(f"{c['key']}: not documented in docs/home-settings.md")
                continue
            for value in c["values"]:
                if f"`{value}`" not in row and value not in row:
                    problems.append(f"{c['key']}: value '{value}' is not in its docs row")
        for key in FREE:
            if key not in rows:
                problems.append(f"{key}: not documented in docs/home-settings.md")
        # The other direction, which was missing: a row left behind for a setting the app no
        # longer has. It is how `night` stayed in the table after the night dim was removed —
        # the reader would look for a setting that does not exist. Run with --remove.
        for key in sorted(doc_keys(doc)):
            if key not in by_key and not key_allowed(key):
                problems.append(f"{key}: documented in docs/home-settings.md but not a setting "
                                f"in Config.java any more")

    for path in CONFS:
        for key in read_conf_keys(path):
            if key not in by_key and not key_allowed(key):
                problems.append(f"{path.relative_to(ROOT)}: '{key}' is not a setting this build "
                                f"knows; it would be kept but never read")
    return choices, problems


def read_conf(path):
    values = {}
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        values[key.strip()] = value.strip()
    return values


LIST_KEYS = ("apps.order", "apps.pinned", "apps.hide", "apps.show", "inputs.order", "inputs.hide")


def validate(pair):
    """One `key=value` from the command line. Empty value means "back to the default"."""
    if "=" not in pair:
        print(f"error: '{pair}' is not key=value. Set a setting with: --set dim=60")
        return 1
    key, value = pair.split("=", 1)
    key, value = key.strip(), value.strip()
    choices = {c["key"]: c for c in parse_config(CONFIG.read_text(encoding="utf-8"))}

    choice = choices.get(key)
    if choice is not None:
        if value == "":
            return 0
        if value not in choice["values"]:
            allowed = " ".join(choice["values"])
            print(f"error: {key}={value} is not a value this build knows.")
            print(f"       {choice['title']} accepts: {allowed}")
            return 1
        return 0

    if key.startswith(PREFIXES):
        if not value:
            print(f"error: {key} needs a name")
            return 1
        return 0

    if key not in FREE:
        print(f"error: '{key}' is not a setting. The keys are:")
        print("       " + " ".join(sorted(choices)) )
        print("       " + " ".join(sorted(FREE)))
        return 1

    if key in ("weather.lat", "weather.lon"):
        if value == "":
            return 0
        try:
            float(value)
        except ValueError:
            print(f"error: {key} must be a number like 41.55, not '{value}'")
            return 1
        return 0

    if key in LIST_KEYS:
        if any(ch.isspace() for ch in value):
            print(f"error: {key} is a comma-separated list with no spaces")
            return 1
        for part in [x for x in value.split(",") if x]:
            if "." not in part and key.startswith(("apps.", "inputs.")):
                print(f"error: '{part}' does not look like a package or input id")
                return 1
    return 0


def apply_file(path, pair):
    """Write one `key=value` into `path`, after checking it, and say what changed.

    This is what `tcl/state.sh --set` runs, so the check and the edit cannot disagree:
    a value that `--validate` would refuse is never written. An empty value is kept as
    `key=`: Config falls back to the default, and the line still records that the setting
    was deliberately put back rather than forgotten.
    """
    if "=" not in pair:
        print(f"error: '{pair}' is not key=value. Set a setting with: --set dim=60")
        return 2
    key, value = pair.split("=", 1)
    key, value = key.strip(), value.strip()
    if validate(pair):
        return 2

    target = Path(path)
    lines = target.read_text(encoding="utf-8").splitlines() if target.is_file() else []
    choices = {c["key"]: c for c in parse_config(CONFIG.read_text(encoding="utf-8"))}
    choice = choices.get(key)

    # Read the file the way Config does - last value wins - then write it back with each
    # key once, at the position it first appeared. A file that has `labels=focus` twice is
    # legal but confusing, and a key repeated with different values is a trap: Config uses
    # the later one, so rewriting only the first would appear to work and change nothing.
    order, latest = [], {}
    comments = {}
    for line in lines:
        if not line.strip():
            continue
        if line.lstrip().startswith("#") or "=" not in line:
            comments.setdefault(len(order), []).append(line)
            continue
        k = line.split("=", 1)[0].strip()
        if k not in latest:
            order.append(k)
        latest[k] = line.split("=", 1)[1].strip()
    old = latest.get(key)
    latest[key] = value
    if key not in order:
        order.append(key)

    out = []
    for i, k in enumerate(order):
        for c in comments.get(i, []):
            out.append(c)
        out.append(f"{k}={latest[k]}")
    for c in comments.get(len(order), []):
        out.append(c)
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text("\n".join(out).rstrip("\n") + "\n", encoding="utf-8")

    def shown(v):
        if choice is None:
            return v if v else "(unset)"
        if not v:
            return f"{choice['fallback']} (default)"
        return label(choice, v)

    title = choice["title"] if choice else key
    print(f"{title}: {shown(old)} -> {shown(value)}")
    return 0


def label(choice, value):
    """The name a person reads in Options, e.g. `always` -> `Always`."""
    try:
        return choice["names"][choice["values"].index(value)]
    except (ValueError, IndexError):
        return value


def print_table(path):
    """STATE.md rows: every setting, with the value the TV has (or the default)."""
    choices = parse_config(CONFIG.read_text(encoding="utf-8"))
    live = read_conf(path) if Path(path).is_file() else {}
    for c in choices:
        value = live.get(c["key"], "")
        shown = value if value else f"{c['fallback']} (default)"
        print(f"| `{c['key']}` | {shown} |")


def main(argv):
    if "--validate" in argv:
        i = argv.index("--validate")
        if i + 1 >= len(argv):
            print("error: --validate needs key=value")
            return 2
        return validate(argv[i + 1])
    if "--validate-file" in argv:
        i = argv.index("--validate-file")
        path = Path(argv[i + 1])
        choices = {c["key"] for c in parse_config(CONFIG.read_text(encoding="utf-8"))}
        bad = [k for k in read_conf_keys(path) if k not in choices and not key_allowed(k)]
        for key in bad:
            print(f"error: {key} is not a setting this build knows")
        return 1 if bad else 0
    if "--apply" in argv:
        i = argv.index("--apply")
        if i + 2 >= len(argv):
            print("error: --apply needs a file and key=value")
            return 2
        return apply_file(argv[i + 1], argv[i + 2])
    if "--table" in argv:
        i = argv.index("--table")
        print_table(argv[i + 1])
        return 0
    if "--check" in argv:
        _, problems = check()
        for p in problems:
            print(f"FAIL  {p}")
        if problems:
            print(f"\n{len(problems)} problem(s): the docs, the config files and Config.java "
                  f"disagree")
            return 1
        print("settings: docs, config files and Config.java agree")
        return 0
    if "--json" in argv:
        choices, problems = check()
        print(json.dumps({"choices": choices, "free": FREE,
                          "prefixes": list(PREFIXES), "problems": problems}, indent=2))
        return 0
    choices, _ = check()
    for c in choices:
        print(f"{c['key']:<12} {c['fallback']:<9} {' | '.join(c['values'])}")
    print(f"\nfree-form keys: {', '.join(sorted(FREE))}, name.<id>, and the nine keys above")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
