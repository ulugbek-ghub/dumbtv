#!/usr/bin/env python3
"""Two settings files, explained in words instead of a diff.

    ./tcl/glass/confdiff.py tcl/state/home.conf tv-home.conf

A unified diff of `key=value` files is unreadable at a glance and says nothing about what a
change means: `-labels=focus` / `+labels=always` is three lines of punctuation for "app names are
now always on". This prints one sentence per setting that differs, using the display names from
Config.java, so the answer to "what is different about the TV" is a paragraph and not a patch.

Exit status is 0 whether or not they differ; 2 if a file cannot be read.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import choices  # noqa: E402  (the parser next door, shared on purpose)


def rows(path):
    """key -> value, comments dropped, last value of a repeated key winning."""
    out = {}
    if not Path(path).is_file():
        return out
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        out[key.strip()] = value.strip()
    return out


def label(choice, value):
    """The name a person reads in Options, e.g. `always` -> `Always`."""
    if choice is None:
        return value
    try:
        return choice["names"][choice["values"].index(value)]
    except (ValueError, IndexError):
        return value


def list_words(key, saved, tv):
    a = [x for x in saved.split(",") if x]
    b = [x for x in tv.split(",") if x]
    if a == b:
        return None
    if set(a) != set(b):
        missing = [x for x in b if x not in a]
        extra = [x for x in a if x not in b]
        parts = []
        if missing:
            parts.append(f"on the TV but not in the file: {', '.join(missing[:3])}")
        if extra:
            parts.append(f"in the file but not on the TV: {', '.join(extra[:3])}")
        return f"{key}: " + "; ".join(parts)
    # Same tiles, different order: say where the first disagreement is.
    for i, (x, y) in enumerate(zip(a, b)):
        if x != y:
            return (f"{key}: same {len(a)} entries in a different order — position {i + 1} is "
                    f"{y} on the TV and {x} in the file")
    return None


def main(argv):
    if len(argv) != 2:
        print("usage: confdiff.py <saved.conf> <tv.conf>", file=sys.stderr)
        return 2
    saved_path, tv_path = argv
    if not Path(saved_path).is_file():
        print(f"cannot read {saved_path}", file=sys.stderr)
        return 2
    saved, tv = rows(saved_path), rows(tv_path)
    settings = {c["key"]: c for c in choices.parse_config(
        choices.CONFIG.read_text(encoding="utf-8"))}

    lines = []
    for key in list(settings) + sorted(k for k in set(saved) | set(tv) if k not in settings):
        a, b = saved.get(key), tv.get(key)
        if a == b:
            continue
        if key in ("apps.order", "apps.pinned", "apps.hide", "apps.show",
                   "inputs.order", "inputs.hide"):
            words = list_words(key, a or "", b or "")
            if words:
                lines.append(words)
            continue
        if a is None:
            lines.append(f"{key}: only in the file; the TV is using the default "
                         f"({label(settings.get(key), b or '')})")
        elif b is None:
            lines.append(f"{key}: only on the TV; the file has no value for it")
        elif key in settings:
            lines.append(f"{key}: the TV shows {label(settings[key], b)}, "
                         f"the file says {label(settings[key], a)}")
        else:
            lines.append(f"{key}: the TV has {b}, the file says {a}")

    if not lines:
        print("the TV and the saved file agree on every setting")
        return 0
    for line in lines:
        print(line)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
