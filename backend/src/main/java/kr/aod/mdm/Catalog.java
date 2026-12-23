package kr.aod.mdm;

import java.time.*;
import java.util.*;
import java.util.stream.*;
import java.math.BigDecimal;
import static kr.aod.mdm.WordApi.*;
import static kr.aod.mdm.Attributes.Value;

/** Approved snapshot of a single standard division. IDs are stable across revisions. */
class Catalog {
    final Map<String,Word> entries=new LinkedHashMap<>();
    Catalog(List<Word> rows){for(var row:rows)entries.put(row.wordId(),row);}
    static String namespace(String target){
        return switch(target){
            case "WORD","FORBIDDEN","SYNONYM"->"WORD";
            case "CODE","DOMAIN"->"DOMAIN";
            case "TERM"->"TERM";
            default->throw new Invalid(400,"W4002","표준대상을 확인하세요.");
        };
    }
    Word require(String id,String... kinds){
        Word w=entries.get(id);
        check(w!=null&&List.of(kinds).contains(w.targetTypeCd()),"같은 표준구분의 승인된 항목을 선택하세요. 연결 대상이 만료되었을 수 있습니다.");
        return w;
    }
    List<Word> parts(String name,List<String> ids){
        if(ids.isEmpty()||ids.stream().anyMatch(id->!entries.containsKey(id)||!"WORD".equals(entries.get(id).targetTypeCd())))
            throw new Invalid(400,"T0003","구성 단어를 표준단어사전에서 확인하세요.");
        var words=ids.stream().map(id->require(id,"WORD")).toList();
        check(!words.isEmpty()&&words.stream().map(Word::wordNm).collect(Collectors.joining()).equals(name),
            "구성 단어를 순서대로 연결한 결과가 항목명과 일치해야 합니다.");
        return words;
    }
    void validate(Word w,boolean finalCheck){
        String kind=w.targetTypeCd(),name=w.wordNm(),abbr=w.engAbbrNm();
        var d=w.detail();
        check(d.parts!=null&&d.classifiers!=null&&d.sources!=null&&d.values!=null&&d.codeSources!=null,"목록 입력값을 확인하세요.");
        check(d.values.size()<=5000&&d.codeSources.size()<=5000&&d.parts.size()<=100&&d.sources.size()<=100,"입력 목록의 허용 크기를 초과했습니다.");
        check(!name.isBlank()&&name.length()<=100&&(!abbr.isBlank()||Set.of("DOMAIN","CODE").contains(kind)&&d.parts.isEmpty())&&abbr.length()<=30,"항목명과 영문약어(30자 이내)는 필수입니다.");
        check(w.engNm().length()<=160&&w.wordDesc().length()<=2000,"영문명은 160자, 설명은 2,000자 이내입니다.");
        if(!kind.equals("SYNONYM"))check(!w.wordDesc().isBlank(),"설명을 입력하세요.");
        if(finalCheck && !kind.equals("WORD") && !kind.equals("SYNONYM")){
            check(name.matches("[가-힣A-Z0-9]+")&&!name.equals(w.wordDesc()),"항목명에는 한글·대문자·숫자만 허용하고 설명은 항목명과 달라야 합니다.");
            check(abbr.isEmpty()||abbr.matches("[A-Z][A-Z0-9_]{0,29}"),"영문약어는 대문자로 시작하고 대문자·숫자·밑줄로 작성하세요.");
        }
        if(kind.equals("WORD"))return;
        if(kind.equals("SYNONYM")||kind.equals("FORBIDDEN")){
            Word parent=require(d.parentId,"WORD");
            check(!parent.wordNm().equals(name),"대응 단어와 다른 표현을 입력하세요.");
            if(kind.equals("FORBIDDEN"))check(!w.engNm().isBlank(),"금칙어 영문명을 입력하세요.");
            return;
        }
        if(kind.equals("TERM")){
            check(d.usages!=null&&new HashSet<>(d.usages).size()==d.usages.size(),"모델 및 컬럼 연결이 중복됩니다.");
            for(var u:d.usages){
                check(u!=null&&!trim(u.system()).isBlank(),"연결 시스템명을 입력하세요.");
                boolean model=!trim(u.model()).isBlank()&&!trim(u.entity()).isBlank()&&!trim(u.attribute()).isBlank();
                boolean column=!trim(u.db()).isBlank()&&!trim(u.table_name()).isBlank()&&!trim(u.column_name()).isBlank();
                check(model||column,"모델·엔터티·속성 또는 DB·테이블·컬럼을 모두 입력하세요.");
                check(model||trim(u.model()).isEmpty()&&trim(u.entity()).isEmpty()&&trim(u.attribute()).isEmpty(),"모델 연결 정보를 완성하세요.");
                check(column||trim(u.db()).isEmpty()&&trim(u.table_name()).isEmpty()&&trim(u.column_name()).isEmpty(),"컬럼 연결 정보를 완성하세요.");
            }
            Word domain=require(d.domainId,"DOMAIN","CODE");
            var words=parts(name,d.parts);
            if(finalCheck){
                var last=words.getLast();
                if(!last.classYn().equals("Y"))throw new Invalid(400,"T0004","용어의 마지막 단어는 속성 분류어여야 합니다.");
                var spec=domain.detail();
                if(spec.restrictClass&&!spec.classifiers.contains(last.wordId()))throw new Invalid(400,"T0005","마지막 단어가 도메인의 허용 분류어와 다릅니다.");
            }
            return;
        }
        check(!trim(d.groupNm).isEmpty()&&Set.of("VARCHAR","NUMBER","NUMERIC","CHAR","DATE","DATETIME").contains(trim(d.dataType)),"도메인그룹과 데이터타입을 선택하세요.");
        check(d.length>0&&d.scale>=0&&d.scale<d.length&&
            (d.scale==0||Set.of("NUMBER","NUMERIC").contains(d.dataType)),"길이는 양수이고 소수점은 숫자형에서만 전체 길이보다 작게 지정할 수 있습니다.");
        if(!trim(d.minimum).isEmpty())new BigDecimal(d.minimum);
        if(!trim(d.maximum).isEmpty())new BigDecimal(d.maximum);
        if(!trim(d.minimum).isEmpty()&&!trim(d.maximum).isEmpty())
            check(new BigDecimal(d.minimum).compareTo(new BigDecimal(d.maximum))<=0,"최소값은 최대값 이하여야 합니다.");
        if(!d.parts.isEmpty()||d.autoTerm)parts(name,d.parts);
        if(d.restrictClass){
            if(d.classifiers.isEmpty())throw new Invalid(400,"D0002","분류어를 하나 이상 선택하세요.");
            for(var id:d.classifiers)check(require(id,"WORD").classYn().equals("Y"),"분류어로 승인된 단어만 지정할 수 있습니다.");
        }
        if(kind.equals("CODE"))validateCode(w,finalCheck);
        if(finalCheck&&w.applyType().equals("NEW")&&d.autoTerm){
            var term=new Attributes();
            term.parts=d.parts; term.domainId=w.wordId();
            entries.put(w.wordId(),w);
            String physical=parts(name,d.parts).stream().map(Word::engAbbrNm).collect(Collectors.joining("_"));
            validate(new Word(null,null,w.stdDivCd(),"NEW","APPLIED",name,"",physical,"N",w.wordDesc(),w.applicant(),null,null,null,null,null,"TERM",term.json()),true);
        }
    }

    void validateCode(Word w,boolean finalCheck){
        var d=w.detail();
        if("INDIVIDUAL".equals(d.category)){
            check(d.values.isEmpty()&&d.sources.isEmpty(),"개별코드에는 유효값이나 참조코드를 등록할 수 없습니다.");
            if(!finalCheck)return;
            check(!d.codeSources.isEmpty(),"코드테이블, 코드컬럼, 코드ID를 한 행 이상 입력하세요.");
            var keys=new HashSet<List<String>>();
            int i=0;
            for(var source:d.codeSources){
                String label="개별코드 "+(++i)+"행 · ";
                check(source!=null,label+"연결 정보를 확인하세요.");
                var key=List.of(trim(source.tableNm()),trim(source.columnNm()),trim(source.codeId()));
                check(key.stream().noneMatch(String::isBlank),label+"코드테이블, 코드컬럼, 코드ID는 모두 필수입니다.");
                check(key.stream().allMatch(s->s.length()<=128),label+"각 항목은 128자 이내로 입력하세요.");
                check(keys.add(key),label+"동일한 코드테이블·코드컬럼·코드ID 조합이 있습니다.");
            }
            return;
        }
        check(d.codeSources.isEmpty(),"공통코드에는 개별코드 연결 정보를 등록할 수 없습니다.");
        check("COMMON".equals(d.category)&&Set.of("SINGLE","TREE","REFERENCE","MERGE").contains(trim(d.codeType)),"코드구분과 유형을 확인하세요.");
        if(!finalCheck)return;
        entries.put(w.wordId(),w);
        var values=values(w,new HashSet<>());
        check(!values.isEmpty(),"코드 유효값이 필요합니다.");
        var byKey=new HashMap<String,Value>();
        for(var v:values){
            check(v!=null&&!trim(v.value()).isEmpty()&&!trim(v.name()).isEmpty()&&v.position()>0,"유효값, 유효값명, 양수 순서가 필요합니다.");
            check(v.value().equals(v.value().strip())&&v.value().length()<=d.length,"유효값 길이와 앞뒤 공백을 확인하세요.");
            check(byKey.put(v.value(),v)==null,"유효값 중복 · "+v.value());
            if(w.wordNm().endsWith("유무"))check(Set.of("Y","N","NULL").contains(v.value()),"유무는 Y, N, NULL만 허용합니다.");
            if(w.wordNm().endsWith("여부"))check(Set.of("Y","N").contains(v.value()),"여부는 Y, N만 허용합니다.");
            try{check(!LocalDate.parse(trim(v.start())).isAfter(LocalDate.parse(trim(v.end()))),"유효시작일이 종료일보다 늦습니다.");}
            catch(DateTimeException e){check(false,"유효기간을 입력하세요.");}
        }
        if("TREE".equals(d.codeType)){
            for(var value:values){
                Set<String> visited=new HashSet<>();
                while(!trim(value.parent()).isEmpty()){
                    check(visited.add(value.value()),"계층코드에 순환 관계가 있습니다.");
                    value=byKey.get(value.parent());
                    check(value!=null,"상위 유효값이 목록에 없습니다.");
                }
            }
        }
    }
    List<Value> values(Word code,Set<String> visiting){
        check(visiting.size()<32&&visiting.add(code.wordId()),"코드 참조가 순환하거나 32단계를 초과합니다.");
        var d=code.detail();
        check("COMMON".equals(d.category),"공통코드만 참조할 수 있습니다.");
        if("REFERENCE".equals(d.codeType)||"MERGE".equals(d.codeType)){
            check(("REFERENCE".equals(d.codeType)?d.sources.size()==1:d.sources.size()>=2)
                &&new HashSet<>(d.sources).size()==d.sources.size(),"참조는 한 개, 통합은 서로 다른 두 개 이상을 선택하세요.");
            var result=new ArrayList<Value>();
            for(var id:d.sources){
                result.addAll(values(require(id,"CODE"),visiting));
                check(result.size()<=5000,"통합 유효값은 5천 건까지 지원합니다.");
            }
            visiting.remove(code.wordId());
            return result;
        }
        visiting.remove(code.wordId());
        return d.values;
    }

    Map<String,List<String>> dependents(){
        var inverse=new HashMap<String,List<String>>();
        for(var w:entries.values())for(var ref:w.detail().references(w.targetTypeCd()))
            inverse.computeIfAbsent(ref,k->new ArrayList<>()).add(w.wordId());
        return inverse;
    }
    Map<String,Integer> impact(String id){return impact(id,dependents());}
    Map<String,Integer> impact(String id,Map<String,List<String>> inverse){
        var depth=new LinkedHashMap<String,Integer>();
        var queue=new ArrayDeque<String>();
        depth.put(id,0);queue.add(id);
        while(!queue.isEmpty()){
            var parent=queue.remove();
            for(var child:inverse.getOrDefault(parent,List.of()))
                if(depth.putIfAbsent(child,depth.get(parent)+1)==null)queue.add(child);
        }
        depth.remove(id);
        return depth;
    }

    // Dynamic programming avoids dropping valid segmentations after a greedy prefix.
    List<List<Word>> segment(String text){
        check(!text.isBlank()&&text.length()<=100,"분석할 이름을 입력하세요.");
        var matches=new HashMap<Integer,List<List<Word>>>();
        matches.put(0,List.of(List.of()));
        var words=entries.values().stream().filter(w->"WORD".equals(w.targetTypeCd())&&!w.wordNm().isEmpty()).toList();
        for(int end=1;end<=text.length();end++){
            var paths=new ArrayList<List<Word>>();
            for(var w:words){
                int start=end-w.wordNm().length();
                if(!matches.containsKey(start)||!text.startsWith(w.wordNm(),start))continue;
                for(var prev:matches.get(start)){
                    var path=new ArrayList<>(prev);path.add(w);paths.add(path);
                }
            }
            boolean last=end==text.length();
            paths.sort((a,b)->{
                if(last){
                    int order=b.getLast().classYn().compareTo(a.getLast().classYn());
                    if(order!=0)return order;
                }
                for(int i=1;i<=Math.min(a.size(),b.size());i++){
                    int order=b.get(b.size()-i).wordNm().length()-a.get(a.size()-i).wordNm().length();
                    if(order!=0)return order;
                }
                return 0;
            });
            if(!paths.isEmpty())matches.put(end,paths.stream().limit(5).toList());
        }
        return matches.getOrDefault(text.length(),List.of());
    }
}
