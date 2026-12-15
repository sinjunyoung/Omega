CREATE TABLE game_companies (game_id INTEGER NOT NULL, role TEXT NOT NULL, company TEXT NOT NULL);
CREATE TABLE game_genres (game_id INTEGER NOT NULL, genre TEXT NOT NULL);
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
            priority INTEGER NOT NULL,
            year INTEGER
        );
CREATE TABLE genres (code TEXT PRIMARY KEY, parent TEXT, name_ko TEXT NOT NULL, sort INTEGER NOT NULL);
CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT);
CREATE INDEX game_companies_company ON game_companies (role, company, game_id);
CREATE INDEX game_companies_game ON game_companies (game_id, role, company);
CREATE INDEX game_genres_game ON game_genres (game_id);
CREATE INDEX game_genres_genre ON game_genres (genre, game_id);
CREATE INDEX game_ids_lookup ON game_ids (system, kind, value);
CREATE INDEX game_names_lookup ON game_names (system, key);
