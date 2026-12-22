package kr.aod.mdm;

import java.security.Principal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static kr.aod.mdm.WordApi.*;

@RestController
@RequestMapping("/api/v1")
class DashboardApi {
    private final JdbcTemplate db;
    private final Workflow flow;
    DashboardApi(JdbcTemplate db, Workflow flow){this.db=db;this.flow=flow;}

    @GetMapping("/dashboard")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    Object overview(Principal u,@RequestParam(defaultValue="") String stdDivCd){
        flow.require(u,"writer","reviewer","inspector","admin");
        String login=u.getName(), div=trim(stdDivCd);
        var standards=db.queryForList("""
            SELECT target_cd AS kind,count(*) AS total FROM tbed_word_request
            WHERE current_yn AND target_cd IN ('WORD','TERM','DOMAIN','CODE')
            AND (?='' OR std_div_cd=?) GROUP BY target_cd
            """,div,div);
        var systems=db.queryForList("""
            SELECT s.id,s.name,count(DISTINCT d.id) AS databases,
              count(DISTINCT (o.db,o.schema_nm)) FILTER(WHERE o.db IS NOT NULL) AS schemas,
              count(*) FILTER(WHERE o.kind IN ('TABLE','FOREIGN TABLE','PARTITIONED TABLE')) AS tables,
              count(*) FILTER(WHERE o.kind='COLUMN') AS columns,
              count(*) FILTER(WHERE o.kind NOT IN ('TABLE','FOREIGN TABLE','PARTITIONED TABLE','COLUMN')) AS others
            FROM mdm_db_system s JOIN mdm_database d ON d.system_id=s.id AND d.published_at IS NOT NULL AND d.retired_at IS NULL
            LEFT JOIN mdm_db_object o ON o.db=d.id AND o.scope='M'
            GROUP BY s.id,s.name ORDER BY tables DESC,columns DESC,s.name
            """);
        var tasks=db.queryForMap("""
            SELECT
            (SELECT count(DISTINCT coalesce(i.sheet_id::text,w.req_id::text))
               FROM tbst_turn t JOIN tbed_word_request w USING(req_id)
               LEFT JOIN mdm_sheet_item i USING(req_id)
               WHERE t.owner_id=? AND w.status_cd IN ('APPLIED','IN_REVIEW')
               AND (?='' OR w.std_div_cd=? OR EXISTS(
                  SELECT 1 FROM mdm_sheet_item x JOIN tbed_word_request r USING(req_id)
                  WHERE x.sheet_id=i.sheet_id AND r.std_div_cd=?))) AS pending,
            (SELECT count(*) FROM tbed_word_request w WHERE w.applicant=? AND w.status_cd='REJECTED' AND mdm_allowed(w.applicant,'STANDARD_REQUEST',w.std_div_cd)
               AND (?='' OR w.std_div_cd=?) AND NOT EXISTS(
               SELECT 1 FROM mdm_sheet_item child WHERE child.origin=w.req_id AND child.sheet_id IS NOT NULL)) AS rejected,
            (SELECT count(*) FROM mdm_sheet_draft d WHERE d.applicant=? AND NOT EXISTS(SELECT FROM tbed_word_request r WHERE r.req_id=ANY(d.ids) AND NOT mdm_allowed(d.applicant,'STANDARD_REQUEST',r.std_div_cd)) AND
               (?='' OR cardinality(d.ids)=0 OR EXISTS(SELECT 1 FROM tbed_word_request w
               WHERE w.req_id=ANY(d.ids) AND w.std_div_cd=?))) +
            (SELECT count(*) FROM mdm_retry_draft r WHERE owner_id=? AND NOT EXISTS(SELECT FROM jsonb_array_elements(r.payload::jsonb->'items') x JOIN tbed_word_request w ON w.req_id=(x->>'origin')::uuid WHERE NOT mdm_allowed(r.owner_id,'STANDARD_REQUEST',w.std_div_cd)) AND
               (?='' OR EXISTS(SELECT 1 FROM jsonb_array_elements(r.payload::jsonb->'items') x
               JOIN tbed_word_request w ON w.req_id=(x->>'origin')::uuid WHERE w.std_div_cd=?))) AS drafts,
            (SELECT count(*) FROM tbst_notice WHERE recipient=? AND read_at IS NULL) AS unread
            """,login,div,div,div,login,div,div,login,div,div,login,div,div,login);
        var sync=db.queryForList("""
            SELECT d.label, c.event_at, count(*) AS total
            FROM mdm_db_change c JOIN mdm_database d ON c.db=d.id
            WHERE c.action='AUTO' AND d.published_at IS NOT NULL AND d.retired_at IS NULL
            GROUP BY c.run_id,d.label,c.event_at ORDER BY c.event_at DESC LIMIT 1
            """);
        return ok(Map.of("standards",standards,"systems",systems,"tasks",tasks,"sync",sync,
            "updated",java.time.Instant.now()));
    }
}
