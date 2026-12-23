package kr.aod.mdm;

import java.security.Principal;
import java.util.*;
import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;
import static kr.aod.mdm.WordApi.*;
import static kr.aod.mdm.FlowGraph.*;

@RestController
@RequestMapping("/api/v1")
class SheetRouting {
    private final Workflow flow;
    private final FlowGraph graph;
    private final JdbcTemplate sql;
    private final JsonMapper json;
    SheetRouting(Workflow flow,FlowGraph graph,JdbcTemplate sql,JsonMapper json){
        this.flow=flow;this.graph=graph;this.sql=sql;this.json=json;
    }
    @ExceptionHandler(Invalid.class)
    ResponseEntity<?> error(Invalid e){return ResponseEntity.status(e.p.code()).body(Map.of("success",false,"errorCode",e.p.key(),"message",e.p.message()));}

    record Type(String code,String name,boolean enabled,int revision,List<String> targets){}
    record Line(String requestType,String div,String name,Plan plan){}
    record Route(String type,String typeName,UUID lineId,String lineName,Plan plan){}
    record Scope(String div,String kind){}
    static String typeCode(String code){return code==null?"STANDARD":code;}
    private List<Type> types(){
        return sql.query("""
            SELECT t."TYPE_CD",t."TYPE_NM",t."USE_YN",t."REV_SEQ",
                ARRAY(SELECT "TARGET_CD" FROM "TBST_APPLY_TYPE_TARGET" m JOIN "TBST_APPLY_TARGET" USING("TARGET_CD")
                      WHERE m."TYPE_CD"=t."TYPE_CD" ORDER BY "SORT_SEQ")
            FROM "TBST_APPLY_TYPE" t ORDER BY t."TYPE_CD"='STANDARD' DESC,t."REG_DTM",t."TYPE_CD"
            """,(r,i)->new Type(r.getString(1),r.getString(2),r.getBoolean(3),r.getInt(4),Arrays.asList((String[])r.getArray(5).getArray())));
    }
    @GetMapping("/settings/request-types")
    Object settings(Principal u){
        flow.require(u,"admin");
        return ok(Map.of("types",types(),"targets",sql.queryForList("""
            SELECT "TARGET_CD" code,"TARGET_NM" name,"MODULE_CD" module FROM "TBST_APPLY_TARGET" ORDER BY "SORT_SEQ"
            """),"lines",sql.queryForList("""
            SELECT "LINE_ID" id,"TYPE_CD" AS "requestType","STD_DIV_CD" div,"LINE_NM" name FROM "TBST_APPLY_LINE" WHERE "USE_YN" ORDER BY "REG_DTM"
            """)));
    }
    @Transactional
    @PostMapping("/settings/request-types")
    Object save(Principal u,@RequestBody Type t){
        flow.require(u,"admin");
        check(trim(t.code).matches("[A-Z][A-Z0-9_]{0,39}")&&!trim(t.name).isEmpty()&&t.name.length()<=60,"유형 코드와 이름을 확인하세요.");
        check(t.targets!=null&&new HashSet<>(t.targets).size()==t.targets.size()&&
            sql.queryForList("SELECT \"TARGET_CD\" FROM \"TBST_APPLY_TARGET\"",String.class).containsAll(t.targets),"신청 항목을 확인하세요.");
        check(!sql.queryForObject("SELECT EXISTS(SELECT FROM \"TBST_APPLY_TYPE\" WHERE \"TYPE_NM\"=? AND \"TYPE_CD\"<>?)",Boolean.class,t.name.strip(),t.code),"동일한 신청유형 이름이 있습니다.");
        if(t.revision==0)fresh(sql.update("""
            INSERT INTO "TBST_APPLY_TYPE"("TYPE_CD","TYPE_NM","USE_YN") VALUES(?,?,?) ON CONFLICT DO NOTHING
            """,t.code,t.name.strip(),t.enabled)==1);
        else fresh(sql.update("""
            UPDATE "TBST_APPLY_TYPE" SET "TYPE_NM"=?,"USE_YN"=?,"REV_SEQ"="REV_SEQ"+1 WHERE "TYPE_CD"=? AND "REV_SEQ"=?
            """,t.name.strip(),t.enabled,t.code,t.revision)==1);
        sql.update("DELETE FROM \"TBST_APPLY_TYPE_TARGET\" WHERE \"TYPE_CD\"=?",t.code);
        for(String key:t.targets)sql.update("INSERT INTO \"TBST_APPLY_TYPE_TARGET\" VALUES(?,?)",t.code,key);
        return ok(true);
    }
    @Transactional
    @PostMapping("/settings/request-lines")
    Object publish(Principal u,@RequestBody Line line){
        flow.require(u,"admin");
        check(types().stream().anyMatch(t->t.code.equals(line.requestType))&&
            sql.queryForObject("SELECT EXISTS(SELECT FROM tbst_division WHERE code=?)",Boolean.class,line.div),"신청유형과 표준구분을 확인하세요.");
        check(!trim(line.name).isEmpty()&&line.name.length()<=60,"결재라인 이름을 입력하세요.");
        graph.compile(line.plan,null,line.div);
        String raw=json.writeValueAsString(line.plan);
        check(raw.getBytes(StandardCharsets.UTF_8).length<=65535,"설계 크기를 줄여주세요.");
        UUID id=UUID.randomUUID();
        check(sql.update("""
            INSERT INTO "TBST_APPLY_LINE"("LINE_ID","TYPE_CD","STD_DIV_CD","LINE_NM","PLAN_CN")
            VALUES(?,?,?,?,?) ON CONFLICT DO NOTHING
            """,id,line.requestType,line.div,line.name.strip(),raw)==1,"같은 이름의 결재라인이 있습니다.");
        return ok(id);
    }
    @Transactional
    @PostMapping("/settings/request-lines/{id}/disable")
    Object disable(Principal u,@PathVariable UUID id){
        flow.require(u,"admin");
        fresh(sql.update("UPDATE \"TBST_APPLY_LINE\" SET \"USE_YN\"=false WHERE \"LINE_ID\"=? AND \"USE_YN\"",id)==1);
        return ok(true);
    }
    // Only a server-side, published plan may be selected by an applicant.
    Route resolve(String code,UUID id,List<Word> items){
        var names=sql.queryForList("""
            SELECT "TYPE_NM" FROM "TBST_APPLY_TYPE" WHERE "TYPE_CD"=? AND "USE_YN" FOR SHARE
            """,String.class,typeCode(code));
        check(!names.isEmpty(),"신청유형이 중지되었습니다. 유형을 다시 선택하세요.");
        var allowed=sql.queryForList("""
            SELECT "TARGET_CD" FROM "TBST_APPLY_TYPE_TARGET" JOIN "TBST_APPLY_TARGET" USING("TARGET_CD")
            WHERE "TYPE_CD"=? AND "MODULE_CD"='STANDARD'
            """,String.class,typeCode(code));
        for(var item:items)check(allowed.contains(item.targetTypeCd()),names.getFirst()+" 유형에 포함할 수 없는 항목입니다. "+item.wordNm());
        if(id==null)return new Route(typeCode(code),names.getFirst(),null,"항목별 기본 결재선",null);
        var lines=sql.queryForList("""
            SELECT "STD_DIV_CD" div,"LINE_NM" name,"PLAN_CN" plan FROM "TBST_APPLY_LINE"
            WHERE "LINE_ID"=? AND "TYPE_CD"=? AND "USE_YN" FOR SHARE
            """,id,typeCode(code));
        check(!lines.isEmpty()&&items.stream().allMatch(w->w.stdDivCd().equals(lines.getFirst().get("div"))),"선택한 결재라인을 사용할 수 없습니다. 신청유형과 표준구분을 확인하세요.");
        var line=lines.getFirst();
        return new Route(typeCode(code),names.getFirst(),id,(String)line.get("name"),json.readValue((String)line.get("plan"),Plan.class));
    }
    record Stage(String id,String type,String label,int x,int y,String next,String alt,
                 String rule,List<String> actors,List<String> candidates,String condition){}
    record Preview(UUID id,String requestType,String div,String kind,String name,List<Stage> stages){}
    @PostMapping("/request-options")
    Object options(Principal u,@RequestBody List<Scope> targets){
        flow.require(u,"writer");
        check(targets!=null&&targets.size()<=500,"신청 대상을 확인하세요.");
        var types=types().stream().filter(Type::enabled).toList();
        var labels=labels();
        var previews=new ArrayList<Preview>();
        var scopes=new LinkedHashSet<Scope>();
        for(var target:targets){
            check(target!=null&&CustomFields.STANDARD.contains(scope(trim(target.kind))),"지원하지 않는 표준대상입니다.");
            scopes.add(new Scope(target.div,scope(target.kind)));
        }
        for(String div:scopes.stream().map(Scope::div).distinct().toList()){
            flow.requireDivision(u,div);
            var directory=graph.directory(div);
            for(var s:scopes)if(s.div.equals(div)){
                var published=sql.queryForList("SELECT published,version FROM mdm_flow WHERE div=? AND kind=? AND published IS NOT NULL",div,s.kind);
                if(!published.isEmpty()){
                    var row=published.getFirst();
                    previews.add(new Preview(null,null,div,s.kind,"게시 워크플로우 v"+row.get("version"),describe((String)row.get("published"),directory,labels,u)));
                }else{
                    var routes=sql.queryForList("SELECT template,stages,majority FROM tbst_route WHERE div=? AND kind=?",div,s.kind);
                    if(routes.isEmpty()&&!flow.localMode())continue;
                    var route=routes.isEmpty()?Map.of("stages","reviewer"):routes.getFirst();
                    String title=Objects.toString(route.get("template"),"");
                    var steps=((String)route.get("stages")).split(">");
                    List<Stage> list=new ArrayList<>();
                    list.add(new Stage("start","START","신청",0,0,"s0","","",List.of(),List.of(),""));
                    for(int i=0;i<steps.length;i++){
                        boolean last=i==steps.length-1;
                        var logins=Arrays.stream(steps[i].split(",")).map(String::strip).toList();
                        var users=logins.stream().map(v->labels.getOrDefault("USER:"+v,v)).toList();
                        var right=directory.getOrDefault(last?"RIGHT:STANDARD_APPROVE":"RIGHT:STANDARD_REVIEW",Set.of());
                        boolean eligible=!logins.contains(u.getName())&&right.containsAll(logins);
                        list.add(new Stage("s"+i,last?"APPROVE":"AGREE",last?"최종 승인":"합의",(i+1)*250,0,last?"done":"s"+(i+1),"reject",
                            last?"ANY":Boolean.TRUE.equals(route.get("majority"))?"MAJORITY":"ALL",users,eligible?users:List.of(),""));
                    }
                    list.add(new Stage("done","DONE","승인 완료",(steps.length+1)*250,0,"","","",List.of(),List.of(),""));
                    list.add(new Stage("reject","REJECT","반려",steps.length*250,185,"","","",List.of(),List.of(),""));
                    previews.add(new Preview(null,null,div,s.kind,title.isBlank()?"기본 결재선":title,list));
                }
            }
            for(var row:sql.queryForList("""
                SELECT "LINE_ID" id,"TYPE_CD" code,"LINE_NM" name,"PLAN_CN" plan FROM "TBST_APPLY_LINE"
                WHERE "STD_DIV_CD"=? AND "USE_YN" ORDER BY "LINE_NM"
                """,div)){
                String code=(String)row.get("code");
                if(types.stream().noneMatch(t->t.code.equals(code)&&targets.stream().anyMatch(s->s.div.equals(div)&&t.targets.contains(s.kind))))continue;
                previews.add(new Preview((UUID)row.get("id"),code,div,null,(String)row.get("name"),describe((String)row.get("plan"),directory,labels,u)));
            }
        }
        return ok(Map.of("types",types,"lines",previews));
    }
    private Map<String,String> labels(){
        var labels=new HashMap<String,String>();
        sql.query("SELECT login,display_nm FROM tbst_person",r->{labels.put("USER:"+r.getString(1),r.getString(2)+" ("+r.getString(1)+")");});
        sql.query("SELECT code,name FROM mdm_role",r->{labels.put("ROLE:"+r.getString(1),"역할 · "+r.getString(2));});
        sql.query("SELECT id,kind,nm FROM mdm_party",r->{labels.put(r.getString(2)+":"+r.getString(1),(r.getString(2).equals("GROUP")?"그룹 · ":"권한 · ")+r.getString(3));});
        labels.put("RIGHT:STANDARD_APPROVE","권한 · 표준승인");
        labels.put("RIGHT:STANDARD_REVIEW","권한 · 표준검토");
        return labels;
    }

    // Use the plan and branch decisions captured at submission, even after a new publication.
    Object history(Word word,List<Map<String,Object>> steps){
        var raw=sql.queryForList("SELECT snapshot FROM mdm_run WHERE req_id=?::uuid",String.class,word.reqId());
        var owners=new LinkedHashMap<String,List<String>>();
        var alternate=new HashSet<String>();
        String active="";
        for(var step:steps){
            String key=Objects.toString(step.get("node_id"),"s"+step.get("step_no"));
            owners.computeIfAbsent(key,k->new ArrayList<>()).add(step.get("display_nm")+" ("+step.get("owner_id")+")");
            if(Boolean.TRUE.equals(step.get("active")))active=key;
            if("REJECT".equals(step.get("decision")))alternate.add(key);
        }
        var stages=new ArrayList<Stage>();
        if(!raw.isEmpty()){
            var run=json.readValue(raw.getFirst(),Run.class);
            var labels=labels();
            run.tests().forEach((k,v)->{if(!v)alternate.add(k);});
            for(var n:run.plan().nodes()){
                List<String> actors=List.of(),users=List.of();
                if(human(n)){
                    actors=n.actors().stream().map(a->labels.getOrDefault(a,"이전 지정 대상")).toList();
                    users=owners.get(n.id());
                    if(users==null)users=run.owners().getOrDefault(n.id(),List.of()).stream().map(id->labels.getOrDefault("USER:"+id,id)).toList();
                }
                String condition=n.type().equals("BRANCH")?(alternate.contains(n.id())?"거짓":"참"):"";
                stages.add(new Stage(n.id(),n.type(),n.label(),n.x(),n.y(),n.next(),n.alt(),n.rule(),actors,users,condition));
            }
        }else{
            stages.add(new Stage("start","START","신청",0,0,owners.isEmpty()?"done":"s1","","",List.of(),List.of(),""));
            for(var entry:owners.entrySet()){
                int i=Integer.parseInt(entry.getKey().substring(1));
                var row=steps.stream().filter(s->s.get("step_no").equals(i)).findFirst().orElseThrow();
                boolean last=Boolean.TRUE.equals(row.get("final_step"));
                stages.add(new Stage(entry.getKey(),last?"APPROVE":"AGREE",last?"최종 승인":"합의",250*i,0,
                    last?"done":"s"+(i+1),"reject",last?"ANY":Boolean.TRUE.equals(row.get("majority"))?"MAJORITY":"ALL",
                    entry.getValue(),entry.getValue(),""));
            }
            stages.add(new Stage("done","DONE","승인 완료",(owners.size()+1)*250,0,"","","",List.of(),List.of(),""));
            stages.add(new Stage("reject","REJECT","반려",owners.size()*250,180,"","","",List.of(),List.of(),""));
        }
        return Map.of("stages",stages,"div",word.stdDivCd(),"kind",word.targetTypeCd(),"name",word.wordNm(),
            "active",active,"alternate",alternate,"status",word.statusCd());
    }
    private List<Stage> describe(String raw,Map<String,Set<String>> directory,Map<String,String> labels,Principal u){
        return json.readValue(raw,Plan.class).nodes().stream().map(n->{
            var users=human(n)?candidates(n,directory):new TreeSet<String>();
            users.remove(u.getName());
            var names=users.stream().map(id->labels.getOrDefault("USER:"+id,id)).toList();
            var actors=human(n)?n.actors().stream().map(id->labels.getOrDefault(id,"지정 대상 없음")).toList():List.<String>of();
            String condition=n.type().equals("BRANCH")?n.field()+" "+n.op()+" "+n.value():"";
            return new Stage(n.id(),n.type(),n.label(),n.x(),n.y(),n.next(),n.alt(),n.rule(),actors,names,condition);
        }).toList();
    }
}
