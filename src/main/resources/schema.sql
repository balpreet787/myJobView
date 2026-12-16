CREATE TABLE IF NOT EXISTS company (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    name          TEXT NOT NULL,
    norm_name     TEXT NOT NULL UNIQUE,
    domain        TEXT,
    category      TEXT,
    source        TEXT,
    ats           TEXT,              -- greenhouse | lever | ashby | smartrecruiters | workable | recruitee | bamboohr | workday | amazon | none
    ats_slug      TEXT,
    discovery     TEXT,              -- how the board was found (careers-page, slug-probe, manual)
    careers_url   TEXT,
    enabled       INTEGER NOT NULL DEFAULT 1,
    discovered_at TEXT,
    scraped_at    TEXT,
    last_error    TEXT,
    jobs_total    INTEGER DEFAULT 0, -- postings on the board at last scrape (any location/role)
    jobs_matched  INTEGER DEFAULT 0, -- postings kept (software role + Vancouver/BC/remote-Canada)
    canada_wide   INTEGER,           -- 1 = keep jobs anywhere in Canada (big employers); NULL = not set
    website_checked_at TEXT,         -- last time WebsiteFinder looked for a missing website
    board_status TEXT,               -- why no board was found: no-careers-page, no-openings, unsupported:X, bot-check, parked, ...
    no_layoffs    INTEGER NOT NULL DEFAULT 0 -- 1 = on seed/no_layoffs.txt (no confirmed layoffs)
);

CREATE TABLE IF NOT EXISTS job (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    company_id    INTEGER NOT NULL REFERENCES company(id) ON DELETE CASCADE,
    external_id   TEXT NOT NULL,
    title         TEXT NOT NULL,
    location      TEXT,
    location_type TEXT,              -- vancouver | bc | remote-canada
    url           TEXT,
    description   TEXT,
    posted_at     TEXT,
    first_seen    TEXT NOT NULL,
    last_seen     TEXT NOT NULL,
    active        INTEGER NOT NULL DEFAULT 1,
    level         TEXT,              -- intern | new_grad | junior | intermediate | senior | staff | unspecified
    min_years     REAL,
    score         INTEGER,
    verdict       TEXT,              -- apply | maybe | skip
    breakdown     TEXT,              -- JSON with sub-scores and reasons
    embedding     BLOB,
    status        TEXT NOT NULL DEFAULT 'new', -- new | saved | applied | interview | offer | rejected | hidden
    starred       INTEGER NOT NULL DEFAULT 0,
    notes         TEXT,
    follow_up     TEXT,
    status_at     TEXT,
    salary        TEXT,              -- pay range stated in the posting, e.g. "$120k–$160k"
    docs_dir      TEXT,              -- folder under data/applications/ holding your resume and cover letter for it
    UNIQUE(company_id, external_id)
);

CREATE INDEX IF NOT EXISTS idx_job_active_score ON job(active, score DESC);
CREATE INDEX IF NOT EXISTS idx_job_status ON job(status);

CREATE TABLE IF NOT EXISTS run_log (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    kind       TEXT NOT NULL,        -- discovery | scrape | rescore
    started_at TEXT NOT NULL,
    ended_at   TEXT,
    summary    TEXT
);
