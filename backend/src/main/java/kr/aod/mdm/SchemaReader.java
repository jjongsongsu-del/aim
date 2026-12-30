package kr.aod.mdm;

import java.sql.*;
import java.util.*;
import java.util.function.Consumer;
import com.mongodb.*;
import com.mongodb.client.MongoClients;
import org.springframework.stereotype.Component;
import static kr.aod.mdm.WordApi.*;
import kr.aod.mdm.MetadataApi.Source;

@Component
class SchemaReader {
    private final MetadataApi meta;
    SchemaReader(MetadataApi meta){this.meta=meta;}
    record Probe(String version,Set<String> schemas){}
    record Item(String schema,String kind,String parent,String name,Object attrs){}
    interface DefinitionReader {
        void scan(Connection connection,String schema,String dialect) throws SQLException;
    }
    interface Connector {Connection open() throws SQLException;}
    // A registered driver's editable display name may differ from the JDBC product.
    private static String dialect(DatabaseMetaData md,String fallback) {
        try{
            return switch(Objects.toString(md.getDatabaseProductName(),"").toLowerCase(Locale.ROOT)){
                case "postgresql"->"PostgreSQL";
                case "mysql"->"MySQL";
                case "mariadb"->"MariaDB";
                case "oracle"->"Oracle";
                case "tibero"->"Tibero";
                case "microsoft sql server"->"MSSQL";
                default->fallback;
            };
        }catch(SQLException unsupported){return fallback;}
    }
    Probe read(Source source,Set<String> selected,Consumer<Item> sink){
        return read(source,selected,sink,null);
    }
    Probe read(Source source,Set<String> selected,Consumer<Item> sink,DefinitionReader definitions){
        return read(source,selected,sink,definitions,null);
    }
    Probe read(Source source,Set<String> selected,Consumer<Item> sink,DefinitionReader definitions,Connector connector){
        meta.checkEndpoint(source);
        try{
            if(source.vendor().equals("MongoDB"))return mongo(source,meta.url(source),selected,sink);
            try(var c=connector==null ? meta.connect(source) : connector.open()){
                var md=c.getMetaData();
                String dialect=connector==null?source.vendor():dialect(md,source.vendor());
                boolean byCatalog=Set.of("MySQL","MariaDB").contains(dialect);
                boolean pg=dialect.equals("PostgreSQL");
                if(pg){
                    c.setReadOnly(true);
                    c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                    c.setAutoCommit(false);
                }
                var schemas=new TreeSet<String>();
                try(var rs=byCatalog?md.getCatalogs():md.getSchemas()){
                    while(rs.next()){
                        String name=rs.getString(1);
                        if(name!=null&&!name.startsWith("pg_toast")&&!name.startsWith("pg_temp_")&&
                           !Set.of("pg_catalog","information_schema","performance_schema","sys","mysql").contains(name))schemas.add(name);
                    }
                }
                if(pg){
                    try(var stmt=c.createStatement();var r=stmt.executeQuery("SELECT nspname FROM pg_namespace WHERE NOT has_schema_privilege(oid,'USAGE')")){
                        while(r.next())schemas.remove(r.getString(1));
                    }
                }
                check(schemas.containsAll(selected),"선택한 스키마의 조회 권한 또는 존재 여부를 확인하세요. 기존 수집본은 유지됩니다.");
                if(definitions!=null)for(String schema:selected)definitions.scan(c,schema,dialect);
                if(sink!=null)for(String schema:selected){
                    if(pg)postgres(c,schema,sink);
                    else jdbc(c,schema,byCatalog,dialect,sink);
                }
                return new Probe(Objects.toString(md.getDatabaseProductVersion(),""),schemas);
            }
        }catch(SQLException|MongoException e){
            throw new Invalid(400,"DB_CONNECT","접속 또는 메타수집 실패 · "+source.vendor()+" 드라이버, 접속 정보와 메타데이터 조회 권한을 확인하세요.");
        }
    }
    private Probe mongo(Source source,String url,Set<String> selected,Consumer<Item> sink){
        var config=MongoClientSettings.builder().applyConnectionString(new ConnectionString(url))
            .credential(MongoCredential.createCredential(source.account(),source.database(),source.password().toCharArray())).build();
        try(var client=MongoClients.create(config)){
            var names=new TreeSet<String>();
            for(String name:client.listDatabaseNames())if(!Set.of("admin","config","local").contains(name))names.add(name);
            check(names.containsAll(selected),"선택한 MongoDB 데이터베이스를 확인하세요.");
            var version=client.getDatabase(source.database()).runCommand(new org.bson.Document("buildInfo",1)).getString("version");
            if(sink!=null)for(String schema:selected){
                var db=client.getDatabase(schema);
                for(var doc:db.listCollections()){
                    String name=doc.getString("name");
                    boolean view="view".equals(doc.getString("type"));
                    var options=doc.get("options",new org.bson.Document());
                    sink.accept(new Item(schema,view?"VIEW":"COLLECTION","",name,Map.of("options",options.toJson())));
                    var validator=options.get("validator",new org.bson.Document());
                    var properties=validator.get("$jsonSchema",new org.bson.Document()).get("properties",new org.bson.Document());
                    for(String key:properties.keySet())sink.accept(new Item(schema,"FIELD",name,key,Map.of("definition",String.valueOf(properties.get(key)))));
                    if(!view)for(var idx:db.getCollection(name).listIndexes())
                        sink.accept(new Item(schema,"INDEX",name,idx.getString("name"),Map.of("definition",idx.toJson())));
                }
            }
            return new Probe(version,names);
        }
    }
    private void query(Connection c,String schema,Consumer<Item> sink,String sql)throws SQLException{
        try(var ps=c.prepareStatement(sql)){
            ps.setString(1,schema);ps.setFetchSize(500);ps.setQueryTimeout(90);
            try(var rs=ps.executeQuery()){
                var md=rs.getMetaData();
                while(rs.next()){
                    var attrs=new TreeMap<String,String>();
                    for(int i=4;i<=md.getColumnCount();i++)attrs.put(md.getColumnLabel(i),rs.getString(i));
                    sink.accept(new Item(schema,rs.getString(1),Objects.toString(rs.getString(2),""),rs.getString(3),attrs));
                }
            }
        }
    }
    private void postgres(Connection c,String schema,Consumer<Item> sink)throws SQLException{
        query(c,schema,sink,"""
            SELECT CASE c.relkind WHEN 'v' THEN 'VIEW' WHEN 'm' THEN 'MATERIALIZED VIEW' WHEN 'f' THEN 'FOREIGN TABLE'
                WHEN 'S' THEN 'SEQUENCE' WHEN 'p' THEN 'PARTITIONED TABLE' ELSE 'TABLE' END,'',c.relname,
                obj_description(c.oid,'pg_class') AS comment,c.relpersistence AS persistence,
                CASE WHEN c.relkind IN ('v','m') THEN pg_get_viewdef(c.oid,true) END AS definition,
                pg_get_partkeydef(c.oid) AS partition_key, pg_get_expr(c.relpartbound,c.oid) AS partition_bound,
                s.seqstart,s.seqincrement,s.seqmax,s.seqmin,s.seqcache,s.seqcycle,s.seqtypid::regtype AS sequence_type
            FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace LEFT JOIN pg_sequence s ON s.seqrelid=c.oid
            WHERE n.nspname=? AND c.relkind IN ('r','v','m','S','p','f') AND has_schema_privilege(n.oid,'USAGE')
            """);
        query(c,schema,sink,"""
            SELECT 'COLUMN',c.relname,a.attname,a.attnum AS position,format_type(a.atttypid,a.atttypmod) AS data_type,
                a.attnotnull AS not_null,pg_get_expr(d.adbin,d.adrelid) AS default_value,a.attidentity AS identity,
                a.attgenerated AS generated,col_description(c.oid,a.attnum) AS comment,co.collname AS collation_name
            FROM pg_attribute a JOIN pg_class c ON a.attrelid=c.oid JOIN pg_namespace n ON c.relnamespace=n.oid
            LEFT JOIN pg_attrdef d ON d.adrelid=c.oid AND d.adnum=a.attnum LEFT JOIN pg_collation co ON co.oid=a.attcollation
            WHERE n.nspname=? AND c.relkind IN ('r','p','v','m','f') AND a.attnum>0 AND NOT a.attisdropped
            """);
        query(c,schema,sink,"""
            WITH targets AS (SELECT c.oid,c.relname FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname=?)
            SELECT 'INDEX',t.relname,i.relname,pg_get_indexdef(i.oid) AS definition FROM targets t JOIN pg_index x ON x.indrelid=t.oid JOIN pg_class i ON i.oid=x.indexrelid
            UNION ALL SELECT 'CONSTRAINT',t.relname,k.conname,pg_get_constraintdef(k.oid) FROM targets t JOIN pg_constraint k ON k.conrelid=t.oid
            UNION ALL SELECT 'TRIGGER',t.relname,g.tgname,pg_get_triggerdef(g.oid) FROM targets t JOIN pg_trigger g ON g.tgrelid=t.oid WHERE NOT g.tgisinternal
            """);
        query(c,schema,sink,"""
            SELECT CASE p.prokind WHEN 'p' THEN 'PROCEDURE' ELSE 'FUNCTION' END,'',
              p.proname||'('||pg_get_function_identity_arguments(p.oid)||')',pg_get_function_result(p.oid) AS result,
              md5(pg_get_functiondef(p.oid)) AS definition_fingerprint
            FROM pg_proc p JOIN pg_namespace n ON p.pronamespace=n.oid WHERE n.nspname=? AND p.prokind IN ('f','p')
            """);
    }
    private void jdbc(Connection c,String schema,boolean byCatalog,String vendor,Consumer<Item> sink)throws SQLException{
        var md=c.getMetaData();
        String cat=byCatalog?schema:c.getCatalog(),sc=byCatalog?null:schema;
        var tables=new LinkedHashSet<String>();
        try(var r=md.getTables(cat,sc,"%",null)){
            while(r.next()){
                if(!schema.equals(r.getString(byCatalog?"TABLE_CAT":"TABLE_SCHEM")))continue;
                String type=r.getString("TABLE_TYPE"),name=r.getString("TABLE_NAME");
                if(type.equals("BASE TABLE"))type="TABLE";
                if(type.equals("TABLE"))tables.add(name);
                if(type.equals("SEQUENCE")&&Set.of("Oracle","Tibero","MSSQL").contains(vendor))continue;
                sink.accept(new Item(schema,type,"",name,Map.of("remarks",trim(r.getString("REMARKS")))));
            }
        }
        try(var r=md.getColumns(cat,sc,"%","%")){
            while(r.next()){
                if(!schema.equals(r.getString(byCatalog?"TABLE_CAT":"TABLE_SCHEM")))continue;
                var attrs=new TreeMap<String,String>();
                for(String k:List.of("TYPE_NAME","COLUMN_SIZE","DECIMAL_DIGITS","IS_NULLABLE","COLUMN_DEF","ORDINAL_POSITION","REMARKS"))attrs.put(k,r.getString(k));
                sink.accept(new Item(schema,"COLUMN",r.getString("TABLE_NAME"),r.getString("COLUMN_NAME"),attrs));
            }
        }
        for(String table:tables){
            var keys=new TreeMap<String,Map<String,String>>();
            try(var r=md.getIndexInfo(cat,sc,table,false,true)){
                while(r.next()){
                    String name=r.getString("INDEX_NAME");
                    if(name==null)continue;
                    var idx=keys.computeIfAbsent(name,k->new TreeMap<>());
                    idx.put("non_unique",r.getString("NON_UNIQUE"));
                    idx.put(r.getString("ORDINAL_POSITION"),r.getString("COLUMN_NAME")+" "+r.getString("ASC_OR_DESC"));
                }
            }
            keys.forEach((name,attrs)->sink.accept(new Item(schema,"INDEX",table,name,attrs)));
        }
        if(Set.of("Oracle","Tibero").contains(vendor)){
            query(c,schema,sink,"SELECT 'SEQUENCE',NULL,sequence_name,min_value,max_value,increment_by,cycle_flag,cache_size FROM all_sequences WHERE sequence_owner=?");
            query(c,schema,sink,"SELECT 'VIEW DEFINITION',NULL,view_name,text FROM all_views WHERE owner=?");
            query(c,schema,sink,"SELECT object_type,NULL,object_name,status,last_ddl_time FROM all_objects WHERE owner=? AND object_type IN ('FUNCTION','PROCEDURE','PACKAGE','TRIGGER','TYPE')");
        }else{
            query(c,schema,sink,"SELECT 'VIEW DEFINITION',NULL,table_name,view_definition FROM information_schema.views WHERE table_schema=?");
            query(c,schema,sink,"SELECT routine_type,NULL,specific_name,data_type FROM information_schema.routines WHERE routine_schema=?");
            if(vendor.equals("MSSQL"))query(c,schema,sink,"SELECT 'SEQUENCE',NULL,sequence_name,start_value,increment,minimum_value,maximum_value FROM information_schema.sequences WHERE sequence_schema=?");
        }
    }
}
