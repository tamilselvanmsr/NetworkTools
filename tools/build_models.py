"""Builds app/src/main/assets/models.dat, which turns a model code such as RMX3853 into "realme GT 6T".

Usage: python -I tools/build_models.py [supported_devices.csv]
Without an argument it downloads Google Play's public list of supported devices.

Format: UTF-8 lines "CODE<tab>Brand<tab>Name", sorted by the bytes of the code in upper case, so the app can search the
file as it is instead of building a large map from it.
"""
import csv
import io
import pathlib
import re
import sys
import urllib.request

SOURCE = "https://storage.googleapis.com/play_public/supported_devices.csv"
TARGET = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/models.dat"


def read(argument):
    if argument:
        raw = pathlib.Path(argument).read_bytes()
    else:
        with urllib.request.urlopen(SOURCE, timeout=60) as reply:
            raw = reply.read()
    return raw.decode("utf-16" if raw[:2] in (b"\xff\xfe", b"\xfe\xff") else "utf-8-sig")


def clean(text):
    # The list escapes what is not ASCII as \xe2\x80\x99 and wraps some fields in quotes.
    if "\\x" in text or "\\'" in text:
        text = re.sub(r"\\x([0-9a-fA-F]{2})", lambda m: chr(int(m[1], 16)), text).replace("\\'", "'")
        try:
            text = text.encode("latin-1").decode("utf-8")
        except UnicodeError:
            pass
    return " ".join(text.replace("\t", " ").split())


def main():
    rows = csv.reader(io.StringIO(read(sys.argv[1] if len(sys.argv) > 1 else None)))
    next(rows)
    models = {}
    for row in rows:
        if len(row) < 4:
            continue
        brand, name, _, code = (clean(field) for field in row[:4])
        key = code.upper()
        # A code has to be distinctive, and a name that only repeats it adds nothing.
        if not brand or not name or len(key) < 4 or not re.search(r"\d", key) or name.upper() == key:
            continue
        models.setdefault(key, (brand, name))
    lines = sorted((key.encode(), brand.encode(), name.encode()) for key, (brand, name) in models.items())
    if len(lines) < 20_000:
        raise SystemExit(f"Only {len(lines)} models: the source has changed")
    data = b"".join(b"\t".join(line) + b"\n" for line in lines)
    TARGET.write_bytes(data)
    print(f"{len(lines)} models, {len(data) // 1024} KiB")


if __name__ == "__main__":
    main()
