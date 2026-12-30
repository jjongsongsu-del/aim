ALTER TABLE mdm_db_connection ADD COLUMN jdbc_url text NOT NULL DEFAULT '';
ALTER TABLE mdm_db_connection ADD COLUMN parameters jsonb NOT NULL DEFAULT '{}';
UPDATE mdm_db_connection c SET family=j.category FROM mdm_jdbc_driver j WHERE j.id=c.driver_id;
UPDATE mdm_database d SET family=c.family FROM mdm_db_connection c WHERE d.connection_id=c.id;

-- Resolve the catalog's floating versions once. Existing custom JAR selections retain priority.
UPDATE mdm_jdbc_driver j SET artifacts=v.pinned FROM (VALUES
 ('db2_iseries','net.sf.jt400:jt400:RELEASE','net.sf.jt400:jt400:21.0.7'),
 ('duckdb_jdbc','org.duckdb:duckdb_jdbc:RELEASE','org.duckdb:duckdb_jdbc:2.0.1.0'),
 ('hsqldb_server','org.hsqldb:hsqldb:RELEASE','org.hsqldb:hsqldb:2.7.4'),
 ('hsqldb_embedded','org.hsqldb:hsqldb:RELEASE','org.hsqldb:hsqldb:2.7.4'),
 ('teradata','com.teradata.jdbc:terajdbc:RELEASE','com.teradata.jdbc:terajdbc:20.00.00.65'),
 ('csvjdbc','net.sourceforge.csvjdbc:csvjdbc:RELEASE','net.sourceforge.csvjdbc:csvjdbc:1.0.46'),
 ('csvjdbc_dbf','net.sourceforge.csvjdbc:csvjdbc:RELEASE','net.sourceforge.csvjdbc:csvjdbc:1.0.46'),
 ('jdbcx','io.github.jdbcx:jdbcx-driver:RELEASE','io.github.jdbcx:jdbcx-driver:0.8.0'),
 ('msaccess_ucanaccess','net.sf.ucanaccess:ucanaccess:RELEASE','net.sf.ucanaccess:ucanaccess:5.0.1'),
 ('nuodb','com.nuodb.jdbc:nuodb-jdbc:RELEASE','com.nuodb.jdbc:nuodb-jdbc:24.3.2'),
 ('gemfire_xd','io.snappydata:gemfirexd-client:RELEASE','io.snappydata:gemfirexd-client:2.0-BETA'),
 ('spark_hive','org.spark-project.hive:hive-jdbc:RELEASE,org.apache.hadoop:hadoop-core:RELEASE','org.spark-project.hive:hive-jdbc:1.2.1.spark2,org.apache.hadoop:hadoop-core:1.2.1'),
 ('kyuubi_hive','org.apache.kyuubi:kyuubi-hive-jdbc-shaded:RELEASE','org.apache.kyuubi:kyuubi-hive-jdbc-shaded:1.13.0'),
 ('apache_drill','org.apache.drill.exec:drill-jdbc-all:RELEASE','org.apache.drill.exec:drill-jdbc-all:1.22.0'),
 ('virtuoso_opensource','com.openlinksw:virtjdbc4_3:RELEASE','com.openlinksw:virtjdbc4_3:3.123'),
 ('machbase','com.machbase:machjdbc:RELEASE','com.machbase:machjdbc:8.7.0'),
 ('tdengine','com.taosdata.jdbc:taos-jdbcdriver:RELEASE','com.taosdata.jdbc:taos-jdbcdriver:3.10.1'),
 ('tdengine_cloud','com.taosdata.jdbc:taos-jdbcdriver:RELEASE','com.taosdata.jdbc:taos-jdbcdriver:3.10.1'),
 ('orientdb_jdbc','com.orientechnologies:orientdb-jdbc:RELEASE','com.orientechnologies:orientdb-jdbc:3.2.59'),
 ('presto_jdbc','com.facebook.presto:presto-jdbc:RELEASE','com.facebook.presto:presto-jdbc:0.300'),
 ('prestosql_jdbc','io.prestosql:presto-jdbc:RELEASE','io.prestosql:presto-jdbc:350'),
 ('trino_jdbc','io.trino:trino-jdbc:RELEASE','io.trino:trino-jdbc:484'),
 ('apache_solrj','org.apache.solr:solr-solrj:RELEASE','org.apache.solr:solr-solrj:10.1.0'),
 ('omnisci_mapd','com.omnisci:omnisci-jdbc:RELEASE','com.omnisci:omnisci-jdbc:5.10.0'),
 ('cratedb','io.crate:crate-jdbc:RELEASE','io.crate:crate-jdbc:2.9.0'),
 ('gizmosql','com.gizmodata:gizmosql-jdbc-driver:RELEASE','com.gizmodata:gizmosql-jdbc-driver:1.8.0'),
 ('sqream_db','com.sqream:sqream-jdbc:RELEASE','com.sqream:sqream-jdbc:6.7'),
 ('apache_kylin','org.apache.kylin:kylin-jdbc:RELEASE,javax.xml.bind:jaxb-api:RELEASE','org.apache.kylin:kylin-jdbc:5.0.5,javax.xml.bind:jaxb-api:2.4.0-b180830.0359'),
 ('salesforce_datacloud','com.salesforce.datacloud:jdbc:shaded:RELEASE','com.salesforce.datacloud:jdbc:shaded:1.2.0'),
 ('teiid','org.teiid:teiid:jdbc:LATEST','org.teiid:teiid:jdbc:16.0.0'),
 ('h2gis_embedded','org.orbisgis:h2gis:RELEASE','org.orbisgis:h2gis:2.2.7'),
 ('h2gis_server','org.orbisgis:h2gis:RELEASE','org.orbisgis:h2gis:2.2.7'),
 ('sap_hana','com.sap.cloud.db.jdbc:ngdbc:RELEASE','com.sap.cloud.db.jdbc:ngdbc:2.31.8'),
 ('jtds','','net.sourceforge.jtds:jtds:1.3.1'),
 ('mssql_jdbc_jtds','','net.sourceforge.jtds:jtds:1.3.1'),
 ('mssql_jtds_legacy','net.sourceforge.jtds:jtds:RELEASE','net.sourceforge.jtds:jtds:1.3.1'),
 ('sybase_jtds','net.sourceforge.jtds:jtds:RELEASE','net.sourceforge.jtds:jtds:1.3.1'),
 ('ocient_jdbc','com.ocient:ocient-jdbc4:RELEASE','com.ocient:ocient-jdbc4:4.4.4'),
 ('postgres-gcloud-jdbc','org.postgresql:postgresql:42.7.11,com.google.cloud.sql:postgres-socket-factory:RELEASE','org.postgresql:postgresql:42.7.11,com.google.cloud.sql:postgres-socket-factory:1.31.3'),
 ('spanner_jdbc','nl.topicus:spanner-jdbc:RELEASE','nl.topicus:spanner-jdbc:1.1.6'),
 ('sqlite_jdbc','org.xerial:sqlite-jdbc:RELEASE','org.xerial:sqlite-jdbc:3.55.0.0'),
 ('libsql_jdbc','com.dbeaver.jdbc:com.dbeaver.jdbc.driver.libsql:RELEASE','com.dbeaver.jdbc:com.dbeaver.jdbc.driver.libsql:1.0.10'),
 ('tidb','com/mysql:mysql-connector-j:RELEASE','com.mysql:mysql-connector-j:26.10.0'),
 ('vertica-jdbc-8','com.vertica.jdbc:vertica-jdbc:RELEASE','com.vertica.jdbc:vertica-jdbc:25.3.0-0'),
 ('aim-tibero','','com.tmaxtibero:tbjdbc17:7.2.5')
) AS v(id,old,pinned) WHERE j.id=v.id AND j.preset AND j.artifacts=v.old;
UPDATE mdm_jdbc_driver j SET site=v.site FROM (VALUES
 ('aim-tibero','https://technet.tibero.com/index.html'),
 ('mimer','https://developer.mimer.com/products/downloads/jdbc-driver-for-mimer-sql/'),
 ('netezza','https://www.ibm.com/docs/en/netezza?topic=support-installing-configuring-jdbc'),
 ('sybase_jconn','https://userapps.support.sap.com/sap/support/knowledge/en/2473136'),
 ('cache','https://www.intersystems.com/support/')
) AS v(id,site) WHERE j.id=v.id AND j.preset AND j.site='';
