package kr.aod.mdm;

import java.util.*;
import java.security.Principal;
import org.springframework.web.bind.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import static kr.aod.mdm.WordApi.*;

@RestController
@RequestMapping("/api/v1/sheets")
class SheetApi {
    private final tools.jackson.databind.json.JsonMapper json;
    private final WordMapper db;
    private final Workflow flow;
    private final SheetRouting routing;
    private final StandardContract contract;
    private final WordApi api;
    private final JdbcTemplate sql;
    SheetApi(SheetRouting routing,WordMapper db,Workflow flow,StandardContract contract,WordApi api,JdbcTemplate sql,tools.jackson.databind.json.JsonMapper json){
        this.routing=routing;this.json=json;
        this.db=db;this.flow=flow;this.contract=contract;this.api=api;this.sql=sql;
    }
    record Submit(String title,String note,List<UUID> ids,UUID draft,UUID revision,String requestType,UUID lineId){}
    record Process(List<UUID> ids,String action,String reason,Map<String,Integer> steps,Map<String,String> reasons){}
    static boolean pending(Word w){return Set.of("APPLIED","IN_REVIEW").contains(w.statusCd());}
    static Set<String> refs(Word w){
        return w.applyType().equals("DELETE")?Set.of():w.detail().references(w.targetTypeCd());
    }
    // Prerequisites point from a dependent request to the request that must be approved first.
    Map<String,Set<String>> links(List<Word> rows){return links(rows,new HashMap<>());}
    private Map<String,Set<String>> links(List<Word> rows,Map<String,Word> originals){
        var result=new LinkedHashMap<String,Set<String>>();
        var byWord=new HashMap<String,List<Word>>();
        for(var w:rows){
            byWord.computeIfAbsent(w.wordId(),k->new ArrayList<>()).add(w);
            result.put(w.reqId(),new LinkedHashSet<>());
        }
        for(var w:rows){
            for(var ref:refs(w))for(var parent:byWord.getOrDefault(ref,List.of()))
                if(!parent.applyType().equals("DELETE"))result.get(w.reqId()).add(parent.reqId());
            if(w.baseId()!=null){
                var before=originals.computeIfAbsent(w.baseId(),db::revision);
                if(before!=null)for(var old:refs(before))for(var drop:byWord.getOrDefault(old,List.of()))
                    if(drop.applyType().equals("DELETE"))result.get(drop.reqId()).add(w.reqId());
            }
        }
        return result;
    }
    List<Map<String,Object>> lines(List<Word> rows,String login){
        var data=contract.page(rows,false,login);
        var byRequest=new HashMap<String,Map<String,Object>>();
        for(int i=0;i<rows.size();i++)byRequest.put(rows.get(i).reqId(),data.get(i));
        if(!rows.isEmpty())sql.query("""
            SELECT w.req_id::text, (mdm_allowed(?,'STANDARD_CORRECT',w.std_div_cd) AND w.apply_type<>'DELETE'
              AND EXISTS(SELECT FROM tbst_turn t WHERE t.req_id=w.req_id AND t.owner_id=? AND t.final_step)) AS allowed,
              CASE WHEN a.req_id IS NOT NULL THEN json_build_object('actor',a.actor,'reason',a.reason,'at',a.corrected_at,
                'before',a.before_data,'after',a.after_data)::text END AS correction
            FROM tbed_word_request w LEFT JOIN mdm_review_correction a ON a.req_id=w.req_id
            WHERE w.req_id=ANY(string_to_array(?,',')::uuid[])
            """,rs->{
                var line=byRequest.get(rs.getString(1));
                if(rs.getBoolean(2))line.put("canCorrect",true);
                if(rs.getString(3)!=null)line.put("correction",json.readTree(rs.getString(3)));
            },login,login,String.join(",",byRequest.keySet()));
        var originals=new HashMap<String,Word>();
        var deps=links(rows,originals);
        var names=new HashMap<String,String>();
        for(var w:rows)names.put(w.wordId(),w.wordNm());
        var wanted=new HashSet<String>();
        for(var w:rows)if(!"TEMP".equals(w.statusCd())){
            wanted.addAll(w.detail().references(w.targetTypeCd()));
            Word original=originals.get(w.baseId());
            if(original!=null)wanted.addAll(refs(original));
        }
        wanted.removeAll(names.keySet());
        wanted.removeIf(id->id==null||!id.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"));
        if(!wanted.isEmpty())sql.query("""
            SELECT DISTINCT ON (word_id) word_id::text AS ref_id,word_nm FROM tbed_word_request
            WHERE word_id=ANY(string_to_array(?,',')::uuid[]) AND status_cd IN ('APPROVED','EXPIRED')
            ORDER BY word_id,processed_dtm DESC
            """,rs->{names.put(rs.getString("ref_id"),rs.getString("word_nm"));},String.join(",",wanted));
        for(int i=0;i<rows.size();i++){
            Word w=rows.get(i);
            var line=data.get(i);
            line.put("needs",deps.get(w.reqId()));
            if("REJECTED".equals(w.statusCd())&&w.applicant().equals(login)){
                var copies=sql.queryForList("SELECT req_id::text FROM mdm_sheet_item WHERE origin=?::uuid",String.class,w.reqId());
                if(!copies.isEmpty()){
                    var draft=db.revision(copies.getFirst());
                    if(draft!=null&&draft.applicant().equals(login)&&"TEMP".equals(draft.statusCd()))line.put("retryDraft",contract.row(draft));
                    else line.put("retried",true);
                }
            }
            if("TEMP".equals(w.statusCd()))continue;
            var labels=referenceLabels(w,names);
            line.put("referenceNames",labels);
            if(!"UPDATE".equals(w.applyType()))continue;
            // Compare the submitted revision with its immutable base, even after approval.
            Word base=originals.get(w.baseId());
            if(base==null||!base.wordId().equals(w.wordId()))continue;
            var before=contract.fields(base);
            var after=contract.fields(w);
            var changes=new ArrayList<Map<String,Object>>();
            var keys=new TreeSet<>(before.keySet());
            keys.addAll(after.keySet());
            for(String key:keys){
                if(Objects.equals(before.get(key),after.get(key)))continue;
                var change=new LinkedHashMap<String,Object>();
                change.put("field",key);
                change.put("before",before.get(key));
                change.put("after",after.get(key));
                changes.add(change);
            }
            for(String id:refs(base))if(names.containsKey(id))labels.put(id,names.get(id));
            line.put("changes",changes);
        }
        return data;
    }
    record SheetDraft(UUID draft,UUID revision,String title,String note,List<UUID> ids,UUID active,String filter,String requestType,UUID lineId){}
    record DeleteDraft(UUID revision){}
    private void requireDraft(boolean valid){
        if(!valid)throw new Invalid(409,"SHEET_DRAFT","초안이 변경되었거나 삭제되었습니다. 신청 현황을 새로고침하세요.");
    }
    private Map<String,Object> draftHeader(Principal u,UUID draft){
        var rows=sql.queryForList("""
            SELECT draft,revision,title,note,created,active,filter_cd AS filter,cardinality(ids) AS total,"requestType","lineId"
            FROM mdm_sheet_draft WHERE draft=? AND applicant=?
            """,draft,u.getName());
        if(rows.isEmpty())throw new Invalid(404,"SHEET_DRAFT","임시저장한 신청서를 찾을 수 없습니다.");
        return rows.getFirst();
    }
    @GetMapping("/forms/{draft}")
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    Object readForm(Principal u,@PathVariable UUID draft){
        flow.require(u,"writer");
        var header=draftHeader(u,draft);
        requireDraftScope(u,draft,false);
        var ids=sql.queryForList("SELECT unnest(ids)::text FROM mdm_sheet_draft WHERE draft=? AND applicant=?",String.class,draft,u.getName());
        var selected=new HashSet<>(ids);
        var items=db.drafts(u.getName()).stream().filter(w->selected.contains(w.reqId())).toList();
        return ok(Map.of("header",header,"rows",lines(items,u.getName()),"steps",List.of(),"unavailable",ids.size()-items.size()));
    }
    @PostMapping("/forms")
    @Transactional
    Object saveForm(Principal u,@RequestBody SheetDraft in){
        flow.require(u,"writer");
        check(in.ids!=null&&in.ids.size()<=500&&in.ids.stream().noneMatch(Objects::isNull)&&new HashSet<>(in.ids).size()==in.ids.size(),"저장할 항목을 확인하세요.");
        String title=Objects.toString(in.title,""),note=Objects.toString(in.note,""),filter=trim(in.filter);
        check(title.length()<=120&&note.length()<=2000&&filter.length()<=20,"신청서 제목과 내용을 확인하세요.");
        if(!filter.isEmpty())Catalog.namespace(filter);
        UUID draft=in.draft==null?UUID.randomUUID():in.draft,revision=UUID.randomUUID();
        String ids=in.ids.stream().map(UUID::toString).collect(java.util.stream.Collectors.joining(","));
        if(!ids.isEmpty()&&sql.queryForObject("SELECT EXISTS(SELECT FROM tbed_word_request WHERE req_id=ANY(string_to_array(?,',')::uuid[]) AND NOT mdm_allowed(?,'STANDARD_REQUEST',std_div_cd))",Boolean.class,ids,u.getName()))
            throw new Invalid(403,"AUTH0002","신청 권한이 없는 표준구분이 포함되어 있습니다.");
        if(in.draft!=null)requireDraftScope(u,in.draft,false);
        if(in.draft==null){
            check(in.revision==null,"신청서 버전을 확인하세요.");
            sql.update("""
                INSERT INTO mdm_sheet_draft(draft,applicant,revision,title,note,ids,active,filter_cd)
                VALUES(?,?,?,?,?,string_to_array(?,',')::uuid[],?,?)
                """,draft,u.getName(),revision,title,note,ids,in.active,filter);
        }else requireDraft(sql.update("""
            UPDATE mdm_sheet_draft SET revision=?,title=?,note=?,ids=string_to_array(?,',')::uuid[],active=?,filter_cd=?
            WHERE draft=? AND applicant=? AND revision=?
            """,revision,title,note,ids,in.active,filter,draft,u.getName(),in.revision)==1);
        var available=sql.queryForList("""
            SELECT req_id FROM tbed_word_request WHERE applicant=? AND status_cd='TEMP'
            AND req_id=ANY(string_to_array(?,',')::uuid[]) ORDER BY req_id FOR UPDATE
            """,UUID.class,u.getName(),ids);
        check(available.size()==in.ids.size(),"다른 신청서에 제출된 항목이 있습니다. 작업 목록을 다시 조회하세요.");
        sql.update("""
            UPDATE mdm_sheet_draft SET "requestType"=?,"lineId"=? WHERE draft=? AND applicant=?
            """,SheetRouting.typeCode(in.requestType),in.lineId,draft,u.getName());
        return ok(draftHeader(u,draft));
    }
    @PostMapping("/forms/{draft}/delete")
    @Transactional
    Object deleteForm(Principal u,@PathVariable UUID draft,@RequestBody DeleteDraft input){
        requireDraftScope(u,draft,false);
        flow.require(u,"writer");
        requireDraft(sql.update("DELETE FROM mdm_sheet_draft WHERE draft=? AND applicant=? AND revision=?",draft,u.getName(),input.revision)==1);
        return ok(true);
    }
    private static final String FORM_SCOPE=" NOT EXISTS(SELECT FROM tbed_word_request r WHERE r.req_id=ANY(d.ids) AND NOT mdm_allowed(d.applicant,'STANDARD_REQUEST',r.std_div_cd)) ";
    private static final String RETRY_SCOPE=" NOT EXISTS(SELECT FROM jsonb_array_elements(r.payload::jsonb->'items') x JOIN tbed_word_request w ON w.req_id=(x->>'origin')::uuid WHERE NOT mdm_allowed(r.owner_id,'STANDARD_REQUEST',w.std_div_cd)) ";
    private void requireDraftScope(Principal u,Object id,boolean retry){
        String query=retry?"SELECT FROM mdm_retry_draft r WHERE owner_id=? AND id=? AND NOT "+RETRY_SCOPE:
            "SELECT FROM mdm_sheet_draft d WHERE applicant=? AND draft=? AND NOT "+FORM_SCOPE;
        if(!sql.queryForList(query,u.getName(),id).isEmpty())throw new Invalid(403,"AUTH0002","초안에 신청 권한이 없는 항목이 포함되어 있습니다.");
    }
    record Discard(java.time.Instant applyDtm){}
    @PostMapping("/drafts/{id}/delete")
    @Transactional
    Object discard(Principal u,@PathVariable UUID id,@RequestBody Discard input){
        flow.require(u,"writer");
        fresh(input.applyDtm!=null);
        return discardItems(u,Map.of(id,input.applyDtm),false);
    }
    @GetMapping("/queue")
    Object queue(Principal u){
        flow.require(u,"writer");
        return ok(sql.queryForList("""
            SELECT w.req_id::text AS "reqId",w.std_div_cd AS "stdDivCd",w.target_cd AS "targetTypeCd",
                   w.word_nm AS "wordNm",w.eng_abbr_nm AS "engAbbrNm",w.apply_type AS "applyType",
                   CASE WHEN w.target_cd='DOMAIN' THEN w.detail->>'infoType' END AS "infoType",
                   to_char(w.apply_dtm AT TIME ZONE 'UTC','YYYY-MM-DD"T"HH24:MI:SS.US"Z"') AS "applyDtm"
            FROM mdm_sheet_item i JOIN tbed_word_request w USING(req_id)
            WHERE i.sheet_id IS NULL AND w.status_cd='TEMP' AND w.applicant=? AND mdm_allowed(?,'STANDARD_REQUEST',w.std_div_cd)
            ORDER BY w.apply_dtm DESC,w.req_id
            """,u.getName(),u.getName()));
    }
    @PostMapping("/queue/delete")
    @Transactional
    Object discardQueue(Principal u,@RequestBody Map<UUID,java.time.Instant> items){
        flow.require(u,"writer");
        check(items!=null&&!items.isEmpty()&&items.size()<=500,"신청대기 항목을 1~500건 선택하세요.");
        return discardItems(u,items,true);
    }
    private Object discardItems(Principal u,Map<UUID,java.time.Instant> items,boolean staged){
        String owner=u.getName();
        var removed=new HashSet<String>();
        for(var id:new TreeSet<>(items.keySet())){
        var w=found(db.lock(id.toString()));
        flow.requireDivision(u,w.stdDivCd());
        fresh(owner.equals(w.applicant()) && "TEMP".equals(w.statusCd()) && w.applyDtm().equals(items.get(id)));
        if(staged)fresh(sql.queryForObject("SELECT EXISTS(SELECT FROM mdm_sheet_item WHERE req_id=? AND sheet_id IS NULL)",Boolean.class,id));
        if(w.applyType().equals("NEW"))removed.add(w.wordId());
        }
        if(!removed.isEmpty())for(var other:db.drafts(owner))
            if(!items.containsKey(UUID.fromString(other.reqId()))&&!Collections.disjoint(refs(other),removed))
                throw new Invalid(400,"DRAFT_REF",other.wordNm()+"에서 참조하고 있습니다. 해당 항목의 연결을 먼저 해제하세요.");
        for(var id:items.keySet())discardOne(owner,id);
        return ok(true);
    }
    private void discardOne(String owner,UUID id){
        sql.update("""
            UPDATE mdm_sheet_draft SET ids=array_remove(ids,?), active=CASE WHEN active=? THEN NULL ELSE active END,
            revision=gen_random_uuid() WHERE applicant=? AND ?=ANY(ids)
            """,id,id,owner,id);
        // A saved retry has its own edits. Detach just its link to the copy.
        for(var row:sql.queryForList("SELECT id,payload FROM mdm_retry_draft WHERE owner_id=? AND strpos(payload,?)>0 FOR UPDATE",owner,id.toString())){
            var previous=json.readValue((String)row.get("payload"),RetryDraft.class);
            if(previous.items.stream().noneMatch(i->id.equals(i.draftId)))continue;
            var items=previous.items.stream().map(i->!id.equals(i.draftId)?i:new DraftItem(i.origin,null,null,i.wordNm,i.engNm,i.engAbbrNm,i.classYn,i.wordDesc,i.detail)).toList();
            var updated=new RetryDraft(previous.sheet,previous.title,previous.note,items,previous.active,UUID.randomUUID(),previous.requestType,previous.lineId);
            sql.update("UPDATE mdm_retry_draft SET payload=?,revision=? WHERE id=? AND owner_id=?",json.writeValueAsString(updated),updated.revision,row.get("id"),owner);
        }
        sql.update("DELETE FROM mdm_sheet_item WHERE req_id=? AND sheet_id IS NULL",id);
        fresh(sql.update("""
            UPDATE "TBED_REQUEST" SET "DSCRD_YN"=true WHERE "REQ_ID"=? AND "APLCNT_ID"=? AND "STATUS_CD"='TEMP'
            """,id,owner)==1);
        db.audit(id.toString(),owner,"DISCARDED");
    }
    @GetMapping("/drafts")
    Object drafts(Principal u){
        flow.require(u,"writer");
        var rows=db.drafts(u.getName());
        var staged=sql.queryForList("SELECT i.req_id::text FROM mdm_sheet_item i JOIN tbed_word_request w USING(req_id) WHERE w.applicant=? AND i.sheet_id IS NULL AND w.status_cd='TEMP'",String.class,u.getName());
        return ok(Map.of("rows",lines(rows,u.getName()),"selected",staged));
    }
    @PostMapping("/add/{resource}")
    @Transactional
    Object add(Principal u,@PathVariable String resource,@RequestBody Map<String,Object> body){
        flow.require(u,"writer");
        body.put("statusCd","TEMP");
        var f=contract.form(resource,body);
        check("TEMP".equals(f.statusCd()),"작업 상태를 확인하세요.");
        var w=api.saveLine(u,f,null);
        sql.update("INSERT INTO mdm_sheet_item(req_id) VALUES(?::uuid) ON CONFLICT DO NOTHING",w.reqId());
        return ok(contract.row(w));
    }
    record InfoType(String dataType,Integer length,Integer scale){}
    record DomainTypes(Map<String,Object> domain,List<InfoType> additional,boolean stage){}
    @PostMapping("/domain-types")
    @Transactional
    Object domainTypes(Principal u,@RequestBody DomainTypes input){
        flow.require(u,"writer");
        check(input.domain!=null && input.additional!=null && !input.additional.isEmpty() && input.additional.size()<500,
            "인포타입을 2~500개 입력하세요.");
        input.domain.put("statusCd","TEMP");
        var f=contract.form("domains",input.domain);
        check("NEW".equals(f.applyType())&&f.reqId()==null&&f.refWordId()==null&&f.baseId()==null&&f.detail()!=null,
            "신규 도메인에서만 여러 인포타입을 추가할 수 있습니다.");
        String div=trim(f.stdDivCd()), name=trim(f.wordNm()), group=f.detail().groupNm;
        flow.requireDivision(u,div);
        db.serialize(div);
        check(flow.isGroupDomain(div,group),"그룹도메인에서만 여러 인포타입을 추가할 수 있습니다.");
        var catalog=api.entryCatalog("DOMAIN",div,"TEMP",u);
        var seen=new HashSet<String>();
        for(var w:catalog.entries.values()){
            if("DOMAIN".equals(w.targetTypeCd()) && name.equals(w.wordNm()) && group.equals(w.detail().groupNm))
                seen.add(w.detail().format(name));
        }
        var items=new ArrayList<Map<String,Object>>();
        for(int i=0;i<=input.additional.size();i++){
            var d=Attributes.parse(f.detail().json());
            try{
                if(i>0){
                    var t=input.additional.get(i-1);
                    check(t!=null && t.dataType!=null && t.length!=null && t.scale!=null,"데이터타입과 길이를 확인하세요.");
                    d.dataType=t.dataType;
                    d.length=t.length;
                    d.scale=t.scale;
                    d.autoTerm=false;
                }
                check(d.dataType!=null,"데이터타입을 선택하세요.");
                check(seen.add(d.format(name)),"이미 등록했거나 입력한 인포타입입니다. "+d.format(name));
                var line=new Form(null,null,null,div,"NEW","TEMP",name,f.engNm(),f.engAbbrNm(),"N",f.wordDesc(),"DOMAIN",d);
                Word w=input.stage ? api.saveLine(u,line,catalog) : api.saveDraft(u,line,catalog);
                if(input.stage)sql.update("INSERT INTO mdm_sheet_item(req_id) VALUES(?::uuid)",w.reqId());
                items.add(contract.row(w));
            }catch(Invalid e){
                throw new Invalid(e.p.code(),e.p.key(),(i+1)+"번째 인포타입 · "+e.p.message());
            }
        }
        return ok(Map.of("items",items));
    }
    @PostMapping("/stage-deletions/{resource:words|terms|domains|codes|mixed}")
    @Transactional
    Object stageDeletions(Principal u,@PathVariable String resource,@RequestBody List<UUID> ids){
        flow.require(u,"writer");
        var requested=selected(ids);
        var originals=db.submittedRevisions(String.join(",",requested));
        fresh(originals.size()==requested.size());
        for(var w:originals){
            flow.requireDivision(u,w.stdDivCd());
            if(!"mixed".equals(resource))StandardContract.kind(resource,w.targetTypeCd());
            else Catalog.namespace(w.targetTypeCd());
            fresh("APPROVED".equals(w.statusCd()));
        }
        serialize(originals);
        var queued=new HashSet<>(sql.queryForList("""
            SELECT w.word_id::text FROM mdm_sheet_item i JOIN tbed_word_request w USING(req_id)
            WHERE w.applicant=? AND i.sheet_id IS NULL AND w.status_cd='TEMP'
            """,String.class,u.getName()));
        // Rebuild each deletion from its approved revision. Cross-item references
        // are validated at submission, when the complete sheet is available.
        for(var w:originals){
            check(queued.add(w.wordId()),w.wordNm()+" 항목이 이미 신청대기에 있습니다. 중복 항목을 제외하세요.");
            var form=new Form(null,UUID.fromString(w.wordId()),UUID.fromString(w.reqId()),
                w.stdDivCd(),"DELETE","TEMP",w.wordNm(),w.engNm(),w.engAbbrNm(),w.classYn(),w.wordDesc(),w.targetTypeCd(),w.detail());
            try{
                var saved=api.saveLine(u,form,null);
                sql.update("INSERT INTO mdm_sheet_item(req_id) VALUES(?::uuid)",saved.reqId());
            }catch(Invalid e){
                throw new Invalid(e.p.code(),e.p.key(),w.wordNm()+" · "+e.p.message());
            }
        }
        return ok(Map.of("count",originals.size()));
    }
    @PostMapping("/retry/{id}")
    @Transactional
    Object retry(Principal u,@PathVariable UUID id){
        flow.require(u,"writer");
        Word w=found(db.lock(id.toString()));
        flow.requireDivision(u,w.stdDivCd());
        fresh(w.applicant().equals(u.getName())&&Set.of("REJECTED","WITHDRAWN").contains(w.statusCd()));
        return ok(contract.row(copyForRetry(w)));
    }
    private Word copyForRetry(Word w){
        var id=UUID.fromString(w.reqId());
        var existing=sql.queryForList("SELECT req_id::text FROM mdm_sheet_item WHERE origin=?",String.class,id);
        if(!existing.isEmpty()){
            var copy=found(db.lock(existing.getFirst()));
            fresh(copy.applicant().equals(w.applicant())&&copy.wordId().equals(w.wordId()));
            check(copy.statusCd().equals("TEMP"),"이미 재신청한 항목입니다. 최신 신청서를 확인하세요.");
            return copy;
        }
        String key=UUID.randomUUID().toString();
        var draft=new Word(key,w.wordId(),w.stdDivCd(),w.applyType(),"TEMP",w.wordNm(),w.engNm(),w.engAbbrNm(),w.classYn(),w.wordDesc(),w.applicant(),null,null,null,null,w.baseId(),w.targetTypeCd(),w.attrs());
        fresh(db.save(draft)==1);
        db.audit(key,w.applicant(),"TEMP");
        sql.update("INSERT INTO mdm_sheet_item(req_id,origin) VALUES(?::uuid,?)",key,id);
        return db.revision(key);
    }

    record DraftItem(UUID origin,UUID draftId,java.time.Instant draftTime,String wordNm,String engNm,
                     String engAbbrNm,String classYn,String wordDesc,Map<String,Object> detail){}
    record RetryDraft(Long sheet,String title,String note,List<DraftItem> items,UUID active,UUID revision,String requestType,UUID lineId){}
    private String retryKey(Long sheet,UUID origin){
        return sheet==null?"R:"+origin:"S:"+sheet;
    }
    private Map<String,Object> draftFor(String key,String login){
        var saved=sql.queryForList("SELECT payload,saved_at FROM mdm_retry_draft WHERE id=? AND owner_id=?",key,login);
        if(saved.isEmpty())return Map.of();
        var row=saved.getFirst();
        return Map.of("data",json.readValue((String)row.get("payload"),RetryDraft.class),"savedAt",row.get("saved_at"));
    }
    private void lockRetry(Principal u,Long sheet,UUID origin,UUID version){
        if(sheet!=null)check(!sql.queryForList("SELECT id FROM mdm_sheet WHERE id=? AND applicant=? FOR UPDATE",Long.class,sheet,u.getName()).isEmpty(),"원 신청서를 확인하세요.");
        else fresh(found(db.lock(origin.toString())).applicant().equals(u.getName()));
        var current=sql.queryForList("SELECT revision FROM mdm_retry_draft WHERE id=? AND owner_id=?",UUID.class,retryKey(sheet,origin),u.getName());
        if(!Objects.equals(version,current.isEmpty()?null:current.getFirst()))
            throw new Invalid(409,"DRAFT_VERSION","다른 화면에서 재신청 초안이 변경되었습니다. 신청 현황을 새로고침한 뒤 다시 열어 주세요.");
    }
    // A combined retry may span several branches, but every item must descend
    // from the selected sheet. Follow submitted item links, never word IDs alone.
    private void checkRetryScope(Principal u,Long sheet,Set<String> ids){
        var valid=sql.queryForObject("""
            WITH RECURSIVE lineage(item,id,word_id,applicant) AS (
                SELECT req_id,req_id,word_id,applicant FROM tbed_word_request
                WHERE req_id=ANY(string_to_array(?,',')::uuid[]) AND applicant=?
                UNION
                SELECT l.item,w.req_id,w.word_id,w.applicant FROM lineage l
                JOIN mdm_sheet_item i ON i.req_id=l.id AND i.sheet_id IS NOT NULL
                JOIN tbed_word_request w ON w.req_id=i.origin
                WHERE w.word_id=l.word_id AND w.applicant=l.applicant
            )
            SELECT count(DISTINCT l.item) FILTER(WHERE i.sheet_id IS NOT DISTINCT FROM ?::bigint
                     AND (i.sheet_id IS NOT NULL OR l.id=l.item))=?
                AND (count(DISTINCT i.sheet_id) FILTER(WHERE l.item=l.id)=1
                     OR count(DISTINCT coalesce(i.sheet_id::text,l.id::text)) FILTER(WHERE i.origin IS NULL)=1)
            FROM lineage l LEFT JOIN mdm_sheet_item i ON i.req_id=l.id
            """,Boolean.class,String.join(",",ids),u.getName(),sheet,ids.size());
        check(Boolean.TRUE.equals(valid),"선택한 원 신청서에서 반려된 항목만 함께 재신청할 수 있습니다.");
    }
    private Word rejected(Principal u,UUID origin){
        Word original=found(db.lock(origin.toString()));
        fresh(original.applicant().equals(u.getName())&&original.statusCd().equals("REJECTED"));
        flow.requireDivision(u,original.stdDivCd());
        return original;
    }
    @PostMapping("/retry-draft/{key}/delete")
    @Transactional
    Object deleteRetryDraft(Principal u,@PathVariable String key,@RequestBody DeleteDraft input){
        flow.require(u,"writer");
        requireDraftScope(u,key,true);
        requireDraft(sql.update("DELETE FROM mdm_retry_draft WHERE id=? AND owner_id=? AND revision=?",
            key,u.getName(),input.revision)==1);
        return ok(true);
    }
    @PostMapping("/retry-draft")
    @Transactional
    Object saveRetryDraft(Principal u,@RequestBody RetryDraft in){
        flow.require(u,"writer");
        check(in.items!=null&&!in.items.isEmpty()&&in.items.size()<=500&&in.items.stream().noneMatch(Objects::isNull),"반려 항목을 1~500건 선택하세요.");
        check(in.sheet!=null||in.items.size()==1,"같은 신청서의 항목만 선택하세요.");
        check(in.title!=null&&in.title.length()<=120&&in.note!=null&&in.note.length()<=2000,"신청서 제목과 내용을 확인하세요.");
        var ids=selected(in.items.stream().map(DraftItem::origin).toList());
        check(in.active!=null&&ids.contains(in.active.toString()),"수정 중인 항목을 확인하세요.");
        UUID first=in.items.getFirst().origin;
        lockRetry(u,in.sheet,first,in.revision);
        checkRetryScope(u,in.sheet,ids);
        for(var item:in.items.stream().sorted(Comparator.comparing(i->i.origin.toString())).toList()){
            rejected(u,item.origin);
            check(item.detail!=null&&item.wordNm!=null&&item.engNm!=null&&item.engAbbrNm!=null&&item.wordDesc!=null,"임시저장 항목을 확인하세요.");
            var copies=sql.queryForList("SELECT req_id FROM mdm_sheet_item WHERE origin=?",UUID.class,item.origin);
            fresh(Objects.equals(item.draftId,copies.isEmpty()?null:copies.getFirst()));
            if(item.draftId!=null){
                Word prior=found(db.lock(item.draftId.toString()));
                fresh("TEMP".equals(prior.statusCd())&&prior.applicant().equals(u.getName())&&prior.applyDtm().equals(item.draftTime));
            }
        }
        String key=retryKey(in.sheet,first);
        var draft=new RetryDraft(in.sheet,in.title,in.note,in.items,in.active,UUID.randomUUID(),in.requestType,in.lineId);
        String payload=json.writeValueAsString(draft);
        if(in.revision==null)sql.update("INSERT INTO mdm_retry_draft(id,owner_id,revision,payload) VALUES(?,?,?,?)",key,u.getName(),draft.revision,payload);
        else fresh(sql.update("UPDATE mdm_retry_draft SET payload=?,revision=? WHERE id=? AND owner_id=? AND revision=?",payload,draft.revision,key,u.getName(),in.revision)==1);
        return ok(draftFor(key,u.getName()));
    }
    record Correction(UUID origin,UUID draftId,java.time.Instant draftTime,String wordNm,String engNm,
                      String engAbbrNm,String classYn,String wordDesc,Attributes detail){}
    record Resubmit(Long sheet,String title,String note,List<Correction> items,UUID revision,String requestType,UUID lineId){}
    @PostMapping("/resubmit")
    @Transactional
    Object resubmit(Principal u,@RequestBody Resubmit in){
        flow.require(u,"writer");
        check(in.items!=null&&!in.items.isEmpty()&&in.items.size()<=500,"반려 항목을 1~500건 선택하세요.");
        check(in.sheet!=null||in.items.size()==1,"같은 신청서의 항목만 선택하세요.");
        var edits=new TreeMap<String,Correction>();
        for(var c:in.items){
            check(c!=null&&c.origin!=null,"원본 항목을 확인하세요.");
            check(edits.put(c.origin.toString(),c)==null,"같은 항목을 두 번 선택할 수 없습니다.");
        }
        var rows=new ArrayList<Word>();
        var first=edits.firstEntry().getValue().origin;
        lockRetry(u,in.sheet,first,in.revision);
        checkRetryScope(u,in.sheet,edits.keySet());
        for(var c:edits.values()){
            Word original=rejected(u,c.origin);
            var prior=sql.queryForList("SELECT req_id FROM mdm_sheet_item WHERE origin=?",UUID.class,c.origin);
            fresh(Objects.equals(c.draftId,prior.isEmpty()?null:prior.getFirst()));
            Word w=copyForRetry(original);
            if(c.draftId!=null)fresh(w.applyDtm().equals(c.draftTime));
            if(w.applyType().equals("DELETE")){rows.add(w);continue;}
            var d=c.detail;
            check(d!=null&&d.parts!=null&&d.sources!=null&&d.classifiers!=null&&d.values!=null,"상세 속성을 확인하세요.");
            rows.add(new Word(w.reqId(),w.wordId(),w.stdDivCd(),w.applyType(),"TEMP",
                trim(c.wordNm),trim(c.engNm),trim(c.engAbbrNm),trim(c.classYn),trim(c.wordDesc),
                w.applicant(),null,null,null,null,w.baseId(),w.targetTypeCd(),d.json()));
        }
        Object result=submitRows(u,rows,in.title,in.note,in.requestType,in.lineId);
        if(in.revision!=null)fresh(sql.update("DELETE FROM mdm_retry_draft WHERE id=? AND owner_id=? AND revision=?",retryKey(in.sheet,first),u.getName(),in.revision)==1);
        return result;
    }
    // One terminal submission per starting item. Draft copies have no sheet_id.
    private static final String OUTCOMES="""
        WITH RECURSIVE path(anchor,id,word_id,applicant) AS (
            SELECT a.req_id,a.req_id,a.word_id,a.applicant FROM tbed_word_request a
            WHERE a.applicant=? AND a.status_cd<>'TEMP'
            AND (CAST(? AS text) IS NULL OR a.req_id=ANY(string_to_array(?,',')::uuid[]))
            UNION
            SELECT p.anchor,i.req_id,p.word_id,p.applicant FROM path p
            JOIN mdm_sheet_item i ON i.origin=p.id AND i.sheet_id IS NOT NULL
            JOIN tbed_word_request child ON child.req_id=i.req_id AND child.word_id=p.word_id
                AND child.applicant=p.applicant AND child.status_cd<>'TEMP'
        ), last_item AS (
            SELECT p.anchor,p.id,w.status_cd FROM path p JOIN tbed_word_request w ON w.req_id=p.id
            WHERE NOT EXISTS (SELECT 1 FROM mdm_sheet_item i WHERE i.origin=p.id AND i.sheet_id IS NOT NULL)
        )
        """;
    private void attachOutcomes(List<Map<String,Object>> result,String login){
        var grouped=new HashMap<String,Map<String,Object>>();
        for(var counts:sql.queryForList(OUTCOMES+"""
            SELECT COALESCE(i.sheet_id::text,l.anchor::text) AS source,
                count(*) FILTER(WHERE l.anchor<>l.id) AS resubmitted,
                count(*) FILTER(WHERE l.status_cd IN ('APPROVED','EXPIRED')) AS final_approved,
                count(*) FILTER(WHERE l.status_cd='REJECTED') AS unretried,
                count(*) FILTER(WHERE l.status_cd IN ('APPLIED','IN_REVIEW')) AS progressing,
                count(*) FILTER(WHERE l.status_cd='WITHDRAWN') AS final_withdrawn
            FROM last_item l LEFT JOIN mdm_sheet_item i ON i.req_id=l.anchor
            GROUP BY 1
            """,login,null,null)){
            grouped.put((String)counts.remove("source"),counts);
        }
        for(var row:result)if(!row.containsKey("draft")){
            var key=Objects.toString(row.getOrDefault("legacy",row.get("id")));
            row.put("outcomes",grouped.get(key));
        }
    }
    @GetMapping("/outcomes")
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    Object outcomes(Principal u,@RequestParam(required=false) Long sheet,@RequestParam(required=false) UUID legacy){
        flow.require(u,"writer");
        check((sheet==null)!=(legacy==null),"신청서를 선택하세요.");
        var anchors=sql.queryForList("""
            SELECT w.req_id::text FROM tbed_word_request w LEFT JOIN mdm_sheet_item i USING(req_id)
            WHERE w.applicant=? AND w.status_cd<>'TEMP' AND
            (i.sheet_id=? OR (i.sheet_id IS NULL AND w.req_id=?))
            """,String.class,u.getName(),sheet,legacy);
        if(anchors.isEmpty())throw new Invalid(403,"AUTH0002","신청 결과 조회 권한이 없습니다.");
        var source=String.join(",",anchors);
        var refs=sql.queryForList(OUTCOMES+"""
            SELECT l.anchor::text,l.id::text,i.sheet_id AS sheet,a.word_nm AS original
            FROM last_item l LEFT JOIN mdm_sheet_item i ON i.req_id=l.id
            JOIN tbed_word_request a ON a.req_id=l.anchor ORDER BY a.target_cd,a.word_nm,a.req_id
            """,u.getName(),source,source);
        var ids=String.join(",",refs.stream().map(r->(String)r.get("id")).toList());
        var words=new HashMap<String,Word>();
        for(var w:db.submittedRevisions(ids))words.put(w.reqId(),w);
        var items=lines(refs.stream().map(r->words.get(r.get("id"))).toList(),u.getName());
        for(int i=0;i<items.size();i++)items.get(i).put("outcome",refs.get(i));
        Long sourceSheet=sheet!=null?sheet:(Long)refs.getFirst().get("sheet");
        return ok(Map.of("rows",items,"steps",stepRows(null,ids),"retry",draftFor(retryKey(sourceSheet,legacy),u.getName())));
    }
    @GetMapping
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    Object list(Principal u,@RequestParam(defaultValue="false") boolean review,@RequestParam(defaultValue="false") boolean overview){
        if(review)flow.requireReviewer(u);else flow.require(u,"writer");
        String where=review?"EXISTS(SELECT 1 FROM mdm_sheet_item x JOIN tbst_turn t USING(req_id) WHERE x.sheet_id=s.id AND t.owner_id=?)":"s.applicant=?";
        var result=sql.queryForList("""
            SELECT s.id,s.title,s.applicant,s.created,s."typeName",s."lineName",string_agg(DISTINCT w.std_div_cd,',') divisions,count(*) total,bool_or(i.origin IS NOT NULL) resubmission,
            count(*) FILTER(WHERE w.status_cd IN ('APPROVED','EXPIRED')) approved,
            count(*) FILTER(WHERE w.status_cd='WITHDRAWN') withdrawn,
            count(*) FILTER(WHERE w.status_cd IN ('APPLIED','IN_REVIEW')) waiting,
            count(*) FILTER(WHERE w.status_cd='REJECTED') rejected
            FROM mdm_sheet s JOIN mdm_sheet_item i ON i.sheet_id=s.id JOIN tbed_word_request w USING(req_id)
            WHERE """+" "+where+" GROUP BY s.id,s.title,s.applicant,s.created,s.\"typeName\",s.\"lineName\" ORDER BY s.id DESC",u.getName());
        if(overview){
            if(!review)result.addAll(sql.queryForList("""
                SELECT draft,revision,title,applicant,created,
                (SELECT string_agg(DISTINCT w.std_div_cd,',') FROM tbed_word_request w WHERE w.req_id=ANY(d.ids)) divisions,cardinality(ids) total,0 approved,0 withdrawn,0 waiting,0 rejected
                FROM mdm_sheet_draft d WHERE applicant=? AND
                """+FORM_SCOPE+" ORDER BY created DESC",u.getName()));
            if(!review)result.addAll(sql.queryForList("""
                SELECT id AS draft,revision,true AS resubmission,owner_id AS applicant,saved_at AS created,
                    (SELECT string_agg(DISTINCT w.std_div_cd,',') FROM jsonb_array_elements(payload::jsonb->'items') x
                     JOIN tbed_word_request w ON w.req_id=(x->>'origin')::uuid) divisions,
                    (payload::jsonb->>'sheet')::bigint AS id,
                    CASE WHEN id LIKE 'R:%' THEN substr(id,3) END AS legacy,
                    payload::jsonb->>'title' AS title,jsonb_array_length(payload::jsonb->'items') AS total,
                    0 approved,0 withdrawn,0 waiting,0 rejected
                FROM mdm_retry_draft r WHERE owner_id=? AND
                """+RETRY_SCOPE,u.getName()));
            String scope=review?"EXISTS(SELECT 1 FROM tbst_turn t WHERE t.req_id=w.req_id AND t.owner_id=?)":"w.applicant=?";
            result.addAll(sql.queryForList("""
                SELECT w.std_div_cd divisions,w.req_id::text legacy,w.word_nm title,w.applicant,w.apply_dtm created,1 total,
                (w.status_cd IN ('APPROVED','EXPIRED'))::int approved,(w.status_cd='WITHDRAWN')::int withdrawn,
                (w.status_cd IN ('APPLIED','IN_REVIEW'))::int waiting,(w.status_cd='REJECTED')::int rejected
                FROM tbed_word_request w WHERE w.status_cd<>'TEMP'
                AND NOT EXISTS(SELECT 1 FROM mdm_sheet_item i WHERE i.req_id=w.req_id AND i.sheet_id IS NOT NULL)
                AND """+" "+scope+" ORDER BY w.apply_dtm DESC",u.getName()));
        }
        if(overview&&!review)attachOutcomes(result,u.getName());
        return ok(result);
    }
    @GetMapping("/legacy/{id}")
    Object legacy(Principal u,@PathVariable UUID id){
        Word w=found(db.revision(id.toString()));
        if("TEMP".equals(w.statusCd())||!w.applicant().equals(u.getName())&&!sql.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM tbst_turn WHERE req_id=? AND owner_id=?)",Boolean.class,id,u.getName()))
            throw new Invalid(403,"AUTH0002","신청 내역 조회 권한이 없습니다.");
        check(!sql.queryForObject("SELECT EXISTS(SELECT 1 FROM mdm_sheet_item WHERE req_id=? AND sheet_id IS NOT NULL)",Boolean.class,id),"신청서를 선택하세요.");
        return ok(Map.of("rows",lines(List.of(w),u.getName()),"steps",steps(null,id),"retry",draftFor(retryKey(null,id),u.getName())));
    }
    @GetMapping("/history/{id}")
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    Object history(Principal u,@PathVariable UUID id){
        // Traverse only submitted copies of the same item. A new change with the same word ID starts its own history.
        var anchor=found(db.revision(id.toString()));
        if("TEMP".equals(anchor.statusCd())||!anchor.applicant().equals(u.getName())&&!sql.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM tbst_review WHERE req_id=? AND owner_id=?)",Boolean.class,id,u.getName()))
            throw new Invalid(403,"AUTH0002","신청 이력 조회 권한이 없습니다.");
        var rounds=sql.queryForList("""
            WITH RECURSIVE chain(id) AS (
              SELECT ?::uuid
              UNION
              SELECT CASE WHEN i.origin=c.id THEN i.req_id ELSE i.origin END
              FROM chain c JOIN mdm_sheet_item i ON i.origin=c.id OR i.req_id=c.id
              WHERE i.origin IS NOT NULL AND i.sheet_id IS NOT NULL
            )
            SELECT w.req_id::text AS id,i.origin::text AS origin,i.sheet_id AS sheet,s.title,s.note,
                   w.status_cd AS status,w.word_nm AS name,w.applicant,w.apply_dtm AS submitted,
                   w.processed_dtm AS processed,w.processor,w.reject_reason AS reason
            FROM chain c JOIN tbed_word_request w ON w.req_id=c.id
            LEFT JOIN mdm_sheet_item i ON i.req_id=c.id LEFT JOIN mdm_sheet s ON s.id=i.sheet_id
            WHERE w.word_id=?::uuid AND w.applicant=? AND w.status_cd<>'TEMP'
            """,id,anchor.wordId(),anchor.applicant());
        String ids=String.join(",",rounds.stream().map(r->(String)r.get("id")).toList());
        var versions=new HashMap<String,Word>();
        var references=new HashSet<String>();
        for(var w:db.submittedRevisions(ids)){
            versions.put(w.reqId(),w);
            references.addAll(w.detail().references(w.targetTypeCd()));
        }
        var names=new HashMap<String,Map<String,String>>();
        if(!references.isEmpty())sql.query("""
            SELECT DISTINCT ON (a.req_id,b.word_id) a.req_id::text AS item,b.word_id::text AS ref,b.word_nm
            FROM tbed_word_request a LEFT JOIN mdm_sheet_item i ON i.req_id=a.req_id
            JOIN tbed_word_request b ON b.word_id::text=ANY(string_to_array(?,','))
            LEFT JOIN mdm_sheet_item j ON j.req_id=b.req_id
            WHERE a.req_id=ANY(string_to_array(?,',')::uuid[])
              AND (j.sheet_id=i.sheet_id OR (b.status_cd IN ('APPROVED','EXPIRED') AND b.processed_dtm<=a.apply_dtm))
            ORDER BY a.req_id,b.word_id,(j.sheet_id=i.sheet_id) DESC NULLS LAST,b.processed_dtm DESC
            """,rs->{names.computeIfAbsent(rs.getString("item"),k->new HashMap<>()).put(rs.getString("ref"),rs.getString("word_nm"));},String.join(",",references),ids);
        var actions=new HashMap<String,List<Map<String,Object>>>();
        for(var step:stepRows(null,ids))actions.computeIfAbsent((String)step.get("req_id"),k->new ArrayList<>()).add(step);
        var next=new HashMap<String,Map<String,Object>>();
        for(var round:rounds)next.put((String)round.get("origin"),round);
        var ordered=new ArrayList<Map<String,Object>>();
        for(var round=next.remove(null);round!=null;round=next.remove((String)round.get("id"))){
            var key=(String)round.get("id");
            var w=versions.get(key);
            round.put("fields",contract.fields(w));
            round.put("names",referenceLabels(w,names.getOrDefault(key,Map.of())));
            round.put("steps",actions.getOrDefault(key,List.of()));
            ordered.add(round);
        }
        check(ordered.size()==rounds.size(),"신청 이력 연결을 확인하세요.");
        return ok(ordered);
    }
    private List<Map<String,Object>> steps(Long sheet,UUID id){
        return stepRows(sheet,id==null?null:id.toString());
    }
    private List<Map<String,Object>> stepRows(Long sheet,String ids){
        return sql.queryForList("""
            SELECT r.req_id::text,r.step_no,r.step_nm,r.step_type,r.vote_rule,r.owner_id,r.node_id,r.final_step,r.majority,
                   p.display_nm,r.decision,r.decided_at,t.owner_id IS NOT NULL AS active
            FROM mdm_step r LEFT JOIN tbst_person p ON p.login=r.owner_id
            LEFT JOIN tbst_turn t ON t.req_id=r.req_id AND t.owner_id=r.owner_id AND t.step_no=r.step_no
            WHERE r.req_id=ANY(string_to_array(?,',')::uuid[]) OR r.req_id IN (SELECT req_id FROM mdm_sheet_item WHERE sheet_id=?::bigint)
            ORDER BY r.req_id,r.step_no,r.owner_id
            """,ids,sheet);
    }
    // Only expose the directly linked rejected revisions of this authorized sheet.
    private List<Map<String,Object>> submittedLines(long sheet,String login){
        var rows=db.sheet(sheet);
        var result=lines(rows,login);
        var rejected=new HashMap<String,Word>();
        for(var original:db.rejectedOrigins(sheet))rejected.put(original.reqId(),original);
        if(rejected.isEmpty())return result;
        var links=new HashMap<String,Map<String,Object>>();
        sql.query("""
            SELECT i.req_id::text, i.origin::text, src.sheet_id, old.title, old.note,
                   cur.title AS new_title, cur.note AS new_note
            FROM mdm_sheet_item i JOIN mdm_sheet cur ON cur.id=i.sheet_id
            LEFT JOIN mdm_sheet_item src ON src.req_id=i.origin
            LEFT JOIN mdm_sheet old ON old.id=src.sheet_id
            WHERE i.sheet_id=? AND i.origin IS NOT NULL
            """,rs->{
                var info=new LinkedHashMap<String,Object>();
                info.put("origin",rs.getString("origin"));
                info.put("sheet",rs.getObject("sheet_id"));
                info.put("title",rs.getString("title"));
                info.put("note",rs.getString("note"));
                info.put("newTitle",rs.getString("new_title"));
                info.put("newNote",rs.getString("new_note"));
                links.put(rs.getString("req_id"),info);
            },sheet);
        var refs=new HashSet<String>();
        for(var w:rows)if(links.containsKey(w.reqId()))refs.addAll(w.detail().references(w.targetTypeCd()));
        for(var w:rejected.values())refs.addAll(w.detail().references(w.targetTypeCd()));
        var names=new HashMap<String,String>();
        if(!refs.isEmpty())sql.query("""
            SELECT DISTINCT ON (word_id) word_id::text AS ref_id,word_nm FROM tbed_word_request
            WHERE word_id::text=ANY(string_to_array(?,',')) AND status_cd IN ('APPROVED','EXPIRED')
            ORDER BY word_id,processed_dtm DESC
            """,rs->{names.put(rs.getString("ref_id"),rs.getString("word_nm"));},String.join(",",refs));
        var oldNames=new HashMap<>(names);
        for(var w:rejected.values())oldNames.put(w.wordId(),w.wordNm());
        for(var w:rows)names.put(w.wordId(),w.wordNm());
        for(int i=0;i<rows.size();i++){
            var row=rows.get(i);
            var info=links.get(row.reqId());
            if(info==null)continue;
            var old=rejected.get(info.get("origin"));
            if(old==null||!old.wordId().equals(row.wordId())||!old.applicant().equals(row.applicant()))continue;
            info.put("reason",old.rejectReason());
            info.put("processor",old.processor());
            info.put("processedAt",old.processedDtm());
            info.put("before",contract.fields(old));
            info.put("after",contract.fields(row));
            info.put("oldNames",referenceLabels(old,oldNames));
            info.put("newNames",referenceLabels(row,names));
            result.get(i).put("retryComparison",info);
        }
        return result;
    }
    private Map<String,String> referenceLabels(Word w,Map<String,String> names){
        var labels=new HashMap<String,String>();
        for(var id:w.detail().references(w.targetTypeCd()))if(names.containsKey(id))labels.put(id,names.get(id));
        return labels;
    }
    private Map<String,Object> authorizedHeader(Principal u,long sheet){
        var headers=sql.queryForList("""
            SELECT * FROM mdm_sheet s WHERE s.id=? AND (applicant=? OR EXISTS(
            SELECT 1 FROM mdm_sheet_item x JOIN tbst_review r USING(req_id) WHERE x.sheet_id=s.id AND r.owner_id=?))
            """,sheet,u.getName(),u.getName());
        if(headers.isEmpty())throw new Invalid(403,"AUTH0002","신청서 조회 권한이 없습니다.");
        return headers.getFirst();
    }
    @GetMapping("/{sheet}/history")
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    Object sheetHistory(Principal u,@PathVariable long sheet){
        var header=authorizedHeader(u,sheet);
        // The anchor is an item in the selected sheet. Never expand unrelated siblings in a later sheet.
        var rows=sql.queryForList("""
            WITH RECURSIVE chain(anchor,id) AS (
                SELECT req_id,req_id FROM mdm_sheet_item WHERE sheet_id=?
                UNION
                SELECT c.anchor,CASE WHEN i.origin=c.id THEN i.req_id ELSE i.origin END
                FROM chain c JOIN mdm_sheet_item i ON i.origin=c.id OR i.req_id=c.id
                WHERE i.origin IS NOT NULL AND i.sheet_id IS NOT NULL
            )
            SELECT c.anchor::text AS anchor,w.req_id::text AS id,i.origin::text AS origin,
                   i.sheet_id AS sheet,s.title,w.word_nm AS name,w.target_cd AS kind,
                   w.status_cd AS status,w.apply_dtm AS submitted,w.processed_dtm AS processed,
                   w.processor,w.reject_reason AS reason,
                   (a.applicant=? OR EXISTS(SELECT 1 FROM tbst_review r WHERE r.req_id=c.anchor AND r.owner_id=?)) AS inspect
            FROM chain c JOIN tbed_word_request a ON a.req_id=c.anchor
            JOIN tbed_word_request w ON w.req_id=c.id AND w.word_id=a.word_id AND w.applicant=a.applicant
            LEFT JOIN mdm_sheet_item i ON i.req_id=c.id LEFT JOIN mdm_sheet s ON s.id=i.sheet_id
            WHERE w.status_cd<>'TEMP'
            ORDER BY a.target_cd,a.word_nm,a.req_id
            """,sheet,u.getName(),u.getName());
        var tracks=new LinkedHashMap<String,Map<String,Map<String,Object>>>();
        for(var row:rows){
            var next=tracks.computeIfAbsent((String)row.get("anchor"),k->new HashMap<>());
            check(next.put((String)row.get("origin"),row)==null,"중복된 재신청 연결을 확인하세요.");
        }
        var items=new ArrayList<List<Map<String,Object>>>();
        for(var next:tracks.values()){
            var path=new ArrayList<Map<String,Object>>();
            for(var r=next.remove(null);r!=null;r=next.remove((String)r.get("id")))path.add(r);
            check(next.isEmpty()&&!path.isEmpty(),"신청 이력 연결을 확인하세요.");
            items.add(path);
        }
        // Expand both directions at sheet level so a branch also shows its siblings.
        // Only expand sheets the caller can open. Item history remains scoped to the anchor.
        var flowRows=sql.queryForList("""
            WITH RECURSIVE connected(id) AS (
                SELECT ?::bigint
                UNION
                SELECT s.id FROM connected c
                JOIN mdm_sheet_item a ON a.sheet_id=c.id
                JOIN mdm_sheet_item b ON b.origin=a.req_id OR b.req_id=a.origin
                JOIN mdm_sheet s ON s.id=b.sheet_id
                WHERE s.applicant=? OR EXISTS(
                    SELECT 1 FROM mdm_sheet_item x JOIN tbst_review r USING(req_id)
                    WHERE x.sheet_id=s.id AND r.owner_id=?)
            )
            SELECT i.sheet_id AS sheet,s.title,s.applicant,s.created,i.req_id::text AS id,i.origin::text AS origin,
                   w.target_cd AS kind,w.word_nm AS name,w.apply_type AS operation,w.status_cd AS status,
                   w.apply_dtm AS submitted,w.processed_dtm AS processed,w.processor,w.reject_reason AS reason,
                   (s.applicant=? OR EXISTS(SELECT 1 FROM tbst_review r WHERE r.req_id=i.req_id AND r.owner_id=?)) AS inspect
            FROM connected c JOIN mdm_sheet s ON s.id=c.id JOIN mdm_sheet_item i ON i.sheet_id=c.id
            JOIN tbed_word_request w ON w.req_id=i.req_id
            WHERE w.status_cd<>'TEMP' ORDER BY s.id,w.target_cd,w.word_nm,i.req_id
            """,sheet,u.getName(),u.getName(),u.getName(),u.getName());
        return ok(Map.of("header",header,"items",items,"flow",flowRows));
    }
    @GetMapping("/{sheet}")
    Object detail(Principal u,@PathVariable long sheet){
        var header=authorizedHeader(u,sheet);
        return ok(Map.of("header",header,"rows",submittedLines(sheet,u.getName()),"steps",steps(sheet,null),"retry",draftFor(retryKey(sheet,null),u.getName())));
    }
    Set<String> selected(List<UUID> ids){
        check(ids!=null&&!ids.isEmpty()&&ids.size()<=500&&ids.stream().noneMatch(Objects::isNull)&&new HashSet<>(ids).size()==ids.size(),"신청 항목을 1~500건 선택하세요.");
        var out=new TreeSet<String>();
        for(var id:ids)out.add(id.toString());
        return out;
    }
    void serialize(Collection<Word> rows){
        rows.stream().map(Word::stdDivCd).distinct().sorted().forEach(db::serialize);
    }
    void checkDrop(Word w,Catalog catalog){
        for(var child:catalog.entries.values())if(refs(child).contains(w.wordId()))
            check(false,w.wordNm()+" 삭제 전 "+child.wordNm()+"의 참조를 해제하거나 함께 삭제 신청하세요.");
    }
    @PostMapping
    @Transactional
    Object submit(Principal u,@RequestBody Submit in){
        flow.require(u,"writer");
        var rows=new ArrayList<Word>();
        // A failed submission rolls the draft deletion back in the same transaction.
        if(in.draft!=null)deleteForm(u,in.draft,new DeleteDraft(in.revision));
        for(String id:selected(in.ids)){
            var w=found(db.lock(id));
            fresh(w.applicant().equals(u.getName())&&w.statusCd().equals("TEMP"));
            rows.add(w);
        }
        return submitRows(u,rows,in.title,in.note,in.requestType,in.lineId);
    }
    private Object submitRows(Principal u,ArrayList<Word> rows,String title,String note,String requestType,UUID lineId){
        title=trim(title);note=trim(note);
        check(!title.isEmpty()&&title.length()<=120&&note.length()<=2000,"신청서 제목과 내용을 확인하세요.");
        var words=new HashSet<String>();
        for(var w:rows)check(words.add(w.wordId()),w.wordNm()+"에 대한 작업은 한 건만 선택하세요.");
        rows.stream().map(Word::stdDivCd).distinct().forEach(div->flow.requireDivision(u,div));
        serialize(rows);
        var catalogs=new HashMap<String,Catalog>();
        for(var w:rows){
            var c=catalogs.computeIfAbsent(w.stdDivCd(),d->new Catalog(db.catalog(d)));
            if(w.applyType().equals("DELETE"))c.entries.remove(w.wordId());
            else c.entries.put(w.wordId(),w);
        }
        var route=routing.resolve(requestType,lineId,rows);
        var number=sql.queryForObject("""
            INSERT INTO mdm_sheet(title,note,"requestType","typeName","lineId","lineName") VALUES(?,?,?,?,?,?) RETURNING id
            """,Long.class,title,note,route.type(),route.typeName(),route.lineId(),route.lineName());
        var deps=links(rows);
        var done=new HashSet<String>();
        while(!rows.isEmpty()){
            var w=rows.stream().filter(r->done.containsAll(deps.get(r.reqId()))).findFirst()
                .orElseThrow(()->new Invalid(400,"SHEET","순환 참조를 해소하세요."));
            var catalog=catalogs.get(w.stdDivCd());
            if(w.applyType().equals("DELETE"))checkDrop(w,catalog);
            var form=new Form(UUID.fromString(w.reqId()),UUID.fromString(w.wordId()),w.baseId()==null?null:UUID.fromString(w.baseId()),
                w.stdDivCd(),w.applyType(),"APPLIED",w.wordNm(),w.engNm(),w.engAbbrNm(),w.classYn(),w.wordDesc(),w.targetTypeCd(),w.detail());
            try{
                Word saved=api.saveLine(u,form,catalog,route.plan());
                if(!saved.applyType().equals("DELETE"))catalog.entries.put(saved.wordId(),saved);
            }
            catch(Invalid e){throw new Invalid(e.p.code(),e.p.key(),w.wordNm()+" · "+e.p.message());}
            sql.update("INSERT INTO mdm_sheet_item(req_id) VALUES(?::uuid) ON CONFLICT DO NOTHING",w.reqId());
            fresh(sql.update("UPDATE mdm_sheet_item SET sheet_id=? WHERE req_id=?::uuid AND sheet_id IS NULL",number,w.reqId())==1);
            done.add(w.reqId());rows.remove(w);
        }
        return ok(number);
    }
    @GetMapping("/progress/{id}")
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    Object progress(Principal u,@PathVariable UUID id){
        var w=found(db.revision(id.toString()));
        check(!"TEMP".equals(w.statusCd()),"제출된 항목을 선택하세요.");
        if(!w.applicant().equals(u.getName())){
            var sheets=sql.queryForList("SELECT sheet_id FROM mdm_sheet_item WHERE req_id=? AND sheet_id IS NOT NULL",Long.class,id);
            if(!sheets.isEmpty())authorizedHeader(u,sheets.getFirst());
            else if(!sql.queryForObject("SELECT EXISTS(SELECT FROM tbst_turn WHERE req_id=? AND owner_id=?)",Boolean.class,id,u.getName()))
                throw new Invalid(403,"AUTH0002","결재 현황 조회 권한이 없습니다.");
        }
        return ok(routing.history(w,steps(null,id)));
    }

    record OverrideInput(int step,String reason,Correction item){}
    @PostMapping("/correct/{id}")
    @Transactional
    Object correct(Principal u,@PathVariable UUID id,@RequestBody OverrideInput input){
        flow.requireReviewer(u);
        String actor=u.getName();
        var sheets=sql.queryForList("""
            SELECT s.id FROM mdm_sheet s JOIN mdm_sheet_item i ON i.sheet_id=s.id
            WHERE i.req_id=? FOR UPDATE OF s
            """,Long.class,id);
        var original=found(db.lock(id.toString()));
        String div=original.stdDivCd(),kind=original.targetTypeCd();
        if(!flow.allows(actor,"STANDARD_CORRECT",div)||!flow.allows(actor,"STANDARD_APPROVE",div)
            ||actor.equals(original.applicant())||!sql.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM tbst_turn WHERE req_id=? AND owner_id=? AND step_no=? AND final_step)
                """,Boolean.class,id,actor,input.step))
            throw new Invalid(403,"CORRECTION","해당 항목의 직권정정 권한과 현재 승인 단계를 확인하세요.");
        fresh(pending(original));
        check(!original.applyType().equals("DELETE"),"폐기 신청은 정정할 수 없습니다.");
        var c=input.item;
        String reason=trim(input.reason);
        check(!reason.isEmpty()&&reason.length()<=500,"직권정정 사유를 1~500자로 입력하세요.");
        check(c!=null&&id.equals(c.origin)&&c.detail!=null,"정정 항목을 확인하세요.");
        var d=c.detail;
        check(d.parts!=null&&d.sources!=null&&d.values!=null&&d.classifiers!=null&&d.codeSources!=null,"상세 속성을 확인하세요.");
        String name=trim(c.wordNm),eng=trim(c.engNm),abbr=trim(c.engAbbrNm),desc=trim(c.wordDesc);
        boolean domain=kind.equals("DOMAIN")||kind.equals("CODE");
        boolean isNew=original.applyType().equals("NEW");
        if(!isNew){
            check(name.equals(original.wordNm()),"변경 신청에서 이름을 바꿀 수 없습니다.");
            if(domain)check(abbr.equals(original.engAbbrNm()),"도메인 영문약어는 수정할 수 없습니다.");
        }
        if(kind.equals("WORD"))check(!name.equals(desc)&&Set.of("Y","N").contains(trim(c.classYn)),"설명과 분류어 여부를 확인하세요.");
        db.serialize(div);
        var catalog=new Catalog(db.catalog(div));
        if(domain){
            flow.requireDomainGroup(div,kind,d);
            d.infoType=d.format(name);
        }
        if(kind.equals("TERM")||kind.equals("CODE")&&!d.parts.isEmpty()){
            var parts=catalog.parts(name,d.parts);
            abbr=parts.stream().map(Word::engAbbrNm).collect(java.util.stream.Collectors.joining("_"));
            if(kind.equals("TERM")){
                eng=parts.stream().map(Word::engNm).collect(java.util.stream.Collectors.joining(" "));
                d.infoType=catalog.require(d.domainId,"DOMAIN","CODE").detail().infoType;
            }else eng="";
        }
        if(kind.equals("CODE")){
            eng="";
            if(d.parts.isEmpty()||!isNew)check(abbr.equals(original.engAbbrNm()),"코드 약어와 구성 단어를 확인하세요.");
        }
        contract.custom.validate(kind,d,true,original.detail());
        if(isNew&&domain&&d.autoTerm){
            var term=new Attributes();
            term.custom=d.autoTermCustom;
            contract.custom.validate("TERM",term,true,null);
            d.autoTermCustom=term.custom;
        }else d.autoTermCustom=original.detail().autoTermCustom;
        check(sql.queryForObject("SELECT octet_length(?::jsonb::text)<=65535",Boolean.class,d.json()),"상세 내용은 65,535바이트 이내로 입력하세요.");
        var corrected=new Word(original.reqId(),original.wordId(),div,original.applyType(),original.statusCd(),
            name,eng,abbr,kind.equals("WORD")?c.classYn:"N",desc,original.applicant(),original.applyDtm(),
            null,null,null,original.baseId(),kind,d.json());
        catalog.validate(corrected,true);
        var before=contract.fields(original);
        var after=contract.fields(corrected);
        check(!before.equals(after),"변경된 내용이 없습니다.");
        fresh(db.correct(corrected)==1);
        if(!sheets.isEmpty()){
            var rows=db.sheet(sheets.getFirst());
            for(var row:rows)if(pending(row)&&row.stdDivCd().equals(div)&&!row.applyType().equals("DELETE"))
                catalog.entries.put(row.wordId(),row);
            for(var row:rows)if(pending(row)&&row.stdDivCd().equals(div)&&refs(row).contains(original.wordId())){
                if(row.targetTypeCd().equals("TERM")&&kind.equals("WORD"))
                    check(original.engAbbrNm().equals(abbr)&&original.engNm().equals(eng),"연결된 용어 "+row.wordNm()+"의 영문명이 달라집니다. 함께 보완해 주세요.");
                catalog.validate(row,true);
            }
            process(u,sheets.getFirst(),new Process(List.of(id),"APPROVE",null,Map.of(id.toString(),input.step),null));
        }else api.processLine(u,id,new Decision("APPROVE",null,input.step));
        check("APPROVED".equals(db.revision(id.toString()).statusCd()),"최종 승인 단계에서만 직권정정할 수 있습니다.");
        sql.update("""
            INSERT INTO mdm_review_correction(req_id,actor,step_no,reason,before_data,after_data)
            VALUES(?,?,?,?,?::jsonb,?::jsonb)
            """,id,actor,input.step,reason,json.writeValueAsString(before),json.writeValueAsString(after));
        flow.notify(corrected,original.applicant(),"직권정정 승인 · "+reason);
        return ok(true);
    }
    @PostMapping("/{sheet}/process")
    @Transactional
    Object process(Principal u,@PathVariable long sheet,@RequestBody Process in){
        var todo=selected(in.ids);
        String action=trim(in.action);
        boolean approve=action.equals("APPROVE"),withdraw=action.equals("WITHDRAW");
        if(withdraw)flow.require(u,"writer");else flow.requireReviewer(u);
        check(approve||withdraw||action.equals("REJECT"),"처리 유형을 확인하세요.");
        var reasons=in.reasons==null?Map.<String,String>of():in.reasons;
        check(todo.containsAll(reasons.keySet()),"선택하지 않은 항목의 반려 사유가 있습니다.");
        fresh(!sql.queryForList("SELECT id FROM mdm_sheet WHERE id=? FOR UPDATE",Long.class,sheet).isEmpty());
        var rows=db.sheet(sheet);
        var byId=new LinkedHashMap<String,Word>();
        for(var w:rows)byId.put(w.reqId(),w);
        for(String id:todo){
            Word w=found(byId.get(id));
            fresh(pending(w));
            if(action.equals("REJECT")){
                String reason=trim(reasons.getOrDefault(id,in.reason));
                check(!reason.isEmpty()&&reason.length()<=500,w.wordNm()+" 반려 사유를 1~500자로 입력하세요.");
            }
            if(withdraw)fresh(u.getName().equals(w.applicant()));
            else{
                var turns=sql.queryForList("SELECT step_no FROM tbst_turn WHERE req_id=?::uuid AND owner_id=?",Integer.class,id,u.getName());
                if(turns.isEmpty())throw new Invalid(403,"AUTH0002","현재 결재할 수 있는 항목만 선택하세요.");
                fresh(in.steps!=null&&turns.getFirst().equals(in.steps.get(id)));
            }
        }
        var deps=links(rows);
        if(approve)serialize(rows);
        else for(var w:rows){
            if(!pending(w)||todo.contains(w.reqId())||Collections.disjoint(deps.get(w.reqId()),todo))continue;
            if(withdraw||sql.queryForObject("SELECT EXISTS(SELECT 1 FROM tbst_turn WHERE req_id=?::uuid AND owner_id=?)",Boolean.class,w.reqId(),u.getName()))
                check(false,"연관 항목 "+w.wordNm()+"도 함께 선택하거나 먼저 처리하세요.");
        }
        while(!todo.isEmpty()){
            String id=todo.stream().filter(k->!approve||Collections.disjoint(deps.get(k),todo)).findFirst()
                .orElseThrow(()->new Invalid(400,"SHEET","순환 참조를 확인하세요."));
            Word w=byId.get(id);
            if(approve){
                for(String key:deps.get(id)){
                    var parent=db.revision(key);
                    check(Set.of("APPROVED","EXPIRED").contains(parent.statusCd()),w.wordNm()+" 승인 전 "+parent.wordNm()+"의 최종 승인이 필요합니다.");
                }
                if(w.applyType().equals("DELETE"))checkDrop(w,new Catalog(db.catalog(w.stdDivCd())));
            }
            api.processLine(u,UUID.fromString(id),new Decision(action,reasons.getOrDefault(id,in.reason),withdraw?null:in.steps.get(id)));
            todo.remove(id);
        }
        return ok(true);
    }
}
