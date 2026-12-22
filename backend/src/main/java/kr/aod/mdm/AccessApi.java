package kr.aod.mdm;

import java.security.Principal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;
import static kr.aod.mdm.WordApi.*;

@RestController
@RequestMapping("/api/v1/settings/access")
class AccessApi {
    private final Workflow flow;
    private final JdbcTemplate db;
    private final JsonMapper json;
    AccessApi(Workflow flow,JsonMapper json){this.flow=flow;db=flow.jdbc();this.json=json;}
    record Rule(String code,String scope,String target){}
    record Edit(String type,String id,String name,List<Rule> rules,long revision,Boolean preview){}
    private long version(){return db.queryForObject("SELECT coalesce(max(id),0) FROM mdm_access_change",Long.class);}
    private List<Map<String,Object>> conflicts(){
        return db.queryForList("""
            SELECT w.std_div_cd,w.word_nm,t.owner_id,t.step_no,w.req_id
            FROM mdm_ordered_turn t JOIN tbed_word_request w USING(req_id)
            WHERE NOT EXISTS (SELECT FROM tbst_turn v WHERE v.req_id=t.req_id AND v.step_no=t.step_no AND v.owner_id=t.owner_id)
            ORDER BY w.apply_dtm,t.step_no
            """);
    }
    @GetMapping
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    Object settings(Principal u){
        flow.require(u,"admin");
        return ok(Map.of("revision",version(),"permissions",db.queryForList("SELECT * FROM mdm_permission ORDER BY area,code"),
            "roles",db.queryForList("SELECT * FROM mdm_role ORDER BY builtin DESC,name"),
            "grants",db.queryForList("SELECT role_id,permission AS code,scope,target FROM mdm_role_grant ORDER BY role_id,permission,scope,target"),
            "assignments",db.queryForList("SELECT login,role_id AS code,scope,target FROM mdm_assignment ORDER BY login,role_id,scope,target"),
            "targets",db.queryForList("""
                SELECT 'DIV' AS scope,code AS target,label FROM tbst_division
                UNION ALL SELECT 'SYSTEM',id::text,name FROM mdm_db_system
                UNION ALL SELECT 'DB',d.id::text,s.name||' / '||d.label||' ('||d.environment||')' FROM mdm_database d JOIN mdm_db_system s ON s.id=d.system_id WHERE retired_at IS NULL
                UNION ALL SELECT 'ENV',code,label FROM mdm_common_code WHERE category='DB_ENV' AND enabled ORDER BY 1,3
                """),
            "history",db.queryForList("SELECT id,actor,subject,changed_at,before_data::text AS before,after_data::text AS after FROM mdm_access_change ORDER BY id DESC LIMIT 200"),
            "conflicts",conflicts()));
    }
    static void lock(JdbcTemplate db){db.execute("SELECT pg_advisory_xact_lock(82463721)");}
    private void validate(Rule r,boolean user){
        check(r!=null&&r.scope!=null&&!trim(r.code).isEmpty()&&!trim(r.target).isEmpty(),"권한과 적용 범위를 선택하세요.");
        boolean standard=r.scope.equals("DIV");
        boolean all=r.scope.equals("ALL");
        String table=switch(r.scope){
            case "DIV"->"SELECT FROM tbst_division WHERE code=?";
            case "SYSTEM"->"SELECT FROM mdm_db_system WHERE id::text=?";
            case "DB"->"SELECT FROM mdm_database WHERE retired_at IS NULL AND id::text=?";
            case "ENV"->"SELECT FROM mdm_common_code WHERE category='DB_ENV' AND enabled AND code=?";
            default->"";
        };
        check(all?"*".equals(r.target):!table.isEmpty()&&!db.queryForList(table,r.target).isEmpty(),"적용 대상을 확인하세요.");
        if(user){
            check(!r.code.equals("admin")||all,"관리자는 전체 범위만 가능합니다.");
            check(!db.queryForList("SELECT FROM mdm_role WHERE code=?",r.code).isEmpty(),"존재하지 않는 역할입니다.");
            if(!all)check(!db.queryForList("""
                SELECT FROM mdm_role_grant g JOIN mdm_permission p ON p.code=g.permission
                WHERE g.role_id=? AND (p.area='STANDARD')=? AND (g.scope='ALL' OR (g.scope=? AND g.target=?)
                  OR (p.area<>'STANDARD' AND g.scope<>? AND EXISTS(
                    SELECT FROM mdm_database d WHERE retired_at IS NULL
                    AND mdm_matches(g.scope,g.target,'',system_id::text,id::text,environment)
                    AND mdm_matches(?,?,'',system_id::text,id::text,environment))))
                """,r.code,standard,r.scope,r.target,r.scope,r.scope,r.target).isEmpty(),"역할에 포함된 범위와 배정 범위가 일치하지 않습니다.");
        }else{
            check(!r.code.equals("ADMIN")&&!db.queryForList("""
                SELECT FROM mdm_permission WHERE code=? AND (? OR (area='STANDARD')=?)
                """,r.code,all,standard).isEmpty(),"이 권한에 사용할 수 없는 범위입니다.");
        }
    }
    private Object detail(boolean user,String id){
        if(user)return db.queryForList("SELECT role_id,scope,target FROM mdm_assignment WHERE login=? ORDER BY 1,2,3",id);
        return db.queryForList("SELECT name,permission,scope,target FROM mdm_role r LEFT JOIN mdm_role_grant g ON r.code=g.role_id WHERE r.code=? ORDER BY 2,3,4",id);
    }
    @PostMapping
    @Transactional
    Object update(Principal u,@RequestBody Edit edit){
        lock(db);
        flow.require(u,"admin");
        fresh(edit.revision==version());
        boolean user="USER".equals(edit.type);
        check(user||"ROLE".equals(edit.type),"대상 유형을 확인하세요.");
        String id=trim(edit.id),name=trim(edit.name);
        boolean create=!user&&id.isEmpty();
        if(create)id=UUID.randomUUID().toString();
        var before=detail(user,id);
        check(edit.rules!=null&&edit.rules.size()<=500&&new HashSet<>(edit.rules).size()==edit.rules.size(),"중복된 설정이 있습니다.");
        for(var rule:edit.rules)validate(rule,user);
        int affected=1;
        if(user){
            check(!flow.job(id).isEmpty()&&!id.equals(u.getName()),"본인 이외의 계정을 선택하세요.");
            check(!flow.job(id).equals("admin")||edit.rules.stream().anyMatch(r->r.code.equals("admin")),"기본 관리자 권한은 유지해야 합니다.");
            db.update("DELETE FROM mdm_assignment WHERE login=?",id);
            for(var r:edit.rules)db.update("INSERT INTO mdm_assignment VALUES(?,?,?,?)",id,r.code,r.scope,r.target);
            db.update("UPDATE \"TBST_PERSON\" SET \"ADMIN_YN\"=? WHERE \"USER_ID\"=?",edit.rules.stream().anyMatch(r->r.code.equals("admin")),id);
        }else{
            check(!name.isEmpty()&&name.length()<=80,"역할명을 80자 이내로 입력하세요.");
            check(db.queryForList("SELECT FROM mdm_role WHERE lower(name)=lower(?) AND code<>?",name,id).isEmpty(),"이미 사용 중인 역할명입니다.");
            if(create)db.update("INSERT INTO mdm_role(code,name) VALUES(?,?)",id,name);
            else check(db.update("UPDATE mdm_role SET name=? WHERE code=? AND NOT builtin",name,id)==1,"기본 역할은 복제 후 수정하세요.");
            affected=db.queryForObject("SELECT count(DISTINCT login) FROM mdm_assignment WHERE role_id=?",Integer.class,id);
            db.update("DELETE FROM mdm_role_grant WHERE role_id=?",id);
            for(var r:edit.rules)db.update("INSERT INTO mdm_role_grant VALUES(?,?,?,?)",id,r.code,r.scope,r.target);
        }
        var result=Map.of("id",id,"affected",affected,"conflicts",conflicts());
        if(Boolean.TRUE.equals(edit.preview))TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        else db.update("INSERT INTO mdm_access_change(actor,subject,before_data,after_data) VALUES(?,?,?::jsonb,?::jsonb)",
            u.getName(),edit.type+":"+(user?id:name),json.writeValueAsString(before),json.writeValueAsString(detail(user,id)));
        return ok(result);
    }
}
