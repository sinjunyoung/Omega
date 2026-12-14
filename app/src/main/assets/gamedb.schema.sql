CREATE TABLE game_ids (system TEXT NOT NULL, kind TEXT NOT NULL, value TEXT NOT NULL, extra TEXT NOT NULL, game_id INTEGER NOT NULL);
CREATE TABLE game_names (system TEXT NOT NULL, key TEXT NOT NULL, game_id INTEGER NOT NULL);
CREATE TABLE games (
            id INTEGER PRIMARY KEY,
            system TEXT NOT NULL,
            name TEXT NOT NULL,
            title TEXT NOT NULL,
            title_ko TEXT,
            region TEXT,
            thumb TEXT,
            priority INTEGER NOT NULL
        );
CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT);
CREATE INDEX game_ids_lookup ON game_ids (system, kind, value);
CREATE INDEX game_names_lookup ON game_names (system, key);
