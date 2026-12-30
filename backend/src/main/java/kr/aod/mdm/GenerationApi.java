package kr.aod.mdm;

import java.security.Principal;
import java.util.*;
import java.util.function.Consumer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import static kr.aod.mdm.WordApi.*;
import kr.aod.mdm.MetadataApi.Source;

@RestController
@RequestMapping("/api/v1/generation")
class GenerationApi {
    private final Workflow flow;
    private final JdbcTemplate sql;
    private final SchemaReader reader;
    private final MetadataApi meta;
    private final tools.jackson.databind.json.JsonMapper json;
    private final ConnectionApi connections;
    GenerationApi(Workflow flow,JdbcTemplate sql,SchemaReader reader,MetadataApi meta,tools.jackson.databind.json.JsonMapper json,ConnectionApi connections){
        this.connections=connections;
        this.json=json;
        this.flow=flow;this.sql=sql;this.reader=reader;this.meta=meta;
    }
    record NewJob(String title,String method){}
    record Config(String system,String label,String vendor,String host,Integer port,String database,
                  String account,String password,List<String> schemas,UUID connection){}
    record State(long revision,int total,String method,boolean stale){}
    private static final String STALE="""
        (total>0 AND (
            EXISTS(SELECT FROM mdm_generation_filter f WHERE f.job=j.id AND f.settings<>f.applied)
            OR EXISTS(SELECT FROM mdm_generation_source s JOIN mdm_generation_scope_filter f ON f.source_id=s.id
                      WHERE s.job=j.id AND f.settings IS DISTINCT FROM f.applied)
        ))
        """;
    private boolean canConnect(Principal u){
        return Boolean.TRUE.equals(sql.queryForObject("SELECT mdm_allowed(?,'SCHEMA_COLLECT')",Boolean.class,u.getName()));
    }
    private void requireConnect(Principal u){
        if(!canConnect(u))throw new Invalid(403,"GEN_ACCESS","새 DB 연결에는 전체 범위의 스키마수집 권한이 필요합니다.");
    }
    private State access(Principal u,UUID job,Long revision){
        flow.require(u,"writer","admin");
        var rows=sql.query("SELECT revision,total,method,"+STALE+" FROM mdm_generation j WHERE id=? AND author=?"+(revision==null?"":" FOR UPDATE"),
            (rs,i)->new State(rs.getLong(1),rs.getInt(2),rs.getString(3),rs.getBoolean(4)),job,u.getName());
        if(rows.isEmpty())throw new Invalid(404,"GEN_JOB","작업을 찾을 수 없습니다.");
        var state=rows.getFirst();
        if(revision!=null)fresh(state.revision==revision);
        return state;
    }
    private Object update(UUID job,int count,boolean analyzed){
        sql.update("UPDATE mdm_generation SET total=?,analyzed=?,revision=revision+1,updated_at=clock_timestamp() WHERE id=?",count,analyzed,job);
        return ok(job);
    }
    @GetMapping
    Object list(Principal u){
        flow.require(u,"writer","admin");
        return ok(Map.of("canConnect",canConnect(u),"headers",DefinitionImport.HEADERS,"jobs",sql.queryForList("""
            SELECT j.*, %s AS stale, (SELECT count(*) FROM mdm_generation_source WHERE job=j.id) AS connections
            FROM mdm_generation j WHERE author=? ORDER BY updated_at DESC
            """.formatted(STALE),u.getName())));
    }
    @PostMapping
    Object create(Principal u,@RequestBody NewJob job){
        flow.require(u,"writer","admin");
        check(!trim(job.title).isBlank()&&job.title.length()<=100,"작업명을 100자 이내로 입력하세요.");
        check("FILE".equals(job.method)||"DB".equals(job.method),"수집 방법을 선택하세요.");
        if("DB".equals(job.method))requireConnect(u);
        var id=UUID.randomUUID();
        sql.update("INSERT INTO mdm_generation(id,title,method,author) VALUES(?,?,?,?)",id,job.title.strip(),job.method,u.getName());
        return ok(id);
    }
    @PostMapping("/{job}/delete")
    @Transactional
    Object delete(Principal u,@PathVariable UUID job,@RequestParam long revision){
        access(u,job,revision);
        sql.update("DELETE FROM mdm_generation WHERE id=?",job);
        return ok(true);
    }
    @GetMapping("/{job}/connections")
    Object profiles(Principal u,@PathVariable UUID job){
        check(access(u,job,null).method.equals("DB"),"DB연결 작업만 가능합니다.");
        requireConnect(u);
        return ok(Map.of("profiles",sql.queryForList("""
            SELECT c.id,c.label,c.vendor,d.name AS driver,c.version
            FROM mdm_db_connection c JOIN mdm_jdbc_driver d ON d.id=c.driver_id
            WHERE d.id<>'aim-mongo' ORDER BY c.label
            """),"systems",sql.queryForList("SELECT code,name FROM mdm_db_system ORDER BY name"),
            "bindings",sql.queryForList("""
            SELECT d.connection_id AS connection,s.name AS system,d.label
            FROM mdm_database d JOIN mdm_db_system s ON s.id=d.system_id
            WHERE d.retired_at IS NULL AND d.connection_id IS NOT NULL ORDER BY s.name,d.label
            """)));
    }
    private ConnectionApi.Link profile(UUID id,boolean lock){
        var link=connections.load(id,lock);
        check(link.connector()!=null,"컬럼정의서 수집에는 JDBC 연결정보가 필요합니다.");
        return link;
    }
    private Source source(Config c,UUID id){
        for(String s:new String[]{c.system,c.label,c.database,c.host,c.account})
            check(!trim(s).isBlank()&&s.length()<=200,"시스템명, DB명, 접속 정보를 확인하세요.");
        check(c.port!=null&&!trim(c.password).isEmpty(),"포트와 계정 비밀번호를 입력하세요.");
        check(c.vendor!=null&&Set.of("PostgreSQL","Oracle","Tibero","MySQL","MariaDB","MSSQL").contains(c.vendor),"DB 종류를 확인하세요.");
        return new Source(id,c.label.strip(),c.vendor,c.host.strip(),c.port,c.database.strip(),c.account.strip(),c.password);
    }
    @PostMapping("/{job}/test")
    Object test(Principal u,@PathVariable UUID job,@RequestBody Config c){
        check(access(u,job,null).method.equals("DB"),"DB연결 작업만 가능합니다.");
        requireConnect(u);
        if(c.connection==null)return ok(reader.read(source(c,null),Set.of(),null));
        var link=profile(c.connection,false);
        return ok(reader.read(link.source(),Set.of(),null,null,link.connector()));
    }
    private void resetColumns(UUID job){
        sql.update("DELETE FROM mdm_generation_column WHERE job=?",job);
    }
    @PostMapping("/{job}/sources")
    @Transactional
    Object register(Principal u,@PathVariable UUID job,@RequestParam long revision,@RequestBody Config c){
        check(access(u,job,revision).method.equals("DB"),"DB연결 작업만 가능합니다.");
        requireConnect(u);
        check(c.schemas!=null&&!c.schemas.isEmpty()&&c.schemas.stream().noneMatch(Objects::isNull),"스키마를 선택하세요.");
        check(!trim(c.system).isEmpty()&&c.system.length()<=200&&!trim(c.label).isEmpty()&&c.label.length()<=200,"시스템명과 DB명을 확인하세요.");
        UUID id=UUID.randomUUID();
        var link=c.connection==null?null:profile(c.connection,true);
        var s=link==null?source(c,id):link.source();
        var schemas=new TreeSet<>(c.schemas);
        var probe=reader.read(s,schemas,null,null,link==null?null:link.connector());
        int n=sql.update("""
            INSERT INTO mdm_generation_source(id,job,system_nm,db_nm,vendor,host,port,database_nm,account,secret,schemas,version,connection_id)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT(job,system_nm,db_nm) DO NOTHING
            """,id,job,c.system.strip(),c.label.strip(),s.vendor(),link==null?s.host():"",link==null?s.port():0,
            link==null?s.database():"",link==null?s.account():"",link==null?meta.secret(s.password(),id,true):null,
            schemas.toArray(String[]::new),probe.version(),c.connection);
        check(n==1,"같은 시스템에 이미 등록된 DB명입니다.");
        resetColumns(job);
        return update(job,0,false);
    }
    @PostMapping("/{job}/sources/{id}/remove")
    @Transactional
    Object remove(Principal u,@PathVariable UUID job,@PathVariable UUID id,@RequestParam long revision){
        access(u,job,revision);
        requireConnect(u);
        fresh(sql.update("DELETE FROM mdm_generation_source WHERE job=? AND id=?",job,id)==1);
        resetColumns(job);
        return update(job,0,false);
    }
    private static final String FIELDS="system_nm,db_nm,schema_nm,owner_nm,table_en,table_ko,col_en,col_ko,data_type,data_len,scale_val,pk,ordinal";
    private class Batch implements Consumer<String[]> {
        final UUID job;
        int count;
        final List<Object[]> buffer=new ArrayList<>();
        Batch(UUID job,int count){this.job=job;this.count=count;}
        public void accept(String[] data){
            var values=new Object[data.length+2];
            values[0]=job;values[1]=++count;
            System.arraycopy(data,0,values,2,data.length);
            buffer.add(values);
            if(buffer.size()==500)flush();
        }
        void flush(){
            if(buffer.isEmpty())return;
            sql.batchUpdate("INSERT INTO mdm_generation_column(job,seq,"+FIELDS+") VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",buffer);
            buffer.clear();
        }
    }
    @PostMapping("/{job}/import")
    @Transactional
    Object upload(Principal u,@PathVariable UUID job,@RequestParam long revision,@RequestParam boolean append,
                  @RequestParam(required=false) MultipartFile file,@RequestParam(required=false) String text){
        var state=access(u,job,revision);
        check(state.method.equals("FILE"),"직접등록 작업만 가능합니다.");
        check((file==null)!=(text==null),"엑셀 파일 또는 붙여넣기 내용을 확인하세요.");
        if(!append)resetColumns(job);
        int before=append?state.total:0;
        var batch=new Batch(job,before);
        var input=new DefinitionImport(batch);
        if(file!=null)input.workbook(file);else input.paste(text);
        check(batch.count>before,"등록할 컬럼이 없습니다.");
        batch.flush();
        return update(job,batch.count,false);
    }
    private GenerationFilter.Settings settings(UUID job){
        var rows=sql.queryForList("SELECT settings::text FROM mdm_generation_filter WHERE job=?",String.class,job);
        return rows.isEmpty()?GenerationFilter.EMPTY:json.readValue(rows.getFirst(),GenerationFilter.Settings.class);
    }

    private Map<UUID,Map<String,GenerationFilter.Settings>> overrides(UUID job){
        var result=new HashMap<UUID,Map<String,GenerationFilter.Settings>>();
        sql.query("""
            SELECT f.source_id,f.schema_nm,f.settings::text
            FROM mdm_generation_scope_filter f JOIN mdm_generation_source s ON f.source_id=s.id
            WHERE s.job=? AND f.settings IS NOT NULL
            """,rs->{
                result.computeIfAbsent(rs.getObject(1,UUID.class),k->new HashMap<>())
                    .put(rs.getString(2),json.readValue(rs.getString(3),GenerationFilter.Settings.class));
            },job);
        return result;
    }

    @PostMapping("/{job}/filters")
    @Transactional
    Object saveFilters(Principal u,@PathVariable UUID job,@RequestParam long revision,
                       @RequestParam(required=false) UUID source,@RequestParam(required=false) String schema,
                       @RequestBody GenerationFilter.Settings settings){
        var state=access(u,job,revision);
        check(state.method.equals("DB"),"DB연결 작업만 가능합니다.");
        requireConnect(u);
        if(source==null){
            check(schema==null,"스키마 조건을 설정할 DB를 선택하세요.");
            new GenerationFilter(settings);
            sql.update("""
                INSERT INTO mdm_generation_filter(job,settings) VALUES(?,?::jsonb)
                ON CONFLICT(job) DO UPDATE SET settings=excluded.settings
                """,job,json.writeValueAsString(settings));
        }else{
            check(schema==null||!schema.isEmpty(),"스키마를 선택하세요.");
            String key=schema==null?"":schema;
            check(sql.queryForObject("""
                SELECT EXISTS(SELECT FROM mdm_generation_source
                WHERE job=? AND id=? AND (?='' OR ?=ANY(schemas)))
                """,Boolean.class,job,source,key,key),"이 작업에 등록된 DB와 스키마를 선택하세요.");
            new GenerationFilter(GenerationFilter.EMPTY.withOverrides(settings));
            sql.update("""
                INSERT INTO mdm_generation_scope_filter(source_id,schema_nm,settings) VALUES(?,?,?::jsonb)
                ON CONFLICT(source_id,schema_nm) DO UPDATE SET settings=excluded.settings
                """,source,key,settings.inheritsBoth()?null:json.writeValueAsString(settings));
        }
        return update(job,state.total,false);
    }

    record ConnectionInfo(UUID id,String system,String label,UUID connection,Source direct,Set<String> schemas){}
    @PostMapping("/{job}/collect")
    @Transactional
    Object collect(Principal u,@PathVariable UUID job,@RequestParam long revision){
        check(access(u,job,revision).method.equals("DB"),"DB연결 작업만 가능합니다.");
        requireConnect(u);
        var sources=sql.query("SELECT * FROM mdm_generation_source WHERE job=? ORDER BY system_nm,db_nm",(rs,i)->{
            var id=rs.getObject("id",UUID.class);
            var connection=rs.getObject("connection_id",UUID.class);
            return new ConnectionInfo(id,rs.getString("system_nm"),rs.getString("db_nm"),connection,
                connection==null?new Source(id,rs.getString("db_nm"),rs.getString("vendor"),rs.getString("host"),rs.getInt("port"),
                    rs.getString("database_nm"),rs.getString("account"),meta.secret(rs.getString("secret"),id,false)):null,
                new LinkedHashSet<>(Arrays.asList((String[])rs.getArray("schemas").getArray())));
        },job);
        check(!sources.isEmpty(),"먼저 DB를 등록하세요.");
        var settings=settings(job);
        var scoped=overrides(job);
        var compiled=new HashMap<GenerationFilter.Settings,GenerationFilter>();
        var batch=new Batch(job,0);
        resetColumns(job);
        for(var info:sources){
            var local=scoped.getOrDefault(info.id,Map.of());
            var database=settings.withOverrides(local.get(""));
            var filters=new HashMap<String,GenerationFilter>();
            for(String schema:info.schemas){
                var effective=database.withOverrides(local.get(schema));
                filters.put(schema,compiled.computeIfAbsent(effective,GenerationFilter::new));
            }
            try{
                var link=info.connection==null?null:profile(info.connection,false);
                var s=link==null?info.direct:link.source();
                reader.read(s,info.schemas,null,new DefinitionReader(info.system,info.label,row->{
                    if(filters.get(row[2]).accepts(row))batch.accept(row);
                }),link==null?null:link.connector());
            }catch(Invalid e){
                throw new Invalid(400,"GEN_COLLECT",info.system+" / "+info.label+" · "+e.p.message());
            }
        }
        int scanned=compiled.values().stream().mapToInt(f->f.scanned).sum();
        int excluded=compiled.values().stream().mapToInt(f->f.excluded).sum();
        check(scanned>0,"조회할 수 있는 컬럼이 없습니다. 선택한 스키마와 권한을 확인하세요.");
        check(batch.count>0,"조건에 맞는 컬럼이 없습니다. 기존 수집본은 유지됩니다. 수집대상과 제외대상을 확인하세요.");
        String snapshot=json.writeValueAsString(settings);
        sql.update("""
            INSERT INTO mdm_generation_filter(job,settings,applied,scanned,excluded) VALUES(?,?::jsonb,?::jsonb,?,?)
            ON CONFLICT(job) DO UPDATE SET applied=excluded.applied,scanned=excluded.scanned,excluded=excluded.excluded
            """,job,snapshot,snapshot,scanned,excluded);
        sql.update("""
            DELETE FROM mdm_generation_scope_filter f USING mdm_generation_source s
            WHERE s.job=? AND s.id=f.source_id AND f.settings IS NULL
            """,job);
        sql.update("""
            UPDATE mdm_generation_scope_filter f SET applied=f.settings FROM mdm_generation_source s
            WHERE s.job=? AND s.id=f.source_id AND f.settings IS DISTINCT FROM f.applied
            """,job);
        batch.flush();
        return update(job,batch.count,false);
    }
    @PostMapping("/{job}/analyze")
    @Transactional
    Object analyze(Principal u,@PathVariable UUID job,@RequestParam long revision){
        var state=access(u,job,revision);
        check(state.total>0,"먼저 컬럼정의서를 등록하세요.");
        check(!state.stale,"수집 조건이 변경되었습니다. 컬럼정의서를 다시 수집하세요.");
        return update(job,state.total,true);
    }

    private enum Difference {
        EN_KO("col_en","col_ko"),
        KO_EN("col_ko","col_en"),
        EN_TYPE("col_en","data_type"),
        EN_LENGTH("col_en,data_type","data_len");
        final String keys,value;
        Difference(String keys,String value){this.keys=keys;this.value=value;}
        String groups(){
            return "SELECT "+keys+" FROM mdm_generation_column WHERE job=? "+
              (this==KO_EN?"AND col_ko<>'' ":"")+
              "AND "+value+"<>'' GROUP BY "+keys+" HAVING count(DISTINCT "+value+")>1";
        }
    }
    private Map<String,Object> statistics(UUID job){
        var data=sql.queryForMap("""
            SELECT count(DISTINCT system_nm) AS systems,
                   count(DISTINCT (system_nm,db_nm)) AS databases,
                   count(DISTINCT (system_nm,db_nm,schema_nm)) AS schemas,
                   count(DISTINCT (system_nm,db_nm,schema_nm,table_en)) AS tables,
                   count(*) AS columns,count(*) FILTER(WHERE col_ko='') AS missing,
                   count(DISTINCT col_en) AS en,count(DISTINCT nullif(col_ko,'')) AS ko,
                   count(DISTINCT (col_en,col_ko)) FILTER(WHERE col_ko<>'') AS en_ko,
                   count(DISTINCT (col_en,data_type)) AS en_type,
                   count(DISTINCT (col_en,col_ko,data_type)) FILTER(WHERE col_ko<>'') AS en_ko_type,
                   count(DISTINCT (col_en,col_ko,data_type,data_len,scale_val)) FILTER(WHERE col_ko<>'') AS full_key
            FROM mdm_generation_column WHERE job=?
            """,job);
        var differences=new LinkedHashMap<String,Long>();
        for(var d:Difference.values())
            differences.put(d.name(),sql.queryForObject("SELECT count(*) FROM ("+d.groups()+") g",Long.class,job));
        return Map.of("counts",data,"differences",differences);
    }
    @GetMapping("/{job}")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    Object detail(Principal u,@PathVariable UUID job,@RequestParam(defaultValue="false") boolean report){
        var state=access(u,job,null);
        var data=sql.queryForMap("SELECT * FROM mdm_generation WHERE id=?",job);
        var sources=sql.queryForList("""
            SELECT id,system_nm,db_nm,vendor,host,port,database_nm,account,version,
                   (SELECT label FROM mdm_db_connection c WHERE c.id=connection_id) AS connection_label,
                   array_to_string(schemas,', ') AS schemas,to_json(schemas)::text AS schema_list
            FROM mdm_generation_source WHERE job=? ORDER BY system_nm,db_nm
            """,job);
        var scoped=overrides(job);
        for(var source:sources){
            var local=scoped.getOrDefault(source.get("id"),Map.of());
            source.put("schemaList",json.readValue((String)source.remove("schema_list"),String[].class));
            source.put("dbFilters",local.get(""));
            source.put("schemaFilters",local.entrySet().stream().filter(e->!e.getKey().isEmpty())
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey,Map.Entry::getValue)));
        }
        data.put("sources",sources);
        if(state.method.equals("DB")){
            data.put("filters",settings(job));
            data.put("stale",state.stale);
            if(state.total>0)sql.query("SELECT scanned,excluded FROM mdm_generation_filter WHERE job=?",rs->{
                data.put("scanned",rs.getObject(1));
                data.put("excluded",rs.getObject(2));
            },job);
        }
        if(report&&state.total>0&&!state.stale)data.put("report",statistics(job));
        return ok(data);
    }
    @GetMapping("/{job}/rows")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    Object rows(Principal u,@PathVariable UUID job,@RequestParam long revision,@RequestParam(defaultValue="0") int page,
                @RequestParam(required=false) Difference difference){
        var state=access(u,job,null);
        fresh(state.revision==revision);
        check(page>=0&&page<=Integer.MAX_VALUE/100,"페이지 번호를 확인하세요.");
        String from=" FROM mdm_generation_column c ";
        List<Object> args=new ArrayList<>();
        if(difference!=null){
            from+=" JOIN ("+difference.groups()+") d USING("+difference.keys+") ";
            args.add(job);
        }
        from+=" WHERE c.job=?";
        args.add(job);
        if(difference!=null)from+=" AND "+difference.value+"<>''";
        long count=difference==null?state.total:sql.queryForObject("SELECT count(*)"+from,Long.class,args.toArray());
        String order=difference==null?"seq":difference.keys+","+difference.value+",seq";
        args.add(page*100);
        var rows=sql.query("SELECT "+FIELDS+from+" ORDER BY "+order+" LIMIT 100 OFFSET ?",
            (rs,i)->{
                var values=new String[DefinitionImport.HEADERS.size()];
                for(int col=0;col<values.length;col++)values[col]=rs.getString(col+1);
                return values;
            },args.toArray());
        return ok(Map.of("total",count,"rows",rows));
    }
}
