import sys
import zipfile
import xml.etree.ElementTree as ET
from pathlib import Path

PLATFORMS = {
    "Nintendo Entertainment System": "NES",
    "Super Nintendo Entertainment System": "SNES",
    "Nintendo Game Boy": "GB",
    "Nintendo Game Boy Color": "GBC",
    "Nintendo Game Boy Advance": "GBA",
    "Nintendo 64": "N64",
    "Nintendo DS": "NDS",
    "Nintendo 3DS": "N3DS",
    "Sega Genesis": "GENESIS",
    "Sony Playstation": "PS1",
    "Sony Playstation 2": "PS2",
    "Sony PSP": "PSP",
    "Sega CD": "SEGACD",
    "Sega Saturn": "SATURN",
    "Sega Dreamcast": "DC",
    "Nintendo GameCube": "GC",
    "Nintendo Wii": "WII",
    "Sega Naomi": "NAOMI",
    "Sega Naomi 2": "NAOMI2",
    "Microsoft Xbox": "XBOX",
    "WonderSwan": "WS",
    "WonderSwan Color": "WSC",
    "SNK Neo Geo Pocket": "NGP",
    "SNK Neo Geo Pocket Color": "NGPC",
    "NEC TurboGrafx-16": "PCE",
    "NEC TurboGrafx-CD": "PCECD",
    "Sega Master System": "SMS",
    "Sega Game Gear": "GG",
    "Nintendo Wii U": "WIIU",
    "Sony Playstation Vita": "VITA",
    "Arcade": "ARCADE",
}
SKIP = {"GameImage", "Emulator", "EmulatorPlatform", "GameController", "PlatformAlternateName"}


def clean(text):
    return (text or "").strip().replace("\t", " ").replace("\n", " ").replace("\r", " ")


class TsvWriter:
    def __init__(self, handle):
        self.handle = handle

    def writerow(self, row):
        self.handle.write("\t".join(row) + "\n")


def writer(path, header):
    handle = open(path, "w", encoding="utf-8", newline="")
    out = TsvWriter(handle)
    out.writerow(header)
    return handle, out


def extract(metadata_zip, output):
    output.mkdir(parents=True, exist_ok=True)
    games_handle, games = writer(output / "launchbox.tsv", ["id", "system", "name", "year", "developer", "publisher", "genres"])
    kept = set()
    alternates = []
    with zipfile.ZipFile(metadata_zip) as archive, archive.open("Metadata.xml") as xml:
        for _, element in ET.iterparse(xml):
            if element.tag == "Game":
                fields = {child.tag: clean(child.text) for child in element}
                system = PLATFORMS.get(fields.get("Platform", ""))
                year = fields.get("ReleaseYear") or fields.get("ReleaseDate", "")[:4]
                values = [year, fields.get("Developer", ""), fields.get("Publisher", ""), fields.get("Genres", "")]
                if system and any(values):
                    kept.add(fields.get("DatabaseID", ""))
                    games.writerow([fields.get("DatabaseID", ""), system, fields.get("Name", "")] + values)
                element.clear()
            elif element.tag == "GameAlternateName":
                fields = {child.tag: clean(child.text) for child in element}
                if fields.get("AlternateName"):
                    alternates.append((fields.get("DatabaseID", ""), fields["AlternateName"]))
                element.clear()
            elif element.tag in SKIP:
                element.clear()
    games_handle.close()
    alt_handle, alt = writer(output / "launchbox_alt.tsv", ["id", "name"])
    for database_id, name in alternates:
        if database_id in kept:
            alt.writerow([database_id, name])
    alt_handle.close()
    print(f"{len(kept)} games")


if __name__ == "__main__":
    root = Path(__file__).resolve().parents[2]
    extract(Path(sys.argv[1]), Path(sys.argv[2]) if len(sys.argv) > 2 else root / "data" / "gamedb" / "meta")
