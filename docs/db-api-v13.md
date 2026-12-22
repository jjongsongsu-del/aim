# 표준관리 v1.3 DB·API 대조 결과

기준은 요구사항정의서 v1.3(2026-03-20)의 56~59쪽 및 61~84쪽이다. 부록에서 단어 API 번호가 일부 다르므로 본문 HTTP 경로와 기능을 우선했다.

## DB 적용 기준

- V5에서 기존 12개 테이블의 물리명을 변경하고 같은 이름의 소문자 호환 뷰를 만들었다. PostgreSQL에서 대문자 물리명으로 조회하려면 큰따옴표로 감싼다. 예를 들어 `SELECT "WR_NM", "WR_ABB_NM" FROM "TBED7300" WHERE "USE_YN"`을 사용한다. 애플리케이션의 기존 SQL은 호환 뷰를 사용한다.
- V6에서 승인된 사전과 관계를 조회할 수 있는 테이블 10개를 추가했다. 신청·결재의 원본은 `"TBED_REQUEST"`이며 승인 트랜잭션의 트리거가 사전 테이블을 갱신한다. 이 테이블들을 직접 편집하면 원본과 달라질 수 있다. 삭제 승인은 만료 이력과 비활성 행을 유지한다. 유효값은 원본 코드별로 보관하며 참조·통합코드의 실제 값은 API가 원본을 따라 조회한다.
- V7에서 `"TBST_JSON_PART"`에 대용량 문서를 UTF-8 문자 단위로 분할 저장한다. 신청 상세는 65,535바이트를 초과하면 거절한다. 수집 결과·정련 작업·감사 스냅샷은 이 한도를 넘으면 분할 후 읽을 때 결합한다. 작은 값은 PostgreSQL JSONB로 유지한다. 전체 감사 문서는 `"TBEX_AUDIT_DETAIL"` 뷰에서 읽는다.
- 57쪽의 공통 컬럼 표는 사용자 ID와 일시의 자료형이 설명과 반대로 기재되어 있다. 등록자·수정자는 기존 64자 로그인 ID와 호환되는 VARCHAR(64), 시각은 TIMESTAMPTZ를 사용했다. 공통 트리거가 등록자·등록일시를 유지하고 수정자·수정일시를 갱신한다. 기존 등록 정보를 복원할 수 없는 행은 MIGRATION과 이관 시각으로 기록한다. 백그라운드 DB 작업은 DB 사용자로 기록될 수 있다.
- PostgreSQL의 UUID와 BIGINT IDENTITY, UTF8을 사용한다. 시각은 절대 시각으로 보관하고 REST 응답은 UTC ISO 8601, 화면과 유효기간은 Asia/Seoul을 적용한다. 테이블·컬럼은 30바이트 이내다. PK·UK·IDX·FK 접두사를 적용했고 같은 테이블을 두 번 참조하는 FK에는 역할을 덧붙였다.

### 기존 SQL과 물리 저장소

| 호환 뷰 | 물리 테이블 | 변경된 컬럼 |
|---|---|---|
| tbed_word_request | TBED_REQUEST | apply_type → APPLY_TYPE_CD, applicant → APLCNT_ID, processor → PRCSR_ID, reject_reason → RJCT_RSN, detail → DTL_CN |
| tbst_word_audit | TBEX_AUDIT | actor → ACTR_ID, note → NOTE_CN, snapshot → SNAPSHOT_CN |
| tbst_division | TBST_DIVISION | code → STD_DIV_CD, label → STD_DIV_NM |
| tbst_person | TBST_PERSON | login → USER_ID, dept → DEPT_NM, hash_value → PSWD_HASH_VAL |
| tbst_template | TBST_TEMPLATE | name → TMPL_NM, stages → STEP_CN, majority → MAJORITY_YN |
| tbst_route | TBST_ROUTE | div → STD_DIV_CD, kind → TARGET_CD, template → TMPL_NM, stages → STEP_CN, majority → MAJORITY_YN |
| tbst_review | TBST_REVIEW | step_no → STEP_SEQ, original_user → ORIG_USER_ID, majority → MAJORITY_YN, final_step → FINAL_STEP_YN, decision → DECISION_CD, decided_at → DECISION_DTM |
| tbst_notice | TBST_NOTICE | id → NOTICE_ID, recipient → RCPT_ID, message → MSG_CN, created_at → CREAT_DTM, read_at → READ_DTM |
| tbts_code_source | TBTS_CODE_SOURCE | id → SRC_ID, table_nm → TB_NM |
| tbts_term_usage | TBTS_TERM_USAGE | table_nm → TB_NM, column_nm → COL_NM |
| tbst_meta_source | TBTS_DATABASE | id → DB_ID, label → DB_NM, vendor → DB_KND_CD, host → HOST_NM, port → PORT_NO, database_nm → DB_CONN_NM, account → ACNT_ID, secret → ENC_PSWD, revision → REV_SEQ, workspace → WORK_CN, updated_at → LAST_SAVE_DTM, updated_by → LAST_SAVE_ID |
| tbed_meta_job | TBEX0000 | id → JOB_ID, source_id → DB_ID, actor → EXEC_USER_ID, started_at → START_DTM, progress → PRGRS_RT, message → JOB_DESC, result → RSLT_CN |

### 핵심 테이블

| 대상 | 물리명 |
|---|---|
| 단어와 금칙어·이음동의어 | TBED7300, TBED6300 |
| 도메인 그룹·도메인·변경이력 | TBED7100, TBED7200, TBED0010 |
| 코드 규칙·유효값 | TBED1000, TBED1010 |
| 용어와 구성 단어 순서 | TBED7400, TBED7410 |
| 수집 작업 및 대상 | TBEX0000, TBEX0010 |

## API 계약 점검

기본 주소는 `/api/v1`이다. 목록은 0부터 시작하며 기본 20건, 최대 100건이다. 명세의 개별 필드와 기존 화면의 detail 구조를 함께 지원한다. 오류 응답에는 success, errorCode, message가 포함된다.

| 본문 ID | 확인한 동작 |
|---|---|
| W-001~004 | 목록·상세 및 동의어, 중복 대상 제외, 신규·수정·삭제. W4001, W4002, W0001, W0002, VAL0001, VAL0002를 구분한다. 중복확인 단계를 화면에서 강제하고 명시적으로 duplicateChecked=false인 신청을 거절한다. 명세에 플래그가 없는 기존 요청도 서버가 중복을 재검사한다. |
| D-001~003 | 그룹 필터, 속성별 신청, 분류어와 자동등록, 길이·소수점 미리보기. D0001~D0003을 구분한다. |
| T-001~003 | 사전 분할, wordOrd 순서, 분류어와 도메인 연결, T0001~T0005를 구분한다. |
| C-001~002 | 구분·유형 필터, HIERARCHY와 INTEGRATED 변환, 유효값의 ID·순서·부모값·기간. 기본 조건은 시작일 ≤ 오늘 < 종료일이다. 잘못된 코드 ID는 C0001이다. |
| A-001~004 | 본인 신청, 담당 순서, 반려 사유, 처리 결과, 중복 처리, 변경영향. A0001~A0003 및 AUTH0001·AUTH0002를 구분한다. |
| A-005-A/B | 단어·도메인·용어 양식, 표준구분과 행별 오류, IF1001~IF1003. 파일은 10MB까지이며 화면에서 행별 구분을 선택하면 stdDivCd를 빈 값으로 전송한다. |
| S-001, W-005 | 유형·구분·그룹·검색어와 페이지, 대상별 접근 가능한 이력, 변경 시각 내림차순, 변경 전후 문자열, CMN0001~CMN0003. |

## 재현 및 한계

프로젝트 루트에서 개발 서버를 시작한 뒤 PowerShell로 `./scripts/verify-v13.ps1`을 실행한다. 이 스크립트는 로컬 테스트 전용이다. 일부 테스트는 전용 계정·표준구분을 잠시 생성하고 정리한다. 신규 설치 SQL은 임시 스키마에서 실행 후 롤백한다.

- 기존 12개 테이블의 이관 전후 행 수와 행 전체의 정렬된 내용 해시가 동일했다. 기존 신청 17건을 유지했다. 신규 설치와 데모 설치를 따로 시험했다.
- 로컬 단일 세션에서 1만 건의 임시 신청 삽입과 마지막 페이지 조회를 시험했다. 정련은 합성 1만 행과 코멘트·타입·동률·제외 조건을 검증했다. 한글과 이모지를 포함한 1만 행의 JSON 왕복도 확인했다. 운영 동시 사용자 성능이나 실제 업무 사전 정확도의 근거로 사용할 수 없다.
- 공공표준은 모의 응답으로 단어·도메인·용어 필드, URL 인코딩, 페이지, 캐시, 타임아웃, 오류를 확인했다. 서비스키가 없어 실제 제공기관 데이터는 확인하지 않았다.
- PostgreSQL 18에서 JDBC 수집과 암호화된 접속정보 복원을 확인했다. 프로젝트에는 PostgreSQL 드라이버만 구성되어 있다. 별도 MariaDB 서비스의 데이터나 자격증명은 사용하지 않았다. 다른 DBMS, 운영 TLS와 실제 배포망, 운영 데이터에 대한 인수 검사는 별도로 필요하다.
