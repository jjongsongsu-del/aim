package kr.aod.mdm;

import java.util.*;
import java.util.stream.Collectors;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.DeserializationFeature;
import static kr.aod.mdm.WordApi.*;
import org.springframework.stereotype.Component;

/** Translation between the common revision model and the v1.3 public field names. */
@Component
class StandardContract {
    final WordMapper db;
    final Workflow workflow;
    final JsonMapper json=JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    final CustomFields custom;
    StandardContract(WordMapper db,Workflow workflow,CustomFields custom){this.db=db;this.workflow=workflow;this.custom=custom;}
    static String kind(String resource,String proposed){
        String expected=switch(resource){
            case "words"->"WORD";case "domains"->"DOMAIN";case "terms"->"TERM";case "codes"->"CODE";
            case "aliases"->"FORBIDDEN".equals(proposed)?"FORBIDDEN":"SYNONYM";
            default->throw new Invalid(400,"CMN0002","표준대상이 올바르지 않습니다.");
        };
        check(proposed==null||expected.equals(proposed),"경로와 표준대상이 일치하지 않습니다.");
        return expected;
    }
    static String read(Map<String,Object> map,String key,String alt){
        return Objects.toString(map.getOrDefault(key,alt),"").strip();
    }
    static String code(String c){return switch(c){case "HIERARCHY"->"TREE";case "INTEGRATED"->"MERGE";default->c;};}
    static boolean yn(Map<String,Object> data,String key,boolean fallback){
        if(!data.containsKey(key))return fallback;
        check("Y".equals(data.get(key))||"N".equals(data.get(key)),key+" 값은 Y/N입니다.");
        return "Y".equals(data.get(key));
    }
    Form form(String resource,Map<String,Object> data){
        String k=kind(resource,(String)data.get("targetTypeCd"));
        boolean flat=!data.containsKey("detail");
        boolean delete="DELETE".equals(data.get("applyType"));
        if(flat&&!delete){
            String required=switch(k){
                case "WORD"->"classYn synonymYn wordDesc";
                case "DOMAIN"->"domainGrpNm domainNm dataTypeCd dataLen classLimitYn personalInfoYn encryptYn screenUseYn maskingYn autoRegYn domainDesc";
                case "TERM"->"termNm engAbbrNm wordList domainId termDesc personalInfoYn encryptYn screenUseYn maskingYn";
                default->"";
            };
            for(String field:required.split(" "))if(!field.isEmpty())check(!read(data,field,"").isBlank(),field+" 필수값을 입력하세요.");
            if(k.equals("TERM")&&!(data.get("wordList") instanceof List<?>))throw new Invalid(400,"T0003","구성 단어 목록을 확인하세요.");
            if(k.equals("DOMAIN")&&"Y".equals(data.get("classLimitYn"))&&read(data,"classWord","").isBlank())
                throw new Invalid(400,"D0002","분류어를 입력하세요.");
        }
        if(Boolean.FALSE.equals(data.get("duplicateChecked"))&&"APPLIED".equals(data.get("statusCd"))&&!delete)
            throw new Invalid(400,"VAL0002","중복 확인을 먼저 수행하세요.");
        data.put("targetTypeCd",k);data.putIfAbsent("classYn","N");
        if(!k.equals("WORD")){
            data.putIfAbsent("wordNm",data.get(k.equals("TERM")?"termNm":"domainNm"));
            data.putIfAbsent("wordDesc",data.get(k.equals("TERM")?"termDesc":"domainDesc"));
            data.putIfAbsent("refWordId",data.get(k.equals("TERM")?"refTermId":"refDomainId"));
        }
        Word old=null;
        if(!"NEW".equals(data.get("applyType"))&&data.get("refWordId")!=null){
            old=found(db.current(UUID.fromString(data.get("refWordId").toString()).toString()));
            data.putIfAbsent("baseId",old.reqId());data.putIfAbsent("wordNm",old.wordNm());
            data.putIfAbsent("engAbbrNm",old.engAbbrNm());data.putIfAbsent("engNm",old.engNm());
        }
        if(k.equals("WORD")){
            var word=new Attributes();
            if(data.get("detail") instanceof Map<?,?> detail)
                word.custom=json.convertValue(detail,Attributes.class).custom;
            boolean fallback=data.get("detail") instanceof Map<?,?> detail?Boolean.TRUE.equals(detail.get("synonym")):old!=null&&old.detail().synonym;
            word.synonym=yn(data,"synonymYn",fallback);
            data.put("detail",word);
        }
        if(!data.containsKey("detail")){
            var d=old==null?new Attributes():old.detail();
            d.groupNm=read(data,"domainGrpNm",d.groupNm);d.dataType=read(data,"dataTypeCd",d.dataType);
            d.length=Integer.parseInt(read(data,"dataLen",""+d.length));d.scale=Integer.parseInt(read(data,"decLen",""+d.scale));
            d.storage=read(data,"storeFormat",d.storage);d.display=read(data,"displayFormat",d.display);
            d.minimum=read(data,"minVal",d.minimum);d.maximum=read(data,"maxVal",d.maximum);d.unit=read(data,"unit",d.unit);
            d.domainId=read(data,"domainId",d.domainId);d.parentId=read(data,"parentId",d.parentId);
            if(data.containsKey("codeSources"))d.codeSources=json.convertValue(data,Attributes.class).codeSources;
            d.category=read(data,"codeDivCd",d.category);d.codeType=code(read(data,"codeTypeCd",d.codeType));
            d.personal=yn(data,"personalInfoYn",d.personal);d.encrypt=yn(data,"encryptYn",d.encrypt);
            d.mask=yn(data,"maskingYn",d.mask);d.visible=yn(data,"screenUseYn",d.visible);
            d.restrictClass=yn(data,"classLimitYn",d.restrictClass);d.autoTerm=yn(data,"autoRegYn",d.autoTerm);
            if(data.get("wordList") instanceof List<?> list){
                var sorted=new TreeMap<Integer,String>();
                for(var item:list){
                    check(item instanceof Map,"구성단어 형식을 확인하세요.");
                    var m=(Map<?,?>)item;
                    int order=Integer.parseInt(String.valueOf(m.get("wordOrd")));
                    check(order>0&&sorted.put(order,String.valueOf(m.get("wordId")))==null,"단어 순서 오류");
                }
                if(sorted.isEmpty()||sorted.lastKey()!=sorted.size())throw new Invalid(400,"T0003","구성 순번은 1부터 연속으로 지정하세요.");
                d.parts=new ArrayList<>(sorted.values());
            }
            if(data.get("classWord")!=null&&d.restrictClass){
                var cat=db.catalog(read(data,"stdDivCd",""));
                d.classifiers=Arrays.stream(data.get("classWord").toString().split(",")).map(n->BulkApi.lookup(cat,n,"WORD")).toList();
            }
            if(d.autoTerm&&d.parts.isEmpty()&&!"DELETE".equals(data.get("applyType"))){
                var paths=new Catalog(db.catalog(read(data,"stdDivCd",""))).segment(read(data,"wordNm",""));
                if(!paths.isEmpty())d.parts=paths.getFirst().stream().map(Word::wordId).toList();
            }
            data.put("detail",d);
        }
        var form=json.convertValue(data,Form.class);
        if(flat&&data.containsKey("custom"))form.detail().custom=json.convertValue(data,Attributes.class).custom;
        return form;
    }
    Map<String,Object> row(Word w){
        Map<String,Object> map=new LinkedHashMap<>(json.convertValue(w,Map.class));
        var d=w.detail();
        map.put("synonymYn",d.synonym?"Y":"N");
        map.put("personalInfoYn",d.personal?"Y":"N");map.put("encryptYn",d.encrypt?"Y":"N");
        map.put("screenUseYn",d.visible?"Y":"N");map.put("maskingYn",d.mask?"Y":"N");
        map.put("classLimitYn",d.restrictClass?"Y":"N");map.put("autoRegYn",d.autoTerm?"Y":"N");
        map.put("itemNm",w.wordNm());map.put("nm",w.wordNm());map.put("id",w.wordId());map.put("desc",w.wordDesc());
        map.put("infoTypeNm",d.infoType);map.put("domainGrpNm",d.groupNm);map.put("dataTypeCd",d.dataType);
        map.put("dataLen",d.length);map.put("decLen",d.scale);map.put("storeFormat",d.storage);map.put("displayFormat",d.display);
        map.put("createdDtm",w.applyDtm());map.put("updatedDtm",w.processedDtm());map.put("forbiddenYn","FORBIDDEN".equals(w.targetTypeCd())?"Y":"N");
        if(Set.of("DOMAIN","CODE").contains(w.targetTypeCd())){
            map.put("domainId",w.wordId());map.put("domainNm",w.wordNm());map.put("domainDesc",w.wordDesc());
        }
        if(w.targetTypeCd().equals("CODE")){
            map.put("codeSources",d.codeSources);
            map.put("codeDomainId",w.wordId());map.put("codeDivCd",d.category);
            map.put("codeTypeCd",switch(d.codeType){case "TREE"->"HIERARCHY";case "MERGE"->"INTEGRATED";default->d.codeType;});
        }
        if(w.targetTypeCd().equals("TERM")){
            map.put("wordList",java.util.stream.IntStream.range(0,d.parts.size()).mapToObj(i->Map.of("wordId",d.parts.get(i),"wordOrd",i+1)).toList());
            map.put("termId",w.wordId());map.put("termNm",w.wordNm());map.put("termDesc",w.wordDesc());map.put("domainId",d.domainId);
        }
        return map;
    }
    List<Map<String,Object>> page(List<Word> rows,boolean history,String actor){
        var users=new HashMap<String,Map<String,Object>>();
        workflow.jdbc().queryForList("SELECT login,display_nm,dept FROM tbst_person").forEach(p->users.put((String)p.get("login"),p));
        var out=new ArrayList<Map<String,Object>>();
        var staged=rows.stream().anyMatch(w->"TEMP".equals(w.statusCd()))?db.stagedIds(actor):Set.<String>of();
        for(var w:rows){
            var m=row(w);
            if(staged.contains(w.reqId()))m.put("staged",true);
            if(!history&&!"TEMP".equals(w.statusCd())&&!"APPROVED".equals(w.statusCd())){
                var sheets=workflow.jdbc().queryForList("SELECT sheet_id FROM mdm_sheet_item WHERE req_id=?::uuid AND sheet_id IS NOT NULL",Long.class,w.reqId());
                if(!sheets.isEmpty())m.put("sheetId",sheets.getFirst());
            }
            var person=users.getOrDefault(w.applicant(),Map.of());
            m.put("applicantNm",person.getOrDefault("display_nm",w.applicant()));m.put("applicantDeptNm",person.get("dept"));
            if(Set.of("APPLIED","IN_REVIEW").contains(w.statusCd())){
                var seq=workflow.jdbc().queryForList("SELECT step_no FROM tbst_turn WHERE req_id=?::uuid AND owner_id=?",Integer.class,w.reqId(),actor);
                if(!seq.isEmpty()){
                    m.put("myOrderSeq",seq.getFirst());
                    m.putAll(workflow.jdbc().queryForMap("SELECT step_nm AS \"stepName\",step_type AS \"stepType\",vote_rule AS \"voteRule\" FROM mdm_step WHERE req_id=?::uuid AND step_no=? AND owner_id=?",w.reqId(),seq.getFirst(),actor));
                }
            }
            if(history){
                m.put("histId",w.reqId());m.put("changedBy",w.processor()==null?w.applicant():w.processor());
                m.put("changedDtm",w.processedDtm()==null?w.applyDtm():w.processedDtm());
                var before=w.baseId()==null?Map.<String,Object>of():fields(db.revision(w.baseId()));
                var after=w.applyType().equals("DELETE")?Map.<String,Object>of():fields(w);
                var names=new TreeSet<>(before.keySet());names.addAll(after.keySet());
                var changes=new ArrayList<Map<String,Object>>();
                for(String key:names)if(!Objects.equals(before.get(key),after.get(key))){
                    Map<String,Object> change=new LinkedHashMap<>();change.put("fieldNm",switch(key){
                        case "length"->"dataLen";case "scale"->"decLen";case "groupNm"->"domainGrpNm";case "dataType"->"dataTypeCd";
                        case "synonym"->"synonymYn";case "personal"->"personalInfoYn";case "encrypt"->"encryptYn";
                        case "visible"->"screenUseYn";case "mask"->"maskingYn";case "autoTerm"->"autoRegYn";
                        case "restrictClass"->"classLimitYn";case "classifiers"->"classWord";
                        case "storage"->"storeFormat";case "display"->"displayFormat";case "parts"->"wordList";
                        case "wordNm"->w.targetTypeCd().equals("TERM")?"termNm":Set.of("DOMAIN","CODE").contains(w.targetTypeCd())?"domainNm":key;
                        case "wordDesc"->w.targetTypeCd().equals("TERM")?"termDesc":Set.of("DOMAIN","CODE").contains(w.targetTypeCd())?"domainDesc":key;
                        default->key;});
                    change.put("beforeVal",historyValue(before.get(key)));change.put("afterVal",historyValue(after.get(key)));changes.add(change);
                }
                m.put("changedFields",changes);
            }
            out.add(m);
        }
        return out;
    }
    private String historyValue(Object value){
        if(value==null)return null;
        if(value instanceof Boolean b)return b?"Y":"N";
        if(value instanceof Collection<?>||value instanceof Map<?,?>)return json.writeValueAsString(value);
        return value.toString();
    }
    Map<String,Object> fields(Word w){
        Map<String,Object> fields=new LinkedHashMap<>(json.convertValue(w.detail(),Map.class));
        fields.remove("custom");
        fields.remove("autoTermCustom");
        if(w.detail().autoTerm&&!w.detail().autoTermCustom.isEmpty())for(var f:custom.standard("TERM"))
            if(w.detail().autoTermCustom.containsKey(f.id()))fields.put("자동 등록 용어 · "+f.head(),w.detail().autoTermCustom.get(f.id()));
        var values=w.detail().custom;
        if(!values.isEmpty())for(var f:custom.standard(w.targetTypeCd()))
            if(values.containsKey(f.id()))fields.put("사용자정의 · "+f.head(),values.get(f.id()));
        fields.put("wordNm",w.wordNm());fields.put("engNm",w.engNm());fields.put("engAbbrNm",w.engAbbrNm());
        fields.put("wordDesc",w.wordDesc());fields.put("classYn",w.classYn());
        return fields;
    }
}
