package kr.aod.mdm;

import java.security.Principal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static kr.aod.mdm.WordApi.*;

@RestController
@RequestMapping("/api/v1/settings")
class DomainGroupApi {
    private final Workflow flow;
    private final JdbcTemplate sql;
    private final WordMapper db;
    DomainGroupApi(Workflow flow,WordMapper db){
        this.flow=flow;
        this.sql=flow.jdbc();
        this.db=db;
    }
    record Classification(UUID id,String name) {}
    record Format(String kind,String value) {}
    record Rules(String minimum,String maximum,String unit,String currency,String category,List<Format> formats) {}
    record Group(UUID id,String name,String type,String description,UUID classId,String subtype,Rules rules) {}
    private static final tools.jackson.databind.json.JsonMapper JSON=tools.jackson.databind.json.JsonMapper.builder().build();
    private static final UUID BASIC=UUID.fromString("00000000-0000-0000-0000-000000000001");

    @PostMapping("/domain-classes")
    @Transactional
    Object saveClass(Principal user,@RequestBody Classification item){
        flow.require(user,"admin");
        db.serialize("settings:domain-groups");
        String name=trim(item.name);
        check(!name.isBlank()&&name.length()<=100,"분류명을 1~100자로 입력하세요.");
        UUID id=item.id==null?UUID.randomUUID():item.id;
        check(!BASIC.equals(id),"기본 분류명은 변경할 수 없습니다.");
        check(!sql.queryForObject("""
            SELECT EXISTS(SELECT FROM "TBED7090" WHERE lower("DOMN_GRP_CLS_NM")=lower(?) AND "DOMN_GRP_CLS_ID"<>?)
            """,Boolean.class,name,id),"이미 등록된 도메인그룹분류입니다.");
        if(item.id==null)sql.update("""
            INSERT INTO "TBED7090" ("DOMN_GRP_CLS_ID","DOMN_GRP_CLS_NM") VALUES(?,?)
            """,id,name);
        else check(sql.update("""
            UPDATE "TBED7090" SET "DOMN_GRP_CLS_NM"=? WHERE "DOMN_GRP_CLS_ID"=?
            """,name,id)==1,"분류를 찾을 수 없습니다.");
        return ok(id);
    }
    @PostMapping("/domain-classes/{id}/delete")
    @Transactional
    Object deleteClass(Principal user,@PathVariable UUID id){
        flow.require(user,"admin");
        db.serialize("settings:domain-groups");
        check(!BASIC.equals(id),"기본 분류는 삭제할 수 없습니다.");
        check(sql.update("""
            DELETE FROM "TBED7090" c WHERE c."DOMN_GRP_CLS_ID"=?
              AND NOT EXISTS(SELECT FROM "TBED7100" g WHERE g."DOMN_GRP_CLS_ID"=c."DOMN_GRP_CLS_ID")
              AND NOT EXISTS(SELECT FROM "TBST_DIVISION" d WHERE d."DOMN_GRP_CLS_ID"=c."DOMN_GRP_CLS_ID")
            """,id)==1,"하위 그룹이나 연결된 표준사전이 없는 분류만 삭제할 수 있습니다.");
        return ok(true);
    }
    private Rules normalized(Group group){
        String subtype=trim(group.subtype);
        check(("GROUP".equals(group.type)?Set.of("NUMERIC","FORMAT","TEXT"):Set.of("IDENTIFIER","CODE")).contains(subtype),
            "도메인 구분에 맞는 유형을 선택하세요.");
        Rules r=group.rules==null?new Rules("","","","","",List.of()):group.rules;
        if("NUMERIC".equals(subtype)){
            String min=trim(r.minimum),max=trim(r.maximum);
            check(List.of(min,max).stream().allMatch(v->v.isEmpty()||v.length()<=60&&v.matches("[+-]?[0-9]+(\\.[0-9]+)?")),"유효 범위에는 숫자를 입력하세요.");
            check(min.isEmpty()||max.isEmpty()||new java.math.BigDecimal(min).compareTo(new java.math.BigDecimal(max))<=0,
                "최소값은 최대값보다 클 수 없습니다.");
            check(trim(r.unit).length()<=60&&trim(r.currency).length()<=30,"단위 또는 통화가 너무 깁니다.");
            return new Rules(min,max,trim(r.unit),trim(r.currency),"",List.of());
        }
        if("CODE".equals(subtype)){
            check(Set.of("ANY","COMMON","INDIVIDUAL").contains(trim(r.category)),"코드구분을 선택하세요.");
            return new Rules("","","","",r.category,List.of());
        }
        var formats=new LinkedHashSet<Format>();
        if(r.formats!=null)for(var f:r.formats){
            check(f!=null&&Set.of("PATTERN","REGEX").contains(trim(f.kind))&&!trim(f.value).isEmpty()&&f.value.length()<=500,
                "유효형식의 종류와 내용을 입력하세요.");
            if("REGEX".equals(f.kind))try{
                java.util.regex.Pattern.compile(f.value);
            }catch(java.util.regex.PatternSyntaxException e){
                throw new Invalid(400,"VAL0001",(formats.size()+1)+"번째 정규식 문법을 확인하세요.");
            }
            check(formats.add(f),"동일한 유효형식이 중복되었습니다.");
        }
        return new Rules("","","","","",List.copyOf(formats));
    }
    record Dictionary(String code,String label,UUID classId,List<UUID> groupIds,Boolean create) {}

    static void addSettings(JdbcTemplate sql,Map<String,Object> result){
        result.put("domainClasses",sql.queryForList("""
            SELECT "DOMN_GRP_CLS_ID" AS id,"DOMN_GRP_CLS_NM" AS name FROM "TBED7090" ORDER BY "REG_DTM","DOMN_GRP_CLS_NM"
            """));
        var groups=sql.queryForList("""
            SELECT "DOMN_GRP_ID" AS id, "DOMN_GRP_NM" AS name, "DOMN_GRP_TYPE_CD" AS type,
                   "DOMN_GRP_CLS_ID" AS "classId", "DOMN_TYPE_CD" AS subtype, "RULE_CN"::text AS rules,
                   "DOMN_GRP_DESC" AS description, "BASIC_YN" AS basic
            FROM "TBED7100" ORDER BY "DOMN_GRP_SEQ"
            """);
        for(var group:groups)group.put("rules",JSON.readValue(group.get("rules").toString(),Map.class));
        result.put("domainGroups",groups);
        result.put("dictionaryClasses",sql.queryForList("""
            SELECT "STD_DIV_CD" AS code,"DOMN_GRP_CLS_ID" AS id FROM "TBST_DIVISION" WHERE "DOMN_GRP_CLS_ID" IS NOT NULL
            """));
        result.put("domainLinks",sql.queryForList("""
            SELECT "STD_DIV_CD" AS code, "DOMN_GRP_ID" AS id FROM "TBST_DIVISION_DOMN_GRP"
            """));
    }

    @PostMapping("/domain-groups")
    @Transactional
    Object saveGroup(Principal user,@RequestBody Group group){
        flow.require(user,"admin");
        String name=trim(group.name),type=trim(group.type),description=trim(group.description);
        check(!name.isEmpty()&&name.length()<=100&&name.chars().noneMatch(Character::isISOControl),
            "도메인그룹명을 1~100자로 입력하세요.");
        check(Set.of("GROUP","INDIVIDUAL").contains(type),"도메인 유형을 선택하세요.");
        check(description.length()<=1000,"설명은 1,000자 이내로 입력하세요.");
        db.serialize("settings:domain-groups");
        check(group.classId!=null&&sql.queryForObject("""
            SELECT EXISTS(SELECT FROM "TBED7090" WHERE "DOMN_GRP_CLS_ID"=?)
            """,Boolean.class,group.classId),"도메인그룹분류를 선택하세요.");
        Rules rules=normalized(group);
        UUID id=group.id==null?UUID.randomUUID():group.id;
        check(!sql.queryForObject("""
            SELECT EXISTS(SELECT FROM "TBED7100" WHERE lower("DOMN_GRP_NM")=lower(?) AND "DOMN_GRP_ID"<>? AND "DOMN_GRP_CLS_ID"=?)
            """,Boolean.class,name,id,group.classId),"같은 분류에 이미 등록된 도메인그룹명입니다.");
        if(group.id==null){
            sql.update("""
                INSERT INTO "TBED7100" ("DOMN_GRP_ID","DOMN_GRP_NM","DOMN_GRP_TYPE_CD","DOMN_GRP_DESC",
                  "DOMN_GRP_CLS_ID","DOMN_TYPE_CD","RULE_CN")
                VALUES (?,?,?,?,?,?,?::jsonb)
                """,id,name,type,description,group.classId,group.subtype,JSON.writeValueAsString(rules));
        }else{
            var rows=sql.queryForList("""
                SELECT "DOMN_GRP_NM" AS name,"BASIC_YN" AS basic,"DOMN_GRP_CLS_ID" AS cls FROM "TBED7100" WHERE "DOMN_GRP_ID"=? FOR UPDATE
                """,id);
            check(!rows.isEmpty(),"도메인그룹을 찾을 수 없습니다.");
            var old=rows.getFirst();
            if(!group.classId.equals(old.get("cls"))){
                check(!Boolean.TRUE.equals(old.get("basic"))&&!used(id,old.get("name").toString()),
                    "기본 그룹 또는 신청·등록 이력이 있는 그룹은 분류를 변경할 수 없습니다.");
                check(!legacyLink(id),"기존 표준사전에 직접 연결된 그룹은 분류를 변경할 수 없습니다.");
            }
            if(!name.equals(old.get("name"))){
                check(!Boolean.TRUE.equals(old.get("basic")),"기본 그룹은 이름을 변경할 수 없습니다.");
                check(!used(id,old.get("name").toString()),"신청 또는 등록 이력이 있는 그룹은 이름을 변경할 수 없습니다.");
                check(!sql.queryForObject("""
                    SELECT EXISTS(SELECT FROM "TBST_DIVISION_DOMN_GRP" a JOIN "TBST_DIVISION_DOMN_GRP" b USING("STD_DIV_CD")
                      JOIN "TBED7100" g ON g."DOMN_GRP_ID"=b."DOMN_GRP_ID"
                      WHERE a."DOMN_GRP_ID"=? AND lower(g."DOMN_GRP_NM")=lower(?) AND b."DOMN_GRP_ID"<>?)
                    """,Boolean.class,id,name,id),"연결된 표준사전에 같은 이름의 그룹이 있습니다.");
            }
            if(type.equals("INDIVIDUAL"))check(!sql.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM tbed_word_request WHERE target_cd='DOMAIN' AND detail->>'groupNm'=?
                    AND std_div_cd IN (SELECT "STD_DIV_CD" FROM "TBST_DIVISION_DOMN_GRP" WHERE "DOMN_GRP_ID"=?)
                    AND (current_yn OR status_cd IN ('APPLIED','IN_REVIEW','TEMP'))
                    GROUP BY std_div_cd,word_nm HAVING count(DISTINCT word_id)>1)
                """,Boolean.class,name,id),"여러 인포타입을 사용하는 도메인명이 있어 개별도메인으로 변경할 수 없습니다.");
            if(!"CODE".equals(group.subtype))check(!sql.queryForObject("""
                SELECT EXISTS(SELECT FROM tbed_word_request WHERE target_cd='CODE' AND detail->>'groupNm'=?
                  AND std_div_cd IN (SELECT "STD_DIV_CD" FROM "TBST_DIVISION_DOMN_GRP" WHERE "DOMN_GRP_ID"=?)
                  AND (current_yn OR status_cd IN ('APPLIED','IN_REVIEW','TEMP')))
                """,Boolean.class,name,id),"사용 중인 코드형 도메인그룹은 다른 유형으로 변경할 수 없습니다.");
            if("CODE".equals(group.subtype)&&!"ANY".equals(rules.category))check(!sql.queryForObject("""
                SELECT EXISTS(SELECT FROM tbed_word_request WHERE target_cd='CODE' AND detail->>'groupNm'=?
                  AND std_div_cd IN (SELECT "STD_DIV_CD" FROM "TBST_DIVISION_DOMN_GRP" WHERE "DOMN_GRP_ID"=?)
                  AND detail->>'category'<>? AND (current_yn OR status_cd IN ('APPLIED','IN_REVIEW','TEMP')))
                """,Boolean.class,name,id,rules.category),"기존 코드의 코드구분과 일치하지 않습니다.");
            sql.update("""
                UPDATE "TBED7100" SET "DOMN_GRP_NM"=?,"DOMN_GRP_TYPE_CD"=?,"DOMN_GRP_DESC"=?,
                  "DOMN_GRP_CLS_ID"=?,"DOMN_TYPE_CD"=?,"RULE_CN"=?::jsonb WHERE "DOMN_GRP_ID"=?
                """,name,type,description,group.classId,group.subtype,JSON.writeValueAsString(rules),id);
        }
        return ok(id);
    }

    private boolean used(UUID id,String name){
        return sql.queryForObject("""
            SELECT EXISTS(SELECT FROM "TBED7200" WHERE "DOMN_GRP_ID"=?) OR EXISTS(
              SELECT FROM tbed_word_request WHERE target_cd IN ('DOMAIN','CODE') AND detail->>'groupNm'=?
                AND std_div_cd IN(SELECT "STD_DIV_CD" FROM "TBST_DIVISION_DOMN_GRP" WHERE "DOMN_GRP_ID"=?))
            """,Boolean.class,id,name,id);
    }

    private boolean legacyLink(UUID id){
        return sql.queryForObject("""
            SELECT EXISTS(SELECT FROM "TBST_DIVISION_DOMN_GRP_LEGACY" WHERE "DOMN_GRP_ID"=?)
            """,Boolean.class,id);
    }

    @PostMapping("/domain-groups/{id}/delete")
    @Transactional
    Object remove(Principal user,@PathVariable UUID id){
        flow.require(user,"admin");
        db.serialize("settings:domain-groups");
        var names=sql.queryForList("""
            SELECT "DOMN_GRP_NM" FROM "TBED7100" WHERE "DOMN_GRP_ID"=? AND NOT "BASIC_YN" FOR UPDATE
            """,String.class,id);
        check(!names.isEmpty(),"삭제 가능한 도메인그룹을 선택하세요.");
        check(!legacyLink(id),"기존 표준사전에서 도메인그룹분류를 먼저 지정하세요.");
        check(!used(id,names.getFirst()),"신청 또는 등록 이력이 있는 그룹은 삭제할 수 없습니다.");
        return ok(sql.update("DELETE FROM \"TBED7100\" WHERE \"DOMN_GRP_ID\"=?",id));
    }

    @PostMapping("/division")
    @Transactional
    Object saveDictionary(Principal user,@RequestBody Dictionary dictionary){
        flow.require(user,"admin");
        String code=trim(dictionary.code),label=trim(dictionary.label);
        check(code.matches("[A-Z][A-Z0-9_]{0,7}")&&!label.isEmpty()&&label.length()<=60,
            "표준사전코드는 영문 대문자로 시작하는 8자 이내, 표준사전명은 1~60자로 입력하세요.");
        db.serialize("settings:domain-groups");
        db.serialize(code);
        boolean exists=sql.queryForObject("SELECT EXISTS(SELECT FROM tbst_division WHERE code=?)",Boolean.class,code);
        if(dictionary.create!=null)check(dictionary.create!=exists,exists?"이미 등록된 표준사전코드입니다.":"표준사전을 찾을 수 없습니다.");
        check(dictionary.groupIds==null,"도메인그룹분류를 선택하세요. 개별 그룹 지정은 지원하지 않습니다.");
        UUID cls=dictionary.classId;
        // Label-only updates from older clients retain their mapping.
        if(cls==null&&!exists&&dictionary.create==null)cls=BASIC;
        if(cls==null)check(exists&&dictionary.create==null,"도메인그룹분류를 선택하세요.");
        if(cls!=null){
            check(sql.queryForObject("""
                SELECT EXISTS(SELECT FROM "TBED7090" WHERE "DOMN_GRP_CLS_ID"=?)
                """,Boolean.class,cls),"도메인그룹분류를 확인하세요.");
            var selected=new HashSet<>(sql.queryForList("""
                SELECT "DOMN_GRP_ID" FROM "TBED7100" WHERE "DOMN_GRP_CLS_ID"=?
                """,UUID.class,cls));
            var used=sql.queryForList("""
                SELECT DISTINCT g."DOMN_GRP_ID" AS id,g."DOMN_GRP_NM" AS name
                FROM tbed_word_request w JOIN "TBED7100" g ON g."DOMN_GRP_NM"=w.detail->>'groupNm'
                JOIN "TBST_DIVISION_DOMN_GRP" m ON m."DOMN_GRP_ID"=g."DOMN_GRP_ID" AND m."STD_DIV_CD"=w.std_div_cd
                WHERE w.std_div_cd=? AND w.target_cd IN ('DOMAIN','CODE')
                  AND (w.current_yn OR w.status_cd IN ('TEMP','APPLIED','IN_REVIEW'))
                """,code);
            for(var g:used)check(selected.contains(g.get("id")),"등록 또는 신청 중인 도메인그룹은 해제할 수 없습니다. ("+g.get("name")+")");
        }
        sql.update("INSERT INTO tbst_division(code,label) VALUES(?,?) ON CONFLICT(code) DO UPDATE SET label=excluded.label",code,label);
        if(cls!=null){
            sql.update("""
                UPDATE "TBST_DIVISION" SET "DOMN_GRP_CLS_ID"=? WHERE "STD_DIV_CD"=?
                """,cls,code);
            sql.update("""
                DELETE FROM "TBST_DIVISION_DOMN_GRP_LEGACY" WHERE "STD_DIV_CD"=?
                """,code);
        }
        return ok(1);
    }
}
