ALTER TABLE mdm_db_system ADD COLUMN code varchar(50);
WITH numbered AS (SELECT id,row_number() OVER(ORDER BY name,id) AS n FROM mdm_db_system)
UPDATE mdm_db_system s SET code='SYS-'||lpad(n::text,greatest(4,length(n::text)),'0')
FROM numbered WHERE numbered.id=s.id;
ALTER TABLE mdm_db_system ALTER COLUMN code SET NOT NULL;
CREATE UNIQUE INDEX mdm_db_system_code ON mdm_db_system(lower(code));

ALTER TABLE mdm_generation_source ADD COLUMN connection_id uuid REFERENCES mdm_db_connection;
ALTER TABLE mdm_generation_source ALTER COLUMN secret DROP NOT NULL;
ALTER TABLE mdm_generation_source ADD CONSTRAINT generation_credentials CHECK ((connection_id IS NULL)=(secret IS NOT NULL));
CREATE INDEX generation_connection ON mdm_generation_source(connection_id);

-- Primary category from DBeaver CE 26.1.0 tags, preferring the more specific category.
ALTER TABLE mdm_jdbc_driver ADD COLUMN category text NOT NULL DEFAULT 'SQL';
UPDATE mdm_jdbc_driver SET category='CLOUD' WHERE id IN ('aws_athena_jdbc_amazon','aws_athena_jdbc_legacy','google_bigquery_jdbc_simba','google_bigquery_jdbc','databricks-oss','nuodb','azure','babelfish','mssql_jdbc_azure','postgres-redshift-jdbc','postgres-gcloud-jdbc','spanner_jdbc_official','spanner_jdbc');
UPDATE mdm_jdbc_driver SET category='COLUMN' WHERE id IN ('yandex_clickhouse','com_clickhouse','databend','exasol','monetdb','sqream_db','vertica-jdbc-8');
UPDATE mdm_jdbc_driver SET category='ANALYTIC' WHERE id IN ('denodo8_jdbc','teradata','netezza','omnisci_mapd','gizmosql','greenplum-jdbc','cloudberry-jdbc','greengage-jdbc','ocient_jdbc','postgres-greenplum-jdbc','snowflake_jdbc');
UPDATE mdm_jdbc_driver SET category='EMBEDDED' WHERE id IN ('duckdb_jdbc','jaybird','derby','mimer','hsqldb_embedded','h2_embedded','h2_embedded_v2','h2_embedded_v3','sqlite_jdbc');
UPDATE mdm_jdbc_driver SET category='SEARCH' WHERE id IN ('opensearch','apache_solrj','elastic_search_jdbc','open_distro_elastic_search_jdbc');
UPDATE mdm_jdbc_driver SET category='OBJECT' WHERE id IN ('cache','iris','virtuoso_opensource');
UPDATE mdm_jdbc_driver SET category='FILE' WHERE id IN ('csvjdbc','csvjdbc_dbf','msaccess_ucanaccess');
UPDATE mdm_jdbc_driver SET category='OTHER' WHERE id IN ('jdbcx','odbc','wmi');
UPDATE mdm_jdbc_driver SET category='BIGDATA' WHERE id IN ('phoenix_hbase','gemfire_xd','snappydata_store_client','spark_hive','kyuubi_hive','apache_drill','cloudera_impala','presto_jdbc','prestosql_jdbc','trino_jdbc','dremio','apache_ignite','apache_hive2','apache_hive4');
UPDATE mdm_jdbc_driver SET category='TIME' WHERE id IN ('machbase','tdengine','tdengine_cloud','DolphinDB','iotdb','timechoDB','postgres-timescale-jdbc');
UPDATE mdm_jdbc_driver SET category='GRAPH' WHERE id IN ('orientdb_jdbc');
UPDATE mdm_jdbc_driver SET category='SPATIAL' WHERE id IN ('h2gis_embedded','h2gis_server');
UPDATE mdm_jdbc_driver SET category='NOSQL' WHERE id IN ('aim-mongo');
