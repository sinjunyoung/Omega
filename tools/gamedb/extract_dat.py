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


def extract(dat, output):
    text = Path(dat).read_text(encoding="utf-8")
    rows = []
    for body in GAME.findall(text):
        name = NAME.search(body).group(1)
        region = REGION.search(body)
        serial = SERIAL.search(body)
        crcs = []
        for crc in CRC.findall(body):
            if crc.upper() not in crcs:
                crcs.append(crc.upper())
        rows.append((name, region.group(1) if region else "", " ".join(serials_of(serial.group(1)) if serial else []), " ".join(crcs)))
    with open(output, "w", encoding="utf-8", newline="") as handle:
        handle.write("name\tregion\tserials\tcrcs\n")
        for row in rows:
            handle.write("\t".join(row) + "\n")
    print(f"{output}: {len(rows)} games")


if __name__ == "__main__":
    extract(sys.argv[1], sys.argv[2])
