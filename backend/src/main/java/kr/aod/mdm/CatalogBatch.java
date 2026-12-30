package kr.aod.mdm;

import java.util.*;
import java.util.stream.Collectors;
import static kr.aod.mdm.WordApi.*;

/** One approved dictionary snapshot for all rows of a batch. */
final class CatalogBatch {
    final Catalog catalog;
    final String kind,label;
    private final Map<String,List<Word>> names;
    CatalogBatch(String kind,List<Word> rows){
        this.kind=kind;
        label=switch(kind){case "DOMAIN"->"도메인";case "CODE"->"코드";case "TERM"->"용어";default->throw new IllegalArgumentException();};
        catalog=new Catalog(rows);
        names=rows.stream().collect(Collectors.groupingBy(Word::wordNm));
    }
    record Candidate(String wordId,String baseId,String wordNm,String engNm,String engAbbrNm,String classYn,String wordDesc,Map<String,String> extra,Map<String,String> custom){}
    List<Candidate> lookup(List<String> requested){
        var result=new ArrayList<Candidate>();
        for(String name:requested)for(Word w:names.getOrDefault(name,List.of())){
            if(!kind.equals(w.targetTypeCd()))continue;
            var d=w.detail();
            var extra=new HashMap<String,String>();
            extra.put("구성단어",join(d.parts));
            if(kind.equals("TERM")){
                extra.put("도메인명",reference(d.domainId));
            }else{
                extra.put("그룹",d.groupNm);
                extra.put("데이터타입",d.dataType);
                extra.put("길이",String.valueOf(d.length));
                extra.put("소수점",String.valueOf(d.scale));
            }
            if(kind.equals("CODE")){
                extra.put("코드구분","INDIVIDUAL".equals(d.category)?"개별":"공통");
                extra.put("코드유형",switch(trim(d.codeType)){case "TREE"->"계층";case "MERGE"->"통합";case "REFERENCE"->"참조";case "SINGLE"->"단일";default->"";});
                extra.put("유효값",values(d));
                extra.put("참조코드",join(d.sources));
                extra.put("시스템",d.systemNm);
                extra.put("데이터베이스",d.dbNm);
                extra.put("테이블",d.tableNm);
                if(!d.codeSources.isEmpty()){
                    extra.put("테이블",d.codeSources.stream().map(Attributes.CodeSource::tableNm).collect(Collectors.joining("|")));
                    extra.put("코드컬럼",d.codeSources.stream().map(Attributes.CodeSource::columnNm).collect(Collectors.joining("|")));
                    extra.put("코드ID",d.codeSources.stream().map(Attributes.CodeSource::codeId).collect(Collectors.joining("|")));
                }
            }
            result.add(new Candidate(w.wordId(),w.reqId(),name,w.engNm(),w.engAbbrNm(),w.classYn(),w.wordDesc(),extra,d.custom));
        }
        return result;
    }
    private String reference(String id){
        Word w=catalog.entries.get(id);
        if(w==null)return "";
        if(w.targetTypeCd().equals("DOMAIN")&&names.get(w.wordNm()).stream().filter(x->x.targetTypeCd().equals("DOMAIN")).count()>1)
            return w.detail().format(w.wordNm());
        boolean ambiguous=w.targetTypeCd().equals("WORD")&&names.get(w.wordNm()).stream().filter(x->x.targetTypeCd().equals("WORD")).count()>1;
        return ambiguous?w.wordNm()+"["+w.engAbbrNm()+"]":w.wordNm();
    }
    private String join(List<String> ids){
        return ids.stream().map(this::reference).collect(Collectors.joining(","));
    }
    private String id(String text,String... kinds){
        String name=text.strip(),abbr="";
        if(kinds[0].equals("DOMAIN")&&name.contains(" ")){
            for(var candidate:names.getOrDefault(name.substring(0,name.indexOf(' ')),List.of()))
                if(candidate.targetTypeCd().equals("DOMAIN")&&name.equals(candidate.detail().format(candidate.wordNm())))return candidate.wordId();
        }
        int left=name.lastIndexOf('[');
        if(left>0&&name.endsWith("]")&&kinds[0].equals("WORD")&&!names.containsKey(name)){
            abbr=name.substring(left+1,name.length()-1);
            name=name.substring(0,left);
        }
        Word found=null;
        for(var w:names.getOrDefault(name,List.of())){
            if(!List.of(kinds).contains(w.targetTypeCd())||!abbr.isEmpty()&&!abbr.equals(w.engAbbrNm()))continue;
            check(found==null,(kinds[0].equals("DOMAIN")?"여러 도메인 중 인포타입명으로 지정하세요 · ":"동음이의어는 단어명[약어]로 구분하세요 · ")+name);
            found=w;
        }
        check(found!=null,"같은 표준구분에서 승인된 "+(kinds[0].equals("WORD")?"단어":kinds.length>1?"도메인 또는 코드":"코드")+"를 찾을 수 없습니다 · "+text);
        return found.wordId();
    }
    private List<String> ids(String raw,String type){
        if(raw.isBlank())return List.of();
        return Arrays.stream(raw.split(",",-1)).map(n->id(n,type)).toList();
    }
    private static String get(Map<String,String> fields,String key,String fallback){
        String value=trim(fields.get(key));
        return value.isEmpty()?trim(fallback):value;
    }
    private static int number(Map<String,String> fields,String key,int fallback){
        try{return Integer.parseInt(get(fields,key,Integer.toString(fallback)));}
        catch(NumberFormatException e){throw new Invalid(400,"VAL0001",key+"에 정수를 입력하세요.");}
    }
    Form form(String div,WordBatchApi.Line row){
        String type=trim(row.applyType()),name=trim(row.wordNm());
        check(!name.isBlank(),label+"명을 입력하세요.");
        check(Set.of("NEW","UPDATE","DELETE").contains(type),"작업구분을 확인하세요.");
        Word original=null;
        if(!type.equals("NEW")){
            check(row.wordId()!=null && row.baseId()!=null,"등록된 "+label+" 원본을 확인하세요.");
            original=catalog.require(row.wordId().toString(),kind);
            check(original.reqId().equals(row.baseId().toString())&&original.wordNm().equals(name),"원본이 변경되었습니다. 등록 항목을 다시 대조하세요.");
        }
        var d=original==null?new Attributes():original.detail();
        String abbr=trim(row.engAbbrNm()),desc=trim(row.wordDesc());
        if(original!=null){
            if(abbr.isBlank())abbr=original.engAbbrNm();
            if(desc.isBlank())desc=original.wordDesc();
        }
        if(!type.equals("DELETE")){
            if(!kind.equals("TERM")&&original!=null)check(abbr.equals(original.engAbbrNm()),label+" 영문약어명은 변경할 수 없습니다.");
            Map<String,String> x=row.extra()==null?Map.of():row.extra();
            String parts=trim(x.get("구성단어"));
            if(!parts.isEmpty()&&!parts.equals(join(d.parts)))d.parts=ids(parts,"WORD");
            if(kind.equals("TERM")){
                String domain=get(x,"도메인명",reference(d.domainId));
                check(!domain.isEmpty(),"도메인명을 입력하세요.");
                d.domainId=id(domain,"DOMAIN","CODE");
                check(!d.parts.isEmpty(),"구성단어를 순서대로 입력하세요.");
            }else{
                d.groupNm=get(x,"그룹",original==null&&kind.equals("CODE")?"코드":d.groupNm);
                d.dataType=get(x,"데이터타입",d.dataType).toUpperCase(Locale.ROOT);
                d.length=number(x,"길이",d.length);
                d.scale=number(x,"소수점",d.scale);
                if(kind.equals("CODE"))code(x,d);
            }
            if(abbr.isEmpty()&&!d.parts.isEmpty()&&original==null)
                abbr=catalog.parts(name,d.parts).stream().map(Word::engAbbrNm).collect(Collectors.joining("_"));
        }
        return new Form(null,row.wordId(),row.baseId(),div,type,"TEMP",name,original==null?"":original.engNm(),abbr,"N",desc,kind,d);
    }
    private static String values(Attributes d){
        return d.values.stream().map(v->v.value()+"="+v.name()+(trim(v.parent()).isEmpty()?"":"="+v.parent())).collect(Collectors.joining("|"));
    }
    private void code(Map<String,String> x,Attributes d){
        d.category=switch(get(x,"코드구분",d.category).toUpperCase(Locale.ROOT)){
            case "","공통","공통코드","COMMON"->"COMMON";
            case "개별","개별코드","INDIVIDUAL"->"INDIVIDUAL";
            default->throw new Invalid(400,"VAL0001","코드구분은 공통 또는 개별입니다.");
        };
        if(d.category.equals("INDIVIDUAL")){
            d.systemNm=get(x,"시스템",d.systemNm);
            d.dbNm=get(x,"데이터베이스",d.dbNm);
            String tables=get(x,"테이블",d.tableNm);
            if(!tables.isEmpty()||!trim(x.get("코드컬럼")).isEmpty()||!trim(x.get("코드ID")).isEmpty()){
                String[] table=tables.split("\\|",-1),column=trim(x.get("코드컬럼")).split("\\|",-1),ids=trim(x.get("코드ID")).split("\\|",-1);
                check(column.length==table.length&&ids.length==table.length,"테이블, 코드컬럼, 코드ID의 개수를 맞추세요.");
                var links=new ArrayList<Attributes.CodeSource>();
                for(int i=0;i<table.length;i++){
                    var old=i<d.codeSources.size()?d.codeSources.get(i):null;
                    if(old!=null&&old.tableNm().equals(table[i])&&old.columnNm().equals(column[i])&&old.codeId().equals(ids[i]))links.add(old);
                    else links.add(new Attributes.CodeSource(trim(table[i]),trim(column[i]),trim(ids[i]),d.systemNm,d.dbNm));
                }
                d.codeSources=links;
                d.tableNm="";
            }
            d.sources=List.of();d.values=List.of();d.codeType="";
            return;
        }
        d.codeSources=List.of();
        d.tableNm=d.dbNm=d.systemNm="";
        d.codeType=switch(get(x,"코드유형",d.codeType).toUpperCase(Locale.ROOT)){
            case "","단일","단일코드","SINGLE"->"SINGLE";
            case "계층","계층코드","TREE"->"TREE";
            case "참조","참조코드","REFERENCE"->"REFERENCE";
            case "통합","통합코드","MERGE"->"MERGE";
            default->throw new Invalid(400,"VAL0001","코드유형은 단일, 계층, 참조, 통합 중에서 선택하세요.");
        };
        if(Set.of("REFERENCE","MERGE").contains(d.codeType)){
            d.sources=ids(get(x,"참조코드",join(d.sources)),"CODE");
            d.values=List.of();
            return;
        }
        d.sources=List.of();
        String raw=trim(x.get("유효값"));
        if(raw.isEmpty()||raw.equals(values(d)))return;
        var old=new HashMap<String,Attributes.Value>();
        for(var v:d.values)old.put(v.value(),v);
        var parsed=new ArrayList<Attributes.Value>();
        for(String part:raw.split("[|\\n]",-1)){
            String[] pair=part.strip().split("=",-1);
            check(pair.length==2||pair.length==3,"유효값 형식은 값=이름 또는 값=이름=상위값입니다 · "+part);
            var v=old.get(pair[0].strip());
            String parent=pair.length==3?pair[2].strip():"";
            check(parent.isEmpty()||d.codeType.equals("TREE"),"상위값은 계층코드에서만 지정하세요.");
            parsed.add(new Attributes.Value(pair[0].strip(),pair[1].strip(),parsed.size()+1,v==null?"":v.description(),
                v==null?"1900-01-01":v.start(),v==null?"9999-12-31":v.end(),parent));
        }
        d.values=parsed;
    }
    void checkChange(Word w){
        if(!w.applyType().equals("UPDATE"))return;
        Word old=catalog.require(w.wordId(),kind);
        var previous=old.detail();
        previous.infoType=w.detail().infoType;
        check(!old.engAbbrNm().equals(w.engAbbrNm())||!old.wordDesc().equals(w.wordDesc())||
            !previous.json().equals(w.detail().json()),"변경한 내용이 없습니다.");
    }
    void validate(Map<Integer,Word> seen,Map<Integer,String> errors,SheetApi sheets){
        for(var w:seen.values()){
            if(w.applyType().equals("DELETE"))catalog.entries.remove(w.wordId());
            else catalog.entries.put(w.wordId(),w);
        }
        seen.forEach((index,w)->{
            try{
                if(w.applyType().equals("DELETE"))sheets.checkDrop(w,catalog);
                else catalog.validate(w,true);
            }catch(Invalid ex){errors.put(index,ex.p.message());}
        });
    }
}
