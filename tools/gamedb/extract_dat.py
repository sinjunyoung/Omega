import re
import sys
from pathlib import Path

GAME = re.compile(r"^game \($(.*?)^\)$", re.M | re.S)
NAME = re.compile(r'^\s*name "(.*)"$', re.M)
REGION = re.compile(r'^\s*region "(.*)"$', re.M)
SERIAL = re.compile(r'^\s*serial "(.*)"$', re.M)
CRC = re.compile(r"\bcrc ([0-9A-Fa-f]{8})\b")
DISC_SUFFIX = re.compile(r"^([A-Z0-9]{2}-\d{3})-\d$")
# A PSN package's content ID in its file name (EP4235-PCSB01049_00-...): its title ID, for a game the dat gives no serial
CONTENT_ID = re.compile(r'rom \( name "[A-Z]{2}\d{4}-([A-Z]{4}\d{5})_\d\d-')
ROM_NAME = re.compile(r'rom \( name "([^"]+)"')


def nps_title_ids(path):
    """NoPayStation's PSV_GAMES.tsv: the title ID of each PSN package, by the file name of its PKG direct link."""
    result = {}
    with open(path, encoding="utf-8") as handle:
        header = handle.readline().rstrip("\n").split("\t")
        title, link = header.index("Title ID"), header.index("PKG direct link")
        for line in handle:
            cells = line.rstrip("\n").split("\t")
            if len(cells) > link and cells[link].endswith(".pkg"):
                result.setdefault(cells[link].rsplit("/", 1)[-1], cells[title])
    return result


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


def extract(dat, output, serial_dats=(), skip=(), nps=None):
    text = Path(dat).read_text(encoding="utf-8")
    extra = serials_by_crc(serial_dats)
    by_package = nps_title_ids(nps) if nps else {}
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
        if not serials:
            serials = list(dict.fromkeys(CONTENT_ID.findall(body)))
        if not serials:
            serials = list(dict.fromkeys(by_package[name] for name in ROM_NAME.findall(body) if name in by_package))
        for crc in crcs:
            serials += [value for value in extra.get(crc, []) if value not in serials]
        rows.append((name, region.group(1) if region else "", " ".join(serials), " ".join(crcs)))
    with open(output, "w", encoding="utf-8", newline="") as handle:
        handle.write("name\tregion\tserials\tcrcs\n")
        for row in rows:
            handle.write("\t".join(row) + "\n")
    print(f"{output}: {len(rows)} games")


if __name__ == "__main__":
    # usage: extract_dat.py <No-Intro or Redump dat> <output tsv> [metadat/serial dat ...] [--skip=DLC,Update,Unknown] [--nps=PSV_GAMES.tsv]
    # --skip leaves out games whose name has one of those tags (the Wii U eShop dat's DLC and updates).
    # --nps gives the Vita dat's serial-less PSN packages their title ID through NoPayStation's PSV_GAMES.tsv.
    options = [arg for arg in sys.argv[3:] if arg.startswith("--")]
    skip = tuple(tag for arg in options if arg.startswith("--skip=") for tag in arg[7:].split(",") if tag)
    nps = next((arg[6:] for arg in options if arg.startswith("--nps=")), None)
    extract(sys.argv[1], sys.argv[2], [arg for arg in sys.argv[3:] if not arg.startswith("--")], skip, nps)
