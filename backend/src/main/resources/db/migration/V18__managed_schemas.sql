CREATE TABLE mdm_db_system (
 id uuid PRIMARY KEY, name varchar(100) NOT NULL UNIQUE, description text NOT NULL DEFAULT ''
);
CREATE TABLE mdm_common_code (
 category varchar(40) NOT NULL, code varchar(40) NOT NULL, label varchar(100) NOT NULL,
 enabled boolean NOT NULL DEFAULT true, PRIMARY KEY(category,code), UNIQUE(category,label)
);
INSERT INTO mdm_common_code(category,code,label) VALUES
 ('DB_ENV','DEV','개발계'),('DB_ENV','TEST','테스트계'),('DB_ENV','PROD','운영계');
CREATE TABLE mdm_database (
 id uuid PRIMARY KEY, system_id uuid NOT NULL REFERENCES mdm_db_system,
 label varchar(100) NOT NULL, environment varchar(40) NOT NULL,
 family varchar(20) NOT NULL, vendor varchar(30) NOT NULL, description text NOT NULL,
 host text NOT NULL, port int NOT NULL, database_nm text NOT NULL, account text NOT NULL,
 secret text NOT NULL, version text NOT NULL, schemas jsonb NOT NULL,
 revision bigint NOT NULL DEFAULT 0, collected_at timestamptz, published_at timestamptz,
 cron text, auto_sync boolean NOT NULL DEFAULT false, next_run timestamptz,
 last_error text, UNIQUE(system_id,environment,label)
);
CREATE INDEX mdm_database_due ON mdm_database(next_run);
CREATE TABLE mdm_db_object (
 db uuid NOT NULL REFERENCES mdm_database, scope char(1) NOT NULL CHECK(scope IN ('C','M')),
 schema_nm text NOT NULL, kind text NOT NULL, parent_nm text NOT NULL, name text NOT NULL, attributes jsonb NOT NULL,
 PRIMARY KEY(db,scope,schema_nm,kind,parent_nm,name)
);
CREATE TABLE mdm_db_change (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 db uuid NOT NULL REFERENCES mdm_database, run_id uuid NOT NULL, event_at timestamptz NOT NULL,
 action text NOT NULL, actor text NOT NULL, change text NOT NULL,
 schema_nm text NOT NULL, kind text NOT NULL, parent_nm text NOT NULL, name text NOT NULL,
 before_value jsonb, after_value jsonb
);
CREATE INDEX mdm_db_change_date ON mdm_db_change(db,event_at DESC);
CREATE INDEX mdm_db_change_run ON mdm_db_change(run_id);
CREATE INDEX mdm_db_auto_date ON mdm_db_change(event_at DESC) WHERE action='AUTO';
