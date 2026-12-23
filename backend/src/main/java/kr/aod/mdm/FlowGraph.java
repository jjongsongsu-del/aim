package kr.aod.mdm;

import java.util.*;
import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.core.env.Environment;
import tools.jackson.databind.json.JsonMapper;
import static kr.aod.mdm.WordApi.*;

@Component
class FlowGraph {
    record Node(String id,String type,String label,int x,int y,List<String> actors,String rule,
                String field,String op,String value,String next,String alt,String subject,String body) {}
    record Plan(List<Node> nodes) {}
    record Run(Plan plan,Map<String,List<String>> owners,Map<String,Boolean> tests){}
    record Party(UUID id,String kind,String name,List<String> members){}
    record Design(String div,String kind,int rev,Plan plan){}
    static boolean notice(Node n){return Set.of("MAIL","CHAT","NOTICE").contains(n.type);}
    final Delivery delivery;
    final JdbcTemplate sql;
    final JsonMapper json;
    final boolean local;
    FlowGraph(JdbcTemplate sql,JsonMapper json,Environment env,Delivery delivery){this.delivery=delivery;this.sql=sql;this.json=json;local=env.matchesProfiles("local");}
    static boolean human(Node n){return "AGREE".equals(n.type)||"APPROVE".equals(n.type);}
    static boolean terminal(Node n){return "DONE".equals(n.type)||"REJECT".equals(n.type);}
    static String encodeId(String kind,Object id){return kind+":"+id;}
    List<Map<String,Object>> parties(){
        return sql.queryForList("""
          SELECT p.id,p.kind,p.nm AS name,coalesce(array_agg(CASE WHEN m.grp IS NULL THEN 'USER:'||m.member_login ELSE 'GROUP:'||m.grp::text END)
            FILTER (WHERE m.party IS NOT NULL),'{}') AS members
          FROM mdm_party p LEFT JOIN mdm_member m ON m.party=p.id GROUP BY p.id,p.kind,p.nm ORDER BY p.kind,p.nm
          """).stream().map(row->{
             var members=row.get("members");
             if(members instanceof java.sql.Array a)try{row.put("members",a.getArray());}catch(java.sql.SQLException ex){throw new IllegalStateException(ex);}
             return row;
          }).toList();
    }
    Map<String,Set<String>> directory(){return directory("");}
    Map<String,Set<String>> directory(String div){
        var all=new HashMap<String,Set<String>>();
        for(var p:sql.queryForList("SELECT login,role_cd FROM tbst_person WHERE hash_value IS NOT NULL OR ?",local)){
            String user=(String)p.get("login");
            all.put("USER:"+user,Set.of(user));
        }
        for(var a:sql.queryForList("""
            SELECT DISTINCT a.login,a.role_id FROM mdm_assignment a
            WHERE a.scope='ALL' OR (a.scope='DIV' AND (a.target=? OR ?=''))
            """,div,div)){
            String user=(String)a.get("login");
            if(all.containsKey("USER:"+user))all.computeIfAbsent("ROLE:"+a.get("role_id"),k->new TreeSet<>()).add(user);
        }
        for(var a:sql.queryForList("""
            SELECT p.login,r.action FROM tbst_person p CROSS JOIN (VALUES ('STANDARD_REQUEST'),('STANDARD_APPROVE'),('STANDARD_REVIEW')) r(action)
            WHERE EXISTS(SELECT FROM tbst_division d WHERE (?='' OR d.code=?) AND mdm_allowed(p.login,r.action,d.code))
            """,div,div)){
            String user=(String)a.get("login");
            if(all.containsKey("USER:"+user))all.computeIfAbsent("RIGHT:"+a.get("action"),k->new TreeSet<>()).add(user);
        }
        for(var p:sql.queryForList("""
          SELECT p.kind,p.id,coalesce(m.member_login,g.member_login) AS login
          FROM mdm_party p LEFT JOIN mdm_member m ON p.id=m.party LEFT JOIN mdm_member g ON g.party=m.grp
          """)){
            var set=all.computeIfAbsent(encodeId((String)p.get("kind"),p.get("id")),k->new TreeSet<>());
            if(all.containsKey("USER:"+p.get("login")))set.add((String)p.get("login"));
        }
        return all;
    }
    void saveParty(Party p){
        check(("GROUP".equals(p.kind)||"PERMISSION".equals(p.kind))&&!trim(p.name).isBlank()&&p.name.length()<=60&&p.members!=null,"그룹 또는 권한 이름을 확인하세요.");
        var available=directory();
        UUID id=p.id==null?UUID.randomUUID():p.id;
        if(p.id==null)sql.update("INSERT INTO mdm_party(id,kind,nm) VALUES(?,?,?)",id,p.kind,p.name.strip());
        else fresh(sql.update("UPDATE mdm_party SET nm=? WHERE id=? AND kind=?",p.name.strip(),id,p.kind)==1);
        sql.update("DELETE FROM mdm_member WHERE party=?",id);
        for(String member:new LinkedHashSet<>(p.members)){
            check(member!=null&&available.containsKey(member)&&(member.startsWith("USER:")||p.kind.equals("PERMISSION")&&member.startsWith("GROUP:")),"등록된 사용자 또는 그룹을 선택하세요.");
            if(member.startsWith("USER:"))sql.update("INSERT INTO mdm_member(party,member_login) VALUES(?,?)",id,member.substring(5));
            else sql.update("INSERT INTO mdm_member(party,grp) VALUES(?,?::uuid)",id,member.substring(6));
        }
    }
    static String scope(String k){return switch(k){case "FORBIDDEN","SYNONYM"->"WORD";default->k;};}
    void save(Design d,String mode){
        check(List.of("WORD","DOMAIN","CODE","TERM").contains(trim(d.kind))&&sql.queryForObject("SELECT count(*) FROM tbst_division WHERE code=?",Integer.class,d.div)==1,"표준구분과 대상을 확인하세요.");
        boolean publish=mode.equals("publish");
        boolean disable=mode.equals("disable");
        index(d.plan);
        if(publish)compile(d.plan,null,d.div);
        String raw=json.writeValueAsString(d.plan);
        check(raw.getBytes(StandardCharsets.UTF_8).length<=65535,"설계 크기를 줄여주세요.");
        if(d.rev==0){
            fresh(!disable&&sql.update("INSERT INTO mdm_flow(div,kind,rev,design,published,version) VALUES(?,?,1,?,?,?) ON CONFLICT DO NOTHING",d.div,d.kind,raw,publish?raw:null,publish?1:null)==1);
        }else if(disable){
            fresh(sql.update("UPDATE mdm_flow SET published=null,version=null,rev=rev+1 WHERE div=? AND kind=? AND rev=?",d.div,d.kind,d.rev)==1);
        }else{
            fresh(sql.update("UPDATE mdm_flow SET design=?,rev=rev+1,published=CASE WHEN ? THEN ? ELSE published END,version=CASE WHEN ? THEN rev+1 ELSE version END WHERE div=? AND kind=? AND rev=?",raw,publish,raw,publish,d.div,d.kind,d.rev)==1);
        }
    }
    static Map<String,Node> index(Plan plan){
        check(plan!=null&&plan.nodes!=null&&plan.nodes.size()<=80,"단계는 80개까지 구성할 수 있습니다.");
        Map<String,Node> nodes=new LinkedHashMap<>();
        for(var n:plan.nodes){
            check(n!=null&&trim(n.id).matches("[a-zA-Z0-9_-]{1,50}")&&nodes.put(n.id,n)==null,"단계 ID가 올바르지 않습니다.");
            check(Set.of("START","AGREE","APPROVE","BRANCH","DONE","REJECT","MAIL","CHAT","NOTICE").contains(trim(n.type))&&trim(n.label).length()<=60&&n.x>=0&&n.y>=0&&n.x<=5000&&n.y<=5000,"단계 유형·위치·이름을 확인하세요.");
        }
        return nodes;
    }
    static Node start(Plan p){
        var entries=p.nodes.stream().filter(n->"START".equals(n.type)).toList();
        check(entries.size()==1,"신청 시작은 1개여야 합니다.");
        return entries.getFirst();
    }
    // A branch cannot turn a rejection into publication or bypass a mandatory approval.
    static void walk(Map<String,Node> graph,Node node,Set<String> stack,Set<String> visited,String outcome){
        check(node!=null,"연결이 끊어진 단계가 있습니다.");
        check(stack.add(node.id),node.label+" 단계에서 순환합니다.");
        if(visited.add(node.id+":"+outcome)){
            if(outcome.equals("POST")){
                check(notice(node)&&trim(node.alt).isEmpty(),"종료 뒤에는 통보 단계만 연결하세요.");
                if(!trim(node.next).isEmpty())walk(graph,graph.get(node.next),stack,visited,"POST");
            }else if(terminal(node)){
                check(node.type.equals(outcome),node.label+" 앞의 승인·반려 경로를 확인하세요.");
                check(trim(node.alt).isEmpty(),"종료 단계는 단일 경로만 지원합니다.");
                if(!trim(node.next).isEmpty())walk(graph,graph.get(node.next),stack,visited,"POST");
            }else{
                check(graph.containsKey(node.next),node.label+"의 다음 단계를 연결하세요.");
                walk(graph,graph.get(node.next),stack,visited,human(node)?node.type.equals("APPROVE")?"DONE":"WAIT":outcome);
                if(human(node)||node.type.equals("BRANCH")){
                    check(graph.containsKey(node.alt),node.label+"의 "+(human(node)?"반려":"거짓")+" 경로를 연결하세요.");
                    walk(graph,graph.get(node.alt),stack,visited,human(node)?"REJECT":outcome);
                }
            }
        }
        stack.remove(node.id);
    }
    static String fact(Word w,String name,String department){
        var d=w.detail();
        return switch(name){
            case "applyType"->w.applyType();case "target"->w.targetTypeCd();case "name"->w.wordNm();
            case "group"->d.groupNm;case "classYn"->w.classYn();case "personal"->d.personal?"Y":"N";
            case "encrypt"->d.encrypt?"Y":"N";case "length"->String.valueOf(d.length);
            case "category"->d.category;case "applicant"->w.applicant();case "dept"->department;
            default->"";
        };
    }
    static boolean compare(Node n,String fact){
        String value=n.value.strip();
        return switch(n.op){
            case "EQ"->fact.equals(value);case "NE"->!fact.equals(value);
            case "HAS"->fact.contains(value);case "GE"->Integer.parseInt(fact)>=Integer.parseInt(value);
            case "LT"->Integer.parseInt(fact)<Integer.parseInt(value);default->false;
        };
    }
    static Set<String> candidates(Node n,Map<String,Set<String>> directory){
        var eligible=new TreeSet<String>();
        for(String key:n.actors)eligible.addAll(directory.getOrDefault(key,Set.of()));
        eligible.retainAll(directory.getOrDefault(n.type.equals("APPROVE")?"RIGHT:STANDARD_APPROVE":"RIGHT:STANDARD_REVIEW",Set.of()));
        return eligible;
    }
    Run compile(Plan p,Word w,String div){
        var graph=index(p);
        var first=start(p);
        Set<String> visited=new HashSet<>();
        walk(graph,first,new HashSet<>(),visited,"WAIT");
        check(p.nodes.stream().anyMatch(n->"DONE".equals(n.type)),"승인 완료 단계가 필요합니다.");
        var directory=directory(div);
        Map<String,List<String>> owners=new TreeMap<>();
        Map<String,Boolean> tests=new TreeMap<>();
        String dept=w==null?"":sql.queryForObject("SELECT dept FROM tbst_person WHERE login=?",String.class,w.applicant());
        for(Node n:p.nodes){
            check(!trim(n.label).isEmpty(),"단계 이름을 입력하세요.");
            check(visited.stream().anyMatch(key->key.startsWith(n.id+":")),n.label+" 단계에 도달할 수 없습니다.");
            if(n.type.equals("BRANCH")){
                check(Set.of("applyType","target","name","group","classYn","personal","encrypt","length","category","applicant","dept").contains(trim(n.field))&&
                    Set.of("EQ","NE","HAS","GE","LT").contains(trim(n.op))&&!trim(n.value).isEmpty(),n.label+"의 조건을 설정하세요.");
                if(n.op.equals("GE")||n.op.equals("LT"))check(n.field.equals("length")&&n.value.matches("[0-9]{1,9}"),"길이 비교는 숫자로 설정하세요.");
                if(w!=null)tests.put(n.id,compare(n,trim(fact(w,n.field,dept))));
            }
            if(notice(n)){
                check(n.actors!=null&&!n.actors.isEmpty(),n.label+"의 수신자를 선택하세요.");
                check(trim(n.alt).isEmpty()&&trim(n.subject).length()<=150&&trim(n.body).length()<=2000,n.label+"의 제목·본문 또는 연결을 확인하세요.");
                var targets=new TreeSet<String>();
                for(String key:n.actors){
                    if("APPLICANT".equals(key))targets.add(w==null?"APPLICANT":w.applicant());
                    else targets.addAll(directory.getOrDefault(key,Set.of()));
                }
                check(!targets.isEmpty(),n.label+"의 유효한 수신자가 없습니다.");
                owners.put(n.id,List.copyOf(targets));
            }
            if(human(n)){
                check(Set.of("ANY","ALL","MAJORITY").contains(trim(n.rule))&&n.actors!=null,n.label+" 처리 방식을 선택하세요.");
                var eligible=candidates(n,directory);
                if(w!=null)eligible.remove(w.applicant());
                else check(!eligible.isEmpty(),n.label+"의 결재 후보가 없습니다.");
                owners.put(n.id,List.copyOf(eligible));
            }
        }
        if(w!=null)checkEligible(first,graph,tests,owners,new HashSet<>());
        return new Run(p,owners,tests);
    }
    static void checkEligible(Node n,Map<String,Node> graph,Map<String,Boolean> tests,Map<String,List<String>> owners,Set<String> seen){
        if(terminal(n)||!seen.add(n.id))return;
        if(human(n)){
            check(!owners.get(n.id).isEmpty(),n.label+"에 신청자 본인을 제외한 결재 후보가 없습니다. 관리자에게 문의하세요.");
            checkEligible(graph.get(n.alt),graph,tests,owners,seen);
        }
        checkEligible(graph.get(Boolean.FALSE.equals(tests.get(n.id))?n.alt:n.next),graph,tests,owners,seen);
    }

    record Simulation(Plan plan,Map<String,String> facts,Map<String,String> decisions){}
    List<Map<String,Object>> simulate(Simulation sample){
        check(sample.facts!=null&&sample.decisions!=null,"시험 조건을 확인하세요.");
        var run=compile(sample.plan,null,trim(sample.facts.get("div")));
        var graph=index(sample.plan);
        var n=start(sample.plan);
        var path=new ArrayList<Map<String,Object>>();
        while(n!=null){
            boolean branch=n.type.equals("BRANCH");
            var owners=new ArrayList<>(run.owners.getOrDefault(n.id,List.of()));
            if(notice(n)){
                if(owners.remove("APPLICANT")){
                    String user=sample.facts.getOrDefault("applicant","");
                    if(user.isBlank())user="신청자";
                    if(!owners.contains(user))owners.add(user);
                }
                path.add(Map.of("id",n.id,"label",n.label,"port","next","owners",owners,"action",Delivery.channel(n.type)));
                n=graph.get(n.next);continue;
            }
            if(terminal(n)){
                path.add(Map.of("id",n.id,"label",n.label,"port","next","owners",List.of(),"action",n.type.equals("DONE")?"승인 완료":"반려 종료"));
                n=graph.get(n.next);continue;
            }
            owners.remove(sample.facts.get("applicant"));
            if(human(n))check(!owners.isEmpty(),n.label+"에 신청자 본인을 제외한 결재 후보가 없습니다.");
            boolean yes=branch?compare(n,trim(sample.facts.get(n.field))):!"REJECT".equals(sample.decisions.get(n.id))||!human(n);
            path.add(Map.of("id",n.id,"label",n.label,"port",yes?"next":"alt","owners",owners,
                "action",branch?(yes?"참":"거짓"):human(n)?(yes?(n.type.equals("AGREE")?"합의":"승인"):"반려"):"시작"));
            n=graph.get(yes?n.next:n.alt);
        }

        return path;
    }
    boolean submit(Word w){
        var rows=sql.queryForList("SELECT published,version FROM mdm_flow WHERE div=? AND kind=? AND published IS NOT NULL",w.stdDivCd(),scope(w.targetTypeCd()));
        if(rows.isEmpty())return false;
        var row=rows.getFirst();
        submitPlan(w,json.readValue((String)row.get("published"),Plan.class),(int)row.get("version"));
        return true;
    }
    void submitPlan(Word w,Plan plan,int version){
        Run run=compile(plan,w,w.stdDivCd());
        String raw=json.writeValueAsString(run);
        check(raw.getBytes(StandardCharsets.UTF_8).length<=65535,"워크플로우의 결재 후보 수를 줄여주세요.");
        sql.update("INSERT INTO mdm_run(req_id,version,snapshot) VALUES(?::uuid,?,?)",w.reqId(),version,raw);
        advance(w,run,start(run.plan).next,1,w.applicant(),"신청","");
    }
    void log(Word w,String actor,String event,String note){
        sql.update("INSERT INTO tbst_word_audit(req_id,actor,event_cd,note) VALUES(?::uuid,?,?,?)",w.reqId(),actor,event,note);
    }
    boolean advance(Word w,Run run,String id,int step,String actor,String result,String reason){
        var graph=index(run.plan);
        Node n=graph.get(id);
        while(n!=null&&!human(n)){
            if(terminal(n)){
                result=n.type.equals("REJECT")?"반려":w.applyType().equals("DELETE")?"삭제 승인":"승인";
                n=graph.get(n.next);continue;
            }
            if(notice(n)){
                var recipients=run.owners.get(n.id);
                delivery.enqueue(w,n,recipients,actor,result,reason);
                log(w,actor,"DELIVERY",n.label+" · "+Delivery.channel(n.type)+" · "+recipients.size()+"명 "+(n.type.equals("NOTICE")?"알림 등록":"발송 예약"));
                n=graph.get(n.next);continue;
            }
            boolean yes=run.tests.get(n.id);
            String next=yes?n.next:n.alt;
            log(w,w.applicant(),"BRANCH",n.label+" · "+(yes?"참":"거짓")+" → "+graph.get(next).label);
            n=graph.get(next);
        }
        if(n==null)return true;
        for(String owner:run.owners.get(n.id)){
            sql.update("""
                INSERT INTO mdm_step(req_id,step_no,original_user,owner_id,majority,final_step,node_id,step_nm,step_type,vote_rule)
                VALUES(?::uuid,?,?,?,?,?,?,?,?,?)
                """,w.reqId(),step,owner,owner,n.rule.equals("MAJORITY"),n.type.equals("APPROVE"),n.id,n.label,n.type,n.rule);
            if(sql.queryForObject("SELECT mdm_allowed(?,?,?)",Boolean.class,owner,n.type.equals("APPROVE")?"STANDARD_APPROVE":"STANDARD_REVIEW",w.stdDivCd()))
                sql.update("INSERT INTO tbst_notice(req_id,recipient,message) VALUES(?::uuid,?,?)",w.reqId(),owner,w.wordNm()+" · "+n.label+" 요청");
        }
        return false;
    }
    boolean vote(Word w,String actor,boolean approve,String reason,Map<String,Object> task,Integer expectedStep){
        String id=w.reqId();
        int step=(int)task.get("step_no");
        if(expectedStep!=null)fresh(expectedStep==step);
        else fresh(sql.queryForObject("SELECT count(*) FROM mdm_step WHERE req_id=?::uuid AND owner_id=? AND step_no<? AND decision IN ('APPROVE','REJECT')",Integer.class,id,actor,step)==0);
        var run=json.readValue(sql.queryForObject("SELECT snapshot FROM mdm_run WHERE req_id=?::uuid",String.class,id),Run.class);
        var node=index(run.plan).get(task.get("node_id"));
        fresh(sql.update("UPDATE mdm_step SET decision=?,decided_at=now() WHERE req_id=?::uuid AND owner_id=? AND step_no=? AND decision IS NULL",
            approve?"APPROVE":"REJECT",id,actor,step)==1);
        log(w,actor,"STEP_VOTE",node.label+" · "+(approve?(node.type.equals("AGREE")?"합의":"승인"):"반려 · "+reason));
        boolean finished=!approve||node.rule.equals("ANY")||sql.queryForObject("""
            SELECT CASE WHEN ? THEN count(*) FILTER (WHERE decision='APPROVE')*2>count(*) ELSE bool_and(decision IS NOT NULL) END
            FROM mdm_step WHERE req_id=?::uuid AND step_no=?
            """,Boolean.class,node.rule.equals("MAJORITY"),id,step);
        if(finished){
            sql.update("UPDATE mdm_step SET decision='SKIP',decided_at=now() WHERE req_id=?::uuid AND step_no=? AND decision IS NULL",id,step);
            if(advance(w,run,approve?node.next:node.alt,step+1,actor,approve?(node.type.equals("AGREE")?"합의":"승인"):"반려",reason))return true;
        }
        sql.update("UPDATE tbed_word_request SET status_cd='IN_REVIEW' WHERE req_id=?::uuid",id);
        sql.update("INSERT INTO tbst_notice(req_id,recipient,message) VALUES(?::uuid,?,?)",id,w.applicant(),w.wordNm()+" · "+node.label+" 처리 · "+actor);
        return false;
    }
}
