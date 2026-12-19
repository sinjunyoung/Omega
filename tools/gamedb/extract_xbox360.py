"""Xbox 360 sources of the game DB, keyed by the title ID Omega reads (eight hex digits, as in default.xex and a package header).

usage: extract_xbox360.py <libretro-database checkout> <x360db games.json>

- metadat/redump/Microsoft - Xbox 360.dat: the discs. Redump's serial (MS-2022, with -0/-1 for the disc) is the title ID
  written as two letters and a number: MS-2022 is 4D 53 07E6, 4D5307E6.
- metadat/no-intro/Microsoft - Xbox 360 (Digital).dat: the packages, whose names start with the title ID and the content
  type (5841098F000D0000...); only games are kept (Arcade 000D0000, Games on Demand 00007000, demos 00080000), not DLC,
  title updates, themes or pictures.
- x360db's games.json (github.com/xenia-manager/x360db, which Xenia Edge also carries): title, developer, publisher,
  release date and genres by title ID, for discs and packages alike.
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2] / "data" / "gamedb"
GAME = re.compile(r"^game \($(.*?)^\)$", re.M | re.S)
NAME = re.compile(r'^\s*name "(.*)"$', re.M)
REGION = re.compile(r'^\s*region "(.*)"$', re.M)
SERIAL = re.compile(r'^\s*serial "(.*)"$', re.M)
ROM_NAME = re.compile(r'rom \( name "([0-9A-Fa-f]{16})')
CRC = re.compile(r"\bcrc ([0-9A-Fa-f]{8})\b")
REDUMP_SERIAL = re.compile(r"^([A-Z0-9]{2})-(\d{3,5})(?:-\d)?$")
GAME_CONTENT = {"000D0000", "00007000", "00080000"}


def title_id(serial):
    match = REDUMP_SERIAL.match(serial.strip())
    if not match:
        return None
    number = int(match.group(2))
    if number > 0xFFFF:
        return None
    prefix = match.group(1)
    return f"{ord(prefix[0]):02X}{ord(prefix[1]):02X}{number:04X}"


def write(path, header, rows):
    with open(path, "w", encoding="utf-8", newline="") as handle:
        handle.write("\t".join(header) + "\n")
        for row in rows:
            handle.write("\t".join(field.replace("\t", " ").replace("\n", " ") for field in row) + "\n")
    print(f"{path}: {len(rows)} rows")


def discs(database):
    text = (database / "metadat" / "redump" / "Microsoft - Xbox 360.dat").read_text(encoding="utf-8")
    rows = []
    for body in GAME.findall(text):
        name = NAME.search(body).group(1)
        region = REGION.search(body)
        ids = []
        serial = SERIAL.search(body)
        for part in re.split(r"\s*,\s*", serial.group(1) if serial else ""):
            found = title_id(part)
            if found and found not in ids:
                ids.append(found)
        crcs = []
        for crc in CRC.findall(body):
            if crc.upper() not in crcs:
                crcs.append(crc.upper())
        rows.append((name, region.group(1) if region else "", " ".join(ids), " ".join(crcs)))
    write(ROOT / "dat" / "Microsoft - Xbox 360.tsv", ("name", "region", "serials", "crcs"), rows)


def packages(database):
    text = (database / "metadat" / "no-intro" / "Microsoft - Xbox 360 (Digital).dat").read_text(encoding="utf-8")
    rows = []
    for body in GAME.findall(text):
        rom = ROM_NAME.search(body)
        if not rom or rom.group(1)[8:].upper() not in GAME_CONTENT:
            continue
        name = NAME.search(body).group(1)
        region = REGION.search(body)
        crcs = []
        for crc in CRC.findall(body):
            if crc.upper() not in crcs:
                crcs.append(crc.upper())
        rows.append((name, region.group(1) if region else "", rom.group(1)[:8].upper(), " ".join(crcs)))
    write(ROOT / "dat" / "Microsoft - Xbox 360 (Digital).tsv", ("name", "region", "serials", "crcs"), rows)


def x360db(path):
    games = json.loads(Path(path).read_text(encoding="utf-8"))
    rows = []
    for game in sorted(games, key=lambda g: g["id"].upper()):
        ids = [game["id"]] + list(game.get("alternative_id") or [])
        rows.append((
            " ".join(i.upper() for i in ids if re.fullmatch(r"[0-9A-Fa-f]{8}", i)),
            (game.get("title") or "").strip(),
            (game.get("developer") or "").strip(),
            (game.get("publisher") or "").strip(),
            (game.get("release_date") or "")[:4],
            "; ".join(game.get("genre") or []),
        ))
    write(ROOT / "meta" / "x360db.tsv", ("ids", "name", "developer", "publisher", "year", "genres"), rows)


if __name__ == "__main__":
    database = Path(sys.argv[1])
    discs(database)
    packages(database)
    x360db(sys.argv[2])
