CREATE TABLE "TBST_CUSTOM_FIELD" (
  "SCOPE_CD" varchar(96) CONSTRAINT "PK_TBST_CUSTOM_FIELD" PRIMARY KEY,
  "REV_NO" bigint NOT NULL,
  "FIELD_LIST" jsonb NOT NULL CHECK (jsonb_typeof("FIELD_LIST")='array'),
  "REGR_ID" varchar(64) NOT NULL,
  "REG_DTM" timestamptz NOT NULL DEFAULT now(),
  "UPDR_ID" varchar(64),
  "UPD_DTM" timestamptz
);
