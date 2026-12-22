package kr.aod.mdm;

import java.io.ByteArrayOutputStream;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static kr.aod.mdm.WordApi.*;

@RestController
@RequestMapping("/api/v1")
@Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
class StandardReportApi {
    private final NamedParameterJdbcTemplate db;
    private final CustomFields custom;
    StandardReportApi(NamedParameterJdbcTemplate db,CustomFields custom) { this.db=db;this.custom=custom; }

    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    private static final int PAGE=20, EXPORT_LIMIT=10000;
    private static final List<String> TYPES=List.of("WORD","TERM","DOMAIN","CODE","FORBIDDEN","SYNONYM");
    private static final Map<String,String> LABELS=Map.of("WORD","단어","TERM","용어","DOMAIN","도메인",
        "CODE","코드","FORBIDDEN","금칙어","SYNONYM","이음동의어");
    private static final Map<String,String> ACTIONS=Map.of("NEW","신규","UPDATE","변경","DELETE","폐기");

    // Matches Attributes.references. Include pending links conservatively, without exposing application details.
    private static final String USED="""
        used AS (
          SELECT DISTINCT ref FROM tbed_word_request r
          CROSS JOIN LATERAL jsonb_array_elements_text(
            CASE WHEN r.target_cd IN ('SYNONYM','FORBIDDEN') THEN jsonb_build_array(detail->>'parentId')
                 WHEN r.target_cd='TERM' THEN jsonb_build_array(detail->>'domainId')
                 ELSE '[]'::jsonb END
            || CASE WHEN r.target_cd IN ('TERM','DOMAIN','CODE') AND jsonb_typeof(detail->'parts')='array'
                    THEN detail->'parts' ELSE '[]' END
            || CASE WHEN r.target_cd IN ('DOMAIN','CODE') AND detail->>'restrictClass'='true'
                         AND jsonb_typeof(detail->'classifiers')='array' THEN detail->'classifiers' ELSE '[]' END
            || CASE WHEN r.target_cd='CODE' AND detail->>'category'='COMMON'
                         AND detail->>'codeType' IN ('REFERENCE','MERGE') AND jsonb_typeof(detail->'sources')='array'
                    THEN detail->'sources' ELSE '[]' END
          ) links(ref)
          WHERE (current_yn OR status_cd IN ('APPLIED','IN_REVIEW'))
          UNION SELECT term_id::text FROM tbts_term_usage
          UNION SELECT word_id::text FROM tbed_word_request WHERE status_cd IN ('APPLIED','IN_REVIEW')
        ),
        """;
    private static final String CANDIDATE="""
        AND target_cd IN ('WORD','TERM','DOMAIN','CODE')
        AND NOT EXISTS (SELECT 1 FROM used WHERE ref=w.word_id::text)
        AND coalesce(detail->'usages','[]') IN ('[]'::jsonb,'null'::jsonb)
        AND coalesce(detail->>'tableNm','')=''
        AND coalesce(detail->'codeSources','[]') IN ('[]'::jsonb,'null'::jsonb)
        """;
    private static final String CURRENT="""
        WITH live AS (
          SELECT *, (row_number() OVER (PARTITION BY target_cd ORDER BY apply_dtm DESC,req_id)-1)/20 AS list_page
          FROM tbed_word_request WHERE current_yn AND (:div='' OR std_div_cd=:div)
        )
        SELECT * FROM live w WHERE (NOT :exclude OR target_cd<>'WORD')
          AND (:q='' OR strpos(lower(concat_ws(' ',word_nm,eng_nm,eng_abbr_nm,word_desc,
              detail->>'groupNm',detail->>'infoType')),lower(:q))>0)
        """;
    private static final String EVENTS="""
        SELECT *, 0 AS list_page FROM tbed_word_request
        WHERE status_cd IN ('APPROVED','EXPIRED') AND (:div='' OR std_div_cd=:div)
        AND coalesce(processed_dtm,apply_dtm)<:until
        """;
    private static final String FIELDS="""
        SELECT req_id AS "reqId",list_page AS "listPage",d.label AS division,target_cd AS kind,
               word_nm AS name,eng_nm AS english,eng_abbr_nm AS abbr,word_desc AS description,
               detail->>'infoType' AS info,apply_type AS action,processor,
               jsonb_build_object('custom',coalesce(detail->'custom','{}'))::text AS custom,
               to_char(coalesce(processed_dtm,apply_dtm) AT TIME ZONE 'Asia/Seoul','YYYY-MM-DD HH24:MI') AS changed
        FROM matched JOIN tbst_division d ON d.code=std_div_cd
        WHERE (:kind='' OR target_cd=:kind)
        """;

    record Query(String mode,String stdDivCd,String keyword,String targetTypeCd,Boolean excludeWord,
                 String period,LocalDate date,String action,Integer page) {
        Query {
            if(page==null)page=0;
            if(excludeWord==null)excludeWord=false;
        }
    }
    record Summary(String kind,long before,long added,long edited,long deleted,long after) {}
    record Result(List<Map<String,Object>> content,Map<String,Long> counts,long totalElements,
                  List<Summary> stats,LocalDate start,LocalDate end) {}

    private Result report(Query q,boolean export) {
        String mode=trim(q.mode),kind=trim(q.targetTypeCd),action=trim(q.action);
        boolean unused=mode.equals("unused"), stats=mode.equals("changes");
        check(unused||stats||mode.equals("search"),"조회 방식을 확인하세요.");
        check(q.page>=0 && trim(q.keyword).length()<=200 && (kind.isEmpty()||TYPES.contains(kind))
            && (action.isEmpty()||stats&&ACTIONS.containsKey(action)),"검색 조건을 확인하세요.");
        var params=new HashMap<String,Object>();
        params.put("div",trim(q.stdDivCd));
        params.put("kind",kind);
        params.put("action",action);
        params.put("q",trim(q.keyword));
        params.put("exclude",q.excludeWord);
        params.put("limit",export?EXPORT_LIMIT:PAGE);
        params.put("offset",export?0L:(long)q.page*PAGE);
        String sql;
        LocalDate start=null,end=null;
        var summaries=new ArrayList<Summary>();
        if(stats) {
            LocalDate date=q.date==null?LocalDate.now(SEOUL):q.date;
            check(date.getYear()>=1900&&date.getYear()<=9999,"기준일을 확인하세요.");
            switch(trim(q.period)) {
                case "day" -> {start=date;end=start.plusDays(1);}
                case "week" -> {start=date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));end=start.plusWeeks(1);}
                case "month" -> {start=date.withDayOfMonth(1);end=start.plusMonths(1);}
                case "year" -> {start=date.withDayOfYear(1);end=start.plusYears(1);}
                default -> throw new Invalid(400,"VAL0001","조회 주기를 확인하세요.");
            }
            params.put("since",start.atStartOfDay(SEOUL).toOffsetDateTime());
            params.put("until",end.atStartOfDay(SEOUL).toOffsetDateTime());
            var totals=db.query("""
                SELECT target_cd,
                  sum(CASE WHEN dt<:since THEN CASE apply_type WHEN 'NEW' THEN 1 WHEN 'DELETE' THEN -1 ELSE 0 END ELSE 0 END),
                  count(*) FILTER (WHERE dt>=:since AND apply_type='NEW'),
                  count(*) FILTER (WHERE dt>=:since AND apply_type='UPDATE'),
                  count(*) FILTER (WHERE dt>=:since AND apply_type='DELETE')
                FROM (SELECT *,coalesce(processed_dtm,apply_dtm) dt FROM (
                """+EVENTS+") e) t GROUP BY target_cd",params,(rs,i)->{
                    long before=rs.getLong(2),added=rs.getLong(3),deleted=rs.getLong(5);
                    return new Summary(rs.getString(1),before,added,rs.getLong(4),deleted,before+added-deleted);
                });
            for(String type:TYPES) summaries.add(totals.stream().filter(s->type.equals(s.kind)).findFirst()
                .orElse(new Summary(type,0,0,0,0,0)));
            sql="WITH matched AS ("+EVENTS+" AND coalesce(processed_dtm,apply_dtm)>=:since AND (:action='' OR apply_type=:action)) ";
        } else {
            sql="WITH "+(unused?USED:"")+"matched AS ("+CURRENT+(unused?CANDIDATE:"")+") ";
        }
        var counts=new HashMap<String,Long>();
        db.query(sql+"SELECT target_cd,count(*) FROM matched GROUP BY target_cd",params,
            (org.springframework.jdbc.core.RowCallbackHandler)rs->counts.put(rs.getString(1),rs.getLong(2)));
        long total=kind.isEmpty()?counts.values().stream().mapToLong(Long::longValue).sum():counts.getOrDefault(kind,0L);
        check(!export||total<=EXPORT_LIMIT,"엑셀은 10,000건까지 저장할 수 있습니다. 검색 범위를 줄여 주세요.");
        var rows=total==0?List.<Map<String,Object>>of():db.queryForList(sql+FIELDS+
            " ORDER BY coalesce(processed_dtm,apply_dtm) DESC,req_id LIMIT :limit OFFSET :offset",params);
        var definitions=custom.list("STANDARD");
        for(var r:rows){
            var values=Attributes.parse((String)r.remove("custom")).custom;
            var display=new LinkedHashMap<String,String>();
            var schema=definitions.get(r.get("kind"));
            if(schema!=null&&!values.isEmpty())for(var f:schema.fields())
                if(f.enabled()&&values.containsKey(f.id()))display.put(f.head(),values.get(f.id()));
            r.put("custom",display);
        }
        return new Result(rows,counts,total,summaries,start,end==null?null:end.minusDays(1));
    }

    @GetMapping("/standard/report")
    Object load(@ModelAttribute Query q) { return ok(report(q,false)); }

    @GetMapping("/export/standard-report")
    ResponseEntity<byte[]> export(@ModelAttribute Query q) throws java.io.IOException {
        Result result=report(q,true);
        try(var book=new SXSSFWorkbook(100);var out=new ByteArrayOutputStream()){
            if(!result.stats.isEmpty()){
                var sheet=book.createSheet("변경통계");
                row(sheet,"표준구분","시작일","종료일","유형","기초","신규","변경","폐기","기말");
                for(var s:result.stats) row(sheet,trim(q.stdDivCd).isEmpty()?"전체":q.stdDivCd,result.start,result.end,
                    LABELS.get(s.kind),s.before,s.added,s.edited,s.deleted,s.after);
            }
            var sheet=book.createSheet("unused".equals(q.mode)?"미사용 후보":"상세 목록");
            var heads=new ArrayList<>(List.of("표준구분","유형","항목명","영문명","영문약어","인포타입","처리구분","처리자","승인일시 (KST)","설명"));
            var extra=new LinkedHashMap<String,Map<String,Integer>>();
            for(String type:CustomFields.STANDARD)if(trim(q.targetTypeCd).isEmpty()||type.equals(q.targetTypeCd)){
                var columns=new HashMap<String,Integer>();
                for(var f:custom.active(type)){
                    columns.put(f.head(),heads.size());
                    heads.add(LABELS.get(type)+" · "+f.head());
                }
                extra.put(type,columns);
            }
            row(sheet,heads.toArray());
            for(var r:result.content){
                row(sheet,r.get("division"),LABELS.get(r.get("kind")),r.get("name"),
                    r.get("english"),r.get("abbr"),r.get("info"),ACTIONS.get(r.get("action")),r.get("processor"),
                    r.get("changed"),r.get("description"));
                var line=sheet.getRow(sheet.getLastRowNum());
                var columns=extra.get(r.get("kind"));
                if(columns!=null&&r.get("custom") instanceof Map<?,?> values)
                    values.forEach((k,v)->line.createCell(columns.get(k)).setCellValue(v.toString()));
            }
            book.write(out);
            return ResponseEntity.ok().header("Content-Disposition","attachment; filename=standard-report.xlsx")
                .header("Content-Type","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet").body(out.toByteArray());
        }
    }

    private static void row(org.apache.poi.ss.usermodel.Sheet sheet,Object... values) {
        var row=sheet.createRow(sheet.getPhysicalNumberOfRows());
        for(int i=0;i<values.length;i++) {
            if(row.getRowNum()==0) {
                if(i==0)sheet.createFreezePane(0,1);
                sheet.setColumnWidth(i,(i==9?50:i==2||i==3?28:21)*256);
            }
            var cell=row.createCell(i);
            if(values[i] instanceof Number n)cell.setCellValue(n.doubleValue());
            else cell.setCellValue(Objects.toString(values[i],""));
        }
    }
}
