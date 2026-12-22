ALTER TABLE mdm_database ADD COLUMN retired_at timestamptz, ADD COLUMN retired_by varchar(64);

CREATE TABLE mdm_role (
 code varchar(64) PRIMARY KEY, name varchar(80) UNIQUE NOT NULL, builtin boolean NOT NULL DEFAULT false
);
CREATE TABLE mdm_permission (
 code varchar(40) PRIMARY KEY, name varchar(80) UNIQUE NOT NULL, area varchar(20) NOT NULL, available boolean NOT NULL DEFAULT true
);
INSERT INTO mdm_permission VALUES
 ('STANDARD_REQUEST','표준신청','STANDARD',true),('STANDARD_REVIEW','표준합의','STANDARD',true),
 ('STANDARD_APPROVE','표준승인','STANDARD',true),('SCHEMA_COLLECT','스키마수집','DATABASE',true),
 ('MODEL_REQUEST','모델신청','MODEL',false),('MODEL_APPROVE','모델승인','MODEL',false),
 ('DDL_PUBLISH','DDL발행','DATABASE',false),('ADMIN','관리자','ALL',true);
CREATE TABLE mdm_role_grant (
 role_id varchar(64) REFERENCES mdm_role, permission varchar(40) REFERENCES mdm_permission,
 scope varchar(16) NOT NULL, target varchar(64) NOT NULL, PRIMARY KEY(role_id,permission,scope,target),
 CHECK ((permission='ADMIN')=(role_id='admin')), CHECK(permission<>'ADMIN' OR (scope='ALL' AND target='*'))
);
CREATE TABLE mdm_assignment (
 login varchar(64) REFERENCES "TBST_PERSON"("USER_ID") ON DELETE CASCADE,
 role_id varchar(64) REFERENCES mdm_role, scope varchar(16) NOT NULL, target varchar(64) NOT NULL,
 PRIMARY KEY(login,role_id,scope,target), CHECK(role_id<>'admin' OR (scope='ALL' AND target='*'))
);
CREATE INDEX mdm_assignment_role ON mdm_assignment(role_id);
CREATE TABLE mdm_access_change (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, changed_at timestamptz DEFAULT now(),
 actor varchar(64) NOT NULL, subject text NOT NULL, before_data jsonb NOT NULL, after_data jsonb NOT NULL
);
INSERT INTO mdm_role VALUES
 ('admin','관리자',true),('writer','일반사용자',true),('inspector','검토자',true),('reviewer','표준승인자',true),
 ('modeler','모델러',false),('da','DA',false),('publisher','배포담당자',false);
INSERT INTO mdm_role_grant VALUES
 ('admin','ADMIN','ALL','*'),('writer','STANDARD_REQUEST','ALL','*'),('inspector','STANDARD_REVIEW','ALL','*'),
 ('reviewer','STANDARD_APPROVE','ALL','*'),('modeler','STANDARD_REQUEST','ALL','*'),('modeler','MODEL_REQUEST','ALL','*'),
 ('da','STANDARD_REQUEST','ALL','*'),('da','STANDARD_APPROVE','ALL','*'),('da','SCHEMA_COLLECT','ALL','*'),
 ('da','MODEL_REQUEST','ALL','*'),('da','MODEL_APPROVE','ALL','*'),('publisher','DDL_PUBLISH','ALL','*');
INSERT INTO mdm_assignment SELECT login,role_cd,'ALL','*' FROM tbst_person;
INSERT INTO mdm_assignment SELECT login,'admin','ALL','*' FROM mdm_user_access WHERE can_admin ON CONFLICT DO NOTHING;
CREATE FUNCTION mdm_initial_role() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 INSERT INTO mdm_assignment VALUES(NEW."USER_ID",NEW."ROLE_CD",'ALL','*');
 RETURN NEW;
END $$;
CREATE TRIGGER mdm_initial_role AFTER INSERT ON "TBST_PERSON" FOR EACH ROW EXECUTE FUNCTION mdm_initial_role();

CREATE OR REPLACE VIEW mdm_user_access AS
SELECT p.login,EXISTS(SELECT 1 FROM mdm_assignment WHERE login=p.login AND role_id='admin') AS can_admin,
 p.hash_value IS NOT NULL AS enabled FROM tbst_person p;

CREATE FUNCTION mdm_matches(kind text,target text,div text,sys text,db text,env text) RETURNS boolean
LANGUAGE sql IMMUTABLE AS $$
 SELECT CASE kind WHEN 'ALL' THEN true WHEN 'DIV' THEN target=div WHEN 'SYSTEM' THEN target=sys
 WHEN 'DB' THEN target=db WHEN 'ENV' THEN target=env ELSE false END
$$;
CREATE VIEW mdm_effective AS
SELECT a.login,a.role_id,g.permission,a.scope assignment_scope,a.target assignment_target,g.scope,g.target
 FROM mdm_assignment a JOIN mdm_role_grant g USING(role_id) JOIN mdm_permission p ON g.permission=p.code WHERE p.available;
CREATE FUNCTION mdm_allowed(person text,action text,div text DEFAULT '',sys text DEFAULT '',db text DEFAULT '',env text DEFAULT '') RETURNS boolean
LANGUAGE sql STABLE AS $$
 SELECT EXISTS(SELECT 1 FROM mdm_effective e WHERE e.login=person
 AND (e.permission IN ('ADMIN',action) OR (action='STANDARD_REVIEW' AND e.permission='STANDARD_APPROVE'))
 AND mdm_matches(e.assignment_scope,e.assignment_target,div,sys,db,env)
 AND mdm_matches(e.scope,e.target,div,sys,db,env))
$$;
-- Keep the original ordering of pending steps. An ineligible voter cannot unlock the next step.
ALTER VIEW tbst_turn RENAME TO mdm_ordered_turn;
CREATE VIEW tbst_turn AS SELECT t.* FROM mdm_ordered_turn t JOIN tbed_word_request w USING(req_id)
 WHERE t.owner_id<>w.applicant AND mdm_allowed(t.owner_id,CASE WHEN t.final_step THEN 'STANDARD_APPROVE' ELSE 'STANDARD_REVIEW' END,w.std_div_cd);
