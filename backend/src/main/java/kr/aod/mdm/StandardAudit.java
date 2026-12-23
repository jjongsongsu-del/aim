package kr.aod.mdm;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import static kr.aod.mdm.WordApi.*;

final class StandardAudit {
    static class Row {
        final String kind,location,name,abbr,desc;
        final Map<String,String> fields;
        final Attributes detail;
        String id="";
        Row(String kind,String location,Map<String,String> fields){
            this.kind=kind; this.location=location; this.fields=fields; detail=null;
            name=switch(kind){
                case "WORD"->get("단어명"); case "TERM"->get("용어명");
                case "CODE"->fields.getOrDefault("코드명",get("도메인명"));default->get("도메인명");};
            abbr=get("영문약어명");desc=get("설명");
        }
        Row(Word w){
            kind=w.targetTypeCd();location="등록 사전";name=w.wordNm();abbr=w.engAbbrNm();desc=w.wordDesc();
            id=w.wordId();detail=w.detail();fields=new HashMap<>();
            fields.put("영문명",w.engNm());fields.put("분류어여부",w.classYn());
            if(spec()){
                fields.put("데이터타입",detail.dataType);fields.put("그룹",detail.groupNm);
                fields.put("길이",String.valueOf(detail.length));fields.put("소수점",String.valueOf(detail.scale));
                fields.put("최소값",detail.minimum);fields.put("최대값",detail.maximum);
                fields.put("코드구분",detail.category);fields.put("코드유형",detail.codeType);
            }
        }
        boolean spec(){return kind.equals("DOMAIN")||kind.equals("CODE");}
        String get(String key){return trim(fields.get(key));}
        boolean classifier(){return Set.of("Y","예").contains(get("분류어여부").toUpperCase(Locale.ROOT));}
        boolean individual(){return Set.of("INDIVIDUAL","개별","개별코드").contains(get("코드구분").toUpperCase(Locale.ROOT));}
        String codeType(){
            return switch(get("코드유형").toUpperCase(Locale.ROOT)){
                case "단일","단일코드","SINGLE"->"SINGLE";case "계층","계층코드","TREE"->"TREE";
                case "참조","참조코드","REFERENCE"->"REFERENCE";case "통합","통합코드","MERGE"->"MERGE";default->"";};
        }
    }
    record Finding(String rule,String level,String kind,String location,String name,String abbr,String message){}
    record Report(int total,int affected,Map<String,Integer> counts,List<Finding> issues){}
    private final QualityApi.Config config;
    private final WordRules.Policy policy;
    private final Set<String> verbs,nouns,selected,banned=new HashSet<>();
    private final Map<String,List<CustomFields.Field>> required=new HashMap<>();
    private final Map<String,Row> byId=new HashMap<>();
    private final Map<String,List<Row>> words=new HashMap<>(),domains=new HashMap<>();
    private final Map<String,String> endings=new LinkedHashMap<>();
    private final Set<String> mapped=new HashSet<>(),explicit=new HashSet<>();
    private final Set<Row> affected=new HashSet<>();
    private final List<Finding> issues=new ArrayList<>();
    StandardAudit(QualityApi.Config config,WordRules.Policy policy,CustomFields custom,Set<String> selected){
        this.config=config; this.policy=policy; this.selected=selected;
        verbs=WordRules.words(policy.verbs());nouns=WordRules.words(policy.nouns());
        for(var k:CustomFields.STANDARD)required.put(k,custom.active(k).stream().filter(CustomFields.Field::required).toList());
        config.suffixes().forEach((group,s)->{
            for(var suffix:s.split(","))if(!suffix.isBlank())endings.put(suffix.strip(),group);
        });
    }
    private void flag(Row row,String check,String message){
        String id=row.kind+"."+check;
        if(!selected.contains(id))return;
        issues.add(new Finding(id,config.levels().get(id),row.kind,row.location,row.name,row.abbr,message));
        affected.add(row);
    }
    private void index(Row row,Map<String,List<Row>> wordIndex,Map<String,List<Row>> domainIndex){
        if(row.name.isEmpty())return;
        if(row.kind.equals("WORD"))wordIndex.computeIfAbsent(row.name,k->new ArrayList<>()).add(row);
        if(row.spec())domainIndex.computeIfAbsent(row.name,k->new ArrayList<>()).add(row);
    }
    Report run(List<Word> catalog,List<Row> upload){
        var items=new ArrayList<Row>();
        for(var w:catalog){
            if(w.targetTypeCd().equals("FORBIDDEN"))banned.add(w.wordNm());
            if(!CustomFields.STANDARD.contains(w.targetTypeCd()))continue;
            var r=new Row(w);
            byId.put(r.id,r);index(r,words,domains);
            if(upload==null)items.add(r);
        }
        if(upload!=null){
            var ws=new HashMap<String,List<Row>>();var ds=new HashMap<String,List<Row>>();
            for(var r:upload)index(r,ws,ds);
            // In a workbook, references resolve against the working definitions first.
            words.putAll(ws);domains.putAll(ds);items.addAll(upload);
        }
        for(var list:domains.values())for(var d:list){
            if(d.detail!=null&&d.detail.restrictClass){
                for(var id:d.detail.classifiers){
                    explicit.add(id);mapped.add(id);
                    if(byId.containsKey(id))mapped.add(byId.get(id).name);
                }
            }else if(d.detail==null&&!d.get("분류어목록").isEmpty()){
                for(var name:d.get("분류어목록").split(","))if(!name.isBlank()){
                    explicit.add(name.strip());mapped.add(name.strip());
                }
            }else{
                for(int i=Math.max(0,d.name.length()-100);i<d.name.length();i++){
                    String suffix=d.name.substring(i);
                    if(words.containsKey(suffix))mapped.add(suffix);
                }
            }
        }
        var active=selected.stream().map(id->id.split("\\.")[0]).collect(Collectors.toSet());
        var count=new LinkedHashMap<String,Integer>();
        var duplicates=new LinkedHashMap<List<String>,List<Row>>();
        var byName=new HashMap<String,List<Row>>();var byAbbr=new HashMap<String,List<Row>>();
        var similar=new HashMap<List<String>,List<Row>>();
        for(Row r:items){
            if(!active.contains(r.kind))continue;
            count.merge(r.kind,1,Integer::sum);
            common(r);
            if(!r.name.isEmpty()){
                List<String> key=switch(r.kind){
                    case "WORD"->List.of(r.kind,r.name,r.abbr);
                    case "DOMAIN"->List.of(r.kind,r.name,r.get("데이터타입"),numeric(r.get("길이")),numeric(r.get("소수점").isEmpty()?"0":r.get("소수점")));
                    default->List.of(r.kind,r.name);};
                duplicates.computeIfAbsent(key,k->new ArrayList<>()).add(r);
            }
            switch(r.kind){
                case "WORD"->{
                    word(r);
                    if(!r.name.isEmpty()&&!r.abbr.isEmpty()){
                        byName.computeIfAbsent(r.name,k->new ArrayList<>()).add(r);
                        byAbbr.computeIfAbsent(r.abbr,k->new ArrayList<>()).add(r);
                    }
                }
                case "TERM"->term(r,similar);
                default->{domain(r);if(r.kind.equals("CODE"))code(r);}
            }
        }
        check(upload==null||!count.isEmpty(),"엑셀에 포함된 사전 유형의 점검 항목을 선택하세요.");
        for(var rows:duplicates.values())if(rows.size()>1)
            for(var row:rows)flag(row,"duplicate","동일한 기준으로 "+rows.size()+"건이 존재합니다.");
        for(var rows:byName.values())compare(rows,"homonym","같은 이름의 약어",true);
        for(var rows:byAbbr.values())compare(rows,"synonym","같은 약어의 단어",false);
        for(var rows:similar.values())compare(rows,"similar","단어 순서가 다른 용어",false);
        return new Report(count.values().stream().mapToInt(i->i).sum(),affected.size(),count,issues);
    }
    private static String numeric(String s){
        try{return Integer.toString(Integer.parseInt(s));}catch(NumberFormatException e){return s;}
    }
    private void compare(List<Row> rows,String id,String title,boolean abbreviation){
        if(rows.size()<2)return;
        var names=rows.stream().map(r->abbreviation?r.abbr:r.name).distinct().limit(10).toList();
        if(names.size()<2)return;
        var message=title+" · "+String.join(", ",names);
        for(var r:rows)flag(r,id,message);
    }
    private void common(Row r){
        var missing=new ArrayList<String>();
        if(r.name.isEmpty())missing.add("이름");
        if(r.desc.isEmpty())missing.add("설명");
        if(!r.spec()&&r.abbr.isEmpty())missing.add("영문약어명");
        if(r.kind.equals("WORD")){
            if(r.get("영문명").isEmpty())missing.add("영문명");
            if(r.get("분류어여부").isEmpty())missing.add("분류어 여부");
        }
        if(r.kind.equals("TERM")&&(r.detail==null?r.get("도메인명"):trim(r.detail.domainId)).isEmpty())missing.add("도메인");
        if(r.spec()){
            if(r.get("그룹").isEmpty())missing.add("도메인그룹");
            if(r.get("데이터타입").isEmpty())missing.add("데이터타입");
        }
        for(var f:required.get(r.kind)){
            String value=r.detail==null?r.get(QualityWorkbook.header(f.head())):trim(r.detail.custom.get(f.id()));
            if(value.isEmpty())missing.add(f.head());
        }
        if(!missing.isEmpty())flag(r,"required","누락 · "+String.join(", ",missing));
        if(!r.desc.isEmpty()&&(r.desc.equals(r.name)||r.desc.codePointCount(0,r.desc.length())<config.minDescription()))
            flag(r,"description",r.desc.equals(r.name)?"설명이 이름과 동일합니다.":"설명을 "+config.minDescription()+"자 이상 입력하세요.");
    }
    private void word(Row r){
        String name=r.name;
        int n=policy.unit().equals("BYTE")?name.getBytes(StandardCharsets.UTF_8).length:name.codePointCount(0,name.length());
        if(n<policy.nameMin()||n>policy.nameMax())flag(r,"length","현재 "+n+" · 허용 "+policy.nameMin()+"~"+policy.nameMax()+(policy.unit().equals("BYTE")?"바이트":"자"));
        if(!name.codePoints().allMatch(policy::accepts))flag(r,"allowed","단어사전에서 허용하지 않는 문자가 포함되어 있습니다.");
        if(WordRules.isVerb(name,verbs,nouns))flag(r,"verb","동사형 표현을 명사형으로 변경하세요.");
        if(!r.abbr.matches("[A-Z0-9]+")||r.abbr.length()<policy.min()||r.abbr.length()>policy.max())
            flag(r,"abbr","영문 대문자·숫자 "+policy.min()+"~"+policy.max()+"자만 허용합니다.");
        if(!Set.of("Y","N","예","아니요").contains(r.get("분류어여부").toUpperCase(Locale.ROOT)))flag(r,"mapping","분류어 여부에 Y 또는 N을 입력하세요.");
        else if(r.classifier()&&!mapped.contains(r.id)&&!mapped.contains(name))flag(r,"mapping","연결된 도메인 또는 코드가 없는 분류어입니다.");
        else if(!r.classifier()&&(explicit.contains(r.id)||explicit.contains(name)))flag(r,"mapping","도메인에 연결된 단어가 분류어로 지정되지 않았습니다.");
        if(banned.contains(name))flag(r,"banned","금칙어로 등록된 이름입니다.");
    }
    private String expected(String name){
        String match="";
        for(String suffix:endings.keySet())if(suffix.length()>match.length()&&name.endsWith(suffix))match=suffix;
        return endings.getOrDefault(match,"");
    }
    private Row lookup(String token,Map<String,List<Row>> index,String hint){
        String name=token.strip();
        int bracket=name.lastIndexOf('[');
        boolean explicit=bracket>0&&name.endsWith("]");
        if(explicit){hint=name.substring(bracket+1,name.length()-1);name=name.substring(0,bracket);}
        var candidates=index.get(name);
        if(candidates==null)return null;
        if(!hint.isBlank())for(var w:candidates)if(w.abbr.equals(hint))return w;
        return explicit?null:candidates.getFirst();
    }
    private List<Row> parts(Row r){
        var path=new ArrayList<Row>();
        if(r.detail!=null){
            for(var id:r.detail.parts){
                var w=byId.get(id);
                if(w==null||!w.kind.equals("WORD"))return List.of();
                path.add(w);
            }
            return path;
        }
        String raw=r.get("구성단어");
        String[] abbreviations=r.abbr.split("_",-1);
        if(!raw.isEmpty()){
            for(String token:raw.split("[,+]",-1)){
                var w=lookup(token,words,path.size()<abbreviations.length?abbreviations[path.size()]:"");
                if(w==null)return List.of();
                path.add(w);
            }
            return path;
        }
        // Keep the longest matching suffix whose prefix is also completely covered.
        int n=r.name.length();
        if(n==0||n>100)return List.of();
        int[] prev=new int[n+1];
        Arrays.fill(prev,-1);prev[0]=0;
        for(int end=1;end<=n;end++)
            for(int start=0;start<end;start++){
                if(prev[start]<0)continue;
                var candidates=words.get(r.name.substring(start,end));
                if(candidates==null)continue;
                if(prev[end]<0)prev[end]=start;
                if(end<n||candidates.stream().anyMatch(Row::classifier)){prev[end]=start;break;}
            }
        if(prev[n]<0)return List.of();
        var tokens=new ArrayDeque<String>();
        for(int i=n;i>0;i=prev[i])tokens.push(r.name.substring(prev[i],i));
        for(var token:tokens)path.add(lookup(token,words,path.size()<abbreviations.length?abbreviations[path.size()]:""));
        return path;
    }
    private void term(Row row,Map<List<String>,List<Row>> similar){
        var path=parts(row);
        var domain=row.detail==null?lookup(row.get("도메인명"),domains,""):byId.get(row.detail.domainId);
        if(domain==null||!domain.spec())flag(row,"mapping","연결할 도메인 또는 코드를 찾을 수 없습니다.");
        else {
            String expected=expected(row.name);
            if(!expected.isEmpty()&&!expected.equals(domain.get("그룹")))
                flag(row,"mapping","용어 끝말의 예상 그룹은 "+expected+"입니다. 현재 "+domain.name+" ("+domain.get("그룹")+")");
            if(!path.isEmpty()&&domain.detail==null&&!domain.get("분류어목록").isEmpty()&&
                Arrays.stream(domain.get("분류어목록").split(",")).map(String::strip).noneMatch(path.getLast().name::equals))
                flag(row,"mapping","도메인에서 허용한 분류어에 "+path.getLast().name+"이 없습니다.");
            if(!path.isEmpty()&&domain.detail!=null&&domain.detail.restrictClass){
                var last=path.getLast();
                if(domain.detail.classifiers.stream().map(byId::get).filter(Objects::nonNull)
                    .noneMatch(w->last.id.isEmpty()?w.name.equals(last.name)&&w.abbr.equals(last.abbr):w.id.equals(last.id)))
                    flag(row,"mapping","도메인에서 허용한 분류어에 "+last.name+"이 없습니다.");
            }
        }
        if(path.isEmpty()||!path.stream().map(w->w.name).collect(Collectors.joining()).equals(row.name)){
            if(selected.contains("TERM.split"))
                flag(row,"split","구성 단어를 단어사전에서 찾을 수 없거나 순서대로 합친 이름이 다릅니다.");
            else for(var check:List.of("abbr","classifier","homonym","similar"))
                flag(row,check,"구성 단어를 확인할 수 없습니다. 용어 분할을 먼저 확인하세요.");
            return;
        }
        var key=path.stream().map(w->w.name+"["+w.abbr+"]").sorted().toList();
        similar.computeIfAbsent(key,k->new ArrayList<>()).add(row);
        checkAbbreviation(row,path);
        if(!path.getLast().classifier())flag(row,"classifier","끝 단어 "+path.getLast().name+"은 분류어가 아닙니다.");
        for(String name:path.stream().map(w->w.name).distinct().toList()){
            var choices=words.getOrDefault(name,List.of()).stream().map(w->w.abbr).distinct().limit(10).toList();
            if(choices.size()>1)flag(row,"homonym",name+" · "+String.join(", ",choices));
        }
    }
    private void checkAbbreviation(Row row,List<Row> parts){
        String composed=parts.stream().map(w->w.abbr).collect(Collectors.joining("_"));
        if(!row.abbr.equals(composed))flag(row,"abbr","구성 단어 기준 약어 · "+composed);
    }
    private static int integer(String s){
        if(!s.matches("[0-9]{1,10}"))return -1;
        try{return Integer.parseInt(s);}catch(NumberFormatException e){return -1;}
    }
    private void domain(Row r){
        var type=r.get("데이터타입");
        var mode=config.types().getOrDefault(type,"OFF");
        if(mode.equals("OFF"))flag(r,"type","허용되지 않은 데이터타입 · "+type);
        int length=integer(r.get("길이"));
        if(length<1&&(!mode.equals("OPTIONAL")||!r.get("길이").isEmpty()))flag(r,"length",type+" 길이는 양의 정수로 지정하세요.");
        String raw=r.get("소수점");
        int scale=raw.isEmpty()?0:integer(raw);
        if(scale<0||scale>0&&(!mode.equals("DECIMAL")||scale>=length))
            flag(r,"scale","소수점은 숫자형에서 전체 길이보다 작은 음이 아닌 정수여야 합니다. 현재 "+raw);
        String group=r.get("그룹"),predicted=expected(r.name);
        if(!config.suffixes().containsKey(group))flag(r,"group","정의되지 않은 그룹 · "+group);
        else if(!predicted.isEmpty()&&!group.equals(predicted))flag(r,"group","현재 "+group+" · 끝말에 맞는 그룹은 "+predicted+"입니다.");
        else if(predicted.isEmpty()&&!config.suffixes().get(group).isBlank())
            flag(r,"group",group+" 그룹의 허용 끝말 · "+config.suffixes().get(group));
        String min=r.get("최소값"),max=r.get("최대값");
        try{
            var a=min.isEmpty()?null:new BigDecimal(min);
            var b=max.isEmpty()?null:new BigDecimal(max);
            if(a!=null&&b!=null&&a.compareTo(b)>0)flag(r,"range","최소값이 최대값보다 큽니다.");
        }catch(NumberFormatException e){flag(r,"range","최소값과 최대값의 숫자 형식을 확인하세요.");}
    }
    private void code(Row r){
        if(selected.contains("CODE.abbr")){
            var parts=parts(r);
            if(parts.isEmpty()||!parts.stream().map(w->w.name).collect(Collectors.joining()).equals(r.name))
                flag(r,"abbr","코드명을 구성하는 단어 조합을 확인하세요.");
            else checkAbbreviation(r,parts);
        }
        if(r.individual()){
            var links=r.detail==null?new ArrayList<Attributes.CodeSource>():r.detail.codeSources;
            if(r.detail==null){
                var tables=r.get("테이블").split("\\|",-1);
                var columns=r.get("코드컬럼").split("\\|",-1);
                var ids=r.get("코드ID").split("\\|",-1);
                if(tables.length==columns.length&&ids.length==tables.length)
                    for(int i=0;i<tables.length;i++)links.add(new Attributes.CodeSource(tables[i],columns[i],ids[i],"",""));
            }
            var seen=new HashSet<List<String>>();
            if(links.isEmpty())flag(r,"links","코드테이블, 코드컬럼, 코드ID를 같은 개수로 입력하세요.");
            for(var link:links){
                var key=List.of(trim(link.tableNm()),trim(link.columnNm()),trim(link.codeId()));
                if(key.contains("")||!seen.add(key)){flag(r,"links","연결 정보 누락 또는 중복 · "+String.join(" / ",key));break;}
            }
            if(!r.get("유효값").isBlank()||!r.get("참조코드").isBlank()||r.detail!=null&&(!r.detail.values.isEmpty()||!r.detail.sources.isEmpty()))flag(r,"links","개별코드에 유효값 또는 참조코드가 입력되어 있습니다.");
            return;
        }
        if(!Set.of("공통","공통코드","COMMON").contains(r.get("코드구분"))||r.codeType().isEmpty()){
            flag(r,"category","공통·개별 구분과 단일·계층·참조·통합 유형을 확인하세요.");
            return;
        }
        if(Set.of("MERGE","REFERENCE").contains(r.codeType())){
            if(!validSources(r,new HashSet<>(),0))flag(r,"sources","원본 공통코드 누락·중복·순환 또는 개수 오류입니다.");
            return;
        }
        List<Attributes.Value> values;
        if(r.detail!=null)values=r.detail.values;
        else{
            values=new ArrayList<>();
            for(String item:r.get("유효값").split("\\|",-1)){
                var tokens=item.split("=",-1);
                if(tokens.length<2||tokens.length>3){flag(r,"values","값=이름 또는 값=이름=상위값 형식이 필요합니다.");return;}
                values.add(new Attributes.Value(tokens[0],tokens[1],1,"","1900-01-01","9999-12-31",tokens.length==3?tokens[2]:""));
            }
        }
        if(values.isEmpty())flag(r,"values","공통코드의 유효값이 없습니다.");
        var parents=new HashMap<String,String>();
        int length=integer(r.get("길이"));
        for(var v:values){
            String key=trim(v.value());
            if(key.isEmpty()||trim(v.name()).isEmpty()||length>0&&key.length()>length||parents.put(key,trim(v.parent()))!=null){
                flag(r,"values","누락·중복 또는 길이 초과 유효값 · "+key);return;
            }
            try{
                if(LocalDate.parse(trim(v.start())).isAfter(LocalDate.parse(trim(v.end())))){flag(r,"values","시작일이 종료일보다 늦습니다. "+key);return;}
            }catch(java.time.DateTimeException ex){flag(r,"values","잘못된 유효기간 · "+key);return;}
        }
        Set<String> done=new HashSet<>();
        for(String key:parents.keySet()){
            var path=new HashSet<String>();
            for(String k=key;!k.isEmpty()&&!done.contains(k);k=parents.get(k)){
                if(!parents.containsKey(k)||!path.add(k)||!r.codeType().equals("TREE")&&!parents.get(k).isEmpty()){
                    flag(r,"values","잘못된 상위값 또는 순환 경로 · "+key);return;
                }
            }
            done.addAll(path);
        }
    }
    private final Map<Row,Boolean> sourceCache=new HashMap<>();
    private boolean validSources(Row r,Set<Row> path,int depth){
        if(r==null||!r.kind.equals("CODE")||r.individual()||r.codeType().isEmpty()||depth>=32||path.contains(r))return false;
        if(!Set.of("MERGE","REFERENCE").contains(r.codeType()))return true;
        if(sourceCache.containsKey(r))return sourceCache.get(r);
        var refs=r.detail==null?Arrays.stream(r.get("참조코드").split(",",-1)).map(s->lookup(s,domains,"")).toList():
            r.detail.sources.stream().map(byId::get).toList();
        path.add(r);
        boolean valid=(r.codeType().equals("REFERENCE")?refs.size()==1:refs.size()>=2)
            &&new HashSet<>(refs).size()==refs.size()&&refs.stream().allMatch(x->validSources(x,path,depth+1));
        path.remove(r);sourceCache.put(r,valid);return valid;
    }
}
