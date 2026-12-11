import re
import sqlite3
import sys
from pathlib import Path

HANGUL = re.compile("[가-힣]")
MAME_PLATFORM = 75


def main(database, output):
    db = sqlite3.connect(database)
    rows = db.execute("SELECT GameCode, Name FROM Games WHERE PlatformId = ?", (MAME_PLATFORM,)).fetchall()
    titles = sorted({(code.strip().lower(), name.strip()) for code, name in rows if code and name and HANGUL.search(name)})
    with open(output, "w", encoding="utf-8", newline="") as handle:
        handle.write("romset\ttitle_ko\n")
        for code, name in titles:
            handle.write(f"{code}\t{name}\n")
    print(f"{output}: {len(titles)} titles")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
