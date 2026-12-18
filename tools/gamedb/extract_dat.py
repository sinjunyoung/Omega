import re
import sys
from pathlib import Path

GAME = re.compile(r"^game \($(.*?)^\)$", re.M | re.S)
NAME = re.compile(r'^\s*name "(.*)"$', re.M)
REGION = re.compile(r'^\s*region "(.*)"$', re.M)
SERIAL = re.compile(r'^\s*serial "(.*)"$', re.M)
CRC = re.compile(r"\bcrc ([0-9A-Fa-f]{8})\b")
DISC_SUFFIX = re.compile(r"^([A-Z0-9]{2}-\d{3})-\d$")


def serials_of(text):
    result = []
    for part in re.split(r"\s*,\s*", text):
        part = part.strip()
        if not part:
            continue
        match = DISC_SUFFIX.match(part)
        part = match.group(1) if match else part
        if part not in result:
            result.append(part)
    return result


def serials_by_crc(paths):
    """libretro-database keeps some systems' serials (WonderSwan) apart from the No-Intro dat, in metadat/serial by CRC."""
    result = {}
    for path in paths:
        for body in GAME.findall(Path(path).read_text(encoding="utf-8")):
            serial = SERIAL.search(body)
            if serial:
                for crc in CRC.findall(body):
                    result.setdefault(crc.upper(), serials_of(serial.group(1)))
    return result


def extract(dat, output, serial_dats=(), skip=()):
    text = Path(dat).read_text(encoding="utf-8")
    extra = serials_by_crc(serial_dats)
    rows = []
    for body in GAME.findall(text):
        name = NAME.search(body).group(1)
        if any(f"({tag})" in name for tag in skip):
            continue
        region = REGION.search(body)
        serial = SERIAL.search(body)
        crcs = []
        for crc in CRC.findall(body):
            if crc.upper() not in crcs:
                crcs.append(crc.upper())
        serials = serials_of(serial.group(1)) if serial else []
        for crc in crcs:
            serials += [value for value in extra.get(crc, []) if value not in serials]
        rows.append((name, region.group(1) if region else "", " ".join(serials), " ".join(crcs)))
    with open(output, "w", encoding="utf-8", newline="") as handle:
        handle.write("name\tregion\tserials\tcrcs\n")
        for row in rows:
            handle.write("\t".join(row) + "\n")
    print(f"{output}: {len(rows)} games")


if __name__ == "__main__":
    # usage: extract_dat.py <No-Intro or Redump dat> <output tsv> [metadat/serial dat ...] [--skip=DLC,Update,Unknown]
    # --skip leaves out games whose name has one of those tags (the Wii U eShop dat's DLC and updates).
    skip = tuple(tag for arg in sys.argv[3:] if arg.startswith("--skip=") for tag in arg[7:].split(",") if tag)
    extract(sys.argv[1], sys.argv[2], [arg for arg in sys.argv[3:] if not arg.startswith("--skip=")], skip)
