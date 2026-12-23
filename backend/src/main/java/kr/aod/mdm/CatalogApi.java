package kr.aod.mdm;

import java.util.*;
import java.time.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static kr.aod.mdm.WordApi.*;

@RestController
@RequestMapping("/api/v1/standard")
class CatalogApi {
    final WordMapper db;
    final JdbcTemplate jdbc;
    final StandardContract contract;
    CatalogApi(WordMapper db,JdbcTemplate jdbc,StandardContract contract){this.contract=contract;this.db=db;this.jdbc=jdbc;}

    @GetMapping("/search")
    Object lookup(@RequestParam String stdDivCd,@RequestParam(defaultValue="") String keyword,
                  @RequestParam(defaultValue="") String targetTypeCd){
        var result=db.catalog(stdDivCd).stream().filter(w->(targetTypeCd.isBlank()||w.targetTypeCd().equals(targetTypeCd))
            &&(w.wordNm()+" "+w.engNm()+" "+w.engAbbrNm()+" "+w.detail().infoType).toLowerCase(Locale.ROOT)
            .contains(keyword.toLowerCase(Locale.ROOT))).toList();
        return ok(Map.of("content",result,"totalElements",result.size()));
    }

    @GetMapping("/search-popup")
    Object popup(@RequestParam String targetType,@RequestParam(defaultValue="")String stdDivCd,
            @RequestParam(defaultValue="")String domainGrpNm,@RequestParam(defaultValue="")String keyword,
            @RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size){
        if(!Set.of("WORD","DOMAIN","TERM").contains(targetType))throw new Invalid(400,"CMN0002","검색 대상을 확인하세요.");
        check(size>0&&size<=100&&page>=0,"조회 범위를 확인하세요.");
        String clause="""
            FROM tbed_word_request w JOIN tbst_division d ON w.std_div_cd=d.code
            WHERE w.current_yn AND w.target_cd=? AND (?='' OR w.std_div_cd=?)
            AND (?='' OR detail->>'groupNm'=?)
            AND strpos(lower(concat_ws(' ',d.label,w.std_div_cd,w.word_nm,w.eng_nm,w.eng_abbr_nm,w.word_desc,
            detail->>'groupNm',detail->>'infoType',detail->>'dataType',detail->>'length',detail->>'scale',
            detail->>'storage',detail->>'display',case w.target_cd when 'WORD' then '단어' when 'TERM' then '용어' when 'DOMAIN' then '도메인' else '코드' end)),lower(?))>0
            """;
        long total=jdbc.queryForObject("SELECT count(*) "+clause,Long.class,targetType,stdDivCd,stdDivCd,domainGrpNm,domainGrpNm,keyword);
        var rows=jdbc.queryForList("""
            SELECT w.word_id AS id,w.word_nm AS nm,w.eng_nm AS "engNm",w.eng_abbr_nm AS "engAbbrNm",
            w.std_div_cd AS "stdDivCd",w.target_cd AS "targetType",w.word_desc AS "desc",detail->>'infoType' AS "infoTypeNm",
            detail->>'groupNm' AS "domainGrpNm",detail->>'dataType' AS "dataTypeCd",(detail->>'length')::int AS "dataLen",
            (detail->>'scale')::int AS "decLen",detail->>'storage' AS "storeFormat",detail->>'display' AS "displayFormat"
            """+clause+" ORDER BY word_nm,word_id LIMIT ? OFFSET ?",targetType,stdDivCd,stdDivCd,domainGrpNm,domainGrpNm,keyword,size,(long)page*size);
        return ok(Map.of("content",rows,"totalElements",total,"totalPages",(total+size-1)/size));
    }
    record Analysis(String stdDivCd,String termNm){}
    @PostMapping("/terms/morpheme-analyze")
    Object analyze(@RequestBody Analysis form){
        check(!trim(form.stdDivCd).isEmpty(),"표준구분 코드를 입력하세요.");
        var catalog=new Catalog(db.catalog(form.stdDivCd));
        if(trim(form.termNm).isEmpty())throw new Invalid(400,"T0001","분석할 이름을 입력하세요.");
        var candidates=catalog.segment(trim(form.termNm));
        var alternatives=catalog.entries.values().stream()
            .filter(w->Set.of("FORBIDDEN","SYNONYM").contains(w.targetTypeCd())&&form.termNm.contains(w.wordNm()))
            .map(w->w.wordNm()+" → "+Optional.ofNullable(catalog.entries.get(w.detail().parentId)).map(Word::wordNm).orElse("만료")).toList();
        if(candidates.isEmpty())throw new Invalid(404,"T0002","사전에서 조합을 찾지 못했습니다. "+String.join(", ",alternatives));
        return ok(Map.of("candidates",candidates.stream().map(path->Map.of("words",path,
            "engAbbrNm",path.stream().map(Word::engAbbrNm).collect(java.util.stream.Collectors.joining("_")),
            "score",Math.max(1,101-path.size()))).toList(),"alternatives",alternatives));
    }
    @GetMapping("/domains/infotype-preview")
    Object getPreview(@RequestParam Map<String,String> fields){return preview(fields);}
    @PostMapping("/domains/infotype-preview")
    Object preview(@RequestBody Map<String,String> fields){
        var d=new Attributes();d.dataType=fields.get("dataTypeCd");
        try{d.length=Integer.parseInt(fields.get("dataLen"));d.scale=Integer.parseInt(fields.getOrDefault("decLen",fields.getOrDefault("decimalLen","0")));}catch(NumberFormatException e){throw new Invalid(400,"D0003","길이와 소수점은 정수로 입력하세요.");}
        if(trim(fields.get("domainNm")).isEmpty()||!Set.of("CHAR","VARCHAR","NUMBER","NUMERIC","DATE","DATETIME").contains(trim(d.dataType))||d.length<1||d.scale<0||d.scale>=d.length||d.scale>0&&!Set.of("NUMBER","NUMERIC").contains(d.dataType))throw new Invalid(400,"D0003","데이터타입과 길이, 소수점을 확인하세요.");
        return ok(Map.of("infoTypeNm",d.format(fields.get("domainNm"))));
    }
    @GetMapping("/codes/{id}/values")
    Object values(@PathVariable UUID id,@RequestParam(defaultValue="true") boolean activeOnly){
        var w=db.current(id.toString());
        if(w==null||!w.targetTypeCd().equals("CODE"))throw new Invalid(404,"C0001","표준코드를 찾을 수 없습니다.");
        var catalog=new Catalog(db.catalog(w.stdDivCd()));
        var now=LocalDate.now(ZoneId.of("Asia/Seoul"));
        var values=catalog.values(w,new HashSet<>()).stream()
            .filter(v->!activeOnly||(!now.isBefore(LocalDate.parse(v.start()))&&now.isBefore(LocalDate.parse(v.end()))))
            .sorted(Comparator.comparingInt(Attributes.Value::position)).toList();
        return ok(Map.of("values",values.stream().map(v->{
            Map<String,Object> m=new LinkedHashMap<>(contract.json.convertValue(v,Map.class));
            m.put("codeValueId",UUID.nameUUIDFromBytes((id+":"+v.value()).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            m.put("validValue",v.value());m.put("validValueNm",v.name());m.put("displayOrd",v.position());m.put("parentValue",v.parent());
            m.put("validStartDt",v.start());m.put("validEndDt",v.end());return m;
        }).toList()));
    }
    private List<Map<String,Object>> usages(Catalog catalog, Set<String> targets){
        var usage=jdbc.queryForList("""
            SELECT TERM_ID::text AS term, SYSTEM_NM AS system, MODEL_NM AS model, ENTITY_NM AS entity,
            ATTRIBUTE_NM AS attribute, DB_NM AS db, TABLE_NM AS table_name, COLUMN_NM AS column_name
            FROM TBTS_TERM_USAGE WHERE TERM_ID=ANY(?::uuid[])
            """,targets.stream()
                .collect(java.util.stream.Collectors.joining(",","{","}")));
        for(String termId:targets){
            Word entry=catalog.entries.get(termId);
            if(entry==null||!entry.targetTypeCd().equals("TERM"))continue;
            for(var link:entry.detail().usages){
            var fields=new LinkedHashMap<String,Object>(Map.of(
              "term",termId,"system",trim(link.system()),"subject",trim(link.subject()),"physicalModel",trim(link.physicalModel()),"model",trim(link.model()),"entity",trim(link.entity()),
              "attribute",trim(link.attribute()),"db",trim(link.db()),"table_name",trim(link.table_name()),"column_name",trim(link.column_name())));
            fields.put("dataType",trim(link.dataType()));usage.add(fields);
            }
        }
        return usage;
    }

    // Build the reverse index once per division, even for a whole page of selections.
    @PostMapping("/deletion-impacts")
    @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    Object deletionImpacts(java.security.Principal u,@RequestBody List<UUID> ids){
        contract.workflow.require(u,"writer");
        check(!ids.isEmpty() && ids.size()<=500 && !ids.contains(null),"삭제 대상을 1~500건 선택하세요.");
        var requested=ids.stream().map(UUID::toString).collect(java.util.stream.Collectors.toSet());
        var originals=db.submittedRevisions(String.join(",",requested));
        fresh(originals.size()==requested.size());
        var result=new LinkedHashMap<String,Object>();
        for(var group:originals.stream().collect(java.util.stream.Collectors.groupingBy(Word::stdDivCd)).entrySet()){
            contract.workflow.requireDivision(u,group.getKey());
            var catalog=new Catalog(db.catalog(group.getKey()));
            var inverse=catalog.dependents();
            var affected=new LinkedHashMap<String,Map<String,Integer>>();
            var targets=new HashSet<String>();
            for(var w:group.getValue()){
                var current=catalog.entries.get(w.wordId());
                fresh(current!=null && current.reqId().equals(w.reqId()));
                var impacts=catalog.impact(w.wordId(),inverse);
                affected.put(w.reqId(),impacts);
                targets.add(w.wordId());targets.addAll(impacts.keySet());
            }
            var byTerm=usages(catalog,targets).stream().collect(java.util.stream.Collectors.groupingBy(r->r.get("term").toString()));
            for(var w:group.getValue()){
                var related=new ArrayList<Map<String,Object>>();
                var usage=new ArrayList<>(byTerm.getOrDefault(w.wordId(),List.of()));
                affected.get(w.reqId()).forEach((id,depth)->{
                    var child=catalog.entries.get(id);
                    related.add(Map.of("wordId",id,"reqId",child.reqId(),"stdDivCd",child.stdDivCd(),
                        "targetTypeCd",child.targetTypeCd(),"wordNm",child.wordNm(),"engAbbrNm",child.engAbbrNm(),"depth",depth));
                    usage.addAll(byTerm.getOrDefault(id,List.of()));
                });
                result.put(w.reqId(),Map.of("items",related,"usages",usage));
            }
        }
        return ok(result);
    }
    @GetMapping("/{target}/{id}/impact")
    Object impact(@PathVariable String target,@PathVariable UUID id){
        var current=db.latest(id.toString());
        if(current==null||!switch(target){
            case "words"->current.targetTypeCd().equals("WORD");case "domains"->current.targetTypeCd().equals("DOMAIN");
            case "terms"->current.targetTypeCd().equals("TERM");case "codes"->current.targetTypeCd().equals("CODE");
            case "aliases"->Set.of("FORBIDDEN","SYNONYM").contains(current.targetTypeCd());default->false;
        })throw new Invalid(404,"CMN0001","변경영향 대상을 찾을 수 없습니다.");
        Catalog catalog=new Catalog(db.catalog(current.stdDivCd()));
        var depth=catalog.impact(id.toString());
        if("TERM".equals(current.targetTypeCd())){
            var linked=catalog.entries.get(current.detail().domainId);
            if(linked!=null&&linked.targetTypeCd().equals("CODE"))depth.putIfAbsent(linked.wordId(),1);
        }
        var rows=new ArrayList<Map<String,Object>>();
        for(var e:depth.entrySet()){
            Word w=catalog.entries.get(e.getKey());
            var m=contract.row(w);m.put("kind",w.targetTypeCd());m.put("name",w.wordNm());
            m.put("abbr",w.engAbbrNm());m.put("info",w.detail().infoType);m.put("depth",e.getValue());rows.add(m);
        }
        var targets=new HashSet<>(depth.keySet());targets.add(id.toString());
        var usage=usages(catalog,targets);
        var models=usage.stream().map(u->Map.of("systemNm",u.get("system"),"modelNm",u.get("model"),"columnNm",u.get("column_name"))).toList();
        return ok(Map.of("items",rows,"usages",usage,"totalImpactCount",rows.size()+usage.size(),
            "impactedDomains",rows.stream().filter(m->Set.of("DOMAIN","CODE").contains(m.get("kind"))).toList(),
            "impactedTerms",rows.stream().filter(m->"TERM".equals(m.get("kind"))).toList(),"impactedModels",models));
    }
}
