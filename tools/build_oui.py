#!/usr/bin/env python3
"""Pack the IEEE MAC vendor registries into the asset the app ships.

Usage: python tools/build_oui.py <dir with oui.csv, mam.csv, oui36.csv> <output>

Download the inputs from:
  https://standards-oui.ieee.org/oui/oui.csv
  https://standards-oui.ieee.org/oui28/mam.csv
  https://standards-oui.ieee.org/oui36/oui36.csv

Output is gzipped UTF-8 text, one "PREFIX<TAB>Vendor" per line, where PREFIX is
6, 7 or 9 hex digits. Lookups try the longest prefix first.
"""
import csv
import gzip
import pathlib
import re
import sys

SUFFIXES = re.compile(
    r"[,.]?\s+(incorporated|inc|corporation|corp|company|co|limited|ltd|llc|l\.l\.c|gmbh|"
    r"s\.a|sa|ag|ab|b\.v|bv|pty|plc|private|pvt|s\.r\.l|srl|s\.p\.a|spa|kg|oy|a/s|as)\.?$",
    re.IGNORECASE,
)


def clean(name: str) -> str:
    name = " ".join(name.replace("\t", " ").split()).strip(" ,.")
    for _ in range(4):
        shorter = SUFFIXES.sub("", name).strip(" ,.")
        if shorter == name or len(shorter) < 2:
            break
        name = shorter
    if name.isupper() and len(name) > 5:
        name = name.title()
    return name[:48]


def main() -> None:
    source, output = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
    entries = {}
    for filename in ("oui.csv", "mam.csv", "oui36.csv"):
        with open(source / filename, encoding="utf-8", newline="") as handle:
            for row in csv.DictReader(handle):
                name = clean(row["Organization Name"])
                if name.lower() in ("ieee registration authority", "private", ""):
                    continue
                entries[row["Assignment"].strip().upper()] = name
    body = "".join(f"{k}\t{v}\n" for k, v in sorted(entries.items())).encode("utf-8")
    output.write_bytes(gzip.compress(body, 9, mtime=0))
    print(f"{len(entries)} prefixes, {output.stat().st_size // 1024} KiB")


if __name__ == "__main__":
    main()
