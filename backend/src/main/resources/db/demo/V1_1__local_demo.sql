-- Only installed by the local profile
INSERT INTO TBED_WORD_REQUEST
(REQ_ID, WORD_ID, STD_DIV_CD, APPLY_TYPE, STATUS_CD, WORD_NM, ENG_NM, ENG_ABBR_NM, CLASS_YN,
 WORD_DESC, APPLICANT, APPLY_DTM, PROCESSED_DTM, PROCESSOR, CURRENT_YN)
SELECT gen_random_uuid(),gen_random_uuid(),div,'NEW',state,nm,en,abbr,flag,descr,'writer',
 now()-idx*interval '8 hours',case when state='APPROVED' then now()-idx*interval '7 hours' end,
 case when state='APPROVED' then 'reviewer' end,state='APPROVED'
FROM (VALUES
 (1,'INST','TEMP','계약','Contract','CTRT','N','당사자 간에 권리와 의무를 약정하는 행위'),
 (2,'INST','APPLIED','고객','Customer','CUST','N','상품이나 서비스를 제공받는 개인 또는 법인'),
 (3,'WEB','APPLIED','회원','Member','MBR','N','홈페이지에 가입하여 계정을 보유한 사용자'),
 (4,'INST','APPROVED','금액','Amount','AMT','Y','화폐 단위로 표시한 값'),
 (5,'INST','APPROVED','일자','Date','DT','Y','연도, 월, 일로 나타낸 날짜'),
 (6,'INFO','APPROVED','거래','Transaction','TRN','N','재화나 서비스를 주고받는 행위'),
 (7,'INST','APPROVED','번호','Number','NO','Y','대상을 구별하기 위해 부여한 식별 값'),
 (8,'SUP','APPROVED','부서','Department','DEPT','N','조직의 업무를 분담하는 단위'),
 (9,'WEB','APPROVED','주소','Address','ADDR','N','사람이나 기관이 있는 곳의 위치'),
 (10,'INST','APPROVED','명칭','Name','NM','Y','대상을 식별하기 위해 붙인 이름'),
 (11,'INFO','APPROVED','건수','Count','CNT','Y','집계한 개별 항목의 수'),
 (12,'INST','APPROVED','여부','Whether','YN','Y','조건에 해당하는지를 나타내는 값')
) AS demo(idx,div,state,nm,en,abbr,flag,descr);
