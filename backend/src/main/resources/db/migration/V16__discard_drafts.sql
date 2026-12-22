-- Retain the audit trail while removing discarded drafts from all live queries.
ALTER TABLE "TBED_REQUEST" ADD COLUMN "DSCRD_YN" boolean NOT NULL DEFAULT false
    CHECK (NOT "DSCRD_YN" OR "STATUS_CD"='TEMP');
CREATE OR REPLACE VIEW tbed_word_request AS
 SELECT "REQ_ID" req_id, "WORD_ID" word_id, "STD_DIV_CD" std_div_cd,
 "APPLY_TYPE_CD" apply_type, "STATUS_CD" status_cd, "WORD_NM" word_nm,
 "ENG_NM" eng_nm, "ENG_ABBR_NM" eng_abbr_nm, "CLASS_YN" class_yn,
 "WORD_DESC" word_desc, "APLCNT_ID" applicant, "APPLY_DTM" apply_dtm,
 "PROCESSED_DTM" processed_dtm, "PRCSR_ID" processor, "RJCT_RSN" reject_reason,
 "BASE_ID" base_id, "CURRENT_YN" current_yn, "TARGET_CD" target_cd,
 "DTL_CN" detail, "NAMESPACE_CD" namespace_cd
 FROM "TBED_REQUEST" WHERE NOT "DSCRD_YN";
CREATE INDEX "IDX_TBED_REQUEST_MATCH_NM" ON "TBED_REQUEST" ("STD_DIV_CD","WORD_NM")
 WHERE "CURRENT_YN" OR "STATUS_CD" IN ('APPLIED','IN_REVIEW');
CREATE INDEX "IDX_TBED_REQUEST_MATCH_ABBR" ON "TBED_REQUEST" ("STD_DIV_CD","ENG_ABBR_NM")
 WHERE "CURRENT_YN" OR "STATUS_CD" IN ('APPLIED','IN_REVIEW');
