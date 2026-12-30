package kr.aod.mdm;

import java.util.*;
import java.security.Principal;
import java.sql.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;
import static kr.aod.mdm.WordApi.*;
import kr.aod.mdm.JdbcLibraries.Definition;
import kr.aod.mdm.MetadataApi.Source;

@RestController
@RequestMapping("/api/v1/databases")
class ConnectionApi {
    private final Workflow flow;
    private final JdbcTemplate db;
    private final MetadataApi meta;
    private final JdbcLibraries libraries;
    private final SchemaReader reader;
    private final JsonMapper json;
    ConnectionApi(Workflow flow,MetadataApi meta,JdbcLibraries libraries,SchemaReader reader,JsonMapper json){
        this.flow=flow;this.db=flow.jdbc();this.meta=meta;this.libraries=libraries;this.reader=reader;this.json=json;
    }
    private static final String DRIVERS="""
        SELECT j.*, (SELECT count(*) FROM mdm_db_connection c WHERE c.driver_id=j.id) AS uses
        FROM mdm_jdbc_driver j
        """;
    private Definition definition(ResultSet r,int i) throws SQLException{
        return new Definition(r.getString("id"),r.getString("name"),r.getString("vendor"),r.getString("class_name"),
            r.getString("template"),r.getInt("port"),r.getString("artifacts"),r.getString("site"),r.getString("jars"),
            r.getBoolean("preset"),r.getLong("revision"),r.getInt("uses"),r.getString("category"),r.getBoolean("auto_libraries"));
    }
    private Definition driver(String id,boolean lock){
        var list=db.query(DRIVERS+" WHERE j.id=?"+(lock?" FOR UPDATE OF j":""),this::definition,id);
        check(!list.isEmpty(),"등록된 드라이버를 선택하세요.");
        return list.getFirst();
    }
    @GetMapping("/drivers")
    Object drivers(Principal u){
        flow.require(u,"admin");
        var drivers=db.query(DRIVERS+" ORDER BY lower(j.name),j.id",this::definition);
        return ok(Map.of("urlOptionKeys",JdbcAddress.OPTIONS,"drivers",drivers.stream().map(d->
            Map.of("driver",d,"state",libraries.state(d),"template",JdbcAddress.template(d),
                "libraries",libraries.libraries(d),"linked",libraries.linked(d))).toList()));
    }
    @GetMapping("/drivers/{id}/properties")
    Object driverProperties(Principal u,@PathVariable String id){
        flow.require(u,"admin");
        var d=driver(id,false);
        check(!d.id().equals("aim-mongo"),"JDBC 드라이버를 선택하세요.");
        return ok(JdbcPropertyCatalog.lookup(libraries,d));
    }
    @GetMapping("/drivers/files")
    Object files(Principal u){
        flow.require(u,"admin");
        return ok(libraries.files());
    }
    record ClassSearch(List<String> files){}
    @PostMapping("/drivers/classes")
    Object classes(Principal u,@RequestBody ClassSearch input){
        flow.require(u,"admin");
        return ok(new JdbcClassFinder().find(libraries,input.files()));
    }
    @GetMapping("/drivers/files/{name}")
    org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> file(Principal u,@PathVariable String name){
        flow.require(u,"admin");
        var file=libraries.file(name);
        return org.springframework.http.ResponseEntity.ok()
            .header("Content-Disposition","attachment; filename=\""+name+"\"")
            .header("Cache-Control","no-store")
            .contentType(org.springframework.http.MediaType.APPLICATION_OCTET_STREAM)
            .body(new org.springframework.core.io.FileSystemResource(file));
    }
    @PostMapping(value="/drivers/upload",consumes="application/octet-stream")
    Object upload(Principal u,@RequestParam String name,jakarta.servlet.http.HttpServletRequest request){
        flow.require(u,"admin");
        try(var stream=request.getInputStream()){
            var result=libraries.upload(name,stream);
            org.slf4j.LoggerFactory.getLogger(ConnectionApi.class).info("JDBC library added by {}: {} SHA-256 {}",u.getName(),result.file(),result.sha256());
            return ok(result);
        }
        catch(java.io.IOException e){throw new Invalid(400,"JDBC","JAR 업로드에 실패했습니다. 서버 폴더 권한을 확인하세요.");}
    }
    record Change(String id,Long revision){}
    @PostMapping("/drivers/download")
    Object download(Principal u,@RequestBody Change in){
        flow.require(u,"admin");
        var d=driver(in.id,false);
        libraries.download(d);
        return ok(libraries.state(d));
    }
    @PostMapping("/drivers/delete")
    @Transactional
    Object deleteDriver(Principal u,@RequestBody Change in){
        flow.require(u,"admin");
        var d=driver(in.id,true);
        check(!d.preset()&&d.uses()==0,"기본 제공 또는 사용 중인 드라이버는 삭제할 수 없습니다.");
        fresh(db.update("DELETE FROM mdm_jdbc_driver WHERE id=? AND revision=?",in.id,in.revision)==1);
        return ok(true);
    }
    @PostMapping("/drivers/save")
    @Transactional
    Object saveDriver(Principal u,@RequestBody Definition input){
        flow.require(u,"admin");
        String name=trim(input.name()),vendor=trim(input.vendor()),cls=trim(input.className()),url=trim(input.template()),jars=trim(input.jars());
        check(!name.isBlank()&&name.length()<=100&&!vendor.isBlank()&&vendor.length()<=100,"드라이버명과 DB 종류를 입력하세요.");
        check(input.port()>=0&&input.port()<=65535&&cls.matches("[A-Za-z_$][A-Za-z0-9_$.]{1,240}"),"포트와 JDBC 클래스명을 확인하세요.");
        check(url.startsWith("jdbc:")&&url.length()<=1024&&!url.matches("(?i).*(password|passwd|pwd|secret|token)\\s*=.*"),"비밀번호를 제외한 JDBC URL 템플릿을 입력하세요.");
        var original=trim(input.id()).isEmpty()?null:driver(input.id(),true);
        check(original!=null&&original.template().equals(url)||
            url.matches("jdbc:[a-zA-Z0-9._-]+(?::[a-zA-Z0-9._-]+)*:(?://|@//|@|direct=)?\\{host}\\[?:\\{port}\\]?[a-zA-Z0-9_./:{}\\[\\]-]*")||
            url.equals("jdbc:sqlserver://{host}[:{port}][;databaseName={database}]")||
            url.equals("jdbc:sqlserver://{host}:{port};databaseName={database}")||
            db.queryForObject("SELECT EXISTS(SELECT FROM mdm_jdbc_driver WHERE preset AND class_name=? AND template=?)",
                Boolean.class,cls,url),
            "등록된 클래스의 기본 템플릿 또는 네트워크 JDBC URL을 지정하세요. 예) jdbc:postgresql://{host}:{port}/{database} · 추가 옵션은 연결정보에서 입력하세요.");
        if(!jars.isBlank()){
            var requested=Arrays.asList(jars.split(",",-1));
            check(new HashSet<>(requested).size()==requested.size()&&libraries.files().containsAll(requested),
                "서버에 등록된 JAR 파일을 중복 없이 선택하세요.");
        }
        String id=original==null?UUID.randomUUID().toString():original.id();
        check(!id.equals("aim-mongo")&&!vendor.equals("MongoDB"),"MongoDB는 전용 네이티브 드라이버를 사용하세요.");
        if(original!=null){
            check(original.uses()==0,"연결정보에서 사용 중입니다. 복사 후 등록하세요.");
            if(original.preset()&&!original.className().equals(cls)){
                check(!jars.isBlank()&&new JdbcClassFinder().find(libraries,Arrays.asList(jars.split(",")))
                    .stream().anyMatch(c->c.className().equals(cls)),"연결된 라이브러리에서 JDBC 클래스를 선택하세요.");
            }
        }
        String category=Objects.requireNonNullElse(input.category(),original==null?"SQL":original.category());
        check(Set.of("SQL","ANALYTIC","COLUMN","TIME","BIGDATA","CLOUD","GRAPH","OBJECT","SPATIAL","FILE","EMBEDDED","SEARCH","NOSQL","OTHER").contains(category),"드라이버 분류를 선택하세요.");
        boolean automatic=original!=null&&original.preset()&&jars.isEmpty()
            &&Objects.requireNonNullElse(input.autoLibraries(),original.autoLibraries());
        var candidate=new Definition(id,name,vendor,cls,url,input.port(),"","",jars,false,0,0,category,false);
        if(!jars.isEmpty()||original==null&&libraries.state(candidate).equals("내장"))libraries.driver(candidate);
        if(original==null)db.update("INSERT INTO mdm_jdbc_driver(id,name,vendor,class_name,template,port,jars,category,preset) VALUES(?,?,?,?,?,?,?,?,false)",
            id,name,vendor,cls,url,input.port(),jars,category);
        else fresh(db.update("UPDATE mdm_jdbc_driver SET name=?,vendor=?,class_name=?,template=?,port=?,jars=?,category=?,auto_libraries=?,revision=revision+1 WHERE id=? AND revision=?",
            name,vendor,cls,url,input.port(),jars,category,automatic,id,input.revision())==1);
        return ok(id);
    }

    record Input(UUID id,String label,String driver,String family,String version,String host,int port,String database,
                 String account,String password,String charset,Map<String,String> properties,Long revision,
                 String jdbcUrl,Map<String,String> parameters,String vendor,String template){
        String vendor(Definition d){return vendor==null?d.vendor():trim(vendor);}
        String template(Definition d){return template==null?d.template():trim(template);}
    }
    record Link(UUID id,Source source,String family,String version,SchemaReader.Connector connector){}
    @GetMapping("/connections")
    Object profiles(Principal u){
        flow.require(u,"admin");
        var rows=db.queryForList("""
            SELECT c.id,c.label,c.driver_id AS driver,c.family,c.version,c.host,c.port,c.database_nm AS database,
                   c.account,c.charset,c.properties::text,c.tested_at,c.revision,j.name AS driver_name,c.vendor,c.url_template AS template,
                   c.jdbc_url AS "jdbcUrl", c.parameters::text,
                   (SELECT count(*) FROM mdm_database d WHERE d.connection_id=c.id AND d.retired_at IS NULL) AS uses,
                   (SELECT count(DISTINCT job) FROM mdm_generation_source s WHERE s.connection_id=c.id) AS jobs
            FROM mdm_db_connection c JOIN mdm_jdbc_driver j ON c.driver_id=j.id ORDER BY c.label
            """);
        for(var row:rows)for(String key:List.of("properties","parameters"))
            row.put(key,json.readTree((String)row.get(key)));
        return ok(rows);
    }
    @PostMapping("/connections/delete")
    @Transactional
    Object deleteConnection(Principal u,@RequestBody Change input){
        flow.require(u,"admin");
        UUID id=UUID.fromString(input.id);
        existing(id,true);
        check(!inUse(id),"등록된 DB 또는 표준 자동생성 작업에서 사용 중인 연결정보입니다.");
        fresh(db.update("DELETE FROM mdm_db_connection WHERE id=? AND revision=?",id,input.revision)==1);
        return ok(true);
    }
    boolean inUse(UUID id){
        return db.queryForObject("SELECT EXISTS(SELECT FROM mdm_database WHERE connection_id=? AND retired_at IS NULL) OR EXISTS(SELECT FROM mdm_generation_source WHERE connection_id=?)",Boolean.class,id,id);
    }
    private Input existing(UUID id,boolean lock){
        var rows=db.query("SELECT * FROM mdm_db_connection WHERE id=?"+(lock?" FOR UPDATE":""),(r,i)->
            new Input(id,r.getString("label"),r.getString("driver_id"),r.getString("family"),r.getString("version"),
                r.getString("host"),r.getInt("port"),r.getString("database_nm"),r.getString("account"),r.getString("secret"),
                r.getString("charset"),json.readValue(r.getString("properties"),new tools.jackson.core.type.TypeReference<Map<String,String>>(){}),
                r.getLong("revision"),r.getString("jdbc_url"),
                json.readValue(r.getString("parameters"),new tools.jackson.core.type.TypeReference<Map<String,String>>(){}),
                r.getString("vendor"),r.getString("url_template")),id);
        check(!rows.isEmpty(),"등록된 연결정보를 선택하세요.");
        return rows.getFirst();
    }
    Link load(UUID id,boolean lock){
        var c=existing(id,lock);
        var d=driver(c.driver,false);
        return link(id,c,meta.secret(c.password,id,false),d,JdbcAddress.resolve(d,c));
    }
    private Link link(UUID id,Input c,String password,Definition driver,JdbcAddress address){
        var s=new Source(id,c.label,c.vendor(driver),address.host(),address.port(),address.database(),c.account,password);
        meta.checkEndpoint(s);
        if(driver.id().equals("aim-mongo")){
            check(c.properties.isEmpty()&&trim(c.charset).isEmpty(),"MongoDB 네이티브 연결은 JDBC 속성을 지원하지 않습니다.");
            return new Link(id,s,c.family,c.version,null);
        }
        String url=address.url();
        Properties props=new Properties();
        check(c.properties.size()<=40,"연결 속성은 40개 이하로 입력하세요.");
        for(var p:c.properties.entrySet()){
            String key=p.getKey(),val=p.getValue();
            check(JdbcPropertyCatalog.allowed(key)&&val!=null&&val.length()<=500,
                "인증, 주소 또는 실행 관련 속성은 추가할 수 없습니다. "+key);
            if(!address.hasOption(key))props.setProperty(key,val);
        }
        if(!trim(c.charset).isEmpty()){
            check(c.charset.matches("[a-zA-Z0-9_.-]{1,50}"),"언어셋을 확인하세요.");
            if(!address.hasOption("characterEncoding"))props.setProperty("characterEncoding",c.charset);
        }
        props.setProperty("user",c.account);
        props.setProperty("password",password);
        if(!address.hasOption("loginTimeout"))props.putIfAbsent("loginTimeout","8");
        if(url.startsWith("jdbc:postgresql:")){
            if(!address.hasOption("connectTimeout"))props.putIfAbsent("connectTimeout","8");
            if(!address.hasOption("socketTimeout"))props.putIfAbsent("socketTimeout","60");
        }else if((url.startsWith("jdbc:mysql:")||url.startsWith("jdbc:mariadb:"))&&!address.hasOption("connectTimeout"))
            props.putIfAbsent("connectTimeout","8000");
        return new Link(id,s,c.family,c.version,()->{
            try{
                var conn=libraries.driver(driver).connect(url,props);
                if(conn==null)throw new SQLException();
                return conn;
            }catch(LinkageError|RuntimeException ex){
                if(ex instanceof Invalid invalid)throw invalid;
                throw new SQLException("Driver initialization failed");
            }
        });
    }
    // Resolve only the address. Preview never opens a target connection or reads a saved password.
    @PostMapping("/connections/parse")
    Object parseConnection(Principal u,@RequestBody Input input){
        flow.require(u,"admin");
        check(!trim(input.jdbcUrl()).isEmpty(),"JDBC 연결 URL을 입력하세요.");
        var address=JdbcAddress.resolve(driver(input.driver(),false),input);
        return ok(Map.of("host",address.host(),"port",address.port(),"database",address.database(),
            "parameters",address.parameters(),"options",address.options()));
    }
    @PostMapping("/connections/{action:test|save}")
    @Transactional
    Object register(Principal u,@PathVariable String action,@RequestBody Input c){
        flow.require(u,"admin");
        boolean save="save".equals(action);
        var driver=driver(c.driver,save);
        String family=driver.category();
        String vendor=c.vendor(driver),template=c.template(driver);
        check(!vendor.isBlank()&&vendor.length()<=100,"DB 종류를 100자 이내로 입력하세요.");
        check(driver.id().equals("aim-mongo")==vendor.equals("MongoDB"),"MongoDB 전용 드라이버를 선택하세요.");
        check(!trim(c.label).isEmpty()&&c.label.length()<=100&&c.properties!=null
            &&(family.equals(c.family)||"RDBMS".equals(c.family)&&!"NOSQL".equals(family)),
            "연결정보명과 드라이버의 DB 유형을 확인하세요.");
        var addr=JdbcAddress.resolve(driver,c);
        String direct=trim(c.jdbcUrl());
        UUID id=c.id==null?UUID.randomUUID():c.id;
        String password=c.password;
        if(c.id!=null){
            var old=existing(id,save);
            fresh(old.revision.equals(c.revision));
            boolean same=old.driver.equals(c.driver)&&old.host.equals(addr.host())&&old.port==addr.port()
                &&old.database.equals(addr.database())&&old.account.equals(c.account)&&old.family.equals(family)
                &&old.jdbcUrl.equals(direct)&&old.parameters.equals(addr.parameters())&&old.template.equals(template);
            check(old.vendor.equals(vendor)||!inUse(id),"사용 중인 DB 종류는 복사 후 변경하세요.");
            check(same||!inUse(id),"사용 중인 접속 대상은 변경할 수 없습니다. 새 연결정보를 등록하세요.");
            if(trim(password).isEmpty()){
                check(same&&old.properties.equals(c.properties)&&old.charset.equals(trim(c.charset)),"접속 설정을 변경하면 비밀번호를 다시 입력하세요.");
                password=meta.secret(old.password,id,false);
            }
        }
        check(!trim(password).isEmpty(),"비밀번호를 입력하세요.");
        var target=link(id,c,password,driver,addr);
        var probe=reader.read(target.source,Set.of(),null,null,target.connector);
        if(!save)return ok(probe);
        String version=trim(c.version).isEmpty()?probe.version():trim(c.version);
        var params=new Object[]{trim(c.label),c.driver,family,version,addr.host(),addr.port(),addr.database(),c.account,
            meta.secret(password,id,true),trim(c.charset),json.writeValueAsString(c.properties),direct,json.writeValueAsString(addr.parameters()),vendor,template,id};
        if(c.id==null)db.update("""
            INSERT INTO mdm_db_connection(label,driver_id,family,version,host,port,database_nm,account,secret,charset,properties,jdbc_url,parameters,vendor,url_template,id,tested_at)
            VALUES(?,?,?,?,?,?,?,?,?,?,?::jsonb,?,?::jsonb,?,?,?,now())
            """,params);
        else db.update("""
            UPDATE mdm_db_connection SET label=?,driver_id=?,family=?,version=?,host=?,port=?,database_nm=?,account=?,secret=?,
                charset=?,properties=?::jsonb,jdbc_url=?,parameters=?::jsonb,vendor=?,url_template=?,tested_at=now(),revision=revision+1 WHERE id=?
            """,params);
        return ok(id);
    }
}
