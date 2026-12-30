package kr.aod.mdm;

import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
interface WordMapper {
    String SELECT = """
        SELECT REQ_ID::text, WORD_ID::text, STD_DIV_CD, APPLY_TYPE, STATUS_CD,
        WORD_NM, ENG_NM, ENG_ABBR_NM, CLASS_YN, WORD_DESC, APPLICANT,
        APPLY_DTM, PROCESSED_DTM, PROCESSOR, REJECT_REASON, BASE_ID::text, TARGET_CD, DETAIL::text
        FROM TBED_WORD_REQUEST
        """;
    String STAGED_IDS = """
        SELECT req_id FROM mdm_sheet_item WHERE sheet_id IS NULL
        UNION ALL SELECT unnest(ids) FROM mdm_sheet_draft WHERE applicant=#{user}
        """;
    @Select("SELECT req_id::text FROM tbed_word_request WHERE applicant=#{user} AND status_cd='TEMP' AND req_id IN ("+STAGED_IDS+")")
    java.util.Set<String> stagedIds(String user);
    String FILTER = """
        WHERE (#{category}='' OR DETAIL->>'category'=#{category})
        AND (#{target}='' OR TARGET_CD=#{target})
        AND (#{groupFilter}='' OR DETAIL->>'groupNm'=#{groupFilter} OR DETAIL->>'codeType'=#{groupFilter} OR DETAIL->>'category'=#{groupFilter})
        AND ((#{view}='words' AND CURRENT_YN)
          OR (#{view}='requests' AND APPLICANT=#{user})
          OR (#{view}='pending' AND REQ_ID IN (SELECT req_id FROM tbst_turn WHERE owner_id=#{user}))
          OR (#{view}='history' AND WORD_ID::text=#{id} AND (STATUS_CD IN ('APPROVED','EXPIRED') OR APPLICANT=#{user} OR EXISTS (SELECT 1 FROM TBST_REVIEW v WHERE v.req_id=TBED_WORD_REQUEST.req_id AND v.owner_id=#{user}))))
        AND (#{div}='' OR STD_DIV_CD=#{div})
        AND (#{status}='' OR STATUS_CD=#{status}
          OR (#{view}='requests' AND #{status} IN ('ACTIVE_ITEMS','IN_PROGRESS') AND STATUS_CD IN ('APPLIED','IN_REVIEW'))
          OR (#{view}='requests' AND #{status}='ACTIVE_ITEMS' AND STATUS_CD='REJECTED')
          OR (#{view}='requests' AND STATUS_CD='TEMP' AND #{status} IN ('STAGED','SAVED','ACTIVE_ITEMS')
          AND (#{status}='STAGED') = (REQ_ID IN (
        """ + STAGED_IDS + """
          ))))
        AND (#{initial}='' OR
          CASE WHEN ascii(WORD_NM) BETWEEN 44032 AND 55203
            THEN substr('ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ',1+(ascii(WORD_NM)-44032)/588,1)
            ELSE upper(left(WORD_NM,1)) END = upper(#{initial}))
        AND (#{search.keyword}='' OR strpos(lower(WORD_NM),lower(#{search.keyword}))>0 OR strpos(lower(ENG_NM),lower(#{search.keyword}))>0
          OR strpos(lower(WORD_DESC),lower(#{search.keyword}))>0 OR strpos(lower(DETAIL->>'groupNm'),lower(#{search.keyword}))>0
          OR strpos(lower(DETAIL->>'infoType'),lower(#{search.keyword}))>0
          OR EXISTS (SELECT 1 FROM TBED_WORD_REQUEST alias WHERE alias.CURRENT_YN
          AND alias.TARGET_CD='SYNONYM' AND alias.DETAIL->>'parentId'=TBED_WORD_REQUEST.WORD_ID::text
          AND strpos(lower(alias.WORD_NM),lower(#{search.keyword}))>0)
          OR strpos(lower(ENG_ABBR_NM),lower(#{search.keyword}))>0)
        """;
    @SelectProvider(type=CatalogSearch.class,method="list")
    List<Word> list(String view,String user,String id,String div,String status,String target,String groupFilter,String category,String initial,CatalogSearch.Query search,int size,long offset);
    @SelectProvider(type=CatalogSearch.class,method="count")
    long count(String view,String user,String id,String div,String status,String target,String groupFilter,String category,String initial,CatalogSearch.Query search);
    // Integrated search opens the unfiltered dictionary directly at a specific information type.
    @Select("SELECT coalesce(max(pos)-1,0)/#{size} FROM ("+CatalogSearch.DOMAIN_RANK+
        " WHERE current_yn AND target_cd='DOMAIN' AND (#{div}='' OR std_div_cd=#{div})) r WHERE domain_req::text=#{focus}")
    int domainPage(String div,String focus,int size);
    @Select(SELECT+" WHERE WORD_ID=CAST(#{id} AS uuid) AND CURRENT_YN")
    Word current(String id);
    @Select(SELECT+" WHERE APPLICANT=#{user} AND STATUS_CD='TEMP' ORDER BY APPLY_DTM DESC")
    List<Word> drafts(String user);
    @Select(SELECT+" WHERE REQ_ID IN (SELECT req_id FROM mdm_sheet_item WHERE sheet_id=#{sheet}) ORDER BY TARGET_CD,WORD_NM,REQ_ID")
    List<Word> sheet(long sheet);
    @Select(SELECT+" WHERE STATUS_CD='REJECTED' AND REQ_ID IN (SELECT origin FROM mdm_sheet_item WHERE sheet_id=#{sheet})")
    List<Word> rejectedOrigins(long sheet);
    @Select(SELECT+" WHERE REQ_ID=ANY(string_to_array(#{ids},',')::uuid[]) AND STATUS_CD<>'TEMP'")
    List<Word> submittedRevisions(String ids);
    @Select(SELECT+" WHERE REQ_ID=CAST(#{id} AS uuid)")
    Word revision(String id);
    @Select(SELECT+" WHERE REQ_ID=CAST(#{id} AS uuid) FOR UPDATE")
    Word lock(String id);
    @Select(SELECT+"""
        WHERE NAMESPACE_CD=#{namespace} AND STD_DIV_CD=#{div} AND (CURRENT_YN OR STATUS_CD IN ('APPLIED','IN_REVIEW'))
        AND WORD_ID::text != #{exclude}
        AND (WORD_NM=#{name} OR (TARGET_CD=#{target} AND #{abbr}!='' AND ENG_ABBR_NM=#{abbr})) LIMIT 1
        """)
    Word duplicate(String div,String name,String abbr,String exclude,String namespace,String target);
    @Select(SELECT+"""
        WHERE namespace_cd='DOMAIN' AND std_div_cd=#{div} AND (current_yn OR status_cd IN ('APPLIED','IN_REVIEW'))
        AND word_id::text<>#{exclude}
        AND (word_nm=#{name} OR (target_cd='DOMAIN' AND #{abbr}!='' AND eng_abbr_nm=#{abbr}))
        AND NOT (target_cd='DOMAIN' AND word_nm=#{actualName} AND detail->>'groupNm'=#{group}
          AND mdm_domain_info(detail)<>mdm_domain_info(#{attrs}::jsonb)
          AND EXISTS(SELECT FROM "TBED7100" JOIN "TBST_DIVISION_DOMN_GRP" USING("DOMN_GRP_ID")
            WHERE "STD_DIV_CD"=#{div} AND "DOMN_GRP_NM"=#{group} AND "DOMN_GRP_TYPE_CD"='GROUP'))
        ORDER BY current_yn,apply_dtm DESC LIMIT 1
        """)
    Word domainConflict(String div,String name,String abbr,String exclude,String actualName,String group,String attrs);
    @Select(SELECT+"""
        WHERE NAMESPACE_CD='WORD' AND STD_DIV_CD=#{div} AND (CURRENT_YN OR STATUS_CD IN ('APPLIED','IN_REVIEW'))
        AND WORD_ID::text != #{exclude}
        AND (WORD_NM=#{name} OR (TARGET_CD='WORD' AND (ENG_ABBR_NM=#{abbr} OR (#{strict} AND upper(ENG_NM)=#{eng})))) ORDER BY CURRENT_YN, APPLY_DTM
        """)
    List<Word> collisions(String div,String name,String abbr,String exclude,String eng,boolean strict);
    @Select(SELECT+" WHERE WORD_ID=CAST(#{wordId} AS uuid) AND STATUS_CD IN ('APPLIED','IN_REVIEW') LIMIT 1")
    Word pendingFor(String wordId);
    @Select(SELECT+" WHERE CURRENT_YN AND STD_DIV_CD=#{div} ORDER BY WORD_NM")
    List<Word> catalog(String div);
    @Select(SELECT+" WHERE WORD_ID=CAST(#{id} AS uuid) AND STATUS_CD IN ('APPROVED','EXPIRED') ORDER BY PROCESSED_DTM DESC LIMIT 1")
    Word latest(String id);
    @Select("SELECT 1 FROM pg_advisory_xact_lock(hashtext(#{div}))")
    int serialize(String div);
    @Insert("""
        INSERT INTO TBED_WORD_REQUEST
        (REQ_ID,WORD_ID,STD_DIV_CD,APPLY_TYPE,STATUS_CD,WORD_NM,ENG_NM,ENG_ABBR_NM,
        CLASS_YN,WORD_DESC,APPLICANT,BASE_ID,TARGET_CD,DETAIL)
        VALUES(CAST(#{reqId} AS uuid),CAST(#{wordId} AS uuid),#{stdDivCd},#{applyType},#{statusCd},
        #{wordNm},#{engNm},#{engAbbrNm},#{classYn},#{wordDesc},#{applicant},CAST(#{baseId} AS uuid),#{targetTypeCd},CAST(#{attrs} AS jsonb))
        ON CONFLICT (REQ_ID) DO UPDATE SET DETAIL=EXCLUDED.DETAIL, WORD_NM=EXCLUDED.WORD_NM, ENG_NM=EXCLUDED.ENG_NM,
        ENG_ABBR_NM=EXCLUDED.ENG_ABBR_NM, CLASS_YN=EXCLUDED.CLASS_YN, WORD_DESC=EXCLUDED.WORD_DESC,
        STD_DIV_CD=EXCLUDED.STD_DIV_CD,STATUS_CD=EXCLUDED.STATUS_CD,APPLY_DTM=now()
        WHERE TBED_WORD_REQUEST.STATUS_CD='TEMP' AND TBED_WORD_REQUEST.APPLICANT=EXCLUDED.APPLICANT
        """)
    int save(Word w);
    @Update("""
        UPDATE TBED_WORD_REQUEST SET WORD_NM=#{wordNm},ENG_NM=#{engNm},ENG_ABBR_NM=#{engAbbrNm},
        CLASS_YN=#{classYn},WORD_DESC=#{wordDesc},DETAIL=CAST(#{attrs} AS jsonb)
        WHERE REQ_ID=CAST(#{reqId} AS uuid) AND STATUS_CD IN ('APPLIED','IN_REVIEW')
        """)
    int correct(Word w);
    @Update("UPDATE TBED_WORD_REQUEST SET CURRENT_YN=false WHERE REQ_ID=CAST(#{id} AS uuid) AND CURRENT_YN")
    int retire(String id);
    @Update("""
        UPDATE TBED_WORD_REQUEST SET STATUS_CD=#{state},PROCESSOR=#{actor},PROCESSED_DTM=now(),
        CURRENT_YN=(#{state}='APPROVED' AND APPLY_TYPE!='DELETE'),REJECT_REASON=#{reason}
        WHERE REQ_ID=CAST(#{id} AS uuid) AND STATUS_CD IN ('APPLIED','IN_REVIEW')
        """)
    int decide(String id,String state,String actor,String reason);
    @Insert("INSERT INTO TBST_WORD_AUDIT(REQ_ID,ACTOR,EVENT_CD) VALUES(CAST(#{id} AS uuid),#{actor},#{state})")
    void audit(String id,String actor,String state);
}
