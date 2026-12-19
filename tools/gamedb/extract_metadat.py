import csv
import re
import sys
from pathlib import Path

FIELDS = ("developer", "publisher", "releaseyear", "genre")
FOLDERS = ("developer", "publisher", "releaseyear", "genre")
SYSTEMS = {
    "NES": "Nintendo - Nintendo Entertainment System",
    "SNES": "Nintendo - Super Nintendo Entertainment System",
    "GB": "Nintendo - Game Boy",
    "GBC": "Nintendo - Game Boy Color",
    "GBA": "Nintendo - Game Boy Advance",
    "N64": "Nintendo - Nintendo 64",
    "NDS": "Nintendo - Nintendo DS",
    "N3DS": "Nintendo - Nintendo 3DS",
    "GENESIS": "Sega - Mega Drive - Genesis",
    "PS1": "Sony - PlayStation",
    "PS2": "Sony - PlayStation 2",
    "PSP": "Sony - PlayStation Portable",
    "SEGACD": "Sega - Mega-CD - Sega CD",
    "SATURN": "Sega - Saturn",
    "DC": "Sega - Dreamcast",
    "GC": "Nintendo - GameCube",
    "WII": "Nintendo - Wii",
    "WIIU": "Nintendo - Wii U",
    "MSX": ("Microsoft - MSX", "Microsoft - MSX2", "Microsoft - MSX 2"),
    "WS": "Bandai - WonderSwan",
    "WSC": "Bandai - WonderSwan Color",
    "NGP": "SNK - Neo Geo Pocket",
    "NGPC": "SNK - Neo Geo Pocket Color",
    "PCE": "NEC - PC Engine - TurboGrafx 16",
    "PCECD": "NEC - PC Engine CD - TurboGrafx-CD",
    "SMS": "Sega - Master System - Mark III",
    "GG": "Sega - Game Gear",
}
MAIN_DAT_META = {"WIIU"}
TOKEN = re.compile(r'"((?:[^"\\]|\\.)*)"|(\()|(\))|([^\s()"]+)')


def tokens(text):
    for match in TOKEN.finditer(text):
        quoted, open_, close, word = match.groups()
        if quoted is not None:
            yield ("str", quoted)
        elif open_:
            yield ("(", None)
        elif close:
            yield (")", None)
        else:
            yield ("str", word)


def parse(text):
    stack = [[]]
    key = None
    pending = []
    for kind, value in tokens(text):
        if kind == "(":
            block = []
            stack[-1].append((pending.pop() if pending else None, block))
            stack.append(block)
        elif kind == ")":
            if pending:
                stack[-1].append((pending.pop(), None))
            stack.pop()
        elif pending:
            stack[-1].append((pending.pop(), value))
        else:
            pending.append(value)
    return stack[0]


def entries(path):
    for name, block in parse(path.read_text(encoding="utf-8", errors="replace")):
        if name != "game" or block is None:
            continue
        values = {}
        keys = []
        for field, value in block:
            if field in FIELDS and isinstance(value, str) and value.strip():
                values[field] = value.strip()
            elif field == "rom" and isinstance(value, list):
                for rom_field, rom_value in value:
                    if rom_field == "crc" and isinstance(rom_value, str):
                        keys.append(("crc", rom_value.upper()))
                    elif rom_field == "serial" and isinstance(rom_value, str):
                        keys.append(("serial", rom_value.upper()))
            elif field == "serial" and isinstance(value, str):
                keys.append(("serial", value.upper()))
        if values and keys:
            yield keys, values


def extract(database, output):
    metadat = database / "metadat"
    output.mkdir(parents=True, exist_ok=True)
    for system, dats in SYSTEMS.items():
        merged = {}
        names = (dats,) if isinstance(dats, str) else dats
        paths = [metadat / folder / f"{dat}.dat" for dat in names for folder in FOLDERS] + [metadat / f"{dat}.dat" for dat in names]
        # The Wii U's details are in its main dat (from GameTDB), which metadat/ does not split out.
        paths += [database / "dat" / f"{dat}.dat" for dat in names if system in MAIN_DAT_META]
        for path in paths:
            if not path.exists():
                continue
            for keys, values in entries(path):
                for key in dict.fromkeys(keys):
                    row = merged.setdefault(key, {})
                    for field, value in values.items():
                        row.setdefault(field, value)
        target = output / f"{system}.tsv"
        if not merged:
            target.unlink(missing_ok=True)
            continue
        with open(target, "w", encoding="utf-8", newline="") as handle:
            writer = csv.writer(handle, delimiter="\t", lineterminator="\n")
            writer.writerow(("kind", "key") + FIELDS)
            for (kind, key), row in sorted(merged.items()):
                writer.writerow((kind, key) + tuple(row.get(field, "") for field in FIELDS))
        print(f"{system}: {len(merged)}")


if __name__ == "__main__":
    root = Path(__file__).resolve().parents[2]
    extract(Path(sys.argv[1]), Path(sys.argv[2]) if len(sys.argv) > 2 else root / "data" / "gamedb" / "meta" / "libretro")
