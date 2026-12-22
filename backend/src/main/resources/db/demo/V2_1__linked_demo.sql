-- Local examples only. Use stable IDs resolved from existing approved words.
DO $$
DECLARE
    amount_id uuid;
    domain_id uuid := gen_random_uuid();
    term_id uuid := gen_random_uuid();
    state_id uuid := gen_random_uuid();
    code_id uuid := gen_random_uuid();
BEGIN
    SELECT WORD_ID INTO amount_id FROM TBED_WORD_REQUEST WHERE CURRENT_YN AND TARGET_CD='WORD'
        AND STD_DIV_CD='INST' AND WORD_NM='금액' AND CLASS_YN='Y';
    IF amount_id IS NULL THEN RETURN; END IF;
    INSERT INTO TBED_WORD_REQUEST (REQ_ID,WORD_ID,TARGET_CD,STD_DIV_CD,APPLY_TYPE,STATUS_CD,
       WORD_NM,ENG_NM,ENG_ABBR_NM,CLASS_YN,WORD_DESC,APPLICANT,APPLY_DTM,PROCESSOR,PROCESSED_DTM,CURRENT_YN,DETAIL)
    SELECT gen_random_uuid(),id,kind,'INST','NEW','APPROVED',nm,en,abbr,flag,descr,'writer',now()-interval '9 days',
       'reviewer',now()-interval '8 days',true,attrs
    FROM (VALUES
      (state_id,'WORD','상태','Status','STS','N','대상의 현재 상황을 나타내는 값','{}'::jsonb),
      (code_id,'WORD','코드','Code','CD','Y','분류 체계에 따라 정해진 기호','{}'::jsonb),
      (domain_id,'DOMAIN','금액','','AMT','N','원화 금액을 소수점 두 자리까지 저장한다.',
          jsonb_build_object('groupNm','금액','dataType','NUMBER','length',13,'scale',2,'infoType','금액 N13,2',
            'unit','원','parts',jsonb_build_array(amount_id),'restrictClass',true,'classifiers',jsonb_build_array(amount_id))),
      (term_id,'TERM','금액','','AMT','N','계약서에 기재된 금액',
          jsonb_build_object('parts',jsonb_build_array(amount_id),'domainId',domain_id,'infoType','금액 N13,2')),
      (gen_random_uuid(),'CODE','상태코드','','STS_CD','N','처리 상태를 구분하는 코드',
          jsonb_build_object('parts',jsonb_build_array(state_id,code_id),'groupNm','코드','dataType','CHAR','length',2,
           'infoType','상태코드 C2','category','COMMON','codeType','SINGLE','values',
           '[{"value":"01","name":"접수","position":1,"description":"","parent":"","start":"2020-01-01","end":"9999-12-31"},{"value":"02","name":"완료","position":2,"description":"","parent":"","start":"2020-01-01","end":"9999-12-31"}]'::jsonb))
    ) AS samples(id,kind,nm,en,abbr,flag,descr,attrs) ON CONFLICT DO NOTHING;
    IF EXISTS (SELECT 1 FROM TBED_WORD_REQUEST WHERE WORD_ID=term_id AND CURRENT_YN)
        AND EXISTS (SELECT 1 FROM TBED_WORD_REQUEST WHERE WORD_ID=domain_id AND CURRENT_YN) THEN
        INSERT INTO TBTS_TERM_USAGE VALUES(term_id,'예시 계약관리','계약 모델','계약','금액','DEMO','CONTRACT','AMT');
    END IF;
END $$;
