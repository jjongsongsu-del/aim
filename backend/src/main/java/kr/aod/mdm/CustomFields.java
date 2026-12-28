package kr.aod.mdm;

import java.security.Principal;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.annotation.RequestScope;
import tools.jackson.databind.json.JsonMapper;
import static kr.aod.mdm.WordApi.*;

@Component
@RequestScope
class CustomFields {
    record Field(String id,String head,String type,List<String> options,boolean multi,
                 boolean required,boolean enabled,int maxLength,String hint) {}
    record Schema(long revision,List<Field> fields) {}
    static final List<String> STANDARD=List.of("WORD","TERM","DOMAIN","CODE");
    static final List<String> FIELD_TARGETS=List.of("WORD","TERM","DOMAIN","CODE","FORBIDDEN","SYNONYM");
    private static final Map<String,List<String>> TARGETS=Map.of("STANDARD",FIELD_TARGETS);
    private final Workflow flow;
    private final JsonMapper json=JsonMapper.builder().build();
    private final Map<String,Schema> cache=new HashMap<>();
    CustomFields(Workflow flow){this.flow=flow;}

    private String key(String module,String target){
        check(TARGETS.getOrDefault(module,List.of()).contains(target),"속성 적용 대상을 확인하세요.");
        return module+"."+target;
    }

    Schema read(String module,String target){
        return cache.computeIfAbsent(key(module,target),scope->flow.jdbc().query("""
            SELECT "REV_NO","FIELD_LIST"::text FROM "TBST_CUSTOM_FIELD" WHERE "SCOPE_CD"=?
            """,(r,i)->new Schema(r.getLong(1),List.of(json.readValue(r.getString(2),Field[].class))),scope)
            .stream().findFirst().orElse(new Schema(0,List.of())));
    }
    Map<String,Schema> list(String module){
        check(TARGETS.containsKey(module),"업무 구분을 확인하세요.");
        var result=new LinkedHashMap<String,Schema>();
        for(var t:TARGETS.get(module))result.put(t,read(module,t));
        return result;
    }
    List<Field> standard(String target){
        return FIELD_TARGETS.contains(target)?read("STANDARD",target).fields:List.of();
    }
    List<Field> active(String target){
        return standard(target).stream().filter(Field::enabled).toList();
    }
    private static String normalize(String head){
        return head.replaceAll("\\s","").toUpperCase(Locale.ROOT);
    }
    Schema save(String module,String target,Schema input,String actor){
        String scope=key(module,target);
        Schema old=read(module,target);
        fresh(old.revision==input.revision);
        check(input.fields!=null&&input.fields.size()<=100,"대상별 최대 100개까지 정의할 수 있습니다.");
        var known=new HashSet<String>();
        for(var f:old.fields)known.add(f.id);
        var names=new HashSet<String>();
        if(module.equals("STANDARD")){
            var headers=BulkApi.HEADERS.getOrDefault(target+"_BATCH",
                List.of("단어명","영문명","영문약어명","설명","대응 표준단어"));
            for(String title:headers)names.add(normalize(title));
            names.addAll(List.of("표준구분","표준대상","항목명","영문약어","분류어","도메인그룹","구성단어(쉼표)","상태","신청일시"));
        }
        var fields=new ArrayList<Field>();
        for(Field f:input.fields){
            check(f!=null,"정의가 비어 있습니다.");
            String id=trim(f.id),head=trim(f.head),type=trim(f.type);
            if(id.isEmpty())id=UUID.randomUUID().toString();
            else check(known.remove(id),"다른 대상의 속성이거나 중복된 ID입니다.");
            check(!head.isBlank()&&head.length()<=50&&!head.matches("(?s).*[\\p{Cntrl}*].*")&&!head.contains("(필수)"),
                "HEAD는 별표·제어문자·(필수)를 제외한 1~50자로 입력하세요.");
            check(names.add(normalize(head)),"기본 항목 또는 다른 HEAD와 중복됩니다. "+head);
            check(Set.of("INPUT","TEXTAREA","COMBO","RADIO","CHECKBOX").contains(type),"항목 유형을 확인하세요.");
            boolean text=type.equals("INPUT")||type.equals("TEXTAREA");
            var options=new LinkedHashSet<String>();
            if(!text){
                check(f.options!=null&&!f.options.isEmpty()&&f.options.size()<=100,head+" 선택 목록을 1~100개 입력하세요.");
                for(var raw:f.options){
                    String label=trim(raw);
                    check(!label.isEmpty()&&label.length()<=100&&!label.matches("(?s).*[|,\\p{Cntrl}].*")&&options.add(label),
                        head+" 선택값은 중복, 쉼표, | 없이 1~100자로 입력하세요.");
                }
            }
            check(!text||f.maxLength>=1&&f.maxLength<=2000,head+" 최대 길이는 1~2,000자입니다.");
            check(trim(f.hint).length()<=200,"도움말은 200자까지 입력하세요.");
            fields.add(new Field(id,head,type,List.copyOf(options),type.equals("CHECKBOX")&&f.multi,
                f.required,f.enabled,text?f.maxLength:200,trim(f.hint)));
        }
        check(known.isEmpty(),"등록한 속성은 사용 해제로 보존하세요.");
        int updated=flow.jdbc().update("""
            INSERT INTO "TBST_CUSTOM_FIELD"("SCOPE_CD","REV_NO","FIELD_LIST","REGR_ID")
            VALUES (?,1,?::jsonb,?)
            ON CONFLICT ("SCOPE_CD") DO UPDATE SET "REV_NO"="TBST_CUSTOM_FIELD"."REV_NO"+1,
              "FIELD_LIST"=excluded."FIELD_LIST","UPDR_ID"=excluded."REGR_ID","UPD_DTM"=now()
            WHERE "TBST_CUSTOM_FIELD"."REV_NO"=?
            """,scope,json.writeValueAsString(fields),actor,input.revision);
        fresh(updated==1);
        cache.remove(scope);
        return read(module,target);
    }

    void validate(String kind,Attributes detail,boolean required,Attributes prior){
        var values=detail.custom;
        check(values!=null,"사용자정의속성 형식을 확인하세요.");
        var result=new LinkedHashMap<String,String>();
        var unknown=new HashSet<>(values.keySet());
        for(Field f:standard(kind)){
            unknown.remove(f.id);
            String previous=prior==null?"":trim(prior.custom.get(f.id));
            String value=values.containsKey(f.id)?trim(values.get(f.id)):previous;
            if(!f.enabled){
                if(!previous.isEmpty())result.put(f.id,previous);
                continue;
            }
            check(!required||!f.required||!value.isEmpty(),f.head+" 항목은 필수입니다.");
            if(value.isEmpty())continue;
            if(f.options.isEmpty()){
                check(value.length()<=f.maxLength,f.head+" 항목은 "+f.maxLength+"자까지 입력하세요.");
                check(!f.type.equals("INPUT")||!value.matches("(?s).*[\\r\\n].*"),f.head+" 항목은 한 줄로 입력하세요.");
            }else{
                var choices=Arrays.stream(value.split("[|,]",-1)).map(String::strip).toList();
                check((f.multi||choices.size()==1)&&new HashSet<>(choices).size()==choices.size()
                    &&f.options.containsAll(choices),f.head+" 선택값을 확인하세요. "+String.join(", ",f.options));
                value=String.join("|",f.options.stream().filter(choices::contains).toList());
            }
            result.put(f.id,value);
        }
        check(unknown.isEmpty(),"사용자정의속성 목록이 변경되었습니다. 화면을 다시 열어 주세요.");
        detail.custom=result;
    }
}

@RestController
@RequestMapping("/api/v1/custom-fields")
class CustomFieldApi {
    private final CustomFields fields;
    private final Workflow flow;
    CustomFieldApi(CustomFields fields,Workflow flow){this.fields=fields;this.flow=flow;}
    @GetMapping("/{module}")
    Object list(@PathVariable String module){return ok(fields.list(module));}
    @PostMapping("/{module}/{target}")
    @Transactional
    Object save(Principal actor,@PathVariable String module,@PathVariable String target,@RequestBody CustomFields.Schema form){
        flow.require(actor,"admin");
        return ok(fields.save(module,target,form,actor.getName()));
    }
}
