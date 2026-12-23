CREATE TABLE mdm_generation_filter (
    job uuid PRIMARY KEY REFERENCES mdm_generation(id) ON DELETE CASCADE,
    settings jsonb NOT NULL,
    applied jsonb NOT NULL DEFAULT '{"include":[],"exclude":[]}',
    scanned integer,
    excluded integer
);
