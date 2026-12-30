package kr.aod.mdm;

import java.util.*;
import java.security.Principal;
import org.apache.poi.ss.usermodel.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import static kr.aod.mdm.WordApi.*;

@RestController
@RequestMapping("/api/v1/bulk-apply")
class WordBatchApi {
    final WordApi api;
    final WordMapper db;
    final Workflow flow;
    final WordRules rules;
    final SheetApi sheets;
    WordBatchApi(WordApi api,WordMapper db,Workflow flow,WordRules rules,SheetApi sheets){
        this.api=api;this.db=db;this.flow=flow;this.rules=rules;this.sheets=sheets;
    }
    record Line(String wordNm,String engNm,String engAbbrNm,String classYn,String wordDesc,
                String applyType,UUID wordId,UUID baseId,Map<String,String> extra,Map<String,String> custom){}
    record Batch(String stdDivCd,List<Line> rows,List<String> reserved){}
    record Candidate(String wordId,String baseId,String wordNm,String engNm,String engAbbrNm,String classYn,String wordDesc,Map<String,String> custom){}
    @PostMapping("/{resource:words|domains|codes|terms}/preview")
    Object preview(Principal u,@PathVariable String resource,@RequestParam MultipartFile file){
        flow.require(u,"writer");
        var kind=StandardContract.kind(resource,null);
        var header=new ArrayList<>(BulkApi.HEADERS.get(kind+"_BATCH"));
        for(var f:api.fields().active(kind))header.add(f.head());
        return ok(readExcel(file,header));
    }
    @PostMapping("/code-values/preview")
    Object codeValues(Principal u,@RequestParam MultipartFile file){
        flow.require(u,"writer");
        return ok(readExcel(file,List.of("유효값","유효값명","순서","설명","시작일","종료일","상위 유효값"),true));
    }
    static List<List<String>> readExcel(MultipartFile file,List<String> header){
        return readExcel(file,header,false);
    }
    private static List<List<String>> readExcel(MultipartFile file,List<String> header,boolean codeValues){
        check(file.getSize()<=10485760 && trim(file.getOriginalFilename()).toLowerCase(Locale.ROOT).matches(".*[.]xlsx?"),"10MB 이하의 xls 또는 xlsx 파일을 선택하세요.");
        var rows=new ArrayList<List<String>>();
        try(var in=file.getInputStream();var book=WorkbookFactory.create(in)){
            var fmt=new DataFormatter(Locale.ROOT);
            var sheet=book.getSheetAt(0);
            check(sheet.getRow(0)!=null,"양식 머리글을 확인하세요.");
            for(var row:sheet){
                var values=new ArrayList<String>();
                int columns=header.size()+(codeValues?0:1);
                check(row.getLastCellNum()<=columns,"열 수가 양식보다 많습니다.");
                for(int i=0;i<columns;i++){
                    var cell=row.getCell(i);
                    check(cell==null||cell.getCellType()!=CellType.FORMULA,(row.getRowNum()+1)+"행에 수식이 있습니다. 값으로 붙여넣으세요.");
                    if(codeValues&&cell!=null&&cell.getCellType()==CellType.NUMERIC&&DateUtil.isCellDateFormatted(cell))
                        values.add(cell.getLocalDateTimeCellValue().toLocalDate().toString());
                    else values.add(fmt.formatCellValue(cell).strip());
                }
                if(values.stream().allMatch(String::isBlank))continue;
                check(rows.size()<=500,"한 번에 500행까지 입력할 수 있습니다.");
                rows.add(values);
            }
            if(codeValues)return rows;
            check(!rows.isEmpty()&&rows.getFirst().stream().anyMatch(h->h.replace(" ","").replace("*","").replace("(필수)","").equals(header.getFirst())),header.getFirst()+" 열이 포함된 양식을 사용하세요.");
        }catch(Invalid e){throw e;}
        catch(Exception e){throw new Invalid(400,"IF1001","올바른 Excel 통합 문서를 선택하세요.");}
        return rows;
    }
    // The same word set is used for splitting and for resolving submitted combinations.
    private List<Word> termDictionary(Principal u,String div){
        var entries=new ArrayList<>(db.catalog(div));
        var staged=db.stagedIds(u.getName());
        for(var w:db.drafts(u.getName())){
            if(div.equals(w.stdDivCd())&&"WORD".equals(w.targetTypeCd())&&"NEW".equals(w.applyType())
                &&staged.contains(w.reqId()))entries.add(w);
        }
        return entries;
    }
    @GetMapping("/terms/dictionary")
    Object termWords(Principal u,@RequestParam String stdDivCd){
        flow.require(u,"writer");
        flow.requireDivision(u,stdDivCd);
        var result=new ArrayList<Map<String,Object>>();
        for(var w:termDictionary(u,stdDivCd)){
            if(!Set.of("WORD","CODE","DOMAIN").contains(w.targetTypeCd()))continue;
            Map<String,Object> row=new LinkedHashMap<>(Map.of("wordId",w.wordId(),"wordNm",w.wordNm(),
                "engNm",w.engNm(),"engAbbrNm",w.engAbbrNm(),"wordDesc",w.wordDesc(),"stdDivCd",w.stdDivCd(),
                "classYn",w.classYn(),"targetTypeCd",w.targetTypeCd(),"statusCd",w.statusCd(),"applyType",w.applyType()));
            if(!"WORD".equals(w.targetTypeCd())){
                var d=w.detail();
                row.put("detail",Map.of("groupNm",d.groupNm,"infoType",d.infoType,"classifiers",d.classifiers,
                    "restrictClass",d.restrictClass,"parts",d.parts));
            }
            result.add(row);
        }
        return ok(result);
    }
    record Search(String stdDivCd,List<String> names){}
    @PostMapping("/{resource:words|domains|codes|terms}/lookup")
    Object lookup(Principal u,@PathVariable String resource,@RequestBody Search input){
        flow.require(u,"writer");
        flow.requireDivision(u,input.stdDivCd);
        check(input.names!=null&&input.names.size()<=500,"항목은 최대 500행입니다.");
        var names=input.names.stream().map(WordApi::trim).filter(n->!n.isEmpty()&&n.length()<=100).distinct().toList();
        if(names.isEmpty())return ok(List.of());
        if(!resource.equals("words"))return ok(new CatalogBatch(StandardContract.kind(resource,null),db.catalog(input.stdDivCd)).lookup(names));
        var params=new ArrayList<Object>(names);
        params.addFirst(input.stdDivCd);
        return ok(flow.jdbc().query("""
            SELECT word_id::text,req_id::text,word_nm,eng_nm,eng_abbr_nm,class_yn,word_desc,detail::text
            FROM tbed_word_request WHERE current_yn AND target_cd='WORD' AND std_div_cd=? AND word_nm IN
            (""" +String.join(",",Collections.nCopies(names.size(),"?"))+") ORDER BY word_nm,eng_abbr_nm",
            (r,i)->new Candidate(r.getString(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6),r.getString(7),Attributes.parse(r.getString(8)).custom),params.toArray()));
    }
    private void require(Principal u,Batch batch){
        flow.require(u,"writer");
        flow.requireDivision(u,batch.stdDivCd);
        check(batch.rows!=null&&!batch.rows.isEmpty()&&batch.rows.size()<=500&&batch.rows.stream().noneMatch(Objects::isNull),"작업할 항목을 1~500건 선택하세요.");
    }
    @PostMapping("/words/generate")
    Object generate(Principal u,@RequestBody Batch batch){
        require(u,batch);
        String div=batch.stdDivCd;
        var policy=rules.read(div);
        var existing=rules.reservations(div,u.getName());
        var used=new HashSet<String>();
        if(batch.reserved!=null)used.addAll(batch.reserved);
        var results=new ArrayList<Map<String,String>>();
        for(Line line:batch.rows){
            try{
                var key=new WordRules.Input(div,line.engNm,line.wordNm,Objects.toString(line.wordId,""));
                String abbr=rules.suggest(key,policy,existing,used);
                used.add(abbr);
                results.add(Map.of("abbr",abbr));
            }catch(Invalid e){results.add(Map.of("error",e.p.message()));}
        }
        return ok(results);
    }
    private Form form(String div,Line line){
        String type=trim(line.applyType),name=trim(line.wordNm);
        check(!name.isBlank(),"단어명을 입력하세요.");
        check(Set.of("NEW","UPDATE","DELETE").contains(type),"작업구분을 선택하세요.");
        var detail=new Attributes();
        String eng=trim(line.engNm),abbr=trim(line.engAbbrNm),flag=trim(line.classYn),desc=trim(line.wordDesc);
        if(!type.equals("NEW")){
            check(line.wordId!=null&&line.baseId!=null,"등록된 단어를 선택하세요. 단어명을 확인한 뒤 다시 조회하세요.");
            var original=found(db.current(line.wordId.toString()));
            check(original.targetTypeCd().equals("WORD")&&original.stdDivCd().equals(div)&&original.wordNm().equals(name)
                    &&original.reqId().equals(line.baseId.toString()),"원본이 변경되었습니다. 등록 단어를 다시 확인하세요.");
            detail=original.detail();
            if(!type.equals("UPDATE"))flag=original.classYn();
        }
        if(!type.equals("DELETE")){
            check(!name.equals(desc),"설명은 단어명과 다르게 입력하세요.");
            check(Set.of("Y","N").contains(flag),"분류어 여부는 Y 또는 N으로 선택하세요.");
        }
        return new Form(null,line.wordId,line.baseId,div,type,"TEMP",name,eng,abbr,flag,desc,"WORD",detail);
    }
    @Transactional
    @PostMapping("/{resource:words|domains|codes|terms}/stage")
    Object stage(Principal u,@PathVariable String resource,@RequestBody Batch batch,@RequestParam(defaultValue="false") boolean validateOnly){
        require(u,batch);
        String div=batch.stdDivCd;
        db.serialize(div);
        String kind=StandardContract.kind(resource,null);
        var other=kind.equals("WORD")?null:new CatalogBatch(kind,kind.equals("TERM")?termDictionary(u,div):db.catalog(div));
        var policy=rules.read(div);
        var conventions=other==null?policy.conventions():Map.<String,WordRules.Convention>of();
        var errors=new TreeMap<Integer,String>();
        var ids=new ArrayList<UUID>();
        var seen=new LinkedHashMap<Integer,Word>();
        var multiple=new HashMap<String,Boolean>();
        Catalog catalog=other!=null?other.catalog:batch.rows.stream().anyMatch(l->"DELETE".equals(l.applyType))?new Catalog(db.catalog(div)):null;
        for(int i=0;i<batch.rows.size();i++){
            try{
                var line=batch.rows.get(i);
                var f=other==null?form(div,line):other.form(div,line);
                var before=new HashMap<>(f.detail().custom);
                if(line.custom!=null)f.detail().custom.putAll(line.custom);
                var w=api.saveLine(u,f,other==null?null:catalog);
                if(other==null&&w.applyType().equals("UPDATE")){
                    var old=found(db.current(w.wordId()));
                    check(!before.equals(w.detail().custom)||!w.engNm().equals(old.engNm())||!w.engAbbrNm().equals(old.engAbbrNm())
                        ||!w.classYn().equals(old.classYn())||!w.wordDesc().equals(old.wordDesc()),"변경한 내용이 없습니다.");
                }
                if(other!=null)other.checkChange(w);
                if(other==null && "DELETE".equals(w.applyType()))sheets.checkDrop(w,catalog);
                for(var previous:seen.entrySet()){
                    var prior=previous.getValue();
                    String conflict=(previous.getKey()+1)+"번째 선택 항목과 ";
                    check(!w.wordId().equals(prior.wordId()),conflict+"같은 항목을 두 번 처리할 수 없습니다.");
                    boolean sameName=w.wordNm().equals(prior.wordNm());
                    if(other!=null){
                        if(sameName&&kind.equals("DOMAIN")&&Objects.equals(w.detail().groupNm,prior.detail().groupNm)
                            &&!w.detail().format(w.wordNm()).equals(prior.detail().format(prior.wordNm()))
                            &&multiple.computeIfAbsent(w.detail().groupNm,group->flow.isGroupDomain(div,group)))continue;
                        check(!sameName,conflict+"이름이 중복됩니다.");
                        check(w.engAbbrNm().isEmpty()||!w.engAbbrNm().equals(prior.engAbbrNm()),conflict+"영문약어명이 중복됩니다.");
                        continue;
                    }
                    check(!sameName || policy.homonyms()&&!w.wordDesc().equals(prior.wordDesc()),conflict+"단어명이 중복됩니다.");
                    var entry=conventions.get(WordRules.normalize(w.engNm()));
                    check(!w.engAbbrNm().equals(prior.engAbbrNm())||policy.synonyms()&&entry!=null&&entry.shared(w.wordNm(),w.engAbbrNm(),w.engNm(),prior.wordNm(),prior.engNm()),conflict+"영문약어명이 중복됩니다.");
                    check(policy.synonyms()||!WordRules.normalize(w.engNm()).equals(WordRules.normalize(prior.engNm()))||!w.wordDesc().equals(prior.wordDesc()),conflict+"이음동의어입니다.");
                }
                seen.put(i,w);
                ids.add(UUID.fromString(w.reqId()));
            }catch(Invalid e){errors.put(i,e.p.message());}
        }
        if(other!=null)other.validate(seen,errors,sheets);
        if(validateOnly||!errors.isEmpty()){
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return ok(Map.of("errors",errors));
        }
        for(UUID id:ids)flow.jdbc().update("INSERT INTO mdm_sheet_item(req_id) VALUES(?)",id);
        if(kind.equals("TERM")){
            var required=new LinkedHashSet<UUID>();
            for(var term:seen.values())for(var ref:SheetApi.refs(term)){
                var word=other.catalog.entries.get(ref);
                if(word!=null&&"WORD".equals(word.targetTypeCd())&&"TEMP".equals(word.statusCd()))
                    required.add(UUID.fromString(word.reqId()));
            }
            check(ids.size()+required.size()<=500,"참조하는 신규 단어를 포함해 한 신청서에 500건까지 추가할 수 있습니다.");
            ids.addAll(required);
        }
        var draft=new SheetApi.SheetDraft(null,null,"표준"+(other==null?"단어":other.label)+" 일괄 신청 ("+ids.size()+"건)","",ids,ids.getFirst(),"","STANDARD",null);
        return sheets.saveForm(u,draft);
    }
}
