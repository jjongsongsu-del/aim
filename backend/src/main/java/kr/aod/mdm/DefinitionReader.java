package kr.aod.mdm;

import java.sql.*;
import java.util.function.Consumer;
import static kr.aod.mdm.WordApi.trim;

// Read catalog information only. Never sample application data.
final class DefinitionReader implements SchemaReader.DefinitionReader {
    private final String system, database;
    private final Consumer<String[]> sink;
    DefinitionReader(String system,String database,Consumer<String[]> sink){
        this.system=system;this.database=database;this.sink=sink;
    }
    private static final String PG="""
        SELECT pg_get_userbyid(c.relowner),c.relname,obj_description(c.oid,'pg_class'),a.attname,
          col_description(c.oid,a.attnum),format_type(a.atttypid,NULL),
          CASE WHEN a.atttypid IN (1042,1043,1560,1562) THEN information_schema._pg_char_max_length(a.atttypid,a.atttypmod)
               WHEN a.atttypid=1700 THEN information_schema._pg_numeric_precision(a.atttypid,a.atttypmod) END,
          CASE WHEN a.atttypid=1700 AND a.atttypmod>=4 THEN (((a.atttypmod-4)&2047) # 1024)-1024 END,
          CASE WHEN a.attnum=ANY(k.conkey) THEN 'Y' ELSE 'N' END,a.attnum
        FROM pg_class c JOIN pg_namespace n ON c.relnamespace=n.oid JOIN pg_attribute a ON a.attrelid=c.oid
        LEFT JOIN pg_constraint k ON k.conrelid=c.oid AND k.contype='p'
        WHERE n.nspname=? AND c.relkind IN ('r','p','f','v','m') AND a.attnum>0 AND NOT a.attisdropped
          AND has_column_privilege(c.oid,a.attnum,'SELECT')
        ORDER BY c.relname,a.attnum
        """;
    private static final String ORACLE="""
        SELECT c.owner,c.table_name,t.comments,c.column_name,m.comments,c.data_type,
          CASE WHEN c.data_type IN ('NUMBER','FLOAT') THEN c.data_precision
               WHEN c.data_type IN ('VARCHAR2','CHAR','NVARCHAR2','NCHAR') THEN c.char_length ELSE c.data_length END,
          c.data_scale,CASE WHEN p.column_name IS NULL THEN 'N' ELSE 'Y' END,c.column_id
        FROM all_tab_columns c LEFT JOIN all_tab_comments t ON t.owner=c.owner AND t.table_name=c.table_name
        LEFT JOIN all_col_comments m ON m.owner=c.owner AND m.table_name=c.table_name AND m.column_name=c.column_name
        LEFT JOIN (SELECT k.owner,k.table_name,k.column_name FROM all_cons_columns k JOIN all_constraints a
           ON a.owner=k.owner AND a.constraint_name=k.constraint_name WHERE a.constraint_type='P') p
          ON p.owner=c.owner AND p.table_name=c.table_name AND p.column_name=c.column_name
        WHERE c.owner=? ORDER BY c.table_name,c.column_id
        """;
    private static final String MYSQL="""
        SELECT NULL,c.table_name,t.table_comment,c.column_name,c.column_comment,c.data_type,
          coalesce(c.character_maximum_length,c.numeric_precision),c.numeric_scale,
          CASE WHEN c.column_key='PRI' THEN 'Y' ELSE 'N' END,c.ordinal_position
        FROM information_schema.columns c JOIN information_schema.tables t
          ON t.table_schema=c.table_schema AND t.table_name=c.table_name
        WHERE c.table_schema=? ORDER BY c.table_name,c.ordinal_position
        """;
    private static final String MSSQL="""
        SELECT user_name(coalesce(o.principal_id,s.principal_id)),o.name,convert(nvarchar(4000),t.value),
          c.name,convert(nvarchar(4000),m.value),type_name(c.user_type_id),
          CASE WHEN type_name(c.user_type_id) IN ('decimal','numeric') THEN c.precision
               WHEN type_name(c.user_type_id) IN ('nchar','nvarchar') AND c.max_length>0 THEN c.max_length/2 ELSE c.max_length END,
          CASE WHEN type_name(c.user_type_id) IN ('decimal','numeric') THEN c.scale END,
          CASE WHEN EXISTS(SELECT 1 FROM sys.indexes i JOIN sys.index_columns k ON i.object_id=k.object_id AND i.index_id=k.index_id
               WHERE i.is_primary_key=1 AND k.object_id=o.object_id AND k.column_id=c.column_id AND k.key_ordinal>0)
            THEN 'Y' ELSE 'N' END,c.column_id
        FROM sys.objects o JOIN sys.schemas s ON o.schema_id=s.schema_id JOIN sys.columns c ON c.object_id=o.object_id
        LEFT JOIN sys.extended_properties t ON t.class=1 AND t.major_id=o.object_id AND t.minor_id=0 AND t.name='MS_Description'
        LEFT JOIN sys.extended_properties m ON m.class=1 AND m.major_id=o.object_id AND m.minor_id=c.column_id AND m.name='MS_Description'
        WHERE s.name=? AND o.type IN ('U','V') ORDER BY o.name,c.column_id
        """;
    @Override public void scan(Connection connection,String schema,String dialect)throws SQLException{
        String sql=switch(dialect){
            case "PostgreSQL"->PG;
            case "Oracle","Tibero"->ORACLE;
            case "MySQL","MariaDB"->MYSQL;
            case "MSSQL"->MSSQL;
            default->null;
        };
        if(sql==null){jdbc(connection.getMetaData(),schema);return;}
        try(var statement=connection.prepareStatement(sql)){
            statement.setString(1,schema);
            statement.setFetchSize(500);
            try(var rs=statement.executeQuery()){
                while(rs.next()){
                    var row=new String[DefinitionImport.HEADERS.size()];
                    row[0]=system;row[1]=database;row[2]=schema;
                    for(int i=1;i<=10;i++)row[i+2]=trim(rs.getString(i));
                    row[8]=row[8].toUpperCase(java.util.Locale.ROOT);
                    sink.accept(row);
                }
            }
        }
    }
    private static String pattern(DatabaseMetaData md,String value)throws SQLException{
        String escape=md.getSearchStringEscape();
        if(escape==null||escape.isEmpty())return value;
        return value.replace(escape,escape+escape).replace("_",escape+"_").replace("%",escape+"%");
    }
    // For registered JDBC drivers without dedicated catalog SQL, use metadata only.
    private void jdbc(DatabaseMetaData md,String schema)throws SQLException{
        record Table(String catalog,String name,String comment){}
        var tables=new java.util.ArrayList<Table>();
        String scope=pattern(md,schema);
        try(var rs=md.getTables(null,scope,"%",new String[]{"TABLE","BASE TABLE","VIEW"})){
            while(rs.next())if(schema.equals(rs.getString("TABLE_SCHEM")))
                tables.add(new Table(rs.getString("TABLE_CAT"),rs.getString("TABLE_NAME"),trim(rs.getString("REMARKS"))));
        }
        for(var t:tables){
            var pk=new java.util.HashSet<String>();
            try(var keys=md.getPrimaryKeys(t.catalog,schema,t.name)){
                while(keys.next())pk.add(keys.getString("COLUMN_NAME"));
            }catch(SQLFeatureNotSupportedException ignored){}
            try(var cols=md.getColumns(t.catalog,scope,pattern(md,t.name),"%")){
                while(cols.next()){
                    if(!schema.equals(cols.getString("TABLE_SCHEM"))||!t.name.equals(cols.getString("TABLE_NAME")))continue;
                    String name=cols.getString("COLUMN_NAME");
                    sink.accept(new String[]{system,database,schema,schema,t.name,t.comment,name,trim(cols.getString("REMARKS")),
                        trim(cols.getString("TYPE_NAME")).toUpperCase(java.util.Locale.ROOT),trim(cols.getString("COLUMN_SIZE")),
                        trim(cols.getString("DECIMAL_DIGITS")),pk.contains(name)?"Y":"N",trim(cols.getString("ORDINAL_POSITION"))});
                }
            }
        }
    }
}
