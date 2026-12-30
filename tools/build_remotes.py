"""Builds app/src/main/assets/remotes.dat, the infrared codes that work without the internet.

Usage: python -I tools/build_remotes.py [FLIPPER_IRDB_CLONE]

It holds the table in tools/remotes.txt, and those files of https://github.com/Lucaslhm/Flipper-IRDB that their
authors have put into the public domain (CC0 1.0): the ones that were added after commit 2319685. Older files have no
clear licence, so the app only fetches them from there when somebody asks for them. Without a clone, only the table
goes in.

The output is text, packed with gzip. A line "=kind|brand|model" begins a remote, and "name<tab>code" is a button.
Codes are written as core/control/Ir.kt reads them.
"""
import gzip
import os
import re
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
OUTPUT = os.path.join(HERE, "..", "app", "src", "main", "assets", "remotes.dat")
FIRST_FREE_COMMIT = "2319685"
ADDRESS = re.compile(r"^(NEC|NECext|NEC42|NEC42ext|Samsung32|Pioneer|RCA|JVC|Kaseikyo|RC5|RC5X|RC6|SIRC|SIRC15|SIRC20|RC6-6-20|RCMM32) ([0-9A-Fa-f]+)$")
PROTOCOLS = {"NEC", "NECext", "NEC42", "NEC42ext", "Samsung32", "Pioneer", "RCA", "JVC", "Kaseikyo", "RC5", "RC5X", "RC6", "SIRC", "SIRC15", "SIRC20"}
KINDS = {
    "ACs": "AIR", "Air_Purifiers": "CLIMATE", "Audio_and_Video_Receivers": "SPEAKER", "Blu-Ray": "PLAYER", "CD_Players": "PLAYER", "Cameras": "CAMERA", "CCTV": "CAMERA", "DVB-T": "BOX", "DVD_Players": "PLAYER",
    "Fans": "FAN", "Fireplaces": "CLIMATE", "Heaters": "CLIMATE", "Humidifiers": "CLIMATE", "Head_Units": "SPEAKER", "LED_Lighting": "LIGHT", "MiniDisc": "PLAYER", "Projectors": "PROJECTOR", "SoundBars": "SPEAKER", "Speakers": "SPEAKER",
    "Streaming_Devices": "BOX", "TV_Tuner": "BOX", "TVs": "TV", "Touchscreen_Displays": "TV", "Monitors": "TV", "VCR": "PLAYER", "Vacuum_Cleaners": "VACUUM", "Whiteboards": "TV", "Computers": "COMPUTER", "Multimedia": "BOX",
}


def own_table():
    remotes = []
    code = ""
    with open(os.path.join(HERE, "remotes.txt"), encoding="utf-8") as lines:
        for line in map(str.strip, lines):
            if not line or line.startswith("#"):
                continue
            if "|" in line:
                kind, brand, model, code = (part.strip() for part in line.split("|"))
                assert ADDRESS.match(code), line
                remotes.append((kind, brand, model, []))
            elif ADDRESS.match(line):
                code = line
            else:
                for button in line.split(","):
                    name, command = button.split()
                    remotes[-1][3].append((name, f"{code} {command}".lower().replace(code.split()[0].lower(), code.split()[0], 1)))
    return remotes


def number(text):
    return sum(int(byte, 16) << (8 * index) for index, byte in enumerate(text.split()))


def parse(text):
    """The same as IrFile.parse in the app, apart from codes that are too long to be sent."""
    buttons = []
    fields = {}

    def finish():
        name = fields.get("name", "").replace("\t", " ").strip()
        if name and fields.get("type") == "raw":
            times = fields.get("data", "").split()
            # A phone sends for two seconds at most. The few codes that take longer mean that a button was held down.
            if 2 <= len(times) <= 2048 and all(time.isdigit() and int(time) > 0 for time in times) and sum(map(int, times)) < 1_900_000:
                # Remote controls are not more exact than this, and it packs far better.
                buttons.append((name, f"raw {fields.get('frequency', '38000')} " + " ".join(str(max(10, round(int(time), -1))) for time in times)))
        elif name and fields.get("protocol") in PROTOCOLS:
            buttons.append((name, f"{fields['protocol']} {number(fields['address']):x} {number(fields['command']):x}"))
        fields.clear()

    for line in text.splitlines():
        if ":" not in line or line.startswith("#"):
            continue
        key, value = (part.strip() for part in line.split(":", 1))
        if key.lower() == "name":
            finish()
        fields[key.lower()] = value
    finish()
    return buttons


def library(clone):
    def git(*arguments):
        return subprocess.run(["git", "-C", clone, *arguments], check=True, capture_output=True).stdout.decode("utf-8", "replace")

    remotes = []
    for path in sorted(git("-c", "core.quotepath=off", "diff", "--name-only", "--diff-filter=A", FIRST_FREE_COMMIT, "HEAD").splitlines()):
        folders = path.split("/")
        kind = KINDS.get(folders[0])
        if not path.endswith(".ir") or folders[0] == "_Converted_" or len(folders) < 2 or kind is None:
            continue
        brand = folders[-2].replace("_", " ") if len(folders) > 2 else folders[-1].split("_")[0]
        if re.fullmatch(r"(?i)unknown.*|brandunknown|other", brand):
            brand = "Unknown"
        model = re.sub(r"[_ ]+", " ", folders[-1][:-3]).strip(" .")
        model = re.sub(rf"(?i)^{re.escape(brand)}[ -]*", "", model) or model
        buttons = parse(git("show", f"HEAD:{path}"))
        if buttons and all(buttons != other[3] for other in remotes):
            remotes.append((kind, brand.replace("|", " "), model.replace("|", " "), buttons))
    return remotes


def main():
    remotes = own_table()
    print(f"{len(remotes)} from the table")
    if len(sys.argv) > 1:
        free = library(sys.argv[1])
        print(f"{len(free)} from the library")
        remotes += free
    text = "".join(f"={kind}|{brand}|{model}\n" + "".join(f"{name}\t{code}\n" for name, code in buttons) for kind, brand, model, buttons in remotes)
    with open(OUTPUT, "wb") as raw, gzip.GzipFile(fileobj=raw, mode="wb", compresslevel=9, mtime=0, filename="") as output:
        output.write(text.encode())
    print(f"{sum(len(remote[3]) for remote in remotes)} buttons, {len(text) // 1024} KB, packed {os.path.getsize(OUTPUT) // 1024} KB")


main()
