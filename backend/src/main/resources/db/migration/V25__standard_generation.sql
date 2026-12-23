CREATE TABLE mdm_generation (
    id uuid PRIMARY KEY,
    author text NOT NULL,
    title text NOT NULL,
    method text NOT NULL CHECK(method IN ('FILE','DB')),
    revision bigint NOT NULL DEFAULT 0,
    analyzed boolean NOT NULL DEFAULT false,
    total integer NOT NULL DEFAULT 0,
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX mdm_generation_author ON mdm_generation(author,updated_at DESC);

CREATE TABLE mdm_generation_source (
    id uuid PRIMARY KEY,
    job uuid NOT NULL REFERENCES mdm_generation ON DELETE CASCADE,
    system_nm text NOT NULL, db_nm text NOT NULL,
    vendor text NOT NULL, host text NOT NULL, port integer NOT NULL,
    database_nm text NOT NULL, account text NOT NULL, secret text NOT NULL,
    schemas text[] NOT NULL, version text NOT NULL,
    UNIQUE(job,system_nm,db_nm)
);

CREATE TABLE mdm_generation_column (
    job uuid NOT NULL REFERENCES mdm_generation ON DELETE CASCADE,
    seq integer NOT NULL, system_nm text NOT NULL, db_nm text NOT NULL,
    schema_nm text NOT NULL, owner_nm text NOT NULL,
    table_en text NOT NULL, table_ko text NOT NULL,
    col_en text NOT NULL, col_ko text NOT NULL,
    data_type text NOT NULL, data_len text NOT NULL, scale_val text NOT NULL,
    pk text NOT NULL, ordinal text NOT NULL,
    PRIMARY KEY(job,seq)
);
