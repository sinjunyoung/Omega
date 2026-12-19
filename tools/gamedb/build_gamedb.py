import csv
import hashlib
import re
import sqlite3
import sys
import unicodedata
from collections import defaultdict
from pathlib import Path

import openpyxl

HANGUL = re.compile("[가-힣]")
VALID_CODE = re.compile("^[A-Z0-9]{4}$")
TAGS = re.compile(r"\s*[\(\[\{][^\)\]\}]*[\)\]\}]")
THUMB_INVALID = re.compile(r"[&*/:`<>?\\|\"]")
HACK_SUFFIX = re.compile(r"\s+(Trainer Menu|Trainer Intro|Intro|Trainer|Cracktro)\s+by\s+.*$")
BAD_TAGS = re.compile(r"\((Proto|Beta|Demo|Sample|Kiosk|Pirate|Unl|Hack|Aftermarket|Program|Debug|Test|Promo)[^)]*\)", re.I)
SCHEMA = "4"
COMPANY_ROLES = ("developer", "publisher")
REGION_RANK = ["Korea", "Japan", "USA", "World", "Europe", "Asia", "Taiwan", "China"]

SYSTEMS = {
    "NES": ("Nintendo - Nintendo Entertainment System", "Nintendo_-_Nintendo_Entertainment_System"),
    "SNES": ("Nintendo - Super Nintendo Entertainment System", "Nintendo_-_Super_Nintendo_Entertainment_System"),
    "GB": ("Nintendo - Game Boy", "Nintendo_-_Game_Boy"),
    "GBC": ("Nintendo - Game Boy Color", "Nintendo_-_Game_Boy_Color"),
    "GBA": ("Nintendo - Game Boy Advance", "Nintendo_-_Game_Boy_Advance"),
    "N64": ("Nintendo - Nintendo 64", "Nintendo_-_Nintendo_64"),
    "NDS": ("Nintendo - Nintendo DS", "Nintendo_-_Nintendo_DS"),
    "N3DS": ("Nintendo - Nintendo 3DS", "Nintendo_-_Nintendo_3DS"),
    "GENESIS": ("Sega - Mega Drive - Genesis", "Sega_-_Mega_Drive_-_Genesis"),
    "PS1": ("Sony - PlayStation", "Sony_-_PlayStation"),
    "PS2": ("Sony - PlayStation 2", "Sony_-_PlayStation_2"),
    "PSP": ("Sony - PlayStation Portable", "Sony_-_PlayStation_Portable"),
    "SEGACD": ("Sega - Mega-CD - Sega CD", "Sega_-_Mega-CD_-_Sega_CD"),
    "SATURN": ("Sega - Saturn", "Sega_-_Saturn"),
    "DC": ("Sega - Dreamcast", "Sega_-_Dreamcast"),
    "GC": ("Nintendo - GameCube", "Nintendo_-_GameCube"),
    "WII": ("Nintendo - Wii", "Nintendo_-_Wii"),
    "WIIU": ("Nintendo - Wii U", "Nintendo_-_Wii_U"),
    "XBOX": ("Microsoft - Xbox", "Microsoft_-_Xbox"),
    "XBOX360": ("Microsoft - Xbox 360", "Microsoft_-_Xbox_360"),
    "VITA": ("Sony - PlayStation Vita", "Sony_-_PlayStation_Vita"),
    "MSX": ("Microsoft - MSX", "Microsoft_-_MSX"),
    "WS": ("Bandai - WonderSwan", "Bandai_-_WonderSwan"),
    "WSC": ("Bandai - WonderSwan Color", "Bandai_-_WonderSwan_Color"),
    "NGP": ("SNK - Neo Geo Pocket", "SNK_-_Neo_Geo_Pocket"),
    "NGPC": ("SNK - Neo Geo Pocket Color", "SNK_-_Neo_Geo_Pocket_Color"),
    "PCE": ("NEC - PC Engine - TurboGrafx 16", "NEC_-_PC_Engine_-_TurboGrafx_16"),
    "PCECD": ("NEC - PC Engine CD - TurboGrafx-CD", "NEC_-_PC_Engine_CD_-_TurboGrafx-CD"),
    "SMS": ("Sega - Master System - Mark III", "Sega_-_Master_System_-_Mark_III"),
    "GG": ("Sega - Game Gear", "Sega_-_Game_Gear"),
}
# Systems whose games come from more than one dat; Omega's MSX holds MSX and MSX2 games because a ROM does not say which it needs.
EXTRA_DATS = {"MSX": [("Microsoft - MSX2", "Microsoft_-_MSX2")], "WIIU": [("Nintendo - Wii U (Digital)", "Nintendo_-_Wii_U")], "XBOX360": [("Microsoft - Xbox 360 (Digital)", "Microsoft_-_Xbox_360")]}
# Wii U games are looked up by the four-character product code (ALZP of WUP-P-ALZP), which the disc header and
# meta.xml both carry; GameTDB's six-character IDs add the maker code (ALZP01), which neither does on its own.
SERIAL_LENGTH = {"WIIU": 4}
# GameTDB names the Wii U discs its own way (a colon, no language tags), so their box art is found by title and region;
# libretro-thumbnails names many PC Engine games as older No-Intro and Redump dats did (Mezase Hotel Ou!!), found the same way.
THUMB_BY_TITLE = {"WIIU", "NGP", "NGPC", "PCE", "PCECD", "SMS", "GG"}
# Neo Geo Pocket games are found by the catalog number in the ROM header, which every revision of a game shares, but the
# No-Intro dat leaves it off some revisions: those take it from a revision that has it.
SERIAL_FROM_REVISIONS = {"NGP", "NGPC"}
# Games the dat has no serial for in any revision. Fatal Fury First Contact is NEOP00111 in libretro-database's
# metadat/serial, whose NEOP numbers are the header catalog number followed by a region digit.
EXTRA_SERIALS = {"NGPC": {"Fatal Fury - First Contact - Pocket Fighting Series": ["0011"]}}
# Titles No-Intro renamed after libretro-thumbnails named its images: dat title -> image title.
THUMB_TITLE_ALIASES = {
    "NGPC": {
        "Fatal Fury - First Contact - Pocket Fighting Series": "Fatal Fury F-Contact - Pocket Fighting Series",
        "Neo 21 - Pocket Casino Series": "Neo 21 - Real Casino Series",
        "Neo Baccarat - Pocket Casino Series": "Neo Baccarat - Real Casino Series",
        "Neo Cherry Master Color - Pocket Casino Series": "Neo Cherry Master Color - Real Casino Series",
        "Neo Dragon's Wild - Pocket Casino Series": "Neo Dragon's Wild - Real Casino Series",
        "Neo Mystery Bonus - Pocket Casino Series": "Neo Mystery Bonus - Real Casino Series",
        "Neo Turf Masters - Pocket Sports Series": "Neo Turf Masters",
        "Pachi-Slot Aruze Oukoku - Porcano 2": "Pachi-Slot Aruze Oukoku Pocket - Porcano 2",
        "Pachi-Slot Aruze Oukoku Pocket - Ohanabi": "Pachi-Slot Aruze Oukoku Pocket - Oohanabi",
    },
}
REDUMP_FILES = {"PS2": "redump_ps2.csv", "SEGACD": "redump_mcd.csv", "SATURN": "redump_ss.csv", "DC": "redump_dc.csv", "GC": "redump_gc.csv", "WII": "redump_wii.csv"}
NINTENDO_DISC = {"GC", "WII"}
NAOMI_BIOS = {"naomi": "NAOMI", "naomi-ko-h": "NAOMI", "naomi-jp-d": "NAOMI", "f355bios": "NAOMI", "f355dlx": "NAOMI", "airlbios": "NAOMI", "hod2bios": "NAOMI", "naomi2": "NAOMI2"}
NAOMI_THUMBS = {"NAOMI": "Sega_-_Naomi", "NAOMI2": "Sega_-_Naomi_2"}
GB_FAMILY = {"GB", "GBC"}
COMPANY_SPLIT = re.compile(r"\s+/\s+|\s*;\s*|,\s+(?!(?:Inc|Ltd|LLC|Co|Corp|S\.A|K\.K)\b)")
COMPANY_SUFFIX = re.compile(r"[,\s]+(Inc\.?|Incorporated|Corporation|Corp\.?|Co\.?,?\s*Ltd\.?|Co\.|Ltd\.?|Limited|LLC|GmbH|K\.K\.|S\.A\.|S\.r\.l\.)$", re.I)
COMPANY_SKIP = {"", "unknown", "<unknown>", "n/a", "none", "bootleg", "hack", "homebrew", "various", "-"}
GENRE_SPLIT = re.compile(r"\s*[/,;]\s*")
GENRE_CLEAN = re.compile(r"\s*\([^)]*\)")
GENRE_PRIMARY_ONLY = {"mini games"}
CATVER_MATURE = re.compile(r"\s*\*\s*Mature\s*\*\s*")
YEAR = re.compile(r"^(19[5-9]\d|20[0-4]\d)")


def base_title(name):
    return HACK_SUFFIX.sub("", TAGS.sub("", name)).strip()


def name_key(text):
    text = unicodedata.normalize("NFKD", text)
    text = unicodedata.normalize("NFC", "".join(ch for ch in text if not unicodedata.combining(ch))).lower()
    text = TAGS.sub(" ", text)
    text = text.replace("&", " and ")
    text = re.sub(r"\bthe\b", " ", text)
    return re.sub(r"[^a-z0-9가-힣]", "", text)


def id_key(value):
    value = re.sub(r"[^A-Z0-9]", "", value.upper())
    return value[2:] if value.startswith("GM") and len(value) > 8 else value


def system_id(system, value):
    key = id_key(value)
    return key[:SERIAL_LENGTH[system]] if system in SERIAL_LENGTH else key


def disc_serial(system, value):
    value = value.strip()
    if system in NINTENDO_DISC:
        match = re.search(r"(?:DOL|RVL)-([A-Z0-9]{4})", value.upper())
        return match.group(1) if match else None
    value = re.sub(r"\s+", "", re.sub(r"\(.*?\)", "", value)).strip("-")
    return value or None


def thumb_name(name):
    return THUMB_INVALID.sub("_", name)


def region_of(name, region):
    if region:
        return region.split(",")[0].strip()
    match = re.search(r"\((USA|Japan|Europe|Korea|World|Asia|Taiwan|China)", name)
    return match.group(1) if match else None


def priority_of(name, region):
    score = 100
    if BAD_TAGS.search(name):
        score -= 60
    if "(Rev" in name or "(v1" in name:
        score += 1
    primary = region_of(name, region)
    if primary in REGION_RANK:
        score += len(REGION_RANK) - REGION_RANK.index(primary)
    return score


class Builder:
    def __init__(self):
        self.games = []
        self.ids = set()
        self.names = set()
        self.by_crc = defaultdict(list)
        self.by_id = {}

    def add_game(self, system, name, region, title_ko=None, thumb=None):
        game_id = len(self.games) + 1
        self.games.append({
            "id": game_id, "system": system, "name": name, "title": base_title(name),
            "title_ko": title_ko, "region": region_of(name, region), "thumb": thumb,
            "priority": priority_of(name, region),
            "year": None, "developer": [], "publisher": [], "genres": [],
        })
        return game_id

    def game(self, game_id):
        return self.games[game_id - 1]

    def add_id(self, system, kind, value, game_id, extra=""):
        key = id_key(value) if kind == "id" else value
        if key:
            self.ids.add((system, kind, key, extra, game_id))
            if kind == "id":
                self.by_id.setdefault((system, key), game_id)

    def add_name(self, system, text, game_id):
        key = name_key(text or "")
        if key:
            self.names.add((system, key, game_id))

    def set_korean(self, game_id, title, any_script=False):
        if title and (any_script or HANGUL.search(title)):
            game = self.game(game_id)
            if not game["title_ko"]:
                game["title_ko"] = clean_korean(title)


def clean_korean(title):
    return re.sub(r"\s+", " ", unicodedata.normalize("NFKC", title)).strip()


def load_dat(source, builder):
    sources = [(system, dat, repo) for system, (dat, repo) in SYSTEMS.items()]
    sources += [(system, dat, repo) for system, extra in EXTRA_DATS.items() for dat, repo in extra]
    for system, dat, repo in sources:
        thumbs = set((source / "thumbs" / f"{repo}.txt").read_text(encoding="utf-8").splitlines())
        by_title = {}
        any_region = {}
        aliases = THUMB_TITLE_ALIASES.get(system, {})
        if system in THUMB_BY_TITLE:
            # Same title and region first; then the same title in any region, a release before a demo or beta.
            for thumb in sorted(thumbs, key=lambda value: (bool(BAD_TAGS.search(value)), value)):
                by_title.setdefault((name_key(base_title(thumb)), region_of(thumb, None)), thumb)
                any_region.setdefault(name_key(base_title(thumb)), thumb)
        with open(source / "dat" / f"{dat}.tsv", encoding="utf-8") as handle:
            rows = list(csv.DictReader(handle, delimiter="\t"))
        serials_by_title = defaultdict(list)
        for title, serials in EXTRA_SERIALS.get(system, {}).items():
            serials_by_title[title] += serials
        if system in SERIAL_FROM_REVISIONS:
            for row in rows:
                for serial in row["serials"].split():
                    if serial not in serials_by_title[base_title(row["name"])]:
                        serials_by_title[base_title(row["name"])].append(serial)
        for row in rows:
            if not row["serials"].split():
                row["serials"] = " ".join(serials_by_title.get(base_title(row["name"]), []))
            name = row["name"]
            thumb = thumb_name(name)
            if thumb not in thumbs and system in THUMB_BY_TITLE:
                title = base_title(name)
                key = name_key(aliases.get(title, title))
                thumb = by_title.get((key, region_of(name, row["region"]))) or any_region.get(key)
            game_id = builder.add_game(system, name, row["region"], thumb=thumb if thumb in thumbs else None)
            builder.add_name(system, base_title(name), game_id)
            for serial in row["serials"].split():
                builder.add_id(system, "id", system_id(system, serial), game_id)
            for crc in row["crcs"].split():
                builder.by_crc[(system, crc)].append(game_id)


ARCADE_DAT = "FBNeo - Arcade Games.tsv"
ARCADE_THUMBS = "FBNeo_-_Arcade_Games"
ARCADE_REGION = re.compile(r"\b(World|USA|US|Japan|Europe|Euro|Asia|Korea|Taiwan|China|Hong Kong|Brazil)\b")
ARCADE_TITLE = re.compile(r"\s*\(.*$")


def arcade_thumb_key(text):
    return name_key(text.split(" (")[0])


def arcade_title(text):
    return ARCADE_TITLE.sub("", text).strip()


def load_arcade(source, builder):
    path = source / "arcade" / ARCADE_DAT
    if not path.exists():
        return
    thumbs = (source / "thumbs" / f"{ARCADE_THUMBS}.txt").read_text(encoding="utf-8").splitlines()
    exact = set(thumbs)
    by_title = defaultdict(list)
    for thumb in thumbs:
        by_title[arcade_thumb_key(thumb)].append(thumb)
    with open(path, encoding="utf-8") as handle:
        rows = list(csv.DictReader(handle, delimiter="\t"))
    korean = load_title_file(source / "arcade" / "ko_titles_arcade.tsv")
    descriptions = {row["romset"]: row["description"] or row["romset"] for row in rows}
    parents = {row["romset"]: row["parent"] for row in rows}
    thumbs_by_set = {}
    for row in rows:
        description = row["description"] or row["romset"]
        thumb = thumb_name(description)
        if thumb not in exact:
            candidates = by_title.get(arcade_thumb_key(description), [])
            thumb = candidates[0] if candidates else None
        thumbs_by_set[row["romset"]] = thumb
    for row in rows:
        description = row["description"] or row["romset"]
        thumb = thumbs_by_set[row["romset"]] or thumbs_by_set.get(row["parent"])
        region_match = ARCADE_REGION.search(description)
        region = {"US": "USA", "Euro": "Europe"}.get(region_match.group(1), region_match.group(1)) if region_match else None
        game_id = builder.add_game("ARCADE", description, region, thumb=thumb)
        game = builder.game(game_id)
        game["priority"] = 200 if not row["parent"] else 100
        parent = parents.get(row["romset"]) or ""
        title_ko = korean.get(arcade_title(description)) or korean.get(arcade_title(descriptions.get(parent, "")))
        if title_ko:
            builder.set_korean(game_id, title_ko)
        kind = "bios" if row["bios"] == "1" else "id"
        builder.add_id("ARCADE", kind, row["romset"].upper() if kind == "id" else row["romset"].lower(), game_id, row["parent"])
        if kind == "id":
            builder.add_name("ARCADE", description, game_id)
        if kind == "id" and row.get("board"):
            builder.add_id("ARCADE", "board", row["romset"].upper(), game_id, row["board"])


def load_naomi(source, builder):
    path = source / "arcade" / "naomi_sets.tsv"
    with open(path, encoding="utf-8") as handle:
        rows = [row for row in csv.DictReader(handle, delimiter="\t") if row["bios"] in NAOMI_BIOS]
    for system in sorted(set(NAOMI_BIOS.values())):
        thumbs = (source / "thumbs" / f"{NAOMI_THUMBS[system]}.txt").read_text(encoding="utf-8").splitlines()
        exact = set(thumbs)
        by_title = defaultdict(list)
        for thumb in thumbs:
            by_title[arcade_thumb_key(thumb)].append(thumb)
        for row in rows:
            if NAOMI_BIOS[row["bios"]] != system:
                continue
            description = row["description"].replace("\\'", "'")
            thumb = thumb_name(description)
            if thumb not in exact:
                candidates = by_title.get(arcade_thumb_key(description), [])
                thumb = candidates[0] if candidates else None
            region_match = ARCADE_REGION.search(description)
            region = {"US": "USA", "Euro": "Europe"}.get(region_match.group(1), region_match.group(1)) if region_match else None
            game_id = builder.add_game(system, description, region, thumb=thumb)
            builder.game(game_id)["priority"] = 200 if not row["parent"] else 100
            builder.add_id(system, "id", row["romset"].upper(), game_id, row["parent"])
            builder.add_name(system, description, game_id)
            builder.add_name(system, row["romset"], game_id)


def load_redump(source, builder):
    for system, file_name in REDUMP_FILES.items():
        with open(source / "redump" / file_name, encoding="utf-8-sig") as handle:
            for row in csv.DictReader(handle):
                names = [n.strip() for n in (row.get("Title") or "").split("\n") if n.strip()]
                if not names:
                    continue
                for part in (row.get("Serial") or "").replace("…", "").split(","):
                    serial = disc_serial(system, part)
                    if serial and id_key(serial):
                        game_id = link_or_add(builder, system, serial, names[0], row.get("Region"))
                        if len(names) > 1:
                            builder.add_name(system, names[1], game_id)
                            builder.set_korean(game_id, names[1])


def load_pcsx2_index(source, builder):
    with open(source / "pcsx2_gameindex.tsv", encoding="utf-8") as handle:
        for row in csv.DictReader(handle, delimiter="\t"):
            name = re.sub(r"\s+", " ", unicodedata.normalize("NFKC", row["name"])).strip()
            game_id = link_or_add(builder, "PS2", row["serial"], row["name_en"].strip() or name, row["region"] or None)
            builder.add_name("PS2", base_title(name), game_id)
            if row["region"] == "Korea":
                builder.set_korean(game_id, base_title(name))


def wii_tdb_system(code, rom):
    """GameTDB's Wii list holds GameCube discs (G, D, P) too; a .wad (WiiWare, Virtual Console, channels) is always the Wii's,
    whatever its first letter (D and P are WiiWare demos and TurboGrafx games there)."""
    if ".wad" in str(rom or "").lower():
        return "WII"
    return "GC" if code[0] in "GDP" else "WII"


WAD_REGIONS = {"NTSC-U": "USA", "PAL": "Europe", "PAL-R": "Europe", "NTSC-J": "Japan", "NTSC-K": "Korea", "NTSC-T": "Taiwan"}


def load_wiitdb(source, builder):
    sheet = openpyxl.load_workbook(source / "wiitdb.xlsx", read_only=True).worksheets[0]
    for row in list(sheet.iter_rows(values_only=True))[1:]:
        code, name, name_en, region = row[0], row[1], row[2], row[8]
        if not code or len(str(code)) < 4 or not (name_en or name):
            continue
        code = str(code)[:4].upper()
        system = wii_tdb_system(code, row[9])
        game_id = builder.by_id.get((system, code))
        if game_id is None and system == "WII" and ".wad" in str(row[9] or "").lower() and VALID_CODE.match(code):
            # The Redump dat has discs only: a WAD's game is added from GameTDB, found by the 4-character title ID
            # (the low half of the TMD's title ID), which the app reads out of the .wad.
            wad_region = WAD_REGIONS.get(str(region or ""))
            title = str(name_en or name).strip()
            game_id = builder.add_game("WII", f"{title} ({wad_region})" if wad_region else title, wad_region)
            builder.add_id("WII", "id", code, game_id)
            builder.add_name("WII", title, game_id)
        if game_id is None:
            continue
        if name:
            builder.add_name(system, str(name).strip(), game_id)
        if region == "NTSC-K" and name:
            builder.set_korean(game_id, str(name).strip())


TDB_REGIONS = {"NTSC-U": "USA", "PAL": "Europe", "PAL-R": "Europe", "NTSC-J": "Japan"}


def load_wiiutdb(source, builder):
    """GameTDB's Wii U list: product codes for the eShop titles too, which the No-Intro dat names but does not number."""
    by_title = {}
    for game in builder.games:
        if game["system"] == "WIIU":
            by_title.setdefault((name_key(game["title"]), game["region"]), game["id"])
    sheet = openpyxl.load_workbook(source / "wiiutdb.xlsx", read_only=True).worksheets[0]
    for row in list(sheet.iter_rows(values_only=True))[1:]:
        code = str(row[0] or "")[:4].upper()
        name, name_en, region = (str(row[1] or "").strip(), str(row[2] or "").strip(), TDB_REGIONS.get(str(row[8] or "")))
        if not VALID_CODE.match(code) or not (name_en or name):
            continue
        game_id = builder.by_id.get(("WIIU", code)) or by_title.get((name_key(name_en), region))
        if game_id is None:
            game_id = builder.add_game("WIIU", f"{name_en or name} ({region})" if region else name_en or name, region)
            builder.add_name("WIIU", name_en or name, game_id)
        builder.add_id("WIIU", "id", code, game_id)
        if name:
            builder.add_name("WIIU", name, game_id)


# x360db rows that are not games: videos, avatar items, marketplace entries
X360DB_NOT_GAMES = {
    "xbox live marketplace", "independent & music videos", "music and short videos", "avatar", "tv shows",
    "behind the scenes", "more entertainment", "gaming community videos", "music videos", "movie trailers",
    "movie trailers and short films", "game tips and support videos", "animation and machinima",
}


def x360db_rows(source):
    path = source / "meta" / "x360db.tsv"
    if not path.exists():
        return []
    with open(path, encoding="utf-8") as handle:
        return list(csv.DictReader(handle, delimiter="\t", quoting=csv.QUOTE_NONE))


def load_x360db(source, builder):
    """Xbox 360 titles x360db has and the Redump and No-Intro dats do not (Japanese discs, Arcade titles), by title ID."""
    for row in x360db_rows(source):
        ids = row["ids"].split()
        genres = {genre.strip().lower() for genre in row["genres"].split(";") if genre.strip()}
        if not ids or not row["name"] or (genres and genres <= X360DB_NOT_GAMES):
            continue
        if any((("XBOX360", system_id("XBOX360", value)) in builder.by_id) for value in ids):
            continue
        game_id = builder.add_game("XBOX360", row["name"], None)
        builder.add_name("XBOX360", base_title(row["name"]), game_id)
        for value in ids:
            builder.add_id("XBOX360", "id", system_id("XBOX360", value), game_id)


def fill_thumbnails(builder):
    best = {}
    for game in builder.games:
        if game["thumb"]:
            key = (game["system"], name_key(game["title"]))
            current = best.get(key)
            if current is None or game["priority"] > current["priority"]:
                best[key] = game
    for game in builder.games:
        if not game["thumb"]:
            match = best.get((game["system"], name_key(game["title"])))
            if match:
                game["thumb"] = match["thumb"]


KOREAN_TITLE_FILES = {"GB": "ko_titles_gb.tsv", "GBC": "ko_titles_gb.tsv", "GBA": "ko_titles_gb.tsv", "SNES": "ko_titles_snes.tsv", "NES": "ko_titles_nes.tsv", "PS1": "ko_titles_ps1.tsv", "PS2": "ko_titles_ps2.tsv", "NDS": "ko_titles_nds.tsv", "N3DS": "ko_titles_3ds.tsv", "GENESIS": "ko_titles_md.tsv", "N64": "ko_titles_n64.tsv", "PSP": "ko_titles_psp.tsv", "SEGACD": "ko_titles_segacd.tsv", "DC": "ko_titles_dc.tsv", "GC": "ko_titles_gc.tsv", "SATURN": "ko_titles_saturn.tsv", "WII": "ko_titles_wii.tsv", "WIIU": "ko_titles_wiiu.tsv", "XBOX": "ko_titles_xbox.tsv", "XBOX360": "ko_titles_xbox360.tsv", "VITA": "ko_titles_vita.tsv", "MSX": "ko_titles_msx.tsv", "WS": "ko_titles_ws.tsv", "WSC": "ko_titles_ws.tsv", "NGP": "ko_titles_ngp.tsv", "NGPC": "ko_titles_ngp.tsv", "PCE": "ko_titles_pce.tsv", "PCECD": "ko_titles_pce.tsv", "SMS": "ko_titles_sms.tsv", "GG": "ko_titles_gg.tsv", "NAOMI": "arcade/ko_titles_naomi.tsv", "NAOMI2": "arcade/ko_titles_naomi.tsv"}


def load_title_file(path):
    titles = {}
    if not path.exists():
        return titles
    with open(path, encoding="utf-8") as handle:
        for row in csv.DictReader(handle, delimiter="\t"):
            if row["title"] and row["title_ko"]:
                titles[row["title"]] = row["title_ko"].strip()
    return titles


def load_gb_korean(source):
    titles = {}
    path = source / "ko_titles_gb.tsv"
    with open(path, encoding="utf-8") as handle:
        for row in csv.DictReader(handle, delimiter="\t"):
            if row["title"] and row["title_ko"]:
                titles[row["title"]] = row["title_ko"].strip()
    return titles


def load_game_boy_sheet(source, builder, gb_korean):
    sheet = openpyxl.load_workbook(source / "gb_gbc_gba.xlsx", read_only=True).worksheets[0]
    for row in list(sheet.iter_rows(values_only=True))[1:]:
        rom_name, kind, header_title, code, version, crc = row[2], row[3], row[4], row[5], row[7], row[8]
        system = {"GBA": "GBA", "GB": "GB", "GBC": "GBC", "GBC_ONLY": "GBC"}.get(kind)
        if not system or not rom_name:
            continue
        families = sorted(GB_FAMILY) if system in GB_FAMILY else [system]
        linked = None
        for family in families:
            found = builder.by_crc.get((family, (crc or "").upper()))
            if found:
                linked = found[0]
                break
        title = base_title(re.sub(r"\.[A-Za-z0-9]+$", "", rom_name))
        if linked is None:
            linked = builder.add_game(system, re.sub(r"\.[A-Za-z0-9]+$", "", rom_name), None)
        builder.add_name(builder.game(linked)["system"], title, linked)
        builder.set_korean(linked, gb_korean.get(title))
        target = builder.game(linked)["system"]
        code = code if code and VALID_CODE.match(code) else None
        if code:
            builder.add_id(target, "id", code, linked)
        if system in GB_FAMILY and header_title:
            header = re.sub(r"[^A-Z0-9]", "", (header_title + ("" if not code and (row[5] or "-") == "-" else (row[5] or ""))).upper())
            if header:
                builder.add_id(target, "header", header, linked, str(version or "0"))


def load_korean_codes(source):
    titles = {}
    path = source / "korean_titles.xlsx"
    if not path.exists():
        return titles
    sheets = {"PSP": "PSP", "Nintendo DS": "NDS", "PlayStation": "PS1"}
    for sheet in openpyxl.load_workbook(path, read_only=True).worksheets:
        system = sheets.get(sheet.title)
        if not system:
            continue
        for row in list(sheet.iter_rows(values_only=True))[1:]:
            code, name = row[0], row[1]
            if code and name and HANGUL.search(str(name)):
                titles[(system, id_key(str(code)))] = str(name).strip()
    return titles


def link_or_add(builder, system, serial, name, region):
    key = id_key(serial)
    game_id = builder.by_id.get((system, key))
    if game_id is None:
        game_id = builder.add_game(system, name, region)
        builder.add_name(system, base_title(name), game_id)
        builder.add_id(system, "id", serial, game_id)
    return game_id


def load_disc_and_ds(source, builder, korean):
    sheet = openpyxl.load_workbook(source / "nds_dstdb.xlsx", read_only=True).worksheets[0]
    for row in list(sheet.iter_rows(values_only=True))[1:]:
        code, name, name_en, region = row[0], row[1], row[2], row[8]
        if not code or not VALID_CODE.match(str(code)) or not (name_en or name):
            continue
        game_id = link_or_add(builder, "NDS", str(code), str(name_en or name).strip(), None)
        builder.add_name("NDS", str(name).strip() if name else None, game_id)

    sheet = openpyxl.load_workbook(source / "3dstdb.xlsx", read_only=True).worksheets[0]
    for row in list(sheet.iter_rows(values_only=True))[1:]:
        code, name, name_en, region = row[0], row[1], row[2], row[8]
        if not code or not VALID_CODE.match(str(code)) or not (name_en or name):
            continue
        game_id = link_or_add(builder, "N3DS", str(code), str(name_en or name).strip(), None)
        builder.add_name("N3DS", str(name).strip() if name else None, game_id)
        if region == "NTSC-K" and name and "업데이트 데이터" not in str(name):
            builder.set_korean(game_id, str(name).strip())

    with open(source / "ps1.csv", encoding="utf-8-sig") as handle:
        for row in csv.DictReader(handle):
            serial = row.get("Serial") or row.get("ID") or ""
            if not id_key(serial) or not row.get("ETitle"):
                continue
            game_id = link_or_add(builder, "PS1", serial, row["ETitle"].strip(), row.get("Region"))
            builder.set_korean(game_id, row.get("LTitle"))

    with open(source / "redump_psp.csv", encoding="utf-8-sig") as handle:
        for row in csv.DictReader(handle):
            names = [n.strip() for n in (row.get("Title") or "").split("\n") if n.strip()]
            if not names:
                continue
            for serial in re.split(r"[,/]", (row.get("Serial") or "").replace("…", "")):
                if id_key(serial):
                    game_id = link_or_add(builder, "PSP", serial, names[0], row.get("Region"))
                    if len(names) > 1:
                        builder.set_korean(game_id, names[1])

    for (system, key), title in korean.items():
        game_id = builder.by_id.get((system, key))
        if game_id:
            builder.game(game_id)["title_ko"] = clean_korean(title)


def apply_korean_by_name(source, builder):
    files = {name: load_title_file(source / name) for name in set(KOREAN_TITLE_FILES.values())}
    for game in builder.games:
        name = KOREAN_TITLE_FILES.get(game["system"])
        if name:
            builder.set_korean(game["id"], files[name].get(game["title"]), True)


class Metadata:
    def __init__(self, source):
        meta = source / "meta"
        with open(meta / "genres.tsv", encoding="utf-8") as handle:
            self.genres = list(csv.DictReader(handle, delimiter="\t"))
        self.parents = {row["code"]: row["parent"] for row in self.genres}
        self.exact = {}
        self.prefix = []
        with open(meta / "genre_map.tsv", encoding="utf-8") as handle:
            for row in csv.DictReader(handle, delimiter="\t"):
                codes = (row["codes"] or "").split()
                unknown = [code for code in codes if code not in self.parents]
                if unknown:
                    raise SystemExit(f"genre_map.tsv: unknown code {unknown} for {row['term']}")
                if row["term"].endswith("*"):
                    self.prefix.append((row["term"][:-1], codes))
                else:
                    self.exact[row["term"]] = codes
        self.prefix.sort(key=lambda item: -len(item[0]))
        self.catver_exact = {}
        self.catver_prefix = []
        with open(meta / "catver_map.tsv", encoding="utf-8") as handle:
            for row in csv.DictReader(handle, delimiter="\t"):
                codes = (row["codes"] or "").split()
                unknown = [code for code in codes if code not in self.parents]
                if unknown:
                    raise SystemExit(f"catver_map.tsv: unknown code {unknown} for {row['category']}")
                if row["category"].endswith("*"):
                    self.catver_prefix.append((row["category"][:-1], codes))
                else:
                    self.catver_exact[row["category"]] = codes
        self.catver_prefix.sort(key=lambda item: -len(item[0]))
        self.aliases = {}
        alias_path = meta / "company_aliases.tsv"
        if alias_path.exists():
            with open(alias_path, encoding="utf-8") as handle:
                for row in csv.DictReader(handle, delimiter="\t"):
                    self.aliases[company_key(row["name"])] = row["canonical"]
        self.unmapped = defaultdict(int)
        self.spellings = defaultdict(lambda: defaultdict(int))

    def genre_codes(self, text):
        codes = []
        # "N/A" (one PC Engine game in libretro's genre dat) is no genre, not the terms "n" and "a".
        if str(text or "").strip().lower() == "n/a":
            return codes
        for index, part in enumerate(GENRE_SPLIT.split(GENRE_CLEAN.sub("", str(text or "")).strip())):
            term = re.sub(r"\s+", " ", part.strip().lower())
            if not term or (index > 0 and term in GENRE_PRIMARY_ONLY):
                continue
            found = self.exact.get(term)
            if found is None:
                found = next((c for p, c in self.prefix if term.startswith(p)), None)
            if found is None:
                self.unmapped[term] += 1
                continue
            codes.extend(code for code in found if code not in codes)
        implied = {self.parents[code] for code in codes if self.parents[code]}
        return [code for code in codes if code not in implied]

    def catver_codes(self, category):
        mature = bool(CATVER_MATURE.search(category))
        category = CATVER_MATURE.sub(" ", category).strip()
        found = self.catver_exact.get(category)
        if found is None:
            found = next((c for p, c in self.catver_prefix if category.startswith(p)), None)
        if found is None:
            self.unmapped[f"catver: {category}"] += 1
            return []
        codes = list(found)
        if mature and codes:
            codes.append("ADULT")
        return codes

    def companies(self, text):
        names = []
        for part in COMPANY_SPLIT.split(str(text or "").strip()):
            name = re.sub(r"\s+", " ", part).strip(" ,.?")
            name = COMPANY_SUFFIX.sub("", name).strip(" ,")
            if HANGUL.search(name) or name.lower() in COMPANY_SKIP:
                continue
            key = company_key(name)
            if not key:
                continue
            name = self.aliases.get(key, name)
            key = company_key(name)
            self.spellings[key][name] += 1
            if key not in names:
                names.append(key)
        return names

    def display(self, key):
        spellings = self.spellings[key]
        return max(spellings, key=lambda name: (spellings[name], name))


def company_key(name):
    return re.sub(r"[^a-z0-9]", "", unicodedata.normalize("NFKD", name).lower())


def year_of(value):
    match = YEAR.match(str(value or "").strip())
    return int(match.group(1)) if match else None


def apply_meta(builder, meta, game_id, developer=None, publisher=None, year=None, genre=None):
    game = builder.game(game_id)
    if not game["developer"]:
        game["developer"] = meta.companies(developer)
    if not game["publisher"]:
        game["publisher"] = meta.companies(publisher)
    if game["year"] is None:
        game["year"] = year_of(year)
    if not game["genres"]:
        game["genres"] = meta.genre_codes(genre)


TDB_FILES = {"nds_dstdb.xlsx": "NDS", "3dstdb.xlsx": "N3DS", "wiitdb.xlsx": None, "wiiutdb.xlsx": "WIIU"}
KOREAN_META_SHEETS = {"PlayStation": "PS1", "PSP": "PSP"}


def load_meta_tdb(source, builder, meta):
    for file_name, fixed in TDB_FILES.items():
        sheet = openpyxl.load_workbook(source / file_name, read_only=True).worksheets[0]
        for row in list(sheet.iter_rows(values_only=True))[1:]:
            code = str(row[0] or "")[:4].upper()
            if len(code) < 4:
                continue
            system = fixed or wii_tdb_system(code, row[9])
            game_id = builder.by_id.get((system, code))
            if game_id:
                apply_meta(builder, meta, game_id, row[3], row[4], row[5], row[6])


def load_meta_korean(source, builder, meta):
    path = source / "korean_titles.xlsx"
    if not path.exists():
        return
    book = openpyxl.load_workbook(path, read_only=True)
    for sheet_name, system in KOREAN_META_SHEETS.items():
        for row in list(book[sheet_name].iter_rows(values_only=True))[1:]:
            if not row[0] or "DEMO" in str(row[6] or ""):
                continue
            game_id = builder.by_id.get((system, id_key(str(row[0]))))
            if game_id:
                apply_meta(builder, meta, game_id, row[3], row[4], row[5], row[6])


def load_meta_libretro(source, builder, meta):
    for path in sorted((source / "meta" / "libretro").glob("*.tsv")):
        system = path.stem
        families = sorted(GB_FAMILY) if system in GB_FAMILY else [system]
        with open(path, encoding="utf-8") as handle:
            for row in csv.DictReader(handle, delimiter="\t"):
                if row["kind"] == "crc":
                    targets = [g for family in families for g in builder.by_crc.get((family, row["key"]), [])]
                else:
                    found = builder.by_id.get((system, system_id(system, row["key"])))
                    targets = [found] if found else []
                for game_id in targets:
                    apply_meta(builder, meta, game_id, row["developer"], row["publisher"], row["releaseyear"], row["genre"])


def load_meta_arcade(source, builder, meta):
    by_set = {}
    for system, kind, value, extra, game_id in sorted(builder.ids, key=lambda row: (row[0], row[1], row[2], row[4])):
        if system in ("ARCADE", "NAOMI", "NAOMI2") and kind == "id":
            by_set[value] = game_id
    path = source / "arcade" / ARCADE_DAT
    if path.exists():
        with open(path, encoding="utf-8") as handle:
            for row in csv.DictReader(handle, delimiter="\t"):
                game_id = by_set.get(row["romset"].upper())
                if game_id:
                    apply_meta(builder, meta, game_id, developer=row["manufacturer"], year=row["year"])
    path = source / "arcade" / "catver.tsv"
    if path.exists():
        with open(path, encoding="utf-8") as handle:
            for row in csv.DictReader(handle, delimiter="\t"):
                game_id = by_set.get(row["romset"].upper())
                if game_id and not builder.game(game_id)["genres"]:
                    builder.game(game_id)["genres"] = meta.catver_codes(row["category"])


def load_meta_launchbox(source, builder, meta):
    meta_dir = source / "meta"
    path = meta_dir / "launchbox.tsv"
    if not path.exists():
        return
    with open(path, encoding="utf-8") as handle:
        rows = {row["id"]: row for row in csv.DictReader(handle, delimiter="\t", quoting=csv.QUOTE_NONE)}
    names = defaultdict(set)
    for row in rows.values():
        names[(row["system"], name_key(row["name"]))].add(row["id"])
    alt_path = meta_dir / "launchbox_alt.tsv"
    if alt_path.exists():
        with open(alt_path, encoding="utf-8") as handle:
            for row in csv.DictReader(handle, delimiter="\t", quoting=csv.QUOTE_NONE):
                game = rows.get(row["id"])
                if game:
                    names[(game["system"], name_key(row["name"]))].add(row["id"])
    for game in builder.games:
        if game["developer"] and game["publisher"] and game["year"] and game["genres"]:
            continue
        found = names.get((game["system"], name_key(game["title"])))
        if found is None and game["system"] in GB_FAMILY:
            other = next(iter(GB_FAMILY - {game["system"]}))
            found = names.get((other, name_key(game["title"])))
        if not found or len(found) != 1:
            continue
        row = rows[next(iter(found))]
        apply_meta(builder, meta, game["id"], row["developer"], row["publisher"], row["year"], row["genres"])


def load_meta_x360db(source, builder, meta):
    for row in x360db_rows(source):
        for value in row["ids"].split():
            game_id = builder.by_id.get(("XBOX360", system_id("XBOX360", value)))
            if game_id:
                apply_meta(builder, meta, game_id, row["developer"], row["publisher"], row["year"], row["genres"])


def fill_meta_from_siblings(builder):
    best = {}
    for game in sorted(builder.games, key=lambda g: -g["priority"]):
        key = (game["system"], name_key(game["title"]))
        slot = best.setdefault(key, {})
        for field in ("developer", "publisher", "year", "genres"):
            if game[field] and field not in slot:
                slot[field] = game[field]
    for game in builder.games:
        slot = best.get((game["system"], name_key(game["title"])), {})
        for field, value in slot.items():
            if not game[field]:
                game[field] = list(value) if isinstance(value, list) else value


def load_metadata(source, builder):
    meta = Metadata(source)
    load_meta_tdb(source, builder, meta)
    load_meta_korean(source, builder, meta)
    load_meta_libretro(source, builder, meta)
    load_meta_arcade(source, builder, meta)
    load_meta_x360db(source, builder, meta)
    load_meta_launchbox(source, builder, meta)
    fill_meta_from_siblings(builder)
    if meta.unmapped:
        terms = ", ".join(f"{term} ({count})" for term, count in sorted(meta.unmapped.items(), key=lambda item: -item[1]))
        raise SystemExit(f"genre_map.tsv: unmapped genre terms: {terms}")
    return meta


def build(source, output):
    builder = Builder()
    load_dat(source, builder)
    gb_korean = load_gb_korean(source)
    load_game_boy_sheet(source, builder, gb_korean)
    apply_korean_by_name(source, builder)
    load_disc_and_ds(source, builder, load_korean_codes(source))
    apply_korean_by_name(source, builder)
    load_redump(source, builder)
    load_pcsx2_index(source, builder)
    load_wiitdb(source, builder)
    load_wiiutdb(source, builder)
    apply_korean_by_name(source, builder)
    load_arcade(source, builder)
    load_naomi(source, builder)
    load_x360db(source, builder)
    apply_korean_by_name(source, builder)
    fill_thumbnails(builder)
    meta = load_metadata(source, builder)
    for game in builder.games:
        if game["title_ko"]:
            builder.add_name(game["system"], game["title_ko"], game["id"])

    write_database(builder, meta, output)
    digest = hashlib.sha1(output.read_bytes()).hexdigest()[:16]
    output.with_name(output.stem + ".version").write_text(digest + "\n", encoding="utf-8")
    return builder


def merge_duplicates(builder):
    canonical = {}
    remap = {}
    games = []
    for game in builder.games:
        key = (
            game["system"], game["name"], game["title_ko"], game["region"], game["thumb"], game["priority"], game["year"],
            tuple(game["genres"]), tuple(game["developer"]), tuple(game["publisher"]),
        )
        if key not in canonical:
            canonical[key] = len(games) + 1
            games.append(game)
        remap[game["id"]] = canonical[key]
    ids = {(system, kind, value, extra, remap[game_id]) for system, kind, value, extra, game_id in builder.ids}
    names = {(system, key, remap[game_id]) for system, key, game_id in builder.names}
    return games, ids, names


def write_database(builder, meta, output):
    games, ids, names = merge_duplicates(builder)
    genre_ids = {row["code"]: index for index, row in enumerate(meta.genres, start=1)}
    companies = sorted({meta.display(key) for game in games for role in COMPANY_ROLES for key in game[role]})
    company_ids = {name: index for index, name in enumerate(companies, start=1)}

    output.unlink(missing_ok=True)
    db = sqlite3.connect(output)
    db.executescript(
        """
        CREATE TABLE games (
            id INTEGER PRIMARY KEY,
            system TEXT NOT NULL,
            name TEXT NOT NULL,
            title_ko TEXT,
            region TEXT,
            thumb TEXT,
            priority INTEGER NOT NULL,
            year INTEGER
        );
        CREATE TABLE game_ids (
            system TEXT NOT NULL, kind TEXT NOT NULL, value TEXT NOT NULL, extra TEXT NOT NULL, game_id INTEGER NOT NULL,
            PRIMARY KEY (system, kind, value, extra, game_id)
        ) WITHOUT ROWID;
        CREATE TABLE game_names (
            system TEXT NOT NULL, key TEXT NOT NULL, game_id INTEGER NOT NULL,
            PRIMARY KEY (system, key, game_id)
        ) WITHOUT ROWID;
        CREATE TABLE genres (id INTEGER PRIMARY KEY, code TEXT NOT NULL UNIQUE, parent_id INTEGER, name_ko TEXT NOT NULL, sort INTEGER NOT NULL);
        CREATE TABLE game_genres (game_id INTEGER NOT NULL, genre_id INTEGER NOT NULL, PRIMARY KEY (game_id, genre_id)) WITHOUT ROWID;
        CREATE TABLE company_roles (id INTEGER PRIMARY KEY, code TEXT NOT NULL UNIQUE);
        CREATE TABLE companies (id INTEGER PRIMARY KEY, name TEXT NOT NULL);
        CREATE TABLE game_companies (
            game_id INTEGER NOT NULL, role_id INTEGER NOT NULL, company_id INTEGER NOT NULL,
            PRIMARY KEY (game_id, role_id, company_id)
        ) WITHOUT ROWID;
        CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT);
        """
    )
    db.executemany(
        "INSERT INTO games VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
        [
            (index, g["system"], g["name"], g["title_ko"], g["region"], "" if g["thumb"] == g["name"] else g["thumb"], g["priority"], g["year"])
            for index, g in enumerate(games, start=1)
        ],
    )
    db.executemany("INSERT INTO game_ids VALUES (?, ?, ?, ?, ?)", sorted(ids))
    db.executemany("INSERT INTO game_names VALUES (?, ?, ?)", sorted(names))
    db.executemany(
        "INSERT INTO genres VALUES (?, ?, ?, ?, ?)",
        [(genre_ids[row["code"]], row["code"], genre_ids.get(row["parent"]), row["name_ko"], int(row["sort"])) for row in meta.genres],
    )
    db.executemany(
        "INSERT INTO game_genres VALUES (?, ?)",
        sorted({(index, genre_ids[code]) for index, g in enumerate(games, start=1) for code in g["genres"]}),
    )
    db.executemany("INSERT INTO company_roles VALUES (?, ?)", [(index, role) for index, role in enumerate(COMPANY_ROLES, start=1)])
    db.executemany("INSERT INTO companies VALUES (?, ?)", [(index, name) for name, index in company_ids.items()])
    db.executemany(
        "INSERT INTO game_companies VALUES (?, ?, ?)",
        sorted({
            (index, role_id, company_ids[meta.display(key)])
            for index, g in enumerate(games, start=1)
            for role_id, role in enumerate(COMPANY_ROLES, start=1)
            for key in g[role]
        }),
    )
    db.executescript(
        """
        CREATE INDEX game_genres_genre ON game_genres (genre_id);
        CREATE INDEX game_companies_company ON game_companies (company_id, role_id);
        """
    )
    db.execute("INSERT INTO meta VALUES ('schema', ?)", (SCHEMA,))
    db.execute("INSERT INTO meta VALUES ('games', ?)", (str(len(games)),))
    db.commit()
    db.execute("VACUUM")
    db.close()


def write_schema(database: Path, schema: Path) -> None:
    db = sqlite3.connect(database)
    rows = db.execute(
        "SELECT sql FROM sqlite_master WHERE sql IS NOT NULL AND name NOT LIKE 'sqlite_%' "
        "ORDER BY CASE type WHEN 'table' THEN 0 ELSE 1 END, name"
    ).fetchall()
    db.close()
    schema.write_text(";\n".join(row[0] for row in rows) + ";\n", encoding="utf-8")


if __name__ == "__main__":
    root = Path(__file__).resolve().parents[2]
    source = Path(sys.argv[1]) if len(sys.argv) > 1 else root / "data" / "gamedb"
    output = Path(sys.argv[2]) if len(sys.argv) > 2 else root / "data" / "gamedb.sqlite"
    result = build(source, output)
    write_schema(output, root / "app" / "src" / "main" / "assets" / "gamedb.schema.sql")
    print(f"{output}: {len(result.games)} source games, {len(result.ids)} ids, {len(result.names)} names")
