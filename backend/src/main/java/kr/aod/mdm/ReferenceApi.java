package kr.aod.mdm;

import java.security.Principal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.dao.DuplicateKeyException;
import static kr.aod.mdm.WordApi.*;

@RestController
@RequestMapping("/api/v1/references")
class ReferenceApi {
    private final Workflow flow;
    private final JdbcTemplate sql;
    private static final Set<String> KINDS=Set.of("WORD","TERM","DOMAIN","CODE");
    ReferenceApi(Workflow flow){this.flow=flow;sql=flow.jdbc();}
    private void access(Principal u,boolean manage){
        if(manage)flow.require(u,"admin");
        else flow.require(u,"admin","writer");
    }
    @GetMapping
    Object books(Principal u,@RequestParam(defaultValue="false") boolean manage){
        access(u,manage);
        return ok(sql.queryForList("SELECT * FROM mdm_ref_book WHERE enabled OR ? ORDER BY group_nm,id",manage));
    }
    @GetMapping("/search")
    Object search(Principal u,@RequestParam String kind,@RequestParam String q,
        @RequestParam(defaultValue="0") long book,@RequestParam(defaultValue="") String group,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="false") boolean manage){
        access(u,manage);
        check(KINDS.contains(kind)&&page>=0&&q.length()<=200,"검색 조건을 확인하세요.");
        String key=sql.queryForObject("SELECT mdm_ref_key(?)",String.class,q.strip());
        check(!key.isBlank() || manage&&book>0,"검색할 이름을 입력하세요.");
        var args=new ArrayList<Object>();
        String query="""
            SELECT e.*, b.name AS dictionary,b.group_nm,b.source
            FROM mdm_ref_entry e JOIN mdm_ref_book b ON b.id=e.book
            WHERE e.kind IN ('ALL',?)
            """;
        args.add(kind);
        if(!manage)query+=" AND b.enabled AND e.enabled";
        if(book>0){query+=" AND e.book=?";args.add(book);}
        if(!group.isBlank()){query+=" AND b.group_nm=?";args.add(group);}
        if(!key.isBlank()){
            query+=" AND e.search_key>=? AND e.search_key<? ORDER BY e.search_key,e.book,e.id";
            args.add(key);args.add(key+Character.toString(0x10ffff));
        }else query+=" ORDER BY e.id";
        args.add(page*30L);
        var list=sql.queryForList(query+" LIMIT 31 OFFSET ?",args.toArray());
        return ok(Map.of("more",list.size()>30,"rows",list.subList(0,Math.min(30,list.size()))));
    }
    record Book(Long id,String group,String name,boolean enabled){}
    @PostMapping("/book")
    @Transactional
    Object save(Principal u,@RequestBody Book b){
        flow.require(u,"admin");
        String group=trim(b.group), name=trim(b.name);
        check(!group.isBlank()&&!name.isBlank()&&group.length()<=60&&name.length()<=100,"그룹과 사전명을 확인하세요.");
        try {
            if(b.id==null)return ok(sql.queryForObject("INSERT INTO mdm_ref_book(group_nm,name,enabled) VALUES(?,?,?) RETURNING id",Long.class,group,name,b.enabled));
            check(sql.update("UPDATE mdm_ref_book SET group_nm=?, name=?,enabled=? WHERE id=? AND (source IS NULL OR (group_nm=? AND name=?))",
                group,name,b.enabled,b.id,group,name)==1,"기본 사전은 사용 여부만 변경할 수 있습니다.");
            return ok(b.id);
        }catch(DuplicateKeyException e){throw new Invalid(400,"REF_BOOK","해당 그룹에 같은 사전명이 있습니다.");}
    }
    record Entry(Long id,long book,String kind,String name,String english,String abbr,String description,boolean enabled){}
    @PostMapping("/entry")
    @Transactional
    Object saveEntry(Principal u,@RequestBody Entry e){
        flow.require(u,"admin");
        var books=sql.queryForList("SELECT source FROM mdm_ref_book WHERE id=? FOR UPDATE",e.book);
        check(!books.isEmpty(),"사전을 선택하세요.");
        if(books.getFirst().get("source")!=null){
            check(sql.update("UPDATE mdm_ref_entry SET enabled=? WHERE book=? AND id=?",e.enabled,e.book,e.id)==1,"원본 사전은 항목 사용 여부만 변경할 수 있습니다.");
            return ok(e.id);
        }
        String name=trim(e.name),eng=trim(e.english),abbr=trim(e.abbr).toUpperCase(Locale.ROOT),desc=trim(e.description);
        check(KINDS.contains(e.kind)&&!name.isBlank()&&name.length()<=100&&eng.length()<=160&&abbr.length()<=32&&desc.length()<=2000,"대상과 항목명, 속성 길이를 확인하세요.");
        if(e.id==null){
            sql.update("UPDATE mdm_ref_book SET entries=entries+1 WHERE id=?",e.book);
            return ok(sql.queryForObject("INSERT INTO mdm_ref_entry(book,kind,name,english,abbr,description,enabled) VALUES(?,?,?,?,?,?,?) RETURNING id",
                Long.class,e.book,e.kind,name,eng,abbr,desc,e.enabled));
        }
        check(sql.update("UPDATE mdm_ref_entry SET name=?,english=?,abbr=?,description=?,enabled=? WHERE id=? AND book=? AND kind=?",
            name,eng,abbr,desc,e.enabled,e.id,e.book,e.kind)==1,"항목과 사전을 확인하세요.");
        return ok(e.id);
    }
}
