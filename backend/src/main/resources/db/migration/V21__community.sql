CREATE TABLE mdm_post (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    category varchar(12) NOT NULL CHECK (category IN ('NOTICE','BOARD','LIBRARY')),
    title varchar(150) NOT NULL,
    body text NOT NULL,
    author varchar(64) NOT NULL REFERENCES "TBST_PERSON"("USER_ID"),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    revision bigint NOT NULL DEFAULT 1,
    filename varchar(180),
    attachment bytea,
    CHECK ((filename IS NULL) = (attachment IS NULL)),
    CHECK (category <> 'LIBRARY' OR attachment IS NOT NULL),
    CHECK (octet_length(attachment) BETWEEN 1 AND 10485760)
);
CREATE INDEX mdm_post_category_id ON mdm_post(category,id DESC);
