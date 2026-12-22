package kr.aod.mdm;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import static kr.aod.mdm.WordApi.*;

@RestController
@RequestMapping("/api/v1/posts")
class CommunityApi {
    private static final String SELECT="""
        SELECT p.id,p.category,p.title,p.author,u.display_nm AS writer,p.created_at,p.updated_at,
               p.revision,p.filename,octet_length(p.attachment) AS bytes
        """;
    private static final String FROM=" FROM mdm_post p JOIN tbst_person u ON p.author=u.login ";
    private final JdbcTemplate db;
    private final Workflow flow;
    CommunityApi(JdbcTemplate db,Workflow flow){this.db=db;this.flow=flow;}

    private void member(Principal u){
        flow.require(u,"writer","inspector","reviewer","admin");
    }
    private void category(String category){
        check(Set.of("NOTICE","BOARD","LIBRARY").contains(category),"게시판 종류를 확인하세요.");
    }
    private boolean editable(Principal u,Map<String,Object> p){
        return (!"NOTICE".equals(p.get("category"))&&u.getName().equals(p.get("author")))||flow.canAdmin(u);
    }
    private Map<String,Object> post(long id,boolean lock){
        var matches=db.queryForList(SELECT+",p.body"+FROM+"WHERE p.id=?"+(lock?" FOR UPDATE OF p":""),id);
        if(matches.isEmpty())throw new Invalid(404,"POST404","삭제되었거나 존재하지 않는 게시물입니다.");
        return matches.getFirst();
    }
    @GetMapping
    Object list(Principal u,@RequestParam String category,@RequestParam(defaultValue="")String keyword,
                @RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="10")int size){
        member(u);category(category);
        String q=trim(keyword);
        check(q.length()<=100&&page>=0&&size>=1&&size<=50,"검색 범위를 확인하세요.");
        String where=FROM+"""
            WHERE p.category=? AND (?='' OR strpos(lower(concat_ws(' ',p.title,p.body,u.display_nm,p.filename)),lower(?))>0)
            """;
        long total=db.queryForObject("SELECT count(*)"+where,Long.class,category,q,q);
        var rows=db.queryForList(SELECT+where+" ORDER BY p.id DESC LIMIT ? OFFSET ?",category,q,q,size,(long)page*size);
        return ok(Map.of("total",total,"rows",rows));
    }
    @GetMapping("/{id}")
    Object read(Principal u,@PathVariable long id){
        member(u);
        var row=post(id,false);
        row.put("editable",editable(u,row));
        return ok(row);
    }
    private void authorize(Principal u,long id,long revision,String category){
        var old=post(id,true);
        if(!editable(u,old))throw new Invalid(403,"AUTH0002","작성자 또는 관리자만 변경할 수 있습니다.");
        check(category==null||category.equals(old.get("category")),"게시물 종류는 변경할 수 없습니다.");
        if(((Number)old.get("revision")).longValue()!=revision)
            throw new Invalid(409,"POST409","이미 수정된 게시물입니다. 다시 열어 확인하세요.");
    }
    @PostMapping
    @Transactional
    Object save(Principal u,@RequestParam String category,@RequestParam String title,@RequestParam String body,
                @RequestParam(required=false)Long id,@RequestParam(defaultValue="0")long revision,
                @RequestParam(defaultValue="false")boolean removeFile,
                @RequestParam(required=false)MultipartFile file) throws IOException {
        member(u);category(category);
        if(category.equals("NOTICE"))flow.require(u,"admin");
        if(id!=null)authorize(u,id,revision,category);
        title=trim(title);body=trim(body);
        check(!title.isEmpty()&&title.length()<=150&&!body.isEmpty()&&body.length()<=20000,
            "제목은 1~150자, 내용은 1~20,000자로 입력하세요.");
        String filename=null;
        byte[] bytes=null;
        if(file!=null){
            filename=trim(file.getOriginalFilename());
            check(!file.isEmpty()&&file.getSize()<=10485760,"빈 파일은 등록할 수 없습니다. 첨부파일은 최대 10MB입니다.");
            check(filename.length()<=180&&filename.matches("(?i)[^\\\\/:*?\"<>|\\p{Cntrl}]+[.](pdf|docx?|xlsx?|pptx?|hwpx?|txt|csv|zip|png|jpe?g)"),
                "파일명과 첨부 가능한 파일 형식을 확인하세요.");
            bytes=file.getBytes();
        }
        boolean replace=file!=null||removeFile;
        if(category.equals("LIBRARY")&&file==null)
            check(id!=null&&!removeFile,"자료실은 첨부파일이 필요합니다.");
        if(id==null){
            id=db.queryForObject("""
                INSERT INTO mdm_post(category,title,body,author,filename,attachment)
                VALUES(?,?,?,?,?,?) RETURNING id
                """,Long.class,category,title,body,u.getName(),filename,bytes);
        }else{
            db.update("""
                UPDATE mdm_post SET title=?,body=?,updated_at=now(),revision=revision+1,
                filename=CASE WHEN ? THEN ? ELSE filename END,
                attachment=CASE WHEN ? THEN ?::bytea ELSE attachment END WHERE id=?
                """,title,body,replace,filename,replace,bytes,id);
        }
        return ok(Map.of("id",id));
    }
    record Delete(long revision){}
    @PostMapping("/{id}/delete")
    @Transactional
    Object delete(Principal u,@PathVariable long id,@RequestBody Delete input){
        member(u);authorize(u,id,input.revision,null);
        return ok(db.update("DELETE FROM mdm_post WHERE id=?",id));
    }
    @GetMapping("/{id}/file")
    ResponseEntity<byte[]> download(Principal u,@PathVariable long id){
        member(u);
        var files=db.queryForList("SELECT filename,attachment FROM mdm_post WHERE id=? AND filename IS NOT NULL",id);
        if(files.isEmpty())throw new Invalid(404,"POST404","첨부파일을 찾을 수 없습니다.");
        var f=files.getFirst();
        var header=ContentDisposition.attachment().filename((String)f.get("filename"),StandardCharsets.UTF_8).build();
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,header.toString())
            .contentType(MediaType.APPLICATION_OCTET_STREAM).cacheControl(CacheControl.noStore())
            .body((byte[])f.get("attachment"));
    }
}
