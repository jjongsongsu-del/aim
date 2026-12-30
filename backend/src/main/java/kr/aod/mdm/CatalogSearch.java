package kr.aod.mdm;

import java.util.*;
import tools.jackson.databind.json.JsonMapper;
import static kr.aod.mdm.WordApi.check;

/** Shared by count, paging and export. Only server-defined expressions become SQL. */
public final class CatalogSearch {
    private static final JsonMapper JSON=JsonMapper.builder().build();
    private static final String ROW="tbed_word_request";
    record Rule(String field,String op,String value,String upper) {}
    record Query(String keyword,String predicate,List<String> args,boolean domainTree) {
        Query(String keyword,String predicate,List<String> args){this(keyword,predicate,args,false);}
        Query byDomain(){return new Query(keyword,predicate,args,true);}
    }
    static final String DOMAIN_KEY="STD_DIV_CD, DETAIL->>'groupNm', WORD_NM";
    // Rank by type before dictionary and group so paging and integrated search use the same hierarchy.
    static final String DOMAIN_RANK = """
        SELECT req_id AS domain_req, dense_rank() OVER (
            ORDER BY grp.kind, STD_DIV_CD, DETAIL->>'groupNm', WORD_NM
        ) AS pos FROM tbed_word_request
        LEFT JOIN (
            SELECT m."STD_DIV_CD" AS dictionary, g."DOMN_GRP_NM" AS group_name, g."DOMN_GRP_TYPE_CD" AS kind
            FROM "TBST_DIVISION_DOMN_GRP" m JOIN "TBED7100" g USING ("DOMN_GRP_ID")
        ) grp ON grp.dictionary=STD_DIV_CD AND grp.group_name=DETAIL->>'groupNm'
        """;
    private final List<String> args=new ArrayList<>();
    private final Map<String,String> fields=new LinkedHashMap<>();
    private final Map<String,Boolean> custom=new LinkedHashMap<>();
    private final Set<String> options=new HashSet<>(Set.of("dataType","category","codeType","classYn","groupNm"));

    public static String count(Map<String,Object> params){
        String key=((Query)params.get("search")).domainTree ? "DISTINCT ("+DOMAIN_KEY+")" : "*";
        return "SELECT count("+key+") FROM tbed_word_request "+WordMapper.FILTER+where(params);
    }
    public static String list(Map<String,Object> params){
        if(((Query)params.get("search")).domainTree)
            return "WITH ranked AS ("+DOMAIN_RANK+WordMapper.FILTER+where(params)+") "+WordMapper.SELECT+
                " JOIN ranked ON domain_req=req_id WHERE pos>#{offset} AND pos<=#{offset}+#{size}"+
                " ORDER BY pos, DETAIL->>'dataType', (DETAIL->>'length')::int, (DETAIL->>'scale')::int, REQ_ID";
        return WordMapper.SELECT+WordMapper.FILTER+where(params)+
            " ORDER BY CASE WHEN #{view}='history' THEN COALESCE(PROCESSED_DTM,APPLY_DTM) ELSE APPLY_DTM END DESC, REQ_ID LIMIT #{size} OFFSET #{offset}";
    }
    private static String where(Map<String,Object> params){
        return " AND ("+((Query)params.get("search")).predicate()+")";
    }
    static Query parse(String view,String kind,String keyword,String field,String conditions,CustomFields schema){
        boolean catalog="words".equals(view)&&CustomFields.FIELD_TARGETS.contains(kind);
        if(!catalog){
            check(field.isEmpty()&&conditions.isEmpty(),"검색항목을 확인하세요.");
            return new Query(keyword,"TRUE",List.of());
        }
        if(keyword.isBlank()&&conditions.isBlank())return new Query("","TRUE",List.of());
        Rule[] rules;
        try {
            rules=conditions.isBlank()?new Rule[0]:JSON.readValue(conditions,Rule[].class);
        } catch(RuntimeException e){
            throw new WordApi.Invalid(400,"VAL0001","상세검색 조건을 확인하세요.");
        }
        check(rules!=null&&rules.length<=10,"상세검색 조건은 최대 10개입니다.");
        var search=new CatalogSearch(kind,schema);
        var predicates=new ArrayList<String>();
        if(!keyword.isBlank()){
            String key=field.isBlank()?"all":field;
            boolean exact=search.options.contains(key)||Set.of("length","scale").contains(key);
            predicates.add(search.match(new Rule(key,exact?"eq":"contains",keyword,null)));
        }
        for(var rule:rules)predicates.add(search.match(rule));
        return new Query("",predicates.isEmpty()?"TRUE":String.join(" AND ",predicates),search.args);
    }

    private CatalogSearch(String kind,CustomFields schema){
        fields.put("wordNm","word_nm");
        fields.put("engAbbrNm","eng_abbr_nm");
        if(!kind.equals("CODE"))fields.put("engNm","eng_nm");
        fields.put("wordDesc","word_desc");
        if(kind.equals("WORD")){
            fields.put("classYn","CASE class_yn WHEN 'Y' THEN '예' ELSE '아니오' END");
            fields.put("synonym","alias.word_nm");
            fields.put("forbidden","alias.word_nm");
        }else if(kind.equals("FORBIDDEN")||kind.equals("SYNONYM")){
            fields.put("parentNm","parent.word_nm");
            fields.put("parentAbbr","parent.eng_abbr_nm");
        }else{
            fields.put("infoType","detail->>'infoType'");
            fields.put("parts","part.word_nm");
            if(kind.equals("TERM")){
                fields.put("domainNm","dom.word_nm");
                fields.put("dataType","dom.detail->>'dataType'");
                fields.put("groupNm","dom.detail->>'groupNm'");
            }else{
                for(String key:List.of("groupNm","dataType","length","scale","unit","storage","display"))
                    fields.put(key,"detail->>'"+key+"'");
                if(kind.equals("CODE")){
                    fields.put("category","CASE detail->>'category' WHEN 'COMMON' THEN '공통코드' WHEN 'INDIVIDUAL' THEN '개별코드' END");
                    fields.put("codeType","CASE WHEN detail->>'category'='COMMON' THEN CASE detail->>'codeType' WHEN 'SINGLE' THEN '단일코드' WHEN 'TREE' THEN '계층코드' WHEN 'REFERENCE' THEN '참조코드' WHEN 'MERGE' THEN '통합코드' END END");
                    fields.put("value","v->>'value'");
                    fields.put("valueName","v->>'name'");
                    fields.put("valueDesc","v->>'description'");
                    for(String key:List.of("tableNm","columnNm","codeId"))
                        fields.put(key,"src->>'"+key+"'");
                }
            }
        }
        for(var f:schema.active(kind)){
            custom.put("custom."+f.id(),f.multi());
            if(!f.options().isEmpty())options.add("custom."+f.id());
        }
    }

    private String bind(String value){
        args.add(value);
        return "#{search.args["+(args.size()-1)+"]}";
    }

    private String match(Rule r){
        check(r!=null&&r.field!=null&&r.op!=null&&r.value!=null&&!r.value.isBlank()&&r.value.length()<=200,"검색항목과 검색어(최대 200자)를 확인하세요.");
        boolean all=r.field.equals("all");
        check(all||fields.containsKey(r.field)||custom.containsKey(r.field),"사용 가능한 검색항목을 선택하세요.");
        String value=r.value.trim();
        if(Set.of("gte","lte","between").contains(r.op)){
            check(Set.of("length","scale").contains(r.field)&&value.matches("[0-9]{1,9}"),"길이는 0 이상의 정수로 입력하세요.");
            String n="NULLIF("+fields.get(r.field)+",'')::numeric";
            if(r.op.equals("between")){
                check(r.upper!=null&&r.upper.matches("[0-9]{1,9}")&&Integer.parseInt(value)<=Integer.parseInt(r.upper),"길이 범위를 확인하세요.");
                return n+" BETWEEN "+bind(value)+"::numeric AND "+bind(r.upper)+"::numeric";
            }
            return n+(r.op.equals("gte")?" >= ":" <= ")+bind(value)+"::numeric";
        }
        if(r.field.equals("classYn")){
            if(value.equalsIgnoreCase("Y"))value="예";
            if(value.equalsIgnoreCase("N")||value.equals("아니요"))value="아니오";
        }
        String escaped=value.replace("!","!!");
        if(!r.op.equals("pattern"))escaped=escaped.replace("%","!%").replace("_","!_");
        String pattern=switch(r.op){
            case "contains" -> "%"+escaped+"%";
            case "exclude" -> options.contains(r.field)?escaped:"%"+escaped+"%";
            case "eq","pattern" -> escaped;
            case "starts" -> escaped+"%";
            case "ends" -> "%"+escaped;
            default -> throw new WordApi.Invalid(400,"VAL0001","검색 연산자를 확인하세요.");
        };
        String test=" ILIKE "+bind(pattern)+" ESCAPE '!'";
        List<String> any=new ArrayList<>();
        // Group fields of the same nested collection to scan it only once per rule.
        Map<String,List<String>> nested=new LinkedHashMap<>();
        fields.forEach((key,expr)->{
            if(!all&&!r.field.equals(key))return;
            if(key.equals("synonym")||key.equals("forbidden")){
                String target=key.equals("synonym")?"SYNONYM":"FORBIDDEN";
                any.add("word_id::text IN (SELECT alias.detail->>'parentId' FROM tbed_word_request alias "+
                    "WHERE alias.current_yn AND alias.target_cd='"+target+"' AND alias.word_nm"+test+")");
                return;
            }
            String from=switch(key){
                case "parentNm","parentAbbr" -> "tbed_word_request parent WHERE parent.current_yn AND parent.target_cd='WORD' AND parent.word_id=nullif("+ROW+".detail->>'parentId','')::uuid";
                case "parts" -> "jsonb_array_elements_text("+ROW+".detail->'parts') p(id) JOIN tbed_word_request part ON part.word_id=p.id::uuid WHERE part.current_yn AND part.target_cd='WORD'";
                case "domainNm","dataType","groupNm" -> expr.startsWith("dom.")?
                    "tbed_word_request dom WHERE dom.current_yn AND dom.word_id=nullif("+ROW+".detail->>'domainId','')::uuid AND dom.target_cd IN ('DOMAIN','CODE')":"";
                case "value","valueName","valueDesc" -> CODE_VALUES;
                case "tableNm","columnNm","codeId" -> "jsonb_array_elements("+ROW+".detail->'codeSources') src WHERE TRUE";
                default -> "";
            };
            if(from.isEmpty())any.add(expr+test);
            else nested.computeIfAbsent(from,k->new ArrayList<>()).add(expr+test);
        });
        custom.forEach((key,multi)->{
            if(!all&&!r.field.equals(key))return;
            String expr="detail->'custom'->>"+bind(key.substring(7));
            any.add(multi?"EXISTS (SELECT 1 FROM regexp_split_to_table("+expr+", '[|,]') val WHERE trim(val)"+test+")":expr+test);
        });
        nested.forEach((from,tests)->any.add("EXISTS (SELECT 1 FROM "+from+" AND ("+String.join(" OR ",tests)+"))"));
        return "("+String.join(" OR ",any)+")"+(r.op.equals("exclude")?" IS NOT TRUE":"");
    }

    // Follow current reference and merged codes, deduplicating shared sources.
    private static final String CODE_VALUES="""
        (WITH RECURSIVE codes(id,attrs) AS (
          SELECT tbed_word_request.word_id,tbed_word_request.detail
          UNION
          SELECT c.word_id,c.detail FROM codes a
          CROSS JOIN LATERAL jsonb_array_elements_text(a.attrs->'sources') s(id)
          JOIN tbed_word_request c ON c.word_id=s.id::uuid AND c.current_yn AND c.target_cd='CODE'
          WHERE a.attrs->>'codeType' IN ('REFERENCE','MERGE')
        ) SELECT attrs FROM codes WHERE coalesce(attrs->>'codeType','') NOT IN ('REFERENCE','MERGE')) leaf
        CROSS JOIN LATERAL jsonb_array_elements(leaf.attrs->'values') v WHERE TRUE
        """;
}
