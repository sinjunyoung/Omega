import csv
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def main(dat, output):
    root = ET.parse(dat).getroot()
    rows = []
    for game in root.iter("game"):
        rows.append({
            "romset": game.get("name"),
            "parent": game.get("cloneof") or "",
            "bios": "1" if game.get("isbios") == "yes" else "0",
            "description": (game.findtext("description") or "").strip(),
            "year": (game.findtext("year") or "").strip(),
            "manufacturer": (game.findtext("manufacturer") or "").strip(),
        })
    rows.sort(key=lambda row: row["romset"])
    with open(output, "w", encoding="utf-8", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=["romset", "parent", "bios", "description", "year", "manufacturer"], delimiter="\t")
        writer.writeheader()
        writer.writerows(rows)
    print(f"{output}: {len(rows)} sets")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
