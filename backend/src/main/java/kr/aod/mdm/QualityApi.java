package kr.aod.mdm;

import java.security.Principal;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;
import static kr.aod.mdm.WordApi.*;

@RestController
@RequestMapping("/api/v1/quality/{div}")
class QualityApi {
    private final Workflow flow;
    private final WordMapper db;
    private final WordRules words;
    private final WordApi api;
    private final JsonMapper json;
    QualityApi(Workflow flow, WordMapper db, WordRules words, WordApi api, JsonMapper json){
        this.flow=flow; this.db=db; this.words=words; this.api=api; this.json=json;
    }
    @ExceptionHandler({Invalid.class, IllegalArgumentException.class})
    ResponseEntity<?> error(Exception e){return api.error(e);}

    record Rule(String id,String kind,String label,String help){}
    static final List<Rule> rules=new ArrayList<>();
    static void add(String kind,String id,String label,String help){
        rules.add(new Rule(kind+"."+id,kind,label,help));
    }
    static {
        for(String k:CustomFields.STANDARD){
            add(k,"required","필수 항목 누락","기본 필수 항목과 사용 중인 필수 사용자정의속성");
            add(k,"description","설명 품질","설명 최소 글자 수와 이름을 그대로 쓴 설명");
            add(k,"duplicate","중복 검사",switch(k){
                case "WORD"->"단어명과 영문약어명이 모두 동일";
                case "DOMAIN"->"도메인명·타입·길이·소수점이 모두 동일";
                default->"동일한 이름이 두 건 이상";
            });
        }
        add("WORD","homonym","동음이의어","같은 단어명에 서로 다른 영문약어명");
        add("WORD","synonym","이음동의어","같은 영문약어명에 서로 다른 단어명");
        add("WORD","length","단어명 길이","단어사전의 최소·최대 길이 및 글자·바이트 기준");
        add("WORD","allowed","허용 문자","한글·대소문자·숫자·특수문자 허용 기준");
        add("WORD","verb","동사형 단어","동사형 패턴과 단어사전의 예외 목록");
        add("WORD","abbr","영문약어 길이·형식","약어 최소·최대 길이와 영문 대문자·숫자");
        add("WORD","mapping","분류어와 도메인 매핑","분류어 여부 값 및 분류어와 도메인·코드의 연결");
        add("WORD","banned","금칙어 사용","등록된 금칙어와 동일한 단어명");
        add("TERM","similar","유사용어","구성 단어가 같고 순서가 다른 용어");
        add("TERM","mapping","도메인 오매핑","도메인 존재 여부, 분류어 제한, 용어 끝말과 도메인그룹");
        add("TERM","split","용어 분할","단어사전의 단어로 용어명 전체를 구성하는지 검사");
        add("TERM","abbr","영문약어 조합","구성 단어의 약어를 밑줄로 연결한 결과와 비교");
        add("TERM","homonym","동음이의어 사용","구성 단어 중 둘 이상의 약어를 가진 단어");
        add("TERM","classifier","끝 단어 분류어","마지막 구성 단어의 분류어 여부");
        for(String k:List.of("DOMAIN","CODE")){
            add(k,"type","데이터타입","허용된 데이터타입 목록과 비교");
            add(k,"length","데이터길이","타입별 길이 필수 여부와 양의 정수 검사");
            add(k,"scale","소수점길이","정수 여부, 데이터타입 적합성 및 전체 길이와 비교");
            add(k,"group","도메인그룹 매핑","등록된 그룹과 이름 끝말 규칙 확인");
            add(k,"range","값 범위","최소값·최대값의 숫자 형식과 대소 관계");
        }
        add("CODE","category","코드구분과 유형","공통·개별 구분과 공통코드 유형");
        add("CODE","values","공통코드 유효값","필수값·중복·길이·유효기간 및 상위값 순환");
        add("CODE","sources","참조·통합 코드","원본 공통코드 개수, 존재 여부 및 순환 참조");
        add("CODE","links","개별코드 연결","코드테이블·코드컬럼·코드ID 누락과 중복");
        add("CODE","abbr","영문약어 조합","도메인명 구성 단어의 약어와 비교");
    }
    record Config(long revision,Map<String,String> levels,int minDescription,
                  Map<String,String> types,Map<String,String> suffixes){
        static Config defaults(){
            var levels=new LinkedHashMap<String,String>();
            for(var rule:rules)levels.put(rule.id,
                Set.of("WORD.homonym","WORD.synonym","WORD.mapping","TERM.homonym","TERM.similar").contains(rule.id)?"WARN":"ERROR");
            var types=new LinkedHashMap<String,String>();
            for(String key:List.of("VARCHAR","CHAR","NUMBER","NUMERIC","DATE","DATETIME"))
                types.put(key,switch(key){case "NUMBER","NUMERIC"->"DECIMAL";case "DATE","DATETIME"->"OPTIONAL";default->"LENGTH";});
            var suffixes=new LinkedHashMap<String,String>();
            for(String group:List.of("명","내용","주소","수량","금액","율","날짜","번호","분류","코드","기타"))
                suffixes.put(group,switch(group){
                    case "코드"->"코드,여부,유무";case "날짜"->"날짜,일자,일시";case "율"->"율,률";
                    case "명"->"명,명칭,이름";case "수량"->"수량,건수";case "기타"->"";default->group;
                });
            return new Config(0,levels,5,types,suffixes);
        }
        void validate(){
            var base=defaults();
            check(levels!=null&&levels.keySet().equals(base.levels.keySet())&&
                levels.values().stream().allMatch(v->v!=null&&List.of("ERROR","WARN","OFF").contains(v)),"점검 항목과 수준을 확인하세요.");
            check(minDescription>=1&&minDescription<=2000,"설명 최소 길이는 1~2,000자입니다.");
            check(types!=null&&types.keySet().equals(base.types.keySet())&&types.values().stream().allMatch(v->
                v!=null&&Set.of("LENGTH","DECIMAL","OPTIONAL","OFF").contains(v))&&types.values().stream().anyMatch(v->!"OFF".equals(v)),"데이터타입 기준을 확인하세요.");
            check(suffixes!=null&&suffixes.keySet().equals(base.suffixes.keySet()),"도메인그룹을 확인하세요.");
            var seen=new HashSet<String>();
            for(String text:suffixes.values()){
                check(text!=null&&text.length()<=500,"그룹별 끝말은 500자 이내입니다.");
                if(text.isBlank())continue;
                for(String token:text.split(",",-1))
                    check(!token.isBlank()&&seen.add(token.strip()),"끝말은 비어 있거나 중복될 수 없습니다. "+token);
            }
        }
    }
    private Config read(String div){
        var rows=flow.jdbc().query("SELECT \"QUALITY_RULE_CN\"::text FROM \"TBST_DIVISION\" WHERE \"STD_DIV_CD\"=?",
            (rs,n)->rs.getString(1)==null?Config.defaults():json.readValue(rs.getString(1),Config.class),div);
        check(rows.size()==1,"표준구분을 확인하세요.");
        return rows.getFirst();
    }
    @GetMapping
    Object settings(Principal u,@PathVariable String div){
        flow.require(u,"writer","reviewer","inspector","admin");
        var p=words.read(div);
        return ok(Map.of("config",read(div),"rules",rules,"word",Map.of(
            "nameMin",p.nameMin(),"nameMax",p.nameMax(),"unit",p.unit(),"min",p.min(),"max",p.max(),
            "characters",String.join(" ",p.hangul()?"한글":"",p.upper()?"대문자":"",p.lower()?"소문자":"",p.digits()?"숫자":"",p.special()).strip())));
    }
    @PostMapping("/settings")
    @Transactional
    Object save(Principal u,@PathVariable String div,@RequestBody Config input){
        flow.require(u,"admin");
        input.validate();
        var next=new Config(input.revision+1,input.levels,input.minDescription,input.types,input.suffixes);
        int changed=flow.jdbc().update("""
            UPDATE "TBST_DIVISION" SET "QUALITY_RULE_CN"=?::jsonb, "QUALITY_REV_NO"="QUALITY_REV_NO"+1
            WHERE "STD_DIV_CD"=? AND "QUALITY_REV_NO"=?
            """,json.writeValueAsString(next),div,input.revision);
        if(changed!=1)throw new Invalid(409,"CONFLICT","기준이 변경되었습니다. 다시 불러온 후 저장하세요.");
        return ok(next);
    }
    @PostMapping("/run")
    Object run(Principal u,@PathVariable String div,@RequestParam String source,
               @RequestParam List<String> selected,@RequestParam long revision,
               @RequestParam(required=false) List<MultipartFile> files){
        flow.require(u,"writer","reviewer","inspector","admin");
        var config=read(div);
        if(revision!=config.revision)throw new Invalid(409,"CONFLICT","관리자가 기준을 변경했습니다. 점검 기준을 새로고침하세요.");
        check(!selected.isEmpty()&&selected.stream().allMatch(id->config.levels.containsKey(id)&&!"OFF".equals(config.levels.get(id))),"사용 중인 점검 항목을 선택하세요.");
        check(Set.of("CATALOG","EXCEL").contains(source),"점검 대상을 확인하세요.");
        var upload=source.equals("EXCEL")?QualityWorkbook.read(files,div,flow.jdbc().queryForObject("SELECT label FROM tbst_division WHERE code=?",String.class,div)):null;
        return ok(new StandardAudit(config,words.read(div),api.fields(),new HashSet<>(selected)).run(db.catalog(div),upload));
    }
}
