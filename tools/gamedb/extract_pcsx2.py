import csv
import re
import sys
from collections import defaultdict
from pathlib import Path

import yaml

REGION = re.compile(r"\((USA|Japan|Europe|Korea|World|Asia|Taiwan|China)")
GAMEINDEX_REGIONS = {"NTSC-J": "Japan", "NTSC-U": "USA", "NTSC-K": "Korea", "NTSC-C": "China", "NTSC-HK": "Asia", "NTSC-T": "Taiwan"}


def load(path):
    with open(path, encoding="utf-8") as handle:
        return yaml.load(handle, Loader=getattr(yaml, "CSafeLoader", yaml.SafeLoader))


def write_dat(redump, output):
    serials = defaultdict(set)
    for entry in redump:
        name = (entry.get("name") or "").strip()
        if not name:
            continue
        serials[name]
        serial = (entry.get("serial") or "").strip()
        if serial:
            serials[name].add(serial)
    with open(output, "w", encoding="utf-8", newline="\n") as handle:
        writer = csv.writer(handle, delimiter="\t", lineterminator="\n")
        writer.writerow(["name", "region", "serials", "crcs"])
        for name in sorted(serials):
            match = REGION.search(name)
            writer.writerow([name, match.group(1) if match else "", " ".join(sorted(serials[name])), ""])
    return len(serials)


def gameindex_region(value):
    value = value or ""
    if value.startswith("PAL"):
        return "Europe"
    return GAMEINDEX_REGIONS.get(value, GAMEINDEX_REGIONS.get("-".join(value.split("-")[:2]), ""))


def write_gameindex(index, output):
    with open(output, "w", encoding="utf-8", newline="\n") as handle:
        writer = csv.writer(handle, delimiter="\t", lineterminator="\n")
        writer.writerow(["serial", "name", "name_en", "region"])
        for serial in sorted(index):
            entry = index[serial] or {}
            name = str(entry.get("name") or "").strip()
            name_en = str(entry.get("name-en") or "").strip()
            if name or name_en:
                writer.writerow([serial, name, name_en, gameindex_region(entry.get("region"))])
    return len(index)


if __name__ == "__main__":
    if len(sys.argv) < 2:
        raise SystemExit("usage: extract_pcsx2.py <PCSX2 or ARMSX2 resources folder>")
    resources = Path(sys.argv[1])
    data = Path(__file__).resolve().parents[2] / "data" / "gamedb"
    dat = write_dat(load(resources / "RedumpDatabase.yaml"), data / "dat" / "Sony - PlayStation 2.tsv")
    index = write_gameindex(load(resources / "GameIndex.yaml"), data / "pcsx2_gameindex.tsv")
    print(f"{dat} Redump names, {index} GameIndex serials")
