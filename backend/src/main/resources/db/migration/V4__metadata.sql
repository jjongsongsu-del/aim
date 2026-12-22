CREATE TABLE TBST_META_SOURCE(
 id uuid PRIMARY KEY, label varchar(100) NOT NULL UNIQUE, vendor varchar(20) NOT NULL,
 host varchar(255), port integer, database_nm varchar(128), account varchar(128), secret text,
 revision bigint NOT NULL DEFAULT 0, workspace jsonb NOT NULL DEFAULT '{}',
 updated_at timestamptz DEFAULT now(), updated_by varchar(64) NOT NULL);
CREATE TABLE TBED_META_JOB(
 id uuid PRIMARY KEY, source_id uuid REFERENCES TBST_META_SOURCE ON DELETE CASCADE,
 actor varchar(64), started_at timestamptz DEFAULT now(), progress integer DEFAULT 0, message text, result jsonb);
CREATE INDEX ix_meta_job_source ON TBED_META_JOB(source_id,started_at);
