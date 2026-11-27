-- CareMate DUR SQLite schema, version 2
-- Created by import_dur_to_sqlite.py. Source values are retained in raw_json.
-- ITEM_SEQ / INGR_CODE values are TEXT, never numeric.

PRAGMA foreign_keys = ON;
PRAGMA journal_mode = DELETE;
PRAGMA user_version = 2;

CREATE TABLE IF NOT EXISTS dur_rules (
    id INTEGER PRIMARY KEY,
    rule_type TEXT NOT NULL,
    dur_seq TEXT,

    item_seq TEXT,
    item_name TEXT,
    item_entp_name TEXT,
    item_link_status TEXT NOT NULL,

    ingr_code TEXT,
    ingr_name TEXT,
    ingr_eng_name TEXT,

    mixture_dur_seq TEXT,
    mixture_item_seq TEXT,
    mixture_item_name TEXT,
    mixture_entp_name TEXT,
    mixture_link_status TEXT,
    mixture_ingr_code TEXT,
    mixture_ingr_name TEXT,
    mixture_ingr_eng_name TEXT,

    type_code TEXT,
    type_name TEXT,
    mix_type TEXT,
    mix TEXT,
    main_ingr TEXT,

    effect_name TEXT,
    sers_name TEXT,
    form_code TEXT,
    form_name TEXT,
    form_code_name TEXT,
    etc_otc_code TEXT,
    etc_otc_name TEXT,
    class_code TEXT,
    class_name TEXT,

    prohbt_content TEXT,
    remark TEXT,

    notification_date TEXT,
    item_permit_date TEXT,
    mixture_item_permit_date TEXT,
    change_date TEXT,
    mixture_change_date TEXT,
    bizrno TEXT,

    source_api TEXT NOT NULL,
    source_page INTEGER NOT NULL,
    imported_at TEXT NOT NULL,
    raw_json TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_dur_rules_item_seq
    ON dur_rules(item_seq);
CREATE INDEX IF NOT EXISTS idx_dur_rules_rule_item
    ON dur_rules(rule_type, item_seq);
CREATE INDEX IF NOT EXISTS idx_dur_rules_mixture_item_seq
    ON dur_rules(mixture_item_seq);
CREATE INDEX IF NOT EXISTS idx_dur_rules_pair
    ON dur_rules(rule_type, item_seq, mixture_item_seq);
CREATE INDEX IF NOT EXISTS idx_dur_rules_ingr_code
    ON dur_rules(ingr_code);
CREATE INDEX IF NOT EXISTS idx_dur_rules_mixture_ingr_code
    ON dur_rules(mixture_ingr_code);
CREATE INDEX IF NOT EXISTS idx_dur_rules_type_name
    ON dur_rules(type_name);
CREATE INDEX IF NOT EXISTS idx_dur_rules_item_link_status
    ON dur_rules(item_link_status);
CREATE INDEX IF NOT EXISTS idx_dur_rules_mixture_link_status
    ON dur_rules(mixture_link_status);

CREATE TABLE IF NOT EXISTS dur_product_info (
    id INTEGER PRIMARY KEY,

    item_seq TEXT,
    item_name TEXT,
    entp_name TEXT,
    item_permit_date TEXT,
    etc_otc_code TEXT,
    class_no TEXT,
    chart TEXT,
    bar_code TEXT,
    material_name TEXT,

    ee_doc_id TEXT,
    ud_doc_id TEXT,
    nb_doc_id TEXT,
    insert_file TEXT,

    storage_method TEXT,
    valid_term TEXT,
    reexam_target TEXT,
    reexam_date TEXT,
    pack_unit TEXT,
    edi_code TEXT,

    cancel_date TEXT,
    cancel_name TEXT,

    type_code TEXT,
    type_name TEXT,
    change_date TEXT,
    bizrno TEXT,

    item_link_status TEXT NOT NULL,
    source_api TEXT NOT NULL,
    source_page INTEGER NOT NULL,
    imported_at TEXT NOT NULL,
    raw_json TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_dur_product_info_item_seq
    ON dur_product_info(item_seq);
CREATE INDEX IF NOT EXISTS idx_dur_product_info_type
    ON dur_product_info(type_code, type_name);
CREATE INDEX IF NOT EXISTS idx_dur_product_info_edi
    ON dur_product_info(edi_code);
CREATE INDEX IF NOT EXISTS idx_dur_product_info_link_status
    ON dur_product_info(item_link_status);

-- One row per API within this database build.
CREATE TABLE IF NOT EXISTS dur_import_runs (
    id INTEGER PRIMARY KEY,
    api_name TEXT NOT NULL UNIQUE,
    started_at TEXT NOT NULL,
    completed_at TEXT,
    api_total_count INTEGER,
    page_size INTEGER NOT NULL,
    fetched_count INTEGER NOT NULL DEFAULT 0,
    matched_count INTEGER NOT NULL DEFAULT 0,
    unmatched_count INTEGER NOT NULL DEFAULT 0,
    failed_count INTEGER NOT NULL DEFAULT 0,
    status TEXT NOT NULL,
    notes TEXT
);

-- A committed page can be skipped when resuming after a network interruption.
CREATE TABLE IF NOT EXISTS dur_import_pages (
    api_name TEXT NOT NULL,
    page_no INTEGER NOT NULL,
    fetched_count INTEGER NOT NULL,
    completed_at TEXT NOT NULL,
    PRIMARY KEY (api_name, page_no)
);

CREATE INDEX IF NOT EXISTS idx_dur_import_runs_api_date
    ON dur_import_runs(api_name, started_at);