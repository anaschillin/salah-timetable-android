#!/usr/bin/env python3
"""Version gate for trusted feature PR preview publication."""
import argparse
import re
from pathlib import Path


def version(text: str) -> tuple[int, tuple[int, int, int]]:
    codes = re.findall(r"^\s*versionCode\s*=\s*([1-9][0-9]*)\s*$", text, re.M)
    names = re.findall(r'^\s*versionName\s*=\s*"([0-9]+)\.([0-9]+)\.([0-9]+)-poc"\s*$', text, re.M)
    if len(codes) != 1 or len(names) != 1:
        raise ValueError("Expected exactly one valid Preview versionCode and versionName")
    return int(codes[0]), tuple(map(int, names[0]))


def should_publish(base: str, proposed: str, subject: str) -> bool:
    old_code, old_name = version(base)
    new_code, new_name = version(proposed)
    return (not subject.startswith("visual-review:") and
            new_code > old_code and new_name > old_name)


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--base", type=Path, required=True)
    cli.add_argument("--proposed", type=Path, required=True)
    cli.add_argument("--subject", required=True)
    args = cli.parse_args()
    print("true" if should_publish(args.base.read_text(), args.proposed.read_text(), args.subject) else "false")
