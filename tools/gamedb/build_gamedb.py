import csv
import re
import sqlite3
import sys
from pathlib import Path

import openpyxl

HANGUL = re.compile("[가-힣]")
VALID_CODE = re.compile("^[A-Z0-9]{4}$")
REGION_TAGS = {
    "U": "USA", "J": "Japan", "E": "Europe", "K": "Korea", "F": "France", "G": "Germany",
    "S": "Spain", "I": "Italy", "C": "China", "A": "Australia", "UE": "USA, Europe", "JU": "Japan, USA",
    "W": "World",
}
REGION_WORDS = {
    "USA", "Japan", "Europe", "Korea", "World", "France", "Germany", "Spain", "Italy", "China",
    "Australia", "Taiwan", "Asia", "Brazil", "Netherlands", "Sweden", "Canada", "Russia",
}
DS_REGIONS = {"NTSC-U": "USA", "NTSC-J": "Japan", "PAL": "Europe", "NTSC-K": "Korea", "NTSC-T": "Taiwan", "PAL-R": "Russia"}


def split_name(file_name):
    stem = re.sub(r"\.[A-Za-z0-9]+$", "", file_name or "")
    title = re.split(r"\s[\(\[]", stem, maxsplit=1)[0].strip()
    region = None
    for tag in re.findall(r"\(([^)]*)\)", stem):
        parts = [p.strip() for p in tag.split(",")]
        if tag in REGION_TAGS:
            region = REGION_TAGS[tag]
            break
        if parts and all(p in REGION_WORDS for p in parts):
            region = ", ".join(parts)
            break
    return title or stem, region


def name_priority(file_name):
    bad = re.search(r"\[(T[+-]|h|a\d*|b\d*|p\d*|o\d*|f\d*|t\d*)[^\]]*\]", file_name or "")
    if bad:
        return 0
    if "[!]" in (file_name or ""):
        return 2
    if re.search(r"\((USA|Japan|Europe|Korea|World)", file_name or ""):
        return 3
    return 1


def local_title(value):
    return value.strip() if value and value.strip() else None


def normalize_serial(serial):
    return re.sub(r"[^A-Z0-9]", "", serial.upper())


def load_korean_titles(source):
    path = source / "korean_titles.xlsx"
    titles = {}
    if not path.exists():
        return titles
    sheets = {"PSP": "PSP", "Nintendo DS": "NDS", "PlayStation": "PS1"}
    workbook = openpyxl.load_workbook(path, read_only=True)
    for sheet in workbook.worksheets:
        system = sheets.get(sheet.title)
        if not system:
            continue
        for row in list(sheet.iter_rows(values_only=True))[1:]:
            code, name = row[0], row[1]
            if code and name and HANGUL.search(str(name)):
                titles[(system, normalize_serial(str(code)))] = str(name).strip()
    return titles


HACK_SUFFIX = re.compile(r"\s+(Trainer Menu|Trainer Intro|Intro|Trainer|Cracktro)\s+by\s+.*$")
GB_FAMILY = {"GB", "GBC", "GBA"}


def base_title(title):
    return HACK_SUFFIX.sub("", title).strip()


def load_gb_korean_titles(source):
    path = source / "ko_titles_gb.tsv"
    titles = {}
    if not path.exists():
        return titles
    with open(path, encoding="utf-8") as handle:
        for row in csv.DictReader(handle, delimiter="\t"):
            if row["title"] and row["title_ko"]:
                titles[row["title"]] = row["title_ko"].strip()
    return titles


def korean_title(system, code, title, local, korean, gb_korean):
    if code and (system, code) in korean:
        return korean[(system, code)]
    if local and HANGUL.search(local):
        return local
    if system in GB_FAMILY:
        return gb_korean.get(base_title(title), local)
    return local


def build(source, output):
    output.unlink(missing_ok=True)
    db = sqlite3.connect(output)
    db.executescript(
        """
        CREATE TABLE games (
            system TEXT NOT NULL,
            code TEXT,
            crc32 INTEGER,
            title TEXT NOT NULL,
            title_local TEXT,
            region TEXT,
            priority INTEGER NOT NULL DEFAULT 1
        );
        CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT);
        """
    )
    rows = []

    sheet = openpyxl.load_workbook(source / "gb_gbc_gba.xlsx", read_only=True).worksheets[0]
    for row in list(sheet.iter_rows(values_only=True))[1:]:
        kind, rom_name, code, crc_hex = row[3], row[2], row[5], row[8]
        system = {"GBA": "GBA", "GB": "GB", "GBC": "GBC", "GBC_ONLY": "GBC"}.get(kind)
        if not system or not rom_name:
            continue
        title, region = split_name(rom_name)
        code = code if code and VALID_CODE.match(code) else None
        crc = int(crc_hex, 16) if crc_hex else None
        rows.append((system, code, crc, title, None, region, name_priority(rom_name)))

    nointro = sqlite3.connect(source / "nointro_gba.db")
    for name, crc in nointro.execute(
        "SELECT g.name, r.crc32 FROM roms r JOIN games g USING (gid) JOIN gamedb d USING (dbid) "
        "WHERE d.name = 'Nintendo - Game Boy Advance' AND g.name NOT LIKE '[BIOS]%'"
    ):
        title, region = split_name(name)
        rows.append(("GBA", None, crc & 0xFFFFFFFF, title, None, region, 4))

    sheet = openpyxl.load_workbook(source / "nds_dstdb.xlsx", read_only=True).worksheets[0]
    for row in list(sheet.iter_rows(values_only=True))[1:]:
        code, name, name_en, region, rom = row[0], row[1], row[2], row[8], row[9]
        if not code or not VALID_CODE.match(str(code)) or not (name_en or name):
            continue
        crc_match = re.search(r"CRC:\s*([0-9a-fA-F]{8})", rom or "")
        crc = int(crc_match.group(1), 16) if crc_match else None
        rows.append(("NDS", code, crc, (name_en or name).strip(), local_title(name), DS_REGIONS.get(region, region or None), 3))

    with open(source / "ps1.csv", encoding="utf-8-sig") as handle:
        for row in csv.DictReader(handle):
            serial = normalize_serial(row.get("Serial") or row.get("ID") or "")
            if not serial or not row.get("ETitle"):
                continue
            rows.append(("PS1", serial, None, row["ETitle"].strip(), local_title(row.get("LTitle")), row.get("Region") or None, 3))

    with open(source / "redump_psp.csv", encoding="utf-8-sig") as handle:
        for row in csv.DictReader(handle):
            names = [n.strip() for n in (row.get("Title") or "").split("\n") if n.strip()]
            if not names:
                continue
            for serial in re.split(r"[,/]", (row.get("Serial") or "").replace("…", "")):
                serial = normalize_serial(serial)
                if serial:
                    rows.append(("PSP", serial, None, names[0], names[1] if len(names) > 1 else None, row.get("Region") or None, 3))

    korean = load_korean_titles(source)
    gb_korean = load_gb_korean_titles(source)
    rows = [
        (system, code, crc, title, korean_title(system, code, title, local, korean, gb_korean), region, priority)
        for system, code, crc, title, local, region, priority in rows
    ]
    db.executemany("INSERT INTO games VALUES (?, ?, ?, ?, ?, ?, ?)", rows)
    db.executescript(
        """
        CREATE INDEX games_code ON games (system, code);
        CREATE INDEX games_crc ON games (crc32);
        """
    )
    db.execute("INSERT INTO meta VALUES ('rows', ?)", (str(len(rows)),))
    db.commit()
    db.execute("VACUUM")
    db.close()
    return len(rows)


if __name__ == "__main__":
    root = Path(__file__).resolve().parents[2]
    source = Path(sys.argv[1]) if len(sys.argv) > 1 else root / "data" / "gamedb"
    output = Path(sys.argv[2]) if len(sys.argv) > 2 else root / "app" / "src" / "main" / "assets" / "gamedb.sqlite"
    count = build(source, output)
    print(f"{output}: {count} rows")
