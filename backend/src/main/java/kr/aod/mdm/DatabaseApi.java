package kr.aod.mdm;

import java.util.*;
import java.sql.Timestamp;
import java.security.Principal;
import java.time.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;
import static kr.aod.mdm.WordApi.*;
import kr.aod.mdm.MetadataApi.Source;

@RestController
@RequestMapping("/api/v1/databases")
class DatabaseApi {
    private final Workflow flow;
    private final MetadataApi meta;
    private final SchemaReader reader;
    private final JdbcTemplate sql;
    private final TransactionTemplate tx;
    private final JsonMapper json;
    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    private final ConnectionApi connections;
    DatabaseApi(Workflow flow,MetadataApi meta,SchemaReader reader,TransactionTemplate tx,JsonMapper json,ConnectionApi connections){
        this.connections=connections;
        this.flow=flow;this.meta=meta;this.reader=reader;this.sql=flow.jdbc();this.tx=tx;this.json=json;
    }
    record SystemInput(UUID id,String code,String name,String description){}
    record Code(String code,String label,boolean enabled){}
    record Config(UUID id,UUID system,String environment,String family,String label,String description,
        String vendor,String version,String host,Integer port,String database,String account,String password,List<String> schemas,Long revision,UUID connection){}
    record Schedule(String cron,boolean auto,long revision){}
    record Range(LocalDate from,LocalDate to,String action){}
    record Key(String schema_nm,String kind,String parent_nm,String name,String change){}
    record Rev(long revision,List<Key> selected){}
    boolean collector(Principal u,UUID id){
        return sql.queryForObject("""
            SELECT EXISTS(SELECT FROM mdm_database WHERE id=? AND retired_at IS NULL
            AND mdm_allowed(?,'SCHEMA_COLLECT','',system_id::text,id::text,environment))
            """,Boolean.class,id,u.getName());
    }
    @PostMapping("/{id}/retire")
    @Transactional
    Object retire(Principal u,@PathVariable UUID id,@RequestBody Rev input){
        flow.require(u,"admin");
        fresh(sql.update("""
            UPDATE mdm_database SET retired_at=now(),retired_by=?,cron=null,next_run=null,auto_sync=false,
              revision=revision+1 WHERE id=? AND retired_at IS NULL AND revision=?
            """,u.getName(),id,input.revision)==1);
        return ok(true);
    }
    @GetMapping
    Object list(Principal u,@RequestParam(defaultValue="false")boolean manage,@RequestParam(defaultValue="false")boolean inventory){
        if(manage)flow.require(u,"admin");else flow.require(u,"admin","writer","reviewer","inspector");
        var systems=sql.queryForList("SELECT * FROM mdm_db_system s WHERE ? OR EXISTS (SELECT 1 FROM mdm_database d WHERE d.system_id=s.id AND d.retired_at IS NULL AND (? OR d.published_at IS NOT NULL)) ORDER BY name",manage,inventory);
        var codes=sql.queryForList("SELECT code,label,enabled FROM mdm_common_code WHERE category='DB_ENV' ORDER BY code");
        String fields=manage?",connection_id AS connection,host,port,database_nm AS database,account,schemas::text,cron,auto_sync,next_run,collected_at,last_error,revision":"";
        var dbs=sql.queryForList("SELECT id,system_id,environment,label,description,vendor,coalesce((SELECT c.version FROM mdm_db_connection c WHERE c.id=connection_id),version) AS version,family,published_at"+fields+
            (inventory&&!manage?",collected_at,revision":"")+
            ",mdm_allowed(?,'SCHEMA_COLLECT','',system_id::text,id::text,environment) AS can_collect FROM mdm_database WHERE retired_at IS NULL AND (? OR published_at IS NOT NULL) ORDER BY label",u.getName(),manage||inventory);
        if(inventory||manage){
            var totals=new HashMap<Object,Map<String,Object>>();
            for(var row:sql.queryForList("""
                SELECT db,scope,
                    count(*) FILTER(WHERE kind IN ('TABLE','FOREIGN TABLE','PARTITIONED TABLE')) AS tables,
                    count(*) FILTER(WHERE kind='COLUMN') AS columns,
                    count(*) FILTER(WHERE kind NOT IN ('TABLE','FOREIGN TABLE','PARTITIONED TABLE','COLUMN')) AS others
                FROM mdm_db_object o JOIN mdm_database d ON o.db=d.id WHERE d.retired_at IS NULL GROUP BY db,scope
                """))totals.computeIfAbsent(row.get("db"),key->new HashMap<>()).put(row.get("scope").toString(),row);
            for(var d:dbs)d.put("totals",totals.getOrDefault(d.get("id"),Map.of()));
        }
        if(manage)for(var db:dbs)db.put("schemas",json.readTree(db.get("schemas").toString()));
        return ok(Map.of("systems",systems,"codes",codes,"databases",dbs));
    }
    @PostMapping("/system")
    Object system(Principal u,@RequestBody SystemInput input){
        flow.require(u,"admin");
        check(!trim(input.name).isEmpty()&&input.name.length()<=100,"시스템명을 확인하세요.");
        String code=trim(input.code);
        check(!code.isBlank()&&code.length()<=50,"시스템 코드를 1~50자로 입력하세요.");
        UUID id=input.id==null?UUID.randomUUID():input.id;
        try{
            sql.update("INSERT INTO mdm_db_system(id,code,name,description) VALUES(?,?,?,?) ON CONFLICT(id) DO UPDATE SET code=excluded.code,name=excluded.name,description=excluded.description",id,code,trim(input.name),trim(input.description));
        }catch(org.springframework.dao.DuplicateKeyException e){
            throw new Invalid(409,"DB_SYSTEM","시스템 코드 또는 시스템명이 이미 등록되어 있습니다.");
        }
        return ok(id);
    }
    @PostMapping("/environment")
    Object environment(Principal u,@RequestBody Code input){
        flow.require(u,"admin");
        check(trim(input.code).matches("[A-Z0-9_]{1,40}")&&!trim(input.label).isEmpty()&&input.label.length()<=100,"코드(대문자·숫자·밑줄)와 운영유형명을 확인하세요.");
        sql.update("INSERT INTO mdm_common_code VALUES('DB_ENV',?,?,?) ON CONFLICT(category,code) DO UPDATE SET label=excluded.label,enabled=excluded.enabled",input.code,trim(input.label),input.enabled);
        return ok(true);
    }
    private ConnectionApi.Link target(Config d,boolean lock){
        if(d.connection!=null)return connections.load(d.connection,lock);
        // Compatibility for existing integrations posting inline connection fields.
        check(d.port!=null&&!trim(d.host).isEmpty()&&!trim(d.database).isEmpty()&&!trim(d.account).isEmpty()&&!trim(d.vendor).isEmpty(),"접속 정보를 입력하세요.");
        check(("MongoDB".equals(d.vendor)?"NOSQL":"RDBMS").equals(d.family),"데이터베이스 유형과 종류를 확인하세요.");
        String password=d.password;
        if(trim(password).isEmpty()&&d.id!=null){
            var secret=sql.queryForList("SELECT coalesce(secret,(SELECT c.secret FROM mdm_db_connection c WHERE c.id=connection_id AND c.id=mdm_database.id)) FROM mdm_database WHERE id=? AND retired_at IS NULL AND host=? AND port=? AND vendor=? AND database_nm=? AND account=?",String.class,
                d.id,d.host,d.port,d.vendor,d.database,d.account);
            check(!secret.isEmpty()&&secret.getFirst()!=null,"접속 대상을 변경하면 비밀번호를 다시 입력하세요.");
            password=meta.secret(secret.getFirst(),d.id,false);
        }
        check(!trim(password).isEmpty(),"비밀번호를 입력하세요.");
        return new ConnectionApi.Link(null,new Source(d.id,d.label,d.vendor,d.host,d.port,d.database,d.account,password),d.family,d.version,null);
    }
    @PostMapping("/test")
    Object test(Principal u,@RequestBody Config d){
        flow.require(u,"admin");
        var target=target(d,false);
        return ok(reader.read(target.source(),Set.of(),null,null,target.connector()));
    }
    @PostMapping("/save")
    @Transactional
    Object save(Principal u,@RequestBody Config d){
        flow.require(u,"admin");
        check(d.system!=null&&!trim(d.label).isEmpty()&&d.label.length()<=100&&d.schemas!=null&&!d.schemas.isEmpty(),"시스템, DB명과 스키마를 선택하세요.");
        check(d.connection!=null,"등록된 DB 연결정보를 선택하세요.");
        check(!sql.queryForList("SELECT 1 FROM mdm_common_code WHERE category='DB_ENV' AND code=? AND enabled",d.environment).isEmpty(),"사용 중인 운영유형을 선택하세요.");
        var target=target(d,true);
        Source s=target.source();
        var schemas=new TreeSet<>(d.schemas);
        var probe=reader.read(s,schemas,null,null,target.connector());
        UUID id=d.id==null?UUID.randomUUID():d.id;
        String version=trim(target.version()).isEmpty()?probe.version():trim(target.version());
        var args=new ArrayList<Object>(Arrays.asList(d.system,trim(d.label),d.environment,target.family(),s.vendor(),trim(d.description),s.host(),s.port(),s.database(),s.account(),
            null,version,json.writeValueAsString(schemas),d.connection,id));
        if(d.id==null)sql.update("""
            INSERT INTO mdm_database(system_id,label,environment,family,vendor,description,host,port,database_nm,account,secret,version,schemas,connection_id,id)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb,?,?)
            """,args.toArray());
        else{
            args.add(d.revision);
            boolean sameTarget=!sql.queryForList("""
                SELECT 1 FROM mdm_database WHERE id=? AND retired_at IS NULL AND revision=? AND host=? AND port=? AND database_nm=? AND account=?
                AND vendor=? AND schemas=?::jsonb AND connection_id IS NOT DISTINCT FROM ?::uuid FOR UPDATE
                """,id,d.revision,s.host(),s.port(),s.database(),s.account(),s.vendor(),json.writeValueAsString(schemas),d.connection).isEmpty();
            fresh(sql.update("""
                UPDATE mdm_database SET system_id=?,label=?,environment=?,family=?,vendor=?,description=?,host=?,port=?,database_nm=?,account=?,
                 secret=?,version=?,schemas=?::jsonb,connection_id=?,revision=revision+1,last_error=NULL
                WHERE id=? AND retired_at IS NULL AND revision=?
                """,args.toArray())==1);
            if(!sameTarget){
                sql.update("UPDATE mdm_database SET collected_at=NULL,cron=NULL,next_run=NULL,auto_sync=false WHERE id=?",id);
                sql.update("DELETE FROM mdm_db_object WHERE db=? AND scope='C'",id);
            }
        }
        return ok(id);
    }
    private Timestamp next(String cron){
        if(trim(cron).isEmpty())return null;
        check(CronExpression.isValidExpression(cron)&&cron.startsWith("0 "),"초가 0인 6자리 스케줄을 입력하세요.");
        var t=CronExpression.parse(cron).next(ZonedDateTime.now(SEOUL));
        check(t!=null,"실행 가능한 스케줄을 지정하세요.");
        return Timestamp.from(t.toInstant());
    }
    @PostMapping("/{id}/schedule")
    Object schedule(Principal u,@PathVariable UUID id,@RequestBody Schedule s){
        flow.require(u,"admin");
        Timestamp time=next(trim(s.cron));
        fresh(sql.update("UPDATE mdm_database SET cron=?,auto_sync=?,next_run=?,revision=revision+1 WHERE id=? AND retired_at IS NULL AND revision=?",
            time==null?null:trim(s.cron),time!=null&&s.auto,time,id,s.revision)==1);
        return ok(true);
    }
    private static final String DIFF="""
        WITH c AS (SELECT * FROM mdm_db_object WHERE db=? AND scope='C'),
             m AS (SELECT * FROM mdm_db_object WHERE db=? AND scope='M'),
             diff AS (
               SELECT schema_nm,kind,parent_nm,name,m.attributes AS before_value,c.attributes AS after_value,
               CASE WHEN m.db IS NULL THEN 'NEW' WHEN c.db IS NULL THEN 'DELETE'
                    WHEN m.attributes IS DISTINCT FROM c.attributes THEN 'UPDATE' ELSE 'SAME' END AS change
               FROM c FULL JOIN m USING(schema_nm,kind,parent_nm,name))
        """;
    private int publish(UUID id,String action,String actor,boolean apply,List<Key> selected){
        UUID run=UUID.randomUUID();
        int count=sql.update(DIFF+"""
            INSERT INTO mdm_db_change(db,run_id,event_at,action,actor,change,schema_nm,kind,parent_nm,name,before_value,after_value)
            SELECT ?,?,statement_timestamp(),?,?,change,schema_nm,kind,parent_nm,name,before_value,after_value FROM diff WHERE change<>'SAME'
            """ + (selected==null?"":"""
               AND EXISTS(SELECT FROM jsonb_to_recordset(?::jsonb) AS k(schema_nm text,kind text,parent_nm text,name text,change text)
                   WHERE (k.schema_nm,k.kind,k.parent_nm,k.name,k.change)=
                     (diff.schema_nm,diff.kind,diff.parent_nm,diff.name,diff.change))
             """),selected==null?new Object[]{id,id,id,run,action,actor}:new Object[]{id,id,id,run,action,actor,json.writeValueAsString(selected)});
        if(selected!=null)fresh(count==selected.size());
        if(apply){
            if(count>0){
                sql.update("""
                    DELETE FROM mdm_db_object m USING mdm_db_change d
                    WHERE d.run_id=? AND d.change='DELETE' AND m.scope='M'
                    AND (m.db,m.schema_nm,m.kind,m.parent_nm,m.name)=(d.db,d.schema_nm,d.kind,d.parent_nm,d.name)
                    """,run);
                sql.update("""
                    INSERT INTO mdm_db_object SELECT db,'M',schema_nm,kind,parent_nm,name,after_value
                    FROM mdm_db_change WHERE run_id=? AND change IN ('NEW','UPDATE')
                    ON CONFLICT(db,scope,schema_nm,kind,parent_nm,name) DO UPDATE SET attributes=excluded.attributes
                    """,run);
            }
            sql.update("UPDATE mdm_database SET published_at=clock_timestamp(),revision=revision+1 WHERE id=?",id);
        }
        return count;
    }
    private int scan(UUID id,String actor,boolean scheduled){
        var d=sql.queryForMap("SELECT * FROM mdm_database WHERE id=? FOR UPDATE",id);
        var link=d.get("connection_id")==null?null:connections.load((UUID)d.get("connection_id"),false);
        var s=link!=null?link.source():new Source(id,(String)d.get("label"),(String)d.get("vendor"),(String)d.get("host"),(int)d.get("port"),
            (String)d.get("database_nm"),(String)d.get("account"),meta.secret(d.get("secret").toString(),id,false));
        var schemas=Set.of(json.readValue(d.get("schemas").toString(),String[].class));
        var batch=new ArrayList<Object[]>();
        Runnable flush=()->{
            if(batch.isEmpty())return;
            sql.batchUpdate("INSERT INTO mdm_db_object VALUES(?,'C',?,?,?,?,?::jsonb)",batch);
            batch.clear();
        };
        sql.update("DELETE FROM mdm_db_object WHERE db=? AND scope='C'",id);
        reader.read(s,schemas,item->{
            batch.add(new Object[]{id,item.schema(),item.kind(),item.parent(),item.name(),json.writeValueAsString(item.attrs())});
            if(batch.size()>=500)flush.run();
        },null,link==null?null:link.connector());
        flush.run();
        sql.update("UPDATE mdm_database SET collected_at=clock_timestamp(),last_error=NULL,revision=revision+1 WHERE id=?",id);
        boolean sync=scheduled&&Boolean.TRUE.equals(d.get("auto_sync"));
        return publish(id,sync?"AUTO":"COLLECT",actor,sync,null);
    }
    @PostMapping("/{id}/{action:collect|apply}")
    @Transactional
    Object execute(Principal u,@PathVariable UUID id,@PathVariable String action,@RequestBody Rev input){
        if(!action.equals("collect")||!collector(u,id))flow.require(u,"admin");
        var rows=sql.queryForList("SELECT collected_at FROM mdm_database WHERE id=? AND retired_at IS NULL AND revision=? FOR UPDATE",id,input.revision);
        fresh(!rows.isEmpty());
        if(action.equals("collect"))return ok(scan(id,u.getName(),false));
        check(rows.getFirst().get("collected_at")!=null,"먼저 메타수집을 실행하세요.");
        if(input.selected!=null)check(!input.selected.isEmpty()&&input.selected.size()<=5000,"적용할 변경을 1~5,000개 선택하세요.");
        return ok(publish(id,"APPLY",u.getName(),true,input.selected));
    }
    @Scheduled(fixedDelay=10000,initialDelay=10000)
    void due(){
        for(UUID id:sql.queryForList("SELECT id FROM mdm_database WHERE next_run<=now() ORDER BY next_run LIMIT 20",UUID.class)){
            try{
                tx.executeWithoutResult(t->{
                    var jobs=sql.queryForList("SELECT cron FROM mdm_database WHERE id=? AND next_run<=now() FOR UPDATE SKIP LOCKED",String.class,id);
                    if(jobs.isEmpty())return;
                    scan(id,"scheduler",true);
                    sql.update("UPDATE mdm_database SET next_run=? WHERE id=?",next(jobs.getFirst()),id);
                });
            }catch(Exception e){
                tx.executeWithoutResult(t->{
                    var jobs=sql.queryForList("SELECT cron FROM mdm_database WHERE id=? AND next_run<=now() FOR UPDATE SKIP LOCKED",String.class,id);
                    if(!jobs.isEmpty())sql.update("UPDATE mdm_database SET next_run=?,last_error=? WHERE id=?",next(jobs.getFirst()),
                        ZonedDateTime.now(SEOUL).toLocalDateTime()+" 수집 실패 · 접속과 조회 권한을 확인하세요.",id);
                });
            }
        }
    }
    private Timestamp midnight(LocalDate date){return Timestamp.from(date.atStartOfDay(SEOUL).toInstant());}
    @GetMapping("/{id}/objects")
    Object objects(Principal u,@PathVariable UUID id,@RequestParam String scope,@RequestParam(defaultValue="")String keyword,
        @RequestParam(defaultValue="")String family,@RequestParam(defaultValue="false")boolean inventory,@RequestParam(defaultValue="")String schema,@RequestParam(defaultValue="")String kind,@RequestParam(defaultValue="")String change,
        @RequestParam(defaultValue="")String action,@RequestParam(required=false)LocalDate from,@RequestParam(required=false)LocalDate to,
        @RequestParam(defaultValue="0")int page){
        boolean managed=scope.equals("M");
        boolean overview=scope.equals("C")&&inventory&&!collector(u,id);
        if(managed||overview||(scope.equals("C")&&collector(u,id)))flow.require(u,"admin","writer","reviewer","inspector");else flow.require(u,"admin");
        if(!scope.equals("H"))check(!sql.queryForList("SELECT FROM mdm_database WHERE id=? AND retired_at IS NULL",id).isEmpty(),"폐기되었거나 없는 데이터베이스입니다.");
        check(page>=0&&Set.of("M","C","H").contains(scope),"조회 조건을 확인하세요.");
        var args=new ArrayList<Object>();
        String base;
        if(managed){
            base="WITH source AS (SELECT schema_nm,kind,parent_nm,name,NULL::jsonb AS before_value,attributes AS after_value,'MANAGED' AS change FROM mdm_db_object WHERE db=? AND scope='M')";
            args.add(id);
        }else if(scope.equals("C")){
            base=DIFF+", source AS (SELECT "+(overview?"schema_nm,kind,parent_nm,name,change,NULL AS before_value,NULL AS after_value":"*")+" FROM diff WHERE EXISTS(SELECT 1 FROM mdm_database WHERE id=? AND collected_at IS NOT NULL))";
            args.addAll(List.of(id,id,id));
        }else{
            base="WITH source AS (SELECT * FROM mdm_db_change WHERE db=?";
            args.add(id);
            if(from!=null){base+=" AND event_at>=?";args.add(midnight(from));}
            if(to!=null){base+=" AND event_at<?";args.add(midnight(to.plusDays(1)));}
            if(!action.isEmpty()){base+=" AND action=?";args.add(action);}
            base+=")";
        }
        String where=" WHERE true"+switch(family){
            case "TABLE"->" AND kind IN ('TABLE','PARTITIONED TABLE','FOREIGN TABLE')";
            case "COLUMN"->" AND kind='COLUMN'";
            case "OTHER"->" AND kind NOT IN ('TABLE','PARTITIONED TABLE','FOREIGN TABLE','COLUMN')";
            default->"";
        };
        if(!keyword.isEmpty()){where+=" AND strpos(lower(parent_nm||' '||name),lower(?))>0";args.add(keyword);}
        if(!schema.isEmpty()){where+=" AND schema_nm=?";args.add(schema);}
        if(!kind.isEmpty()){where+=" AND kind=?";args.add(kind);}
        var counts=sql.queryForList(base+" SELECT change,count(*) AS total FROM source"+where+" GROUP BY change",args.toArray());
        if(!change.isEmpty()){where+=" AND change=?";args.add(change);}
        args.add(page*60L);
        String order=scope.equals("H")?"event_at DESC,id":"schema_nm,parent_nm,kind,name";
        var rows=sql.queryForList(base+" SELECT row_to_json(s)::text FROM source s"+where+" ORDER BY "+order+" LIMIT 61 OFFSET ?",String.class,args.toArray());
        var filters=sql.queryForList(scope.equals("H")?"SELECT DISTINCT schema_nm,kind FROM mdm_db_change WHERE db=?":
            "SELECT DISTINCT schema_nm,kind FROM mdm_db_object WHERE db=?"+(managed?" AND scope='M'":""),id);
        return ok(Map.of("counts",counts,"filters",filters,"more",rows.size()>60,"rows",rows.stream().limit(60).map(json::readTree).toList()));
    }
    @PostMapping("/{id}/reset")
    @Transactional
    Object reset(Principal u,@PathVariable UUID id,@RequestBody Range r){
        flow.require(u,"admin");
        check(r.from!=null&&r.to!=null&&!r.to.isBefore(r.from)&&Set.of("","COLLECT","APPLY","AUTO").contains(trim(r.action)),"초기화할 기간과 이력 구분을 확인하세요.");
        sql.queryForList("SELECT 1 FROM mdm_database WHERE id=? FOR UPDATE",id);
        return ok(sql.update("DELETE FROM mdm_db_change WHERE db=? AND event_at>=? AND event_at<? AND (?='' OR action=?)",
            id,midnight(r.from),midnight(r.to.plusDays(1)),trim(r.action),trim(r.action)));
    }
    @GetMapping("/dashboard")
    Object dashboard(Principal u){
        flow.require(u,"admin","writer","reviewer","inspector");
        return ok(sql.queryForList("""
            SELECT c.db,s.name AS system,d.label,d.environment,c.event_at,count(*) AS total,
               count(*) FILTER(WHERE change='NEW') AS added,count(*) FILTER(WHERE change='UPDATE') AS modified,
               count(*) FILTER(WHERE change='DELETE') AS removed
            FROM mdm_db_change c JOIN mdm_database d ON d.id=c.db JOIN mdm_db_system s ON s.id=d.system_id
            WHERE c.action='AUTO' AND d.retired_at IS NULL GROUP BY c.run_id,c.db,s.name,d.label,d.environment,c.event_at ORDER BY c.event_at DESC LIMIT 30
            """));
    }
}
