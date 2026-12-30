CREATE TABLE mdm_db_connection (
 id uuid PRIMARY KEY, label text NOT NULL UNIQUE, driver_id text NOT NULL REFERENCES mdm_jdbc_driver,
 family text NOT NULL, version text NOT NULL, host text NOT NULL, port int NOT NULL,
 database_nm text NOT NULL, account text NOT NULL, secret text NOT NULL,
 charset text NOT NULL DEFAULT '', properties jsonb NOT NULL DEFAULT '{}',
 revision bigint NOT NULL DEFAULT 0, tested_at timestamptz
);
CREATE INDEX mdm_connection_driver ON mdm_db_connection(driver_id);
ALTER TABLE mdm_database ADD COLUMN connection_id uuid REFERENCES mdm_db_connection ON DELETE SET NULL;
CREATE INDEX mdm_database_connection ON mdm_database(connection_id);
ALTER TABLE mdm_database ALTER COLUMN vendor TYPE text;
ALTER TABLE mdm_database ALTER COLUMN secret DROP NOT NULL;
-- Retain the UUID used as authenticated data when the original password was encrypted.
INSERT INTO mdm_db_connection(id,label,driver_id,family,version,host,port,database_nm,account,secret)
 SELECT d.id,left(d.label,60)||' · '||d.id,j.id,d.family,d.version,d.host,d.port,d.database_nm,d.account,d.secret
 FROM mdm_database d JOIN mdm_jdbc_driver j ON j.vendor=d.vendor
 AND j.id IN ('postgres-jdbc','oracle_thin','mysql8','mariaDB','microsoft','aim-tibero','aim-mongo')
 WHERE d.retired_at IS NULL;
UPDATE mdm_database SET connection_id=id,secret=NULL WHERE id IN (SELECT id FROM mdm_db_connection);
