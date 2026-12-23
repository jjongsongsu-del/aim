package kr.aod.mdm;

import java.security.Principal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import java.io.*;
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
    record SplitRequest(String name){}
    @PostMapping("/term-words")
    Object termWords(Principal u,@RequestBody SplitRequest input){
        access(u,false);
        String name=trim(input.name);
        check(!name.isEmpty()&&name.length()<=100,"용어명을 1~100자로 입력하세요.");
        return fragments(List.of(name));
    }
    @PostMapping("/term-words/batch")
    Object termBatch(Principal u,@RequestBody List<String> names){
        access(u,false);
        check(!names.isEmpty()&&names.size()<=25&&names.stream().allMatch(n->!trim(n).isEmpty()&&n.length()<=100),"용어명은 1~100자로 최대 25건씩 입력하세요.");
        return fragments(names);
    }
    private Object fragments(List<String> names){
        String values=String.join(",",Collections.nCopies(names.size(),"(?::text)"));
        // One indexed lookup per distinct substring. Keep one usable sense as a draft suggestion.
        return ok(sql.queryForList("""
            WITH names(name) AS (VALUES %s), fragments AS (
              SELECT DISTINCT substr(name,i,n) AS part
              FROM names CROSS JOIN LATERAL generate_series(1,length(name)) i
              CROSS JOIN LATERAL generate_series(1,length(name)+1-i) n
            )
            SELECT f.part AS "wordNm",x.english AS "engNm",x.abbr AS "engAbbrNm",
                   x.description AS "wordDesc",x.dictionary AS source
            FROM fragments f CROSS JOIN LATERAL (
              SELECT e.english,e.abbr,e.description,b.name AS dictionary
              FROM mdm_ref_entry e JOIN mdm_ref_book b ON b.id=e.book
              WHERE e.search_key=mdm_ref_key(f.part) AND e.enabled AND b.enabled
                AND e.kind IN ('WORD','ALL') AND e.pos NOT IN ('동사','보조 동사')
              ORDER BY (e.kind='WORD') DESC,(e.english<>'') DESC,(e.pos='명사') DESC,e.id
              LIMIT 1
            ) x
            """.formatted(values),names.toArray()));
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
    private List<String> columns(String kind){
        String label=switch(kind){
            case "WORD"->"단어명";
            case "TERM"->"용어명";
            case "DOMAIN"->"도메인명";
            case "CODE"->"코드명";
            default->throw new Invalid(400,"REF_KIND","유형을 확인하세요.");
        };
        return List.of(label,"영문명","영문약어명","설명","사용여부");
    }
    @GetMapping("/template")
    ResponseEntity<byte[]> template(Principal u,@RequestParam String kind)throws IOException{
        flow.require(u,"admin");
        var fields=columns(kind);
        try(var wb=new XSSFWorkbook();var out=new ByteArrayOutputStream()){
            var sheet=wb.createSheet("참조사전");
            sheet.createFreezePane(1,1);
            var header=sheet.createRow(0);
            header.setHeightInPoints(24);
            var style=wb.createCellStyle();
            var font=wb.createFont();
            font.setBold(true);
            style.setFont(font);
            var text=wb.createCellStyle();
            text.setDataFormat(wb.createDataFormat().getFormat("@"));
            for(int i=0;i<fields.size();i++){
                sheet.setDefaultColumnStyle(i,text);
                sheet.setColumnWidth(i,256*new int[]{26,32,20,65,15}[i]);
                var cell=header.createCell(i);
                cell.setCellValue(fields.get(i)+(i==0?" (필수)":""));
                cell.setCellStyle(style);
            }
            var guide=wb.createSheet("작성 안내");
            guide.setColumnWidth(0,256*100);
            guide.createRow(0).createCell(0).setCellValue(fields.getFirst()+" 필수 · 최대 100자 / 영문명 160자 / 영문약어명 32자 / 설명 2,000자");
            guide.createRow(1).createCell(0).setCellValue("사용여부는 Y 또는 N입니다. 비워 두면 Y로 등록합니다.");
            guide.createRow(2).createCell(0).setCellValue("첫 시트에 최대 500행까지 입력하세요. 수식은 값으로 변환하세요.");
            wb.write(out);
            return ResponseEntity.ok().header("Content-Disposition","attachment; filename=reference_"+kind+".xlsx")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).body(out.toByteArray());
        }
    }
    @PostMapping("/preview")
    Object preview(Principal u,@RequestParam String kind,@RequestParam MultipartFile file){
        flow.require(u,"admin");
        return ok(WordBatchApi.readExcel(file,columns(kind)));
    }
    record Line(String name,String english,String abbr,String description,String enabled){}
    record Batch(long book,String kind,List<Line> rows){}
    record Key(String name,String english,String abbr,String description){}
    @PostMapping("/batch")
    @Transactional
    Object batch(Principal u,@RequestBody Batch b,@RequestParam(defaultValue="true") boolean validateOnly){
        flow.require(u,"admin");
        check(b.kind!=null&&KINDS.contains(b.kind)&&b.rows!=null&&!b.rows.isEmpty()&&b.rows.size()<=500,"유형과 입력 행 수를 확인하세요. 최대 500행입니다.");
        check(!sql.queryForList("SELECT id FROM mdm_ref_book WHERE id=? AND source IS NULL FOR UPDATE",b.book).isEmpty(),"관리자가 추가한 사전만 등록할 수 있습니다.");
        var errors=new TreeMap<Integer,String>();
        var seen=new HashSet<Key>();
        var ready=new ArrayList<Object[]>();
        var names=new ArrayList<Object>(List.of(b.book,b.kind));
        for(var row:b.rows){
            check(row!=null,"빈 행을 확인하세요.");
            names.add(trim(row.name));
        }
        String marks=String.join(",",Collections.nCopies(b.rows.size(),"?"));
        var existing=new HashSet<>(sql.query("SELECT name,english,abbr,description FROM mdm_ref_entry WHERE book=? AND kind=? AND name IN ("+marks+")",
            (r,i)->new Key(r.getString(1),r.getString(2),r.getString(3),r.getString(4)),names.toArray()));
        for(int i=0;i<b.rows.size();i++){
            var row=b.rows.get(i);
            var key=new Key(trim(row.name),trim(row.english),trim(row.abbr).toUpperCase(Locale.ROOT),trim(row.description));
            String flag=trim(row.enabled).toUpperCase(Locale.ROOT);
            if(key.name.isBlank()||key.name.length()>100)errors.put(i,"이름 1~100자");
            else if(key.english.length()>160)errors.put(i,"영문명 160자 이내");
            else if(key.abbr.length()>32)errors.put(i,"약어 32자 이내");
            else if(key.description.length()>2000)errors.put(i,"설명 2,000자 이내");
            else if(!Set.of("","Y","N").contains(flag))errors.put(i,"사용여부 Y/N");
            else if(existing.contains(key))errors.put(i,"이미 등록된 항목");
            else if(!seen.add(key))errors.put(i,"입력 행 중복");
            else ready.add(new Object[]{b.book,b.kind,key.name,key.english,key.abbr,key.description,!"N".equals(flag)});
        }
        if(!errors.isEmpty()||validateOnly)return ok(Map.of("errors",errors,"added",0));
        sql.batchUpdate("INSERT INTO mdm_ref_entry(book,kind,name,english,abbr,description,enabled) VALUES(?,?,?,?,?,?,?)",ready);
        sql.update("UPDATE mdm_ref_book SET entries=entries+? WHERE id=?",ready.size(),b.book);
        return ok(Map.of("errors",errors,"added",ready.size()));
    }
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
