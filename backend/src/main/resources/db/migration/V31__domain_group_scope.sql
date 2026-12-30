-- Group names can be reused across classifications. A dictionary resolves a name to one group ID.
ALTER TABLE "TBED7100" DROP CONSTRAINT "UK_TBED7100_DOMN_GRP_NM";
ALTER TABLE "TBED7100" ADD CONSTRAINT "UK_TBED7100_CLS_NM" UNIQUE ("DOMN_GRP_CLS_ID","DOMN_GRP_NM");
CREATE INDEX "IX_TBED7100_NM" ON "TBED7100" ("DOMN_GRP_NM");

CREATE TABLE mdm_dictionary_version (
  singleton boolean PRIMARY KEY CHECK(singleton), revision bigint NOT NULL
);
INSERT INTO mdm_dictionary_version VALUES(true,1);
CREATE FUNCTION change_dictionary_version() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  UPDATE mdm_dictionary_version SET revision=revision+1;
  RETURN NULL;
END $$;
CREATE TRIGGER dictionary_changed AFTER INSERT OR UPDATE OR DELETE ON "TBST_DIVISION"
  FOR EACH STATEMENT EXECUTE FUNCTION change_dictionary_version();
CREATE TRIGGER group_class_changed AFTER INSERT OR UPDATE OR DELETE ON "TBED7090"
  FOR EACH STATEMENT EXECUTE FUNCTION change_dictionary_version();
CREATE TRIGGER domain_group_changed AFTER INSERT OR UPDATE OR DELETE ON "TBED7100"
  FOR EACH STATEMENT EXECUTE FUNCTION change_dictionary_version();
CREATE TRIGGER dictionary_links_changed AFTER INSERT OR UPDATE OR DELETE ON "TBST_DIVISION_DOMN_GRP"
  FOR EACH STATEMENT EXECUTE FUNCTION change_dictionary_version();

CREATE OR REPLACE FUNCTION project_standard(w tbed_word_request) RETURNS void LANGUAGE plpgsql AS $$
DECLARE
 d jsonb:=w.detail;
 live boolean:=w.current_yn;
 gid uuid;
 src uuid;
BEGIN
 IF w.status_cd NOT IN ('APPROVED','EXPIRED') THEN RETURN; END IF;
 IF w.target_cd='WORD' THEN
  INSERT INTO "TBED7300" ("WR_ID","REQ_ID","STD_DIV_CD","USE_YN","WR_NM","WR_ABB_NM","WR_ENG_NM","WR_DESC","CLSF_WR_YN","WR_TYPE_CD","REGR_ID","REG_DTM")
  VALUES(w.word_id,w.req_id,w.std_div_cd,live,w.word_nm,w.eng_abbr_nm,w.eng_nm,w.word_desc,w.class_yn,w.target_cd,w.applicant,w.apply_dtm)
  ON CONFLICT ("WR_ID") DO UPDATE SET "REQ_ID"=w.req_id,"USE_YN"=live,"WR_NM"=w.word_nm,"WR_ABB_NM"=w.eng_abbr_nm,
   "WR_ENG_NM"=w.eng_nm,"WR_DESC"=w.word_desc,"CLSF_WR_YN"=w.class_yn;
 ELSIF w.target_cd IN ('FORBIDDEN','SYNONYM') THEN
  INSERT INTO "TBED6300" ("FORBIDDEN_ID","REQ_ID","STD_DIV_CD","USE_YN","WORD_ID","FORBIDDEN_NM","ENG_ABBR_NM","WR_TYPE_CD","REGR_ID","REG_DTM")
  VALUES(w.word_id,w.req_id,w.std_div_cd,live,(d->>'parentId')::uuid,w.word_nm,w.eng_abbr_nm,w.target_cd,w.applicant,w.apply_dtm)
  ON CONFLICT ("FORBIDDEN_ID") DO UPDATE SET "REQ_ID"=w.req_id,"USE_YN"=live,"WORD_ID"=excluded."WORD_ID","ENG_ABBR_NM"=w.eng_abbr_nm;
 ELSIF w.target_cd IN ('DOMAIN','CODE') THEN
  SELECT g."DOMN_GRP_ID" INTO gid FROM "TBED7100" g JOIN "TBST_DIVISION_DOMN_GRP" m USING ("DOMN_GRP_ID")
  WHERE m."STD_DIV_CD"=w.std_div_cd AND g."DOMN_GRP_NM"=d->>'groupNm';
  IF gid IS NULL THEN RAISE EXCEPTION 'Unmapped domain group for %', w.std_div_cd; END IF;
  INSERT INTO "TBED7200" ("DOMN_ID","REQ_ID","STD_DIV_CD","USE_YN","DOMN_NM","DOMN_DESC","DATATP_NM","DATA_LEN","DATA_DCMPNT_LEN","CD_DOMN_YN","DOMN_GRP_ID","REGR_ID","REG_DTM")
  VALUES(w.word_id,w.req_id,w.std_div_cd,live,w.word_nm,w.word_desc,d->>'dataType',(d->>'length')::int,(d->>'scale')::int,
    CASE WHEN w.target_cd='CODE' THEN 'Y' ELSE 'N' END,gid,w.applicant,w.apply_dtm)
  ON CONFLICT ("DOMN_ID") DO UPDATE SET "REQ_ID"=w.req_id,"USE_YN"=live,"DOMN_DESC"=w.word_desc,
   "DATATP_NM"=excluded."DATATP_NM","DATA_LEN"=excluded."DATA_LEN","DATA_DCMPNT_LEN"=excluded."DATA_DCMPNT_LEN","DOMN_GRP_ID"=gid;
  INSERT INTO "TBED0010" ("DOMN_RULE_ID","REQ_ID","STD_DIV_CD","DOMN_RULE_NM","DOMN_ID","HIST_CHG_DTM","HIST_CHG_STS_CD","REGR_ID","REG_DTM")
  VALUES(w.req_id,w.req_id,w.std_div_cd,w.word_nm,w.word_id,w.processed_dtm,w.apply_type,w.applicant,w.apply_dtm) ON CONFLICT DO NOTHING;
  UPDATE "TBED7400" SET "DATATP_NM"=d->>'dataType',"DATA_LEN"=(d->>'length')::int WHERE "DOMN_ID"=w.word_id;
  IF w.target_cd='CODE' THEN
   SELECT "SRC_ID" INTO src FROM "TBTS_CODE_SOURCE" WHERE "SYSTEM_NM"=d->>'systemNm' AND "DB_NM"=d->>'dbNm' AND "TB_NM"=d->>'tableNm';
   INSERT INTO "TBED1000" ("CD_RULE_ID","REQ_ID","STD_DIV_CD","USE_YN","CD_RULE_NM","DOMN_ID","CD_VRFC_MTHD_CD","DTL_TB_ID","DB_ID","REGR_ID","REG_DTM")
   VALUES(w.word_id,w.req_id,w.std_div_cd,live,w.word_nm,w.word_id,coalesce(nullif(d->>'codeType',''),d->>'category'),src,
    (SELECT "DB_ID" FROM "TBTS_DATABASE" WHERE "DB_NM"=d->>'systemNm'),w.applicant,w.apply_dtm)
   ON CONFLICT ("CD_RULE_ID") DO UPDATE SET "REQ_ID"=w.req_id,"USE_YN"=live,"CD_VRFC_MTHD_CD"=excluded."CD_VRFC_MTHD_CD","DTL_TB_ID"=src,"DB_ID"=excluded."DB_ID";
   DELETE FROM "TBED1010" WHERE "CD_RULE_ID"=w.word_id AND NOT EXISTS
    (SELECT 1 FROM jsonb_array_elements(d->'values') v WHERE v->>'value'="CD_VAL");
   INSERT INTO "TBED1010" ("CD_RULE_ID","CD_VAL","CD_VAL_NM","DISP_ORD","UPPER_CD_VAL","VALID_START_DTM","VALID_END_DTM")
   SELECT w.word_id,v->>'value',v->>'name',(v->>'position')::int,v->>'parent',
    nullif(v->>'start','')::date::timestamp AT TIME ZONE 'Asia/Seoul',nullif(v->>'end','')::date::timestamp AT TIME ZONE 'Asia/Seoul'
   FROM jsonb_array_elements(d->'values') v
   ON CONFLICT ("CD_RULE_ID","CD_VAL") DO UPDATE SET "CD_VAL_NM"=excluded."CD_VAL_NM","DISP_ORD"=excluded."DISP_ORD",
   "UPPER_CD_VAL"=excluded."UPPER_CD_VAL","VALID_START_DTM"=excluded."VALID_START_DTM","VALID_END_DTM"=excluded."VALID_END_DTM";
  END IF;
 ELSIF w.target_cd='TERM' THEN
  INSERT INTO "TBED7400" ("TEM_ID","REQ_ID","STD_DIV_CD","USE_YN","TEM_NM","TEM_ABB_NM","TEM_ENG_NM","TEM_DESC","DOMN_ID","DOMN_NM","DATATP_NM","DATA_LEN","REGR_ID","REG_DTM")
  SELECT w.word_id,w.req_id,w.std_div_cd,live,w.word_nm,w.eng_abbr_nm,w.eng_nm,w.word_desc,"DOMN_ID","DOMN_NM","DATATP_NM","DATA_LEN",w.applicant,w.apply_dtm
  FROM "TBED7200" WHERE "DOMN_ID"=(d->>'domainId')::uuid
  ON CONFLICT ("TEM_ID") DO UPDATE SET "REQ_ID"=w.req_id,"USE_YN"=live,"TEM_ABB_NM"=w.eng_abbr_nm,"TEM_ENG_NM"=w.eng_nm,
    "TEM_DESC"=w.word_desc,"DOMN_ID"=excluded."DOMN_ID","DOMN_NM"=excluded."DOMN_NM","DATATP_NM"=excluded."DATATP_NM","DATA_LEN"=excluded."DATA_LEN";
  IF NOT FOUND THEN RAISE EXCEPTION 'Missing domain for term %', w.word_id; END IF;
  DELETE FROM "TBED7410" WHERE "TEM_ID"=w.word_id AND "WR_SEQ">jsonb_array_length(d->'parts');
  INSERT INTO "TBED7410" ("TEM_ID","WR_ID","WR_SEQ")
   SELECT w.word_id,part::uuid,n FROM jsonb_array_elements_text(d->'parts') WITH ORDINALITY AS p(part,n)
   ON CONFLICT ("TEM_ID","WR_SEQ") DO UPDATE SET "WR_ID"=excluded."WR_ID";
 END IF;
END $$;
