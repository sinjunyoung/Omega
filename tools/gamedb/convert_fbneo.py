import csv
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def board_of(game, games):
    seen = set()
    current = game
    while current is not None and current.get("name") not in seen:
        seen.add(current.get("name"))
        parent = games.get(current.get("romof") or "")
        if parent is None:
            return ""
        if parent.get("isbios") == "yes":
            return parent.get("name")
        current = parent
    return ""


def main(dat, output):
    root = ET.parse(dat).getroot()
    games = {game.get("name"): game for game in root.iter("game")}
    rows = []
    for game in root.iter("game"):
        rows.append({
            "romset": game.get("name"),
            "parent": game.get("cloneof") or "",
            "bios": "1" if game.get("isbios") == "yes" else "0",
            "description": (game.findtext("description") or "").strip(),
            "year": (game.findtext("year") or "").strip(),
            "manufacturer": (game.findtext("manufacturer") or "").strip(),
            "board": board_of(game, games),
        })
    rows.sort(key=lambda row: row["romset"])
    with open(output, "w", encoding="utf-8", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=["romset", "parent", "bios", "description", "year", "manufacturer", "board"], delimiter="\t")
        writer.writeheader()
        writer.writerows(rows)
    print(f"{output}: {len(rows)} sets")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
