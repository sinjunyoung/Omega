CREATE TABLE companies (id INTEGER PRIMARY KEY, name TEXT NOT NULL);
CREATE TABLE company_roles (id INTEGER PRIMARY KEY, code TEXT NOT NULL UNIQUE);
CREATE TABLE game_companies (
            game_id INTEGER NOT NULL, role_id INTEGER NOT NULL, company_id INTEGER NOT NULL,
            PRIMARY KEY (game_id, role_id, company_id)
        ) WITHOUT ROWID;
CREATE TABLE game_genres (game_id INTEGER NOT NULL, genre_id INTEGER NOT NULL, PRIMARY KEY (game_id, genre_id)) WITHOUT ROWID;
CREATE TABLE game_ids (
            system TEXT NOT NULL, kind TEXT NOT NULL, value TEXT NOT NULL, extra TEXT NOT NULL, game_id INTEGER NOT NULL,
            PRIMARY KEY (system, kind, value, extra, game_id)
        ) WITHOUT ROWID;
CREATE TABLE game_names (
            system TEXT NOT NULL, key TEXT NOT NULL, game_id INTEGER NOT NULL,
            PRIMARY KEY (system, key, game_id)
        ) WITHOUT ROWID;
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
CREATE TABLE genres (id INTEGER PRIMARY KEY, code TEXT NOT NULL UNIQUE, parent_id INTEGER, name_ko TEXT NOT NULL, sort INTEGER NOT NULL);
CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT);
CREATE INDEX game_companies_company ON game_companies (company_id, role_id);
CREATE INDEX game_genres_genre ON game_genres (genre_id);
