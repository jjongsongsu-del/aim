-- Keep the original application role for workflow assignments and approvals.
ALTER TABLE "TBST_PERSON" ADD COLUMN "ADMIN_YN" boolean NOT NULL DEFAULT false;

CREATE VIEW mdm_user_access AS
SELECT "USER_ID" AS login,
       ("ROLE_CD" = 'admin' OR "ADMIN_YN") AS can_admin,
       "PSWD_HASH_VAL" IS NOT NULL AS enabled
FROM "TBST_PERSON";
