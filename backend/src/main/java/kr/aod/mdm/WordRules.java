package kr.aod.mdm;

import java.security.Principal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;
import static kr.aod.mdm.WordApi.*;

@RestController
@RequestMapping("/api/v1")
class WordRules {
    private final Workflow flow;
    private final WordMapper db;
    private final JsonMapper json;
    WordRules(Workflow flow, WordMapper db, JsonMapper json){
        this.flow=flow; this.db=db; this.json=json;
    }

    record Policy(boolean hangul, boolean upper, boolean lower, boolean digits, String special,
        int nameMin, int nameMax, String unit, boolean homonyms, boolean synonyms,
        int min, int preferred, int max, boolean shortNames, boolean conjunctions,
        String pairs, String dictionary, String verbs, String nouns) {
        static Policy defaults(){
            return new Policy(true,true,false,true,"",1,100,"CHAR",false,true,
                1,5,6,true,true,"AUTO",
                "TRAFFIC=TR\nCARD=CD\nRELATION=REL\nCOMPANY=CO\nAPPLICATION PROGRAMMING INTERFACE=API\nINFORMATION TECHNOLOGY=IT\nUNIFORM RESOURCE LOCATOR=URL\nDATABASE=DB\nIDENTIFIER=ID",
                "하다,되다,가다,오다,읽다,먹다,걷다,달리다,놀다,사다,팔다,자다,고치다,찾다,보내다,열다,닫다,쓰다,보다,받다,주다,만들다,사용하다,처리하다,등록하다,수정하다,삭제하다,저장하다","");
        }
        boolean accepts(int c){
            return hangul && c>='가' && c<='힣' || upper && c>='A' && c<='Z'
                || lower && c>='a' && c<='z' || digits && c>='0' && c<='9' || special.indexOf(c)>=0;
        }
        Map<String,Convention> conventions(){
            var entries=new LinkedHashMap<String,Convention>();
            for(String line:dictionary.lines().toList()){
                if(line.isBlank())continue;
                String[] parts=line.split("=",-1);
                check(parts.length==2||parts.length==3,"관용 약어 형식을 확인하세요. 예) CUSTOMER=CUST=고객,거래처");
                String eng=normalize(parts[0]), value=parts[1].strip();
                check(eng.matches("[A-Z0-9]+( [A-Z0-9]+)*") && eng.length()<=160 && value.matches("[A-Z0-9]{1,30}"),"관용 영문명 또는 약어를 확인하세요. "+line);
                var names=parts.length==3?words(parts[2]):Set.<String>of();
                check(parts.length==2 || names.size()>=2,"공유할 유사어를 두 개 이상 지정하세요.");
                check(entries.put(eng,new Convention(value,names))==null,"관용 영문명이 중복됩니다. "+eng);
            }
            return entries;
        }
        void validate(){
            check("BYTE".equals(unit)||"CHAR".equals(unit),"길이 단위를 확인하세요.");
            check(nameMin>=1 && nameMin<=nameMax && nameMax<=(unit.equals("BYTE")?400:100),"단어명 길이 범위를 확인하세요.");
            check(min>=1 && min<=preferred && preferred<=max && max<=30,"약어 길이는 1 ≤ 최소 ≤ 기본 ≤ 최대 ≤ 30이어야 합니다.");
            check(special!=null && special.length()<=100 && special.codePoints().allMatch(c->!Character.isLetterOrDigit(c)&&!Character.isWhitespace(c)&&!Character.isISOControl(c)),"허용 특수문자에는 기호만 입력하세요.");
            check(hangul||upper||lower||digits||!special.isEmpty(),"허용 문자를 선택하세요.");
            check(pairs!=null && Set.of("AUTO","2+2","2+3","3+2").contains(pairs),"두 단어 배분을 확인하세요.");
            check(dictionary!=null && verbs!=null && nouns!=null && dictionary.length()+verbs.length()+nouns.length()<=32000,"목록은 총 32,000자까지 입력할 수 있습니다.");
            conventions();
        }
    }
    record Convention(String value,Set<String> names){
        boolean shared(String name,String abbr,String eng,String otherName,String otherEng){
            return !name.equals(otherName) && names.contains(normalize(name)) && names.contains(normalize(otherName))
                && value.equals(abbr) && normalize(eng).equals(normalize(otherEng));
        }
    }
    static Set<String> words(String input){
        var result=new HashSet<String>();
        for(String word:input.split("[,\\n]"))if(!word.isBlank())result.add(normalize(word));
        return result;
    }
    static String normalize(String input){return trim(input).replaceAll("\\s+"," ").toUpperCase(Locale.ROOT);}
    Policy read(String div){
        var rows=flow.jdbc().queryForList("SELECT policy::text FROM mdm_word_rule WHERE code=?",String.class,div);
        check(!rows.isEmpty(),"단어사전을 선택하세요.");
        return rows.getFirst()==null?Policy.defaults():json.readValue(rows.getFirst(),Policy.class);
    }
    @GetMapping("/settings/word-rules/{div}")
    Object get(Principal u,@PathVariable String div){
        flow.require(u,"admin");
        return ok(read(div));
    }
    @PostMapping("/settings/word-rules/{div}")
    @Transactional
    Object save(Principal u,@PathVariable String div,@RequestBody Policy policy){
        flow.require(u,"admin");
        policy.validate();
        db.serialize(div);
        check(flow.jdbc().update("UPDATE mdm_word_rule SET policy=?::jsonb WHERE code=?",json.writeValueAsString(policy),div)==1,"사전을 확인하세요.");
        return ok(policy);
    }

    private static final Pattern VERB=Pattern.compile(".*(하다|되다|시키다|받다|주다|내다|놓다|가다|오다|보다|먹다|읽다|쓰다|만들다|있다|없다|한다|된다|했다|됐다|합니다|됩니다|했습니다|하세요|하였다|되었다|하는|되는|하기|시키기|하다가|하고있다|[었았겠는]다)$");
    static boolean isVerb(String name,Set<String> verbs,Set<String> nouns){
        String key=normalize(name);
        return verbs.contains(key)||!nouns.contains(key)&&VERB.matcher(name).matches();
    }
    void validate(Word w){
        if(w.applyType().equals("DELETE")||!Set.of("WORD","SYNONYM").contains(w.targetTypeCd()))return;
        Policy p=read(w.stdDivCd());
        String name=w.wordNm();
        check(name.codePoints().allMatch(p::accepts),"단어명에 이 사전에서 허용하지 않는 문자가 있습니다. 허용 기호 "+(p.special.isEmpty()?"없음":p.special));
        int size=p.unit.equals("BYTE")?name.getBytes(StandardCharsets.UTF_8).length:name.codePointCount(0,name.length());
        check(size>=p.nameMin && size<=p.nameMax,"단어명은 "+p.nameMin+"~"+p.nameMax+(p.unit.equals("BYTE")?" Byte (UTF-8)":"자")+"로 입력하세요. 현재 "+size);
        check(!isVerb(name,words(p.verbs),words(p.nouns)),"동사형 단어는 신청할 수 없습니다. 명사형을 입력하세요.");
        check(p.synonyms || !(w.targetTypeCd().equals("SYNONYM")||w.detail().synonym),"이 사전은 이음동의어를 허용하지 않습니다.");
        if(!w.targetTypeCd().equals("WORD"))return;
        check(w.engNm().matches("(?:[A-Z0-9][A-Za-z0-9]*|a|an|the|and|or|that)(?: (?:[A-Z0-9][A-Za-z0-9]*|a|an|the|and|or|that))*"),"영문명은 각 단어를 대문자 또는 숫자로 시작하세요.");
        check(w.engAbbrNm().matches("[A-Z0-9]+")&&w.engAbbrNm().length()>=p.min&&w.engAbbrNm().length()<=p.max,"영문약어는 대문자·숫자 "+p.min+"~"+p.max+"자로 입력하세요.");
    }

    Word conflict(String div,String name,String abbr,String exclude,String kind,String eng,String desc,boolean abbreviationOnly){
        if(!kind.equals("WORD"))return db.duplicate(div,name,abbr,exclude,Catalog.namespace(kind),kind);
        Policy p=read(div);
        Convention entry=p.conventions().get(normalize(eng));
        for(Word other:db.collisions(div,abbreviationOnly?"":name,abbr,exclude,normalize(eng),!p.synonyms && !abbreviationOnly)){
            if(!other.targetTypeCd().equals("WORD"))return other;
            if(!abbreviationOnly && name.equals(other.wordNm()) && (!p.homonyms || !desc.isBlank() && desc.equals(other.wordDesc())))return other;
            if(!p.synonyms && !name.isEmpty() && !name.equals(other.wordNm()) && !desc.isBlank() && desc.equals(other.wordDesc()) && normalize(eng).equals(normalize(other.engNm())))
                throw new Invalid(400,"W0001","동일한 영문명과 설명의 이음동의어가 허용되지 않습니다.");
            if(abbr.equals(other.engAbbrNm()) && !(p.synonyms && entry!=null && entry.shared(name,abbr,eng,other.wordNm(),other.engNm())))return other;
        }
        return null;
    }
    Word conflict(Word w){
        if(w.targetTypeCd().equals("DOMAIN")){
            var d=w.detail();
            return db.domainConflict(w.stdDivCd(),w.wordNm(),w.engAbbrNm(),w.wordId(),w.wordNm(),d.groupNm,d.json());
        }
        return conflict(w.stdDivCd(),w.wordNm(),w.engAbbrNm(),w.wordId(),w.targetTypeCd(),w.engNm(),w.wordDesc(),false);
    }

    String message(Word w){
        String label=w.wordNm()+" ("+w.engAbbrNm()+")";
        if(!SheetApi.pending(w))return label+" · 이미 등록된 항목입니다.";
        var actor=flow.jdbc().queryForList("SELECT display_nm || coalesce(' · ' || nullif(dept,''),'') FROM tbst_person WHERE login=?",String.class,w.applicant());
        return label+" · "+(actor.isEmpty()?w.applicant():actor.getFirst())+" 님이 이미 신청했습니다. ("+(w.statusCd().equals("APPLIED")?"신청":"결재 진행")+")";
    }
    void checkPending(Word w){
        if(w.applyType().equals("NEW"))return;
        var pending=db.pendingFor(w.wordId());
        if(pending!=null)throw new Invalid(400,"W0001",message(pending));
    }
    record Lookup(String stdDivCd,String field,String value,String excludeWordId,String wordNm,String engNm,String wordDesc,Attributes domain){}
    @PostMapping("/standard/{resource:words|domains|codes|terms}/availability")
    Object availability(Principal u,@PathVariable String resource,@RequestBody Lookup input){
        String kind=StandardContract.kind(resource,null);
        var rows=exact(u,input,kind);
        if(kind.equals("DOMAIN")&&!rows.isEmpty()&&input.domain!=null){
            boolean byName="wordNm".equals(input.field);
            String name=byName?trim(input.value):trim(input.wordNm);
            Word hit=db.domainConflict(input.stdDivCd,byName?name:"",byName?"":trim(input.value),
                trim(input.excludeWordId),name,trim(input.domain.groupNm),input.domain.json());
            return ok(Map.of("matches",hit==null?List.of():rows,"duplicate",hit!=null,"message",hit==null?"":message(hit)));
        }
        if(!kind.equals("WORD")){
            String message="";
            if(!rows.isEmpty()){
                var hit=rows.getFirst();
                String type=switch(hit.get("kind").toString()){case "TERM"->"용어";case "CODE"->"코드";default->"도메인";};
                String field="wordNm".equals(input.field)?"이름":"영문약어명";
                String who=hit.get("person")==null?"이미 등록되어 있습니다.":
                    hit.get("person")+ (trim((String)hit.get("department")).isEmpty()?"":" · "+hit.get("department"))+
                    " 님이 이미 신청했습니다. ("+("APPLIED".equals(hit.get("status"))?"신청":"결재 진행")+")";
                message=field+" 중복 · "+type+" ‘"+hit.get("name")+"’ "+who;
            }
            return ok(Map.of("matches",rows,"duplicate",!rows.isEmpty(),"message",message));
        }
        boolean name="wordNm".equals(input.field);
        String value=trim(input.value);
        // A miss needs no policy lookup. For a hit, apply the same exceptions as submission,
        // including matches beyond the five entries displayed in the hint.
        Word match=rows.isEmpty()?null:conflict(input.stdDivCd,name?value:trim(input.wordNm),name?"":value,
            trim(input.excludeWordId),"WORD",trim(input.engNm),name?trim(input.wordDesc):"",!name);
        return ok(Map.of("matches",rows,"duplicate",match!=null,"message",match==null?"":message(match)));
    }
    @PostMapping("/standard/words/exact-matches")
    Object matches(Principal u,@RequestBody Lookup input){return ok(exact(u,input,"WORD"));}
    private List<Map<String,Object>> exact(Principal u,Lookup input,String kind){
        flow.require(u,"writer");
        boolean name="wordNm".equals(input.field);
        String value=trim(input.value);
        check((name || "engAbbrNm".equals(input.field)) && !value.isEmpty() && value.length()<=160,"검색값을 확인하세요.");
        String column=name?"w.word_nm":"w.eng_abbr_nm";
        return flow.jdbc().queryForList("""
            SELECT w.word_nm AS name,w.eng_nm AS english,w.eng_abbr_nm AS abbr,w.status_cd AS status,w.target_cd AS kind,
                CASE WHEN NOT w.current_yn THEN coalesce(p.display_nm,w.applicant) END AS person,
                CASE WHEN NOT w.current_yn THEN p.dept END AS department
            FROM tbed_word_request w LEFT JOIN tbst_person p ON p.login=w.applicant
            WHERE w.std_div_cd=? AND w.namespace_cd=? AND (w.current_yn OR w.status_cd IN ('APPLIED','IN_REVIEW'))
              AND (NOT w.current_yn OR w.word_id::text<>?) AND
            """+column+"=? AND (? OR w.target_cd=?) ORDER BY w.current_yn,w.apply_dtm DESC LIMIT 5",
            input.stdDivCd,Catalog.namespace(kind),trim(input.excludeWordId),value,name,kind);
    }

    record Input(String stdDivCd,String engNm,String wordNm,String excludeWordId){}
    @PostMapping("/standard/words/generate-abbreviation")
    Object generate(Principal u,@RequestBody Input input){
        flow.require(u,"admin","writer");
        return ok(suggest(input,read(input.stdDivCd),reservations(input.stdDivCd,u.getName()),new HashSet<>()));
    }
    @PostMapping("/standard/words/abbreviation-options")
    Object options(Principal u,@RequestBody Input input){
        flow.require(u,"admin","writer");
        var policy=read(input.stdDivCd);
        var existing=reservations(input.stdDivCd,u.getName());
        var choices=new LinkedHashSet<String>();
        while(choices.size()<5){
            String next=nextChoice(input,policy,existing,choices);
            if(next==null || !choices.add(next))break;
        }
        check(!choices.isEmpty(),NO_ABBR);
        return ok(choices);
    }
    private static final String NO_ABBR="사용 가능한 약어가 없습니다. 영문명 또는 약어 길이와 관용 약어를 확인하세요.";
    record Reserved(String wordId,String name,String eng,String abbr){}
    Map<String,List<Reserved>> reservations(String div,String user){
        var result=new HashMap<String,List<Reserved>>();
        flow.jdbc().query("""
            SELECT word_id::text,word_nm,eng_nm,eng_abbr_nm FROM tbed_word_request
            WHERE std_div_cd=? AND target_cd='WORD'
            AND (current_yn OR status_cd IN ('APPLIED','IN_REVIEW') OR (status_cd='TEMP' AND applicant=?))
            """,(org.springframework.jdbc.core.RowCallbackHandler)rs->{
                var row=new Reserved(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4));
                result.computeIfAbsent(row.abbr,k->new ArrayList<>()).add(row);
            },div,user);
        return result;
    }
    String suggest(Input input,Policy policy,Map<String,List<Reserved>> existing,Set<String> inBatch){
        String result=nextChoice(input,policy,existing,inBatch);
        check(result!=null,NO_ABBR);
        return result;
    }
    private String nextChoice(Input input,Policy policy,Map<String,List<Reserved>> existing,Set<String> inBatch){
        String eng=normalize(input.engNm);
        check(eng.length()<=160 && eng.matches("[A-Z0-9]+( [A-Z0-9]+)*"),"영문명에 영문, 숫자, 단어 사이 공백을 입력하세요.");
        var entry=policy.conventions().get(eng);
        return Abbreviations.generate(eng,policy,value->{
                if(inBatch.contains(value))return true;
                for(Reserved other:existing.getOrDefault(value,List.of())){
                    if(other.wordId.equals(input.excludeWordId))continue;
                    if(!policy.synonyms || entry==null || !entry.shared(trim(input.wordNm),other.abbr,eng,other.name,other.eng))return true;
                }
                return false;
        },existing.size()+inBatch.size());
    }
}
