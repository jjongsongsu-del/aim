INSERT INTO mdm_permission VALUES ('STANDARD_CORRECT','표준 직권정정','STANDARD',true);
INSERT INTO mdm_role_grant
 SELECT code,'STANDARD_CORRECT','ALL','*' FROM mdm_role WHERE code='da';

CREATE TABLE mdm_review_correction(
    req_id uuid PRIMARY KEY REFERENCES "TBED_REQUEST"("REQ_ID"),
    actor text NOT NULL, step_no integer NOT NULL,
    reason text NOT NULL CHECK(length(trim(reason)) BETWEEN 1 AND 500),
    corrected_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    before_data jsonb NOT NULL, after_data jsonb NOT NULL,
    CHECK(before_data<>after_data)
);
