package kr.aod.mdm;

import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.*;
import org.springframework.dao.DuplicateKeyException;
import java.util.*;
import java.security.Principal;
import java.io.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

@RestController
@RequestMapping("/api/v1")
class WordApi {
    final WordMapper db;
    final Workflow flow;
    final StandardContract contract;
    final WordRules rules;
    WordApi(WordMapper db,Workflow flow,StandardContract contract,WordRules rules) {this.rules=rules;this.contract=contract; this.db=db;this.flow=flow; }

    Workflow workflow(){return flow;}
    CustomFields fields(){return contract.custom;}
    record Problem(int code,String key,String message) {}
    static class Invalid extends RuntimeException {
        final Problem p;
        Invalid(int code,String key,String message){p=new Problem(code,key,message);}
    }
    static void check(boolean ok,String message){
        if(!ok) throw new Invalid(400,"VAL0001",message);
    }
    static void fresh(boolean ok){
        if(!ok) throw new Invalid(409,"A0003","이미 처리되었거나 원본이 변경되었습니다. 목록을 다시 조회하세요.");
    }
    @ExceptionHandler({Invalid.class,DuplicateKeyException.class,IllegalArgumentException.class})
    ResponseEntity<?> error(Exception e){
        Problem p=e instanceof Invalid i?i.p:e instanceof DuplicateKeyException?
            new Problem(409,"W0001","이미 등록되었거나 결재 중인 단어입니다."):
            new Problem(400,"VAL0001","요청 값을 확인하세요.");
        return ResponseEntity.status(p.code).body(Map.of("success",false,"errorCode",p.key,"message",p.message));
    }
    static Map<String,Object> ok(Object o){return Map.of("success",true,"data",o);}
    static String trim(String s){return s==null?"":s.strip();}
    static Word found(Word w){
        if(w==null)throw new Invalid(404,"W4001","해당 항목을 찾을 수 없습니다.");
        return w;
    }
    @GetMapping({"/standard/{resource:words|domains|terms|codes|aliases}","/approval/requests","/approval/pending","/standard/{resource}/{id}/history"})
    Object list(Principal u,jakarta.servlet.http.HttpServletRequest request,@PathVariable(required=false) String resource,
            @PathVariable(required=false) String id,
            @RequestParam(defaultValue="") String targetTypeCd,@RequestParam(defaultValue="") String groupFilter,@RequestParam(defaultValue="") String stdDivCd,
            @RequestParam(defaultValue="") String statusCd,@RequestParam(defaultValue="") String keyword,@RequestParam(defaultValue="") String initial,
            @RequestParam(defaultValue="") String searchField,@RequestParam(defaultValue="") String conditions,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){
        String uri=request.getRequestURI();
        String view=uri.substring(uri.lastIndexOf('/')+1);
        if(Set.of("domains","terms","codes","words","aliases").contains(view)){
            targetTypeCd=switch(view){
                case "domains"->"DOMAIN";case "terms"->"TERM";case "codes"->"CODE";
                case "aliases"->"FORBIDDEN".equals(targetTypeCd)?"FORBIDDEN":"SYNONYM";
                default->"WORD";
            };
            view="words";
        }
        if(view.equals("pending"))flow.requireReviewer(u);
        check(page>=0 && size>0 && size<=100,"페이지 범위를 확인하세요.");
        if(view.equals("history")){
            String type=switch(resource){
                case "words"->"WORD";case "domains"->"DOMAIN";case "codes"->"CODE";case "terms"->"TERM";case "aliases"->"ALIAS";
                default->throw new Invalid(400,"CMN0003","이력 대상 유형을 확인하세요.");
            };
            if(!type.equals("ALIAS"))targetTypeCd=type;
            else if(!Set.of("FORBIDDEN","SYNONYM").contains(targetTypeCd))
                targetTypeCd=flow.jdbc().queryForList("SELECT target_cd FROM tbed_word_request WHERE word_id::text=? AND target_cd IN ('FORBIDDEN','SYNONYM') LIMIT 1",String.class,id).stream().findFirst().orElse("ALIAS");
        }
        String category=Objects.toString(request.getParameter("codeDivCd"),"");
        if(request.getParameter("domainGrpNm")!=null)groupFilter=request.getParameter("domainGrpNm");
        if(request.getParameter("codeTypeCd")!=null)groupFilter=StandardContract.code(request.getParameter("codeTypeCd"));
        var search=CatalogSearch.parse(view,targetTypeCd,keyword,searchField,conditions,fields());
        if(view.equals("words")&&targetTypeCd.equals("DOMAIN")&&"true".equals(request.getParameter("domainTree"))){
            search=search.byDomain();
            String focus=request.getParameter("focus");
            if(focus!=null&&!focus.isBlank()&&keyword.isBlank()&&conditions.isBlank()&&groupFilter.isBlank()&&initial.isBlank())
                page=db.domainPage(stdDivCd,focus,size);
        }
        long count=db.count(view,u.getName(),trim(id),stdDivCd,statusCd,targetTypeCd,groupFilter,category,initial,search);
        if(view.equals("history")&&count==0)throw new Invalid(404,"CMN0001","변경 이력 대상을 찾을 수 없습니다.");
        var rows=db.list(view,u.getName(),trim(id),stdDivCd,statusCd,targetTypeCd,groupFilter,category,initial,search,size,(long)page*size);
        return ok(Map.of("content",contract.page(rows,view.equals("history"),u.getName()),"pageIndex",page,"totalElements",count,"totalPages",(count+size-1)/size));
    }
    @GetMapping("/standard/{resource:words|domains|terms|codes|aliases}/{id}")
    Object detail(@PathVariable String resource,@PathVariable UUID id){
        Word w=found(db.current(id.toString()));StandardContract.kind(resource,w.targetTypeCd());
        var data=contract.row(w);
        var related=db.catalog(w.stdDivCd()).stream().filter(r->id.toString().equals(r.detail().parentId)).toList();
        data.put("synonymList",related.stream().filter(r->r.targetTypeCd().equals("SYNONYM")).map(r->Map.of("synonymNm",r.wordNm(),"engAbbrNm",r.engAbbrNm())).toList());
        data.put("forbiddenList",related.stream().filter(r->r.targetTypeCd().equals("FORBIDDEN")).map(Word::wordNm).toList());
        data.put("forbiddenYn",related.stream().anyMatch(r->r.targetTypeCd().equals("FORBIDDEN"))?"Y":"N");
        if(related.stream().anyMatch(r->r.targetTypeCd().equals("SYNONYM")))data.put("synonymYn","Y");
        data.put("createdDtm",flow.jdbc().queryForObject("SELECT min(apply_dtm) FROM tbed_word_request WHERE word_id=?",java.time.OffsetDateTime.class,id));
        return ok(data);
    }

    @GetMapping("/standard/{resource:words|domains|terms|codes|aliases}/duplicate-check")
    Object duplicate(@PathVariable String resource,@RequestParam String stdDivCd,@RequestParam String checkType,@RequestParam String checkValue,
                     @RequestParam(defaultValue="") String engNm,@RequestParam(defaultValue="") String wordNm,
                     @RequestParam(defaultValue="") String domainGrpNm,@RequestParam(defaultValue="") String dataTypeCd,
                     @RequestParam(defaultValue="0") int dataLen,@RequestParam(defaultValue="0") int decLen,
                     @RequestParam(required=false) String targetTypeCd,@RequestParam(defaultValue="") String excludeWordId){
        targetTypeCd=StandardContract.kind(resource,targetTypeCd);
        if(!resource.equals("words")&&Set.of("DOMAIN_NM","TERM_NM").contains(checkType))checkType="WORD_NM";
        if(!Set.of("WORD_NM","ENG_ABBR_NM").contains(checkType)||checkValue.isBlank())throw new Invalid(400,"W4002","확인할 값을 선택하세요.");
        boolean name=checkType.equals("WORD_NM");
        Word match;
        if(targetTypeCd.equals("DOMAIN")&&!domainGrpNm.isBlank()&&!dataTypeCd.isBlank()&&dataLen>0){
            Attributes d=new Attributes();
            d.dataType=dataTypeCd;d.length=dataLen;d.scale=decLen;
            match=db.domainConflict(stdDivCd,name?checkValue.strip():"",name?"":checkValue.strip(),excludeWordId,
                name?checkValue.strip():trim(wordNm),domainGrpNm,d.json());
        }else match=rules.conflict(stdDivCd,name?checkValue.strip():targetTypeCd.equals("WORD")?trim(wordNm):"",name?"":checkValue.strip(),excludeWordId,targetTypeCd,engNm,"",!name);
        return ok(match==null?Map.of("isDuplicate",false):
            Map.of("isDuplicate",true,"duplicateWordId",match.wordId(),"duplicateWordNm",match.wordNm(),"message",rules.message(match)));
    }

    record Form(UUID reqId,UUID refWordId,UUID baseId,String stdDivCd,String applyType,String statusCd,
                String wordNm,String engNm,String engAbbrNm,String classYn,String wordDesc,String targetTypeCd,Attributes detail) {}

    @PostMapping("/standard/{resource:words|domains|terms|codes|aliases}/apply")
    @Transactional
    Object apply(Principal u,@PathVariable String resource,@RequestBody Map<String,Object> data){
        var result=(Map<?,?>)save(u,contract.form(resource,data));
        return ok(contract.row((Word)result.get("data")));
    }
    @Transactional
    Object save(Principal u,Form f){return saveItem(u,f,null,false,null);}
    Word saveLine(Principal u,Form f,Catalog overlay){
        return saveLine(u,f,overlay,null);
    }
    Word saveLine(Principal u,Form f,Catalog overlay,FlowGraph.Plan plan){
        Word line=(Word)((Map<?,?>)saveItem(u,f,overlay,true,plan)).get("data");
        if("TEMP".equals(line.statusCd())){
            db.serialize(line.stdDivCd());
            rules.validate(line);
            rules.checkPending(line);
            if(!line.applyType().equals("DELETE"))checkConflict(line);
        }
        return line;
    }
    private void checkConflict(Word item){
        Word match=rules.conflict(item);
        if(match==null)return;
        String key=switch(item.targetTypeCd()){
            case "DOMAIN","CODE"->"D0001";
            case "TERM"->"T0001";
            default->item.wordNm().equals(match.wordNm())?"W0001":"W0002";
        };
        throw new Invalid(400,key,rules.message(match));
    }
    Word saveDraft(Principal u,Form form,Catalog catalog){
        check("TEMP".equals(form.statusCd()),"임시저장 상태를 확인하세요.");
        return (Word)((Map<?,?>)saveItem(u,form,catalog,false,null)).get("data");
    }
    Catalog entryCatalog(String kind,String div,String state,Principal u){
        var catalog=new Catalog(kind.equals("WORD")?List.of():db.catalog(div));
        if(state.equals("TEMP")&&!kind.equals("WORD"))for(var r:db.drafts(u.getName()))
            if(div.equals(r.stdDivCd())&&"NEW".equals(r.applyType()))catalog.entries.put(r.wordId(),r);
        return catalog;
    }
    private Object saveItem(Principal u,Form f,Catalog overlay,boolean stage,FlowGraph.Plan plan){
        flow.require(u,"writer");
        String state=trim(f.statusCd),type=trim(f.applyType),div=trim(f.stdDivCd),flag=trim(f.classYn);
        check(Set.of("NEW","UPDATE","DELETE").contains(type)&&Set.of("TEMP","APPLIED").contains(state)
            &&flow.jdbc().queryForObject("SELECT EXISTS(SELECT 1 FROM tbst_division WHERE code=?)",Boolean.class,div)&&Set.of("Y","N").contains(flag),"신청 구분을 확인하세요.");
        flow.requireDivision(u,div);
        String kind=f.targetTypeCd==null?"WORD":f.targetTypeCd;
        String namespace=Catalog.namespace(kind);
        Attributes detail=f.detail==null?new Attributes():f.detail;
        if(kind.equals("DOMAIN")||kind.equals("CODE")) detail.infoType=detail.format(trim(f.wordNm));
        if(!kind.equals("WORD"))flag="N";
        Word draft=f.reqId==null?null:found(db.lock(f.reqId.toString()));
        if(draft!=null)flow.requireDivision(u,draft.stdDivCd());
        if(draft!=null)fresh(draft.statusCd().equals("TEMP") && draft.applicant().equals(u.getName())
            && kind.equals(draft.targetTypeCd()) && type.equals(draft.applyType()));
        String id=draft==null?UUID.randomUUID().toString():draft.reqId();
        String wordId=draft==null?UUID.randomUUID().toString():draft.wordId();
        String name=trim(f.wordNm),eng=trim(f.engNm),abbr=trim(f.engAbbrNm),desc=trim(f.wordDesc),base=null;
        Catalog prepared=overlay;
        if(kind.equals("CODE")&&type.equals("NEW")){
            eng="";
            if(detail.parts!=null&&!detail.parts.isEmpty()){
                if(prepared==null)prepared=entryCatalog(kind,div,state,u);
                abbr=prepared.parts(name,detail.parts).stream().map(Word::engAbbrNm).collect(java.util.stream.Collectors.joining("_"));
            }
        }
        Attributes prior=draft==null?null:draft.detail();
        if(!type.equals("NEW")){
            check(f.refWordId!=null && f.baseId!=null,"원본 단어를 선택하세요.");
            var original=found(db.current(f.refWordId.toString()));
            if(prior==null)prior=original.detail();
            base=original.reqId();
            fresh(base.equals(f.baseId.toString()) && (draft==null||base.equals(draft.baseId())));
            wordId=original.wordId();
            check(kind.equals(original.targetTypeCd()),"표준대상을 변경할 수 없습니다.");
            if(namespace.equals("DOMAIN"))check(abbr.equals(original.engAbbrNm()),"도메인 영문약어는 수정할 수 없습니다.");
            check(name.equals(original.wordNm())&&div.equals(original.stdDivCd()),"단어명과 표준구분은 변경할 수 없습니다.");
            if(type.equals("DELETE")){
                detail=original.detail();eng=original.engNm();abbr=original.engAbbrNm();desc=original.wordDesc();flag=original.classYn();
            }
        }
        if(!type.equals("DELETE")){
            contract.custom.validate(kind,detail,stage||state.equals("APPLIED"),prior);
            if(type.equals("NEW")&&Set.of("DOMAIN","CODE").contains(kind)&&detail.autoTerm){
                var term=new Attributes();
                term.custom=detail.autoTermCustom;
                contract.custom.validate("TERM",term,stage||state.equals("APPLIED"),null);
                detail.autoTermCustom=term.custom;
            }else detail.autoTermCustom=prior==null?new LinkedHashMap<>():prior.autoTermCustom;
        }
        List<String> errors=new ArrayList<>();
        if(kind.equals("WORD")&&!type.equals("DELETE")){
        if(name.isEmpty()||name.length()>100)errors.add("단어명은 1~100자로 입력하세요.");
        if(eng.isEmpty()||eng.length()>160)errors.add("영문명은 1~160자로 입력하세요.");
        if(abbr.isEmpty()||abbr.length()>32)errors.add("영문약어명을 확인하세요.");
        if(desc.isEmpty()||desc.length()>2000)errors.add("설명은 1~2,000자로 입력하세요.");
        if(state.equals("APPLIED")){
            if(desc.equals(name))errors.add("설명은 단어명과 다르게 입력하세요.");
        }
        }
        check(errors.isEmpty(),String.join("\n",errors));
        Word item=new Word(id,wordId,div,type,state,name,eng,abbr,flag,desc,u.getName(),null,null,null,null,base,kind,detail.json());
        boolean submit=state.equals("APPLIED");
        if(submit){
            if(draft!=null&&overlay==null)check(!flow.jdbc().queryForObject("SELECT EXISTS(SELECT 1 FROM mdm_sheet_item WHERE req_id=?::uuid)",Boolean.class,id),"신청서 작성에서 제출하세요.");
            db.serialize(div);
            rules.checkPending(item);
        }
        check(flow.jdbc().queryForObject("SELECT octet_length(?::jsonb::text)<=65535",Boolean.class,detail.json()),"상세 내용은 65,535바이트 이내로 입력하세요.");
        if(!type.equals("DELETE")){
            if(namespace.equals("DOMAIN")){
                if(!submit)db.serialize(div);
                flow.requireDomainGroup(div,kind,detail);
            }
            if(submit){
                rules.validate(item);
                checkConflict(item);
            }
            Catalog catalog=prepared!=null?prepared:entryCatalog(kind,div,state,u);
            if(kind.equals("TERM")&&detail.parts!=null){
                eng=detail.parts.stream().map(catalog.entries::get).filter(Objects::nonNull)
                    .filter(w->"WORD".equals(w.targetTypeCd())).map(Word::engNm)
                    .collect(java.util.stream.Collectors.joining(" "));
            }
            if(kind.equals("TERM")&&(submit||!trim(detail.domainId).isEmpty()&&catalog.entries.containsKey(detail.domainId)))detail.infoType=catalog.require(detail.domainId,"DOMAIN","CODE").detail().infoType;
            item=new Word(id,wordId,div,type,state,name,eng,abbr,flag,desc,u.getName(),null,null,null,null,base,kind,detail.json());
            if(submit || !kind.equals("TERM"))catalog.validate(item,submit || stage && kind.equals("CODE") && overlay==null);
            else check(!name.isBlank()&&name.length()<=100&&abbr.length()<=30&&eng.length()<=160&&desc.length()<=2000&&detail.parts!=null&&detail.usages!=null,"임시저장 항목을 확인하세요.");
            if(submit&&type.equals("UPDATE")){
                var old=found(db.current(wordId));
                check(!old.engNm().equals(eng)||!old.engAbbrNm().equals(abbr)||!old.classYn().equals(flag)||
                    !old.wordDesc().equals(desc)||!old.detail().json().equals(detail.json()),"변경된 항목이 없습니다.");
            }
        }
        fresh(db.save(item)==1);
        db.audit(id,u.getName(),state);
        if(submit){
            if(plan==null)flow.submit(item);
            else flow.submitPlan(item,plan);
        }
        return ok(db.lock(id));
    }

    record Decision(String action,String rejectReason,Integer stepNo){}
    @PostMapping("/approval/requests/{id}/process")
    @Transactional
    Object process(Principal u,@PathVariable UUID id,@RequestBody Decision decision){
        db.lock(id.toString());
        check(!flow.jdbc().queryForObject("SELECT EXISTS(SELECT 1 FROM mdm_sheet_item WHERE req_id=? AND sheet_id IS NOT NULL)",Boolean.class,id),"신청서에서 연관 항목을 확인한 후 처리하세요.");
        return processLine(u,id,decision);
    }
    Object processLine(Principal u,UUID id,Decision decision){
        String action=trim(decision.action);
        check(Set.of("APPROVE","REJECT","WITHDRAW").contains(action),"처리 유형을 확인하세요.");
        boolean withdraw=action.equals("WITHDRAW"), approve=action.equals("APPROVE");
        if(withdraw)flow.require(u,"writer");else flow.requireReviewer(u);
        Word w=db.lock(id.toString());
        if(w==null)throw new Invalid(404,"A0002","신청 건을 찾을 수 없습니다.");
        if(withdraw)flow.requireDivision(u,w.stdDivCd());
        fresh((w.statusCd().equals("APPLIED")||(!withdraw&&w.statusCd().equals("IN_REVIEW"))) && withdraw==w.applicant().equals(u.getName()));
        String reason=null;
        if(action.equals("REJECT")){
            reason=trim(decision.rejectReason);
            if(reason.isEmpty()||reason.length()>500)throw new Invalid(400,"A0001","반려 사유를 1~500자로 입력하세요.");
        }
        if(!withdraw&&!flow.vote(w,u.getName(),approve,reason,decision.stepNo)){
            db.audit(w.reqId(),u.getName(),"IN_REVIEW");
            return ok(db.lock(w.reqId()));
        }
        if(approve){
            db.serialize(w.stdDivCd());
            if(!w.applyType().equals("DELETE")){
                var catalog=new Catalog(db.catalog(w.stdDivCd()));
                if(Catalog.namespace(w.targetTypeCd()).equals("DOMAIN"))flow.requireDomainGroup(w.stdDivCd(),w.targetTypeCd(),w.detail());
                catalog.validate(w,true);
                rules.validate(w);
                check(rules.conflict(w)==null,"승인된 항목과 중복됩니다.");
            }
        }
        if(approve && w.baseId()!=null)fresh(db.retire(w.baseId())==1);
        String state=approve?(w.applyType().equals("DELETE")?"EXPIRED":"APPROVED"):withdraw?"WITHDRAWN":"REJECTED";
        fresh(db.decide(w.reqId(),state,u.getName(),reason)==1);
        db.audit(w.reqId(),u.getName(),state);
        flow.notify(w,w.applicant(),approve?(state.equals("EXPIRED")?"삭제 승인":"승인 완료"):withdraw?"신청 철회":"반려 · "+reason);
        if(!approve)for(String participant:flow.jdbc().queryForList("SELECT owner_id FROM tbst_review WHERE req_id=?::uuid AND decision IS NULL",String.class,w.reqId()))
            flow.notify(w,participant,withdraw?"신청 철회":"결재 종료 · 반려");
        if(approve&&w.applyType().equals("NEW")&&Set.of("CODE","DOMAIN").contains(w.targetTypeCd())&&w.detail().autoTerm){
            var catalog=new Catalog(db.catalog(w.stdDivCd()));
            var term=w.detail();
            String physical=catalog.parts(w.wordNm(),term.parts).stream().map(Word::engAbbrNm).collect(java.util.stream.Collectors.joining("_"));
            check(db.duplicate(w.stdDivCd(),w.wordNm(),physical,"","TERM","TERM")==null,"자동 등록할 용어가 중복됩니다.");
            var a=new Attributes();
            a.domainId=w.wordId();a.parts=term.parts;a.infoType=term.infoType;
            a.custom=term.autoTermCustom;
            a.personal=term.personal;a.mask=term.mask;a.visible=term.visible;a.encrypt=term.encrypt;
            var t=new Word(UUID.randomUUID().toString(),UUID.randomUUID().toString(),w.stdDivCd(),"NEW","APPLIED",w.wordNm(),"",physical,"N",w.wordDesc(),w.applicant(),null,null,null,null,null,"TERM",a.json());
            catalog.validate(t,true);
            fresh(db.save(t)==1);
            fresh(db.decide(t.reqId(),"APPROVED",u.getName(),null)==1);
            db.audit(t.reqId(),u.getName(),"APPROVED");
        }
        return ok(db.lock(w.reqId()));
    }

    record TableExport(List<String> headers,List<List<String>> rows){}
    @PostMapping("/export/table")
    ResponseEntity<byte[]> table(@RequestBody TableExport data)throws IOException{
        check(data.headers.size()<=32&&data.rows.size()<=10000,"내보내기는 32열, 1만 행까지 가능합니다.");
        try(var book=new XSSFWorkbook();var out=new ByteArrayOutputStream()){
            var sheet=book.createSheet("표준관리");
            if(!data.headers.isEmpty()&&"유효값".equals(data.headers.getFirst())){
                var text=book.createCellStyle();
                text.setDataFormat(book.createDataFormat().getFormat("@"));
                for(int i=0;i<data.headers.size();i++)sheet.setDefaultColumnStyle(i,text);
            }
            int n=0;
            for(var cells:java.util.stream.Stream.concat(java.util.stream.Stream.of(data.headers),data.rows.stream()).toList()){
                check(cells.size()==data.headers.size(),"열 개수를 확인하세요.");
                var row=sheet.createRow(n++);
                for(int i=0;i<cells.size();i++){
                    if(n==1)sheet.setColumnWidth(i,5800);
                    row.createCell(i).setCellValue(cells.get(i));
                }
            }
            sheet.createFreezePane(0,1);book.write(out);
            return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).body(out.toByteArray());
        }
    }

    @GetMapping("/export/{view}")
    ResponseEntity<byte[]> export(Principal u,@PathVariable String view,@RequestParam(defaultValue="") String stdDivCd,
        @RequestParam(defaultValue="") String searchField,@RequestParam(defaultValue="") String conditions,
        @RequestParam(defaultValue="") String keyword,@RequestParam(defaultValue="") String initial,@RequestParam(defaultValue="") String statusCd,@RequestParam(defaultValue="") String targetTypeCd,@RequestParam(defaultValue="") String groupFilter,@RequestParam(defaultValue="") String category) throws IOException {
        check(Set.of("words","requests","pending").contains(view),"내보내기 대상을 확인하세요.");
        if(view.equals("pending"))flow.requireReviewer(u);
        var search=CatalogSearch.parse(view,targetTypeCd,keyword,searchField,conditions,fields());
        var data=db.list(view,u.getName(),"",stdDivCd,statusCd,targetTypeCd,groupFilter,category,initial,search,10001,0);
        check(data.size()<=10000,"검색 조건을 좁혀 1만 건 이하로 내려받으세요.");
        try(var book=new XSSFWorkbook();var out=new ByteArrayOutputStream()){
            var sheet=book.createSheet("표준관리");
            int i=0;
            var header=sheet.createRow(0);
            String nameHeader=switch(targetTypeCd){
                case "TERM" -> "용어명";
                case "WORD" -> "단어명";
                case "DOMAIN" -> "도메인명";
                case "CODE" -> view.equals("words")?"도메인명":"항목명";
                case "FORBIDDEN" -> "금칙어명";
                case "SYNONYM" -> "이음동의어명";
                default -> "항목명";
            };
            for(String title:List.of("표준구분","표준대상",nameHeader,"영문명","영문약어명","분류어 여부","설명","상태","신청일시")){
                sheet.setColumnWidth(i,5500);header.createCell(i++).setCellValue(title);
            }
            var fields=new LinkedHashMap<String,List<CustomFields.Field>>();
            for(String kind:CustomFields.FIELD_TARGETS)if(targetTypeCd.isBlank()||kind.equals(targetTypeCd)){
                fields.put(kind,contract.custom.active(kind));
                for(var field:fields.get(kind)){
                    sheet.setColumnWidth(i,5500);
                    header.createCell(i++).setCellValue((targetTypeCd.isBlank()?kind+" · ":"")+field.head());
                }
            }
            int n=0;
            var staged=data.stream().anyMatch(w->"TEMP".equals(w.statusCd()))?db.stagedIds(u.getName()):Set.<String>of();
            for(var w:data){
                var row=sheet.createRow(++n);i=0;
                for(var value:List.of(w.stdDivCd(),w.targetTypeCd(),w.wordNm(),w.engNm(),w.engAbbrNm(),w.classYn(),w.wordDesc(),staged.contains(w.reqId())?"STAGED":w.statusCd(),w.applyDtm().toString()))
                    row.createCell(i++).setCellValue(value);
                var values=w.detail().custom;
                for(var group:fields.values())for(var field:group)
                    row.createCell(i++).setCellValue(values.getOrDefault(field.id(),""));
            }
            book.write(out);
            return ResponseEntity.ok().header("Content-Disposition","attachment; filename=words.xlsx")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).body(out.toByteArray());
        }
    }
}
