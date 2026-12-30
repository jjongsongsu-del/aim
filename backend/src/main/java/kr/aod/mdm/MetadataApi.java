package kr.aod.mdm;

import java.sql.*;
import java.util.*;
import java.security.Principal;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.apache.poi.ss.usermodel.*;
import tools.jackson.databind.json.JsonMapper;
import static kr.aod.mdm.WordApi.*;

@RestController
@RequestMapping("/api/v1/meta")
class MetadataApi {
    private final Workflow flow;
    private final JdbcTemplate sql;
    private final JsonMapper json;
    private final WordApi words;
    MetadataApi(Workflow flow,JdbcTemplate sql,JsonMapper json,WordApi words){
        this.flow=flow;this.sql=sql;this.json=json;this.words=words;
    }
    record Source(UUID id,String label,String vendor,String host,int port,String database,String account,String password){}
    record Snapshot(long revision,Map<String,Object> workspace){}
    @GetMapping
    Object list(Principal u){
        flow.require(u,"admin","writer");
        return ok(sql.queryForList("SELECT id,label,vendor,host,port,database_nm AS database,account,revision,updated_at,updated_by FROM tbst_meta_source ORDER BY label"));
    }
    @GetMapping("/{id}")
    Object read(Principal u,@PathVariable UUID id){
        flow.require(u,"admin","writer");
        return ok(json.readTree(sql.queryForObject("SELECT json_build_object('revision',revision,'workspace',mdm_load_json(workspace,id,null,null))::text FROM tbst_meta_source WHERE id=?",String.class,id)));
    }
    @PostMapping("/{id}")
    Object save(Principal u,@PathVariable UUID id,@RequestBody Snapshot s){
        flow.require(u,"writer","admin");
        String payload=json.writeValueAsString(s.workspace);
        check(!s.workspace.containsKey("_mdm_parts")&&payload.length()<20000000,"한 번에 저장할 데이터가 너무 큽니다.");
        fresh(sql.update("UPDATE tbst_meta_source SET workspace=?::jsonb,revision=revision+1,updated_at=now(),updated_by=? WHERE id=? AND revision=?",payload,u.getName(),id,s.revision)==1);
        return ok(s.revision+1);
    }
    String secret(String input,UUID id,boolean write){
        try{
            byte[] key=Base64.getDecoder().decode(System.getenv("MDM_META_KEY"));
            check(key.length==32,"키 길이를 확인하세요.");
            var aes=Cipher.getInstance("AES/GCM/NoPadding");
            var spec=new SecretKeySpec(key,"AES");
            byte[] data=write?input.getBytes(java.nio.charset.StandardCharsets.UTF_8):Base64.getDecoder().decode(input);
            if(write)aes.init(Cipher.ENCRYPT_MODE,spec);
            else aes.init(Cipher.DECRYPT_MODE,spec,new GCMParameterSpec(128,data,0,12));
            aes.updateAAD(id.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if(!write)return new String(aes.doFinal(data,12,data.length-12),java.nio.charset.StandardCharsets.UTF_8);
            byte[] encrypted=aes.doFinal(data);
            return Base64.getEncoder().encodeToString(java.nio.ByteBuffer.allocate(12+encrypted.length).put(aes.getIV()).put(encrypted).array());
        }catch(Exception e){throw new Invalid(400,"META_KEY","서버의 MDM_META_KEY(32바이트 Base64) 설정을 확인하세요.");}
    }
    void checkEndpoint(Source s){
        check(s.host!=null&&s.host.matches("[A-Za-z0-9.-]+")&&s.database!=null&&s.database.matches("[A-Za-z0-9_$-]+")&&s.port>0&&s.port<=65535&&!trim(s.account).isBlank(),"접속 정보를 확인하세요.");
        String endpoint=s.host+":"+s.port;
        String allowed=System.getenv("MDM_META_HOSTS");
        if(allowed!=null&&!allowed.isBlank()){
            check(Arrays.stream(allowed.split(",")).map(String::strip).anyMatch(endpoint::equalsIgnoreCase),
                "운영자가 설정한 DB 접속 범위에 포함되지 않는 주소입니다. MDM_META_HOSTS 설정을 확인하세요.");
        }
    }
    String url(Source s){
        checkEndpoint(s);
        String endpoint=s.host+":"+s.port;
        return switch(s.vendor){
            case "PostgreSQL"->"jdbc:postgresql://"+endpoint+"/"+s.database+"?connectTimeout=8&socketTimeout=60";
            case "Oracle"->"jdbc:oracle:thin:@//"+endpoint+"/"+s.database;
            case "Tibero"->"jdbc:tibero:thin:@"+endpoint+":"+s.database;
            case "MongoDB"->"mongodb://"+endpoint+"/"+s.database+"?directConnection=true&serverSelectionTimeoutMS=8000&connectTimeoutMS=8000";
            case "MSSQL"->"jdbc:sqlserver://"+endpoint+";databaseName="+s.database+";loginTimeout=8";
            case "MySQL","MariaDB"->"jdbc:"+s.vendor.toLowerCase(Locale.ROOT)+"://"+endpoint+"/"+s.database+"?connectTimeout=8000";
            default->throw new Invalid(400,"META_TYPE","지원하지 않는 DB 유형입니다.");
        };
    }
    Connection connect(Source s)throws SQLException{
        return DriverManager.getConnection(url(s),s.account,s.password);
    }
    @PostMapping("/source/{action:save|test}")
    @Transactional
    Object register(Principal u,@PathVariable String action,@RequestBody Source s){
        flow.require(u,"admin");
        check(!trim(s.label).isBlank()&&s.label.length()<=100,"DB 이름을 입력하세요.");
        var id=s.id==null?UUID.randomUUID():s.id;
        String encrypted=null;
        if(!"Excel".equals(s.vendor)){
            url(s);
            check(!trim(s.password).isBlank(),"DB 비밀번호를 입력하세요.");
            if(action.equals("test")){
                try(var c=connect(s)){return ok(c.getMetaData().getDatabaseProductVersion());}
                catch(SQLException ex){throw new Invalid(400,"META_CONNECT","접속에 실패했습니다. JDBC 드라이버와 DB 설정을 확인하세요.");}
            }
            encrypted=secret(s.password,id,true);
        }
        sql.update("""
            INSERT INTO tbst_meta_source(id,label,vendor,host,port,database_nm,account,secret,updated_by) VALUES(?,?,?,?,?,?,?,?,?)
            ON CONFLICT(id) DO UPDATE SET label=excluded.label,vendor=excluded.vendor,host=excluded.host,port=excluded.port,
            database_nm=excluded.database_nm,account=excluded.account,secret=excluded.secret,updated_by=excluded.updated_by,revision=tbst_meta_source.revision+1,updated_at=now()
            """,id,s.label.strip(),s.vendor,s.host,s.port,s.database,s.account,encrypted,u.getName());
        return ok(id);
    }
    @PostMapping("/{id}/delete")
    Object delete(Principal u,@PathVariable UUID id,@RequestBody Snapshot s){
        flow.require(u,"admin");
        fresh(sql.update("DELETE FROM tbst_meta_source WHERE id=? AND revision=?",id,s.revision)==1);
        return ok(true);
    }
    @PostMapping("/{id}/collect")
    @Transactional
    Object collect(Principal u,@PathVariable UUID id,@RequestParam(defaultValue="")String schema){
        flow.require(u,"admin");
        var s=sql.queryForObject("SELECT * FROM tbst_meta_source WHERE id=?",(r,i)->new Source(id,r.getString("label"),r.getString("vendor"),r.getString("host"),r.getInt("port"),r.getString("database_nm"),r.getString("account"),secret(r.getString("secret"),id,false)),id);
        url(s);
        UUID job=UUID.randomUUID();
        sql.update("DELETE FROM tbed_meta_job WHERE started_at<now()-interval '1 day'");
        sql.update("INSERT INTO tbed_meta_job(id,source_id,actor,message) VALUES(?,?,?,'접속 중')",job,id,u.getName());
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
            new org.springframework.transaction.support.TransactionSynchronization(){
                public void afterCommit(){Thread.startVirtualThread(()->scan(job,s,schema));}
            });
        return ok(job);
    }
    @GetMapping("/jobs/{job}")
    Object job(Principal u,@PathVariable UUID job){
        flow.require(u,"admin");
        return ok(json.readTree(sql.queryForObject("SELECT json_build_object('progress',progress,'message',message,'rows',mdm_load_json(result,null,id,null))::text FROM tbed_meta_job WHERE id=? AND actor=?",String.class,job,u.getName())));
    }
    private void scan(UUID job,Source s,String schema){
        try(var c=connect(s)){
            c.setReadOnly(true);
            var md=c.getMetaData();
            var tables=new ArrayList<String[]>();
            try(var rs=md.getTables(c.getCatalog(),null,"%",new String[]{"TABLE","VIEW"})){
                while(rs.next()){
                    String sc=trim(rs.getString("TABLE_SCHEM"));
                    if(!schema.isBlank()&&!schema.equals(sc)||Set.of("pg_catalog","information_schema","sys").contains(sc))continue;
                    tables.add(new String[]{sc,rs.getString("TABLE_NAME"),trim(rs.getString("REMARKS"))});
                }
            }
            var rows=new ArrayList<List<String>>();
            int n=0;
            for(var table:tables){
                if(n%Math.max(1,tables.size()/100)==0)sql.update("UPDATE tbed_meta_job SET progress=?,message=? WHERE id=?",99*n/tables.size(),n+" / "+tables.size()+" · "+table[1],job);
                n++;
                try(var rs=md.getColumns(c.getCatalog(),table[0].isEmpty()?null:table[0],table[1],"%")){
                    while(rs.next()){
                        if(!table[1].equals(rs.getString("TABLE_NAME"))||!table[0].equals(trim(rs.getString("TABLE_SCHEM"))))continue;
                        rows.add(List.of(table[0],table[1],table[2],rs.getString("COLUMN_NAME"),trim(rs.getString("REMARKS")),rs.getString("TYPE_NAME"),""+rs.getInt("COLUMN_SIZE"),""+rs.getInt("DECIMAL_DIGITS")));
                        check(rows.size()<=10000,"1만 열 초과");
                    }
                }
            }
            sql.update("UPDATE tbed_meta_job SET progress=100,message=?,result=?::jsonb WHERE id=?",n+"개 테이블 · "+rows.size()+"개 컬럼 수집 완료",json.writeValueAsString(rows),job);
        }catch(Exception e){sql.update("UPDATE tbed_meta_job SET progress=-1,message=? WHERE id=?",e instanceof Invalid?"수집 범위를 1만 컬럼 이내로 줄이세요.":"수집 실패 · 접속 설정과 조회 권한을 확인하세요.",job);}
    }

    @PostMapping("/preview")
    Object preview(Principal u,@RequestParam MultipartFile file){
        flow.require(u,"admin","writer");
        check(trim(file.getOriginalFilename()).matches("(?i).*\\.xlsx?")&&file.getSize()<=10485760,"10MB 이내 Excel 파일을 선택하세요.");
        try(var book=WorkbookFactory.create(file.getInputStream())){
            var sheet=book.getSheetAt(0);
            var fmt=new DataFormatter();
            check(sheet.getLastRowNum()<=10000,"1만 행까지 읽을 수 있습니다.");
            var out=new ArrayList<List<String>>();
            for(var r:sheet){
                var row=new ArrayList<String>();
                for(int i=0;i<12;i++)row.add(fmt.formatCellValue(r.getCell(i)).strip());
                if(!row.stream().allMatch(String::isBlank))out.add(row);
            }
            return ok(out);
        }catch(Invalid e){throw e;}catch(Exception e){throw new Invalid(400,"META_FILE","파일을 읽을 수 없습니다. 양식과 암호 설정을 확인하세요.");}
    }
    record Seed(String kind,String name,String eng,String abbr,String description,boolean classifier,Attributes detail,List<String> parts,String domain){}
    record Batch(String div,List<Seed> rows){}
    @PostMapping("/generate")
    @Transactional
    Object generate(Principal u,@RequestBody Batch b){
        flow.require(u,"writer");
        flow.requireDivision(u,b.div);
        check(b.rows.size()<=1000,"한 번에 1,000개 항목까지 생성하세요.");
        sql.queryForObject("SELECT code FROM tbst_division WHERE code=? FOR UPDATE",String.class,b.div);
        var ids=new HashMap<String,String>();
        for(var row:sql.queryForList("SELECT DISTINCT ON(target_cd,word_nm) target_cd,word_nm,word_id FROM tbed_word_request WHERE std_div_cd=? AND (current_yn OR status_cd IN ('APPLIED','IN_REVIEW') OR status_cd='TEMP' AND applicant=?) ORDER BY target_cd,word_nm,current_yn DESC,apply_dtm DESC",b.div,u.getName()))
            ids.put(row.get("target_cd")+":"+row.get("word_nm"),row.get("word_id").toString());
        List<String> created=new ArrayList<>(),skipped=new ArrayList<>();
        for(String kind:List.of("WORD","DOMAIN","TERM"))for(var seed:b.rows){
            if(!kind.equals(seed.kind))continue;
            var key=kind+":"+trim(seed.name);
            if(ids.containsKey(key)){skipped.add(key);continue;}
            var d=seed.detail==null?new Attributes():seed.detail;
            if(kind.equals("TERM")){
                d.domainId=ids.getOrDefault("DOMAIN:"+seed.domain,"");
                d.parts=seed.parts.stream().map(n->ids.get("WORD:"+n)).filter(Objects::nonNull).toList();
            }
            var result=(Map<?,?>)words.save(u,new Form(null,null,null,b.div,"NEW","TEMP",seed.name,seed.eng,seed.abbr,seed.classifier?"Y":"N",seed.description,kind,d));
            ids.put(key,((Word)result.get("data")).wordId());
            created.add(key);
        }
        return ok(Map.of("created",created,"skipped",skipped));
    }
}
