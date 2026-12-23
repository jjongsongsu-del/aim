-- Empty schema_nm is the DB level. A NULL settings row remembers a reset
-- until collection succeeds, so the last snapshot can still be identified.
CREATE TABLE mdm_generation_scope_filter (
    source_id uuid NOT NULL REFERENCES mdm_generation_source(id) ON DELETE CASCADE,
    schema_nm text NOT NULL DEFAULT '',
    settings jsonb,
    applied jsonb,
    PRIMARY KEY (source_id,schema_nm)
);
