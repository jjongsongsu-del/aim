package kr.aod.mdm;

import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.env.Environment;
import java.security.Principal;
import java.util.*;
import static kr.aod.mdm.WordApi.*;

@RestController
@RequestMapping("/api/v1")
class Workflow {
    final JdbcTemplate sql;
    final boolean local;
    final FlowGraph graph;
    Workflow(JdbcTemplate sql,Environment env,FlowGraph graph){this.graph=graph;this.sql=sql;local=env.matchesProfiles("local");}
    boolean localMode(){return local;}
    JdbcTemplate jdbc(){return sql;}
    String job(String user){
        var roles=sql.queryForList("SELECT role_cd FROM tbst_person WHERE login=? AND (hash_value IS NOT NULL OR ?)",String.class,user,local);
        return roles.isEmpty()?"":roles.getFirst();
    }
    boolean canAdmin(Principal u){
        return Boolean.TRUE.equals(sql.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM mdm_user_access WHERE login=? AND can_admin AND (enabled OR ?))
            """,Boolean.class,u.getName(),local));
    }
    boolean allows(String login,String action,String div){
        return Boolean.TRUE.equals(sql.queryForObject("SELECT mdm_allowed(?,?,?)",Boolean.class,login,action,div));
    }
    void requireDivision(Principal u,String div){
        if(!allows(u.getName(),"STANDARD_REQUEST",div))
            throw new Invalid(403,"AUTH0002","해당 표준구분에 대한 신청 권한이 없습니다.");
    }
    void require(Principal user,String... allowed){
        if(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            sql.queryForObject("SELECT set_config('mdm.actor',?,true)",String.class,user.getName());
        var roles=List.of(allowed);
        String login=user.getName();
        if(!job(login).isEmpty()){
            if(roles.containsAll(List.of("writer","inspector","reviewer","admin")))return;
            if(roles.contains("admin")&&canAdmin(user))return;
            if(roles.contains("writer")&&sql.queryForObject("SELECT EXISTS(SELECT FROM tbst_division WHERE mdm_allowed(?,'STANDARD_REQUEST',code))",Boolean.class,login))return;
            if((roles.contains("reviewer")||roles.contains("inspector"))&&reviewer(user))return;
        }
        throw new Invalid(403,"AUTH0002","처리 권한이 없습니다.");
    }
    boolean reviewer(Principal u){
        return sql.queryForObject("SELECT EXISTS(SELECT FROM tbst_division WHERE mdm_allowed(?,'STANDARD_REVIEW',code))",Boolean.class,u.getName());
    }
    void requireReviewer(Principal u){
        require(u,"writer","inspector","reviewer","admin");
        if(!reviewer(u))throw new Invalid(403,"AUTH0002","처리 권한이 없습니다.");
    }
    @GetMapping("/approval/available")
    Object available(Principal u){return ok(reviewer(u));}
    Map<String,Object> rights(Principal u){
        String login=u.getName();
        var requests=sql.queryForList("SELECT code FROM tbst_division WHERE mdm_allowed(?,'STANDARD_REQUEST',code) ORDER BY code",String.class,login);
        var reviews=sql.queryForList("SELECT code FROM tbst_division WHERE mdm_allowed(?,'STANDARD_REVIEW',code) ORDER BY code",String.class,login);
        return Map.of("accessVersion",sql.queryForObject("SELECT coalesce(max(id),0) FROM mdm_access_change",Long.class),"canAdmin",canAdmin(u),"canReview",!reviews.isEmpty(),"canRequest",!requests.isEmpty(),
            "requestDivisions",requests,"reviewDivisions",reviews,
            "dictionaryVersion",sql.queryForObject("SELECT revision FROM mdm_dictionary_version",Long.class),
            "roles",sql.queryForList("SELECT DISTINCT name FROM mdm_assignment JOIN mdm_role ON role_id=code WHERE login=? ORDER BY name",String.class,login),
            "canCollect",sql.queryForObject("SELECT EXISTS(SELECT FROM mdm_database WHERE retired_at IS NULL AND mdm_allowed(?,'SCHEMA_COLLECT','',system_id::text,id::text,environment))",Boolean.class,login));
    }
    @GetMapping("/session/access")
    Object access(Principal u){
        return ok(rights(u));
    }
    @GetMapping("/session")
    Object session(Principal u){
        var user=sql.queryForMap("SELECT login,display_nm AS name,dept,role_cd AS role FROM tbst_person WHERE login=?",u.getName());
        user.put("local",local);user.putAll(rights(u));
        user.put("divisions",sql.queryForList("SELECT code,label FROM tbst_division ORDER BY CASE WHEN code='INST' THEN 0 ELSE 1 END,code"));
        DomainGroupApi.addSettings(sql,user);
        return ok(user);
    }
    @GetMapping("/notices")
    Object notices(Principal u){
        return ok(sql.queryForList("SELECT id,req_id,message,created_at,read_at FROM tbst_notice WHERE recipient=? ORDER BY id DESC LIMIT 100",u.getName()));
    }
    @PostMapping("/notices/read")
    @Transactional
    Object mark(Principal u){require(u,"writer","inspector","reviewer","admin");return ok(sql.update("UPDATE tbst_notice SET read_at=now() WHERE recipient=? AND read_at IS NULL",u.getName()));}
    void notify(Word w,String id,String message){
        if(id.equals(w.applicant())&&sql.queryForObject("SELECT EXISTS(SELECT 1 FROM mdm_delivery WHERE req_id=?::uuid AND recipient=? AND channel='NOTICE' AND created_at>=transaction_timestamp())",Boolean.class,w.reqId(),id))return;
        sql.update("INSERT INTO tbst_notice(req_id,recipient,message) VALUES (?::uuid,?,?)",w.reqId(),id,w.wordNm()+" · "+message);
    }
    void pending(Word w){
        for(var id:sql.queryForList("SELECT owner_id FROM tbst_turn WHERE req_id=?::uuid",String.class,w.reqId()))
            notify(w,id,"결재 요청");
    }
    record Route(String div,String kind,String template,String stages,boolean majority){}
    List<List<String>> validate(String stages,String div){
        var groups=new ArrayList<List<String>>();
        var users=new HashSet<String>();
        String[] steps=trim(stages).split(">",-1);
        for(int i=0;i<steps.length;i++){
            var group=Arrays.stream(steps[i].split(",",-1)).map(String::strip).toList();
            boolean last=i==steps.length-1;
            check(!last||group.size()==1,"최종 승인자는 한 명이어야 합니다.");
            for(String actor:group){
                check(users.add(actor),"같은 결재자를 중복 지정할 수 없습니다.");
                check(!job(actor).isEmpty()&&allows(actor,last?"STANDARD_APPROVE":"STANDARD_REVIEW",div),last?"최종 승인자를 확인하세요.":"중간 단계는 검토자를 지정하세요.");
            }
            groups.add(group);
        }
        return groups;
    }
    void submitPlan(Word w,FlowGraph.Plan plan){graph.submitPlan(w,plan,1);}
    void submit(Word w){
        if(graph.submit(w))return;
        String kind=Set.of("FORBIDDEN","SYNONYM").contains(w.targetTypeCd())?"WORD":w.targetTypeCd();
        var routes=sql.queryForList("SELECT stages,majority FROM tbst_route WHERE div=? AND kind=?",w.stdDivCd(),kind);
        if(routes.isEmpty())check(local,"관리자가 이 표준구분의 결재선을 먼저 등록해야 합니다.");
        var steps=validate(routes.isEmpty()?"reviewer":(String)routes.getFirst().get("stages"),w.stdDivCd());
        boolean majority=!routes.isEmpty()&&Boolean.TRUE.equals(routes.getFirst().get("majority"));
        for(int i=0;i<steps.size();i++)for(String id:steps.get(i)){
            check(!id.equals(w.applicant()),"본인 신청을 결재할 수 없습니다.");
            sql.update("INSERT INTO tbst_review(req_id,step_no,original_user,owner_id,majority,final_step) VALUES (?::uuid,?,?,?,?,?)",
                w.reqId(),i+1,id,id,majority,i==steps.size()-1);
        }
        pending(w);
    }

    // The caller holds a row lock on the application throughout voting and publication.
    boolean vote(Word w,String actor,boolean approve,String reason,Integer expectedStep){
        String id=w.reqId();
        var turn=sql.queryForList("SELECT s.* FROM tbst_turn t JOIN mdm_step s USING(req_id,step_no,owner_id) WHERE req_id=?::uuid AND owner_id=?",id,actor);
        if(turn.isEmpty())throw new Invalid(403,"AUTH0002","현재 차례의 결재자만 처리할 수 있습니다.");
        var task=turn.getFirst();
        if(task.get("node_id")!=null)return graph.vote(w,actor,approve,reason,task,expectedStep);
        sql.update("UPDATE tbst_review SET decision=?,decided_at=now() WHERE req_id=?::uuid AND owner_id=? AND step_no=?",approve?"APPROVE":"REJECT",id,actor,task.get("step_no"));
        if(!approve||Boolean.TRUE.equals(task.get("final_step")))return true;
        if(Boolean.TRUE.equals(task.get("majority"))){
            sql.update("""
                UPDATE tbst_review SET decision='SKIP',decided_at=now()
                WHERE req_id=?::uuid AND step_no=? AND decision IS NULL AND
                (SELECT count(*) FILTER(WHERE decision='APPROVE')*2>count(*) FROM tbst_review WHERE req_id=?::uuid AND step_no=?)
                """,id,task.get("step_no"),id,task.get("step_no"));
        }
        sql.update("UPDATE tbed_word_request SET status_cd='IN_REVIEW' WHERE req_id=?::uuid",id);
        notify(w,w.applicant(),"검토 진행 · "+actor);
        if(sql.queryForObject("SELECT count(*) FROM tbst_turn WHERE req_id=?::uuid AND step_no=?",Integer.class,id,task.get("step_no"))==0)pending(w);
        return false;
    }
    @GetMapping("/approval/requests/{id}/timeline")
    Object timeline(Principal u,@PathVariable UUID id){
        var row=sql.queryForMap("SELECT applicant,status_cd FROM tbed_word_request WHERE req_id=?",id);
        if(!u.getName().equals(row.get("applicant"))&&!Set.of("APPROVED","EXPIRED").contains(row.get("status_cd"))&&!sql.queryForObject("SELECT EXISTS(SELECT 1 FROM mdm_step WHERE req_id=? AND owner_id=?)",Boolean.class,id,u.getName()))require(u,"admin","inspector","reviewer");
        return ok(Map.of("route",sql.queryForList("SELECT step_no,original_user,owner_id,decision,decided_at,final_step,majority,step_nm,step_type,vote_rule,r.version FROM mdm_step LEFT JOIN mdm_run r USING(req_id) WHERE req_id=? ORDER BY step_no,owner_id",id),
            "events",sql.queryForList("SELECT event_cd,event_dtm,actor,note FROM tbst_word_audit WHERE req_id=? ORDER BY event_id",id)));
    }
    @GetMapping("/code-sources")
    Object sources(){return ok(sql.queryForList("SELECT system_nm,db_nm,table_nm FROM tbts_code_source UNION SELECT system_nm,db_nm,table_nm FROM tbts_term_usage UNION SELECT s.label,COALESCE(NULLIF(s.database_nm,''),s.label),concat_ws('.',nullif(r->>0,''),r->>1) FROM tbst_meta_source s CROSS JOIN LATERAL jsonb_array_elements(mdm_load_json(s.workspace,s.id,null,null)->'rows') r WHERE r->>1 IS NOT NULL ORDER BY 1,2,3"));}
    @PostMapping("/settings/flow/simulate")
    Object simulate(Principal u,@RequestBody FlowGraph.Simulation sample){
        require(u,"admin");
        return ok(graph.simulate(sample));
    }
    @PostMapping("/settings/party")
    @Transactional
    Object party(Principal u,@RequestBody FlowGraph.Party party){
        require(u,"admin");graph.saveParty(party);return ok(true);
    }
    @PostMapping("/settings/flow/{mode:draft|publish|disable}")
    @Transactional
    Object flow(Principal u,@PathVariable String mode,@RequestBody FlowGraph.Design data){
        require(u,"admin");graph.save(data,mode);return ok(true);
    }
    record Contact(String login,String email,String messenger){}
    @PostMapping("/settings/delivery/config/{channel}")
    @Transactional
    Object configure(Principal u,@PathVariable String channel,@RequestBody DeliveryConfig.Input input){
        require(u,"admin");
        graph.delivery.config.save(channel,input);
        return ok(true);
    }
    @GetMapping("/settings/delivery")
    Object delivery(Principal u){
        require(u,"admin");
        var mail=graph.delivery.config.summary("MAIL");
        var chat=graph.delivery.config.summary("CHAT");
        return ok(Map.of("mail",mail.ready(),"chat",chat.ready(),"channels",Map.of("MAIL",mail,"CHAT",chat),
            "contacts",sql.queryForList("SELECT c.login,p.display_nm,c.email,c.messenger FROM mdm_contact c JOIN tbst_person p USING(login) WHERE p.hash_value IS NOT NULL OR ? ORDER BY c.login",local),
            "rows",sql.queryForList("""
                SELECT d.id,w.word_nm,d.step_nm,d.channel,d.recipient,d.status,d.tries,d.created_at,d.sent_at,d.error
                FROM mdm_delivery d JOIN tbed_word_request w USING(req_id)
                ORDER BY (status IN ('FAILED','WAITING')) DESC,created_at DESC LIMIT 200
                """)));
    }
    @PostMapping("/settings/contact")
    @Transactional
    Object contact(Principal u,@RequestBody Contact c){
        require(u,"admin");
        String email=trim(c.email),msg=trim(c.messenger);
        check(email.length()<=254&&(email.isEmpty()||email.matches("[^\\s@,;<>]+@[^\\s@,;<>]+")),"메일 주소를 확인하세요.");
        check(msg.length()<=160&&!msg.contains("\n")&&!msg.contains("\r"),"메신저 ID를 확인하세요.");
        fresh(sql.update("UPDATE mdm_contact SET email=?,messenger=? WHERE login=?",email,msg,c.login)==1);
        return ok(true);
    }
    @PostMapping("/settings/delivery/{id}/retry")
    @Transactional
    Object retry(Principal u,@PathVariable UUID id){
        require(u,"admin");
        fresh(sql.update("UPDATE mdm_delivery SET status='QUEUED',next_at=now(),tries=0,error=null WHERE id=? AND status IN ('WAITING','FAILED')",id)==1);
        return ok(true);
    }
    record AdminAccess(String login,Boolean enabled){}
    @PostMapping("/settings/users/admin")
    @Transactional
    Object changeAdmin(Principal u,@RequestBody AdminAccess input){
        AccessApi.lock(sql);
        require(u,"admin");
        String login=trim(input.login);
        check(!login.isEmpty()&&input.enabled!=null&&!login.equals(u.getName()),"본인 이외의 권한 변경 대상을 선택하세요.");
        int changed=sql.update("""
            UPDATE "TBST_PERSON" SET "ADMIN_YN"=?
            WHERE "USER_ID"=? AND "ROLE_CD"<>'admin' AND ("PSWD_HASH_VAL" IS NOT NULL OR ?)
            AND "ADMIN_YN"<>?
            """,input.enabled,login,local,input.enabled);
        check(changed==1,"기본 관리자이거나 대상의 권한이 변경되었습니다. 계정 목록을 다시 확인하세요.");
        if(input.enabled)sql.update("INSERT INTO mdm_assignment VALUES(?,'admin','ALL','*')",login);
        else sql.update("DELETE FROM mdm_assignment WHERE login=? AND role_id='admin'",login);
        sql.update("INSERT INTO mdm_access_change(actor,subject,before_data,after_data) VALUES(?,?,jsonb_build_object('admin',?::boolean),jsonb_build_object('admin',?::boolean))",u.getName(),"USER:"+login,!input.enabled,input.enabled);
        return ok(true);
    }
    @GetMapping("/settings")
    Object settings(Principal u){
        require(u,"admin");
        return ok(Map.of("roles",sql.queryForList("SELECT code,name FROM mdm_role ORDER BY name"),"parties",graph.parties(),"flows",sql.queryForList("SELECT * FROM mdm_flow"),"people",sql.queryForList("SELECT login,display_nm,dept,role_cd,can_admin,(SELECT string_agg(DISTINCT role_id,',') FROM mdm_assignment a WHERE a.login=p.login) roles,(SELECT string_agg(role_id||':'||target,',') FROM mdm_assignment WHERE login=p.login AND scope IN ('ALL','DIV')) role_scopes,(SELECT string_agg(code,',') FROM tbst_division WHERE mdm_allowed(p.login,'STANDARD_REQUEST',code)) requests,(SELECT string_agg(code,',') FROM tbst_division WHERE mdm_allowed(p.login,'STANDARD_APPROVE',code)) approvals,(SELECT string_agg(code,',') FROM tbst_division WHERE mdm_allowed(p.login,'STANDARD_REVIEW',code)) reviews FROM tbst_person p JOIN mdm_user_access USING(login) WHERE enabled OR ? ORDER BY login",local),
          "routes",sql.queryForList("SELECT * FROM tbst_route ORDER BY div,kind"),"templates",sql.queryForList("SELECT * FROM tbst_template ORDER BY name"),
          "turns",sql.queryForList("SELECT t.req_id,step_no,owner_id,final_step,word_nm,std_div_cd,target_cd,step_nm,applicant FROM mdm_step t JOIN tbed_word_request w USING(req_id) WHERE status_cd IN ('APPLIED','IN_REVIEW') AND decision IS NULL ORDER BY apply_dtm,step_no")));
    }
    @PostMapping("/settings/route")
    @Transactional
    Object configure(Principal u,@RequestBody Route route){
        require(u,"admin");validate(route.stages,route.div);
        check(sql.queryForList("SELECT 1 FROM mdm_flow WHERE div=? AND kind=? AND published IS NOT NULL",route.div,route.kind).isEmpty(),"워크플로우 사용 중입니다. 설계 화면에서 기본 결재선으로 전환하세요.");
        check(Set.of("WORD","DOMAIN","CODE","TERM").contains(route.kind)&&trim(route.template).length()<=80,"표준대상과 템플릿 이름을 확인하세요.");
        if(!trim(route.template).isBlank())sql.update("INSERT INTO tbst_template VALUES (?,?,?) ON CONFLICT(name) DO UPDATE SET stages=excluded.stages,majority=excluded.majority",route.template,route.stages,route.majority);
        return ok(sql.update("INSERT INTO tbst_route VALUES (?,?,?,?,?) ON CONFLICT(div,kind) DO UPDATE SET template=excluded.template, stages=excluded.stages, majority=excluded.majority",
            route.div,route.kind,trim(route.template),route.stages,route.majority));
    }
    boolean isGroupDomain(String div,String name){
        return sql.queryForObject("""
            SELECT EXISTS(SELECT FROM "TBED7100" JOIN "TBST_DIVISION_DOMN_GRP" USING("DOMN_GRP_ID")
                WHERE "STD_DIV_CD"=? AND "DOMN_GRP_NM"=? AND "DOMN_GRP_TYPE_CD"='GROUP')
            """,Boolean.class,div,name);
    }
    void requireDomainGroup(String code,String kind,Attributes detail){
        var rows=sql.queryForList("""
            SELECT g."DOMN_TYPE_CD" AS subtype,g."RULE_CN"->>'category' AS category
            FROM "TBST_DIVISION_DOMN_GRP" m JOIN "TBED7100" g USING ("DOMN_GRP_ID")
            WHERE m."STD_DIV_CD"=? AND g."DOMN_GRP_NM"=? FOR SHARE OF g
            """,code,detail.groupNm);
        check(!rows.isEmpty(),"해당 표준사전에 연결된 도메인그룹을 선택하세요.");
        if(kind.equals("CODE")){
            var group=rows.getFirst();
            check("CODE".equals(group.get("subtype")),"코드형 도메인그룹을 선택하세요.");
            Object category=group.get("category");
            check(category==null||"ANY".equals(category)||category.equals(detail.category),"도메인그룹의 코드구분을 확인하세요.");
        }
    }
    @PostMapping("/settings/source")
    @Transactional
    Object source(Principal u,@RequestBody Map<String,String> m){
        require(u,"admin");
        for(String k:List.of("system","db","table"))check(!trim(m.get(k)).isEmpty()&&m.get(k).length()<=128,"시스템·DB·테이블을 확인하세요.");
        return ok(sql.update("INSERT INTO tbts_code_source VALUES(gen_random_uuid(),?,?,?) ON CONFLICT DO NOTHING",m.get("system"),m.get("db"),m.get("table")));
    }
    record Transfer(UUID reqId,String from,String to,Integer stepNo){}
    @PostMapping("/settings/transfer")
    @Transactional
    Object transfer(Principal u,@RequestBody Transfer x){
        require(u,"admin");
        fresh(!sql.queryForList("SELECT 1 FROM tbed_word_request WHERE req_id=? AND status_cd IN ('APPLIED','IN_REVIEW') FOR UPDATE",x.reqId).isEmpty());
        String role=job(x.to);
        var steps=sql.queryForList("SELECT * FROM mdm_step WHERE req_id=? AND owner_id=? AND decision IS NULL",x.reqId,x.from);
        fresh(steps.size()==1);
        var step=steps.getFirst();
        boolean designed=step.get("node_id")!=null;
        check(!x.from.equals(x.to)&&!role.isEmpty()&&allows(x.to,Boolean.TRUE.equals(step.get("final_step"))?"STANDARD_APPROVE":"STANDARD_REVIEW",sql.queryForObject("SELECT std_div_cd FROM tbed_word_request WHERE req_id=?",String.class,x.reqId)),"새 담당자를 선택하세요.");
        check(!x.to.equals(sql.queryForObject("SELECT applicant FROM tbed_word_request WHERE req_id=?",String.class,x.reqId)),"신청자 본인에게 이관할 수 없습니다.");
        fresh(x.stepNo==null||x.stepNo.equals(step.get("step_no")));
        check(sql.queryForList("SELECT 1 FROM mdm_step WHERE req_id=? AND owner_id=? AND (NOT ? OR step_no=?)",x.reqId,x.to,designed,step.get("step_no")).isEmpty(),"이미 지정된 담당자입니다.");
        fresh(sql.update("UPDATE mdm_step SET owner_id=? WHERE req_id=? AND owner_id=? AND decision IS NULL AND step_no=?",x.to,x.reqId,x.from,step.get("step_no"))==1);
        String note=x.from+" → "+x.to;
        sql.update("INSERT INTO tbst_word_audit(req_id,actor,event_cd,note) VALUES(?,?,'TRANSFER',?)",x.reqId,u.getName(),note);
        sql.update("INSERT INTO tbst_notice(req_id,recipient,message) SELECT req_id,login,word_nm||' · 담당자 변경 '||? FROM tbed_word_request,tbst_person WHERE req_id=? AND login IN (?,?,applicant)",note,x.reqId,x.from,x.to);
        return ok(true);
    }
}
