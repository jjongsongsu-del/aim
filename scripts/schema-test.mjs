import assert from "node:assert/strict";
import pg from "pg";
import { readFileSync } from "node:fs";
const c = new pg.Client({
  host: "127.0.0.1",
  port: 15438,
  user: "mdm",
  database: "mdm",
  password: readFileSync(".local/pg-app", "utf8"),
});
await c.connect();
const q = async (sql) => (await c.query(sql)).rows;
try {
  await q("begin");
  await q("set local statement_timeout='45s'");
  const tables = await q(
    "select table_name from information_schema.tables where table_schema='public' and table_type='BASE TABLE' and table_name not like 'flyway%'",
  );
  for (const { table_name: t } of tables) {
    assert.match(t, /^(TBTS|TBED|TBST|TBEX|TBPA|TBEA)(_[A-Z_]+|[0-9]{4})$/);
    assert.ok(t.length <= 30);
    const cols = await q(
      "select column_name n,data_type typ,is_nullable nullable from information_schema.columns where table_schema='public' and table_name='" +
        t +
        "'",
    );
    for (const name of ["REGR_ID", "REG_DTM", "UPDR_ID", "UPD_DTM"]) {
      const col = cols.find((v) => v.n === name);
      assert.ok(col, t + "." + name);
      assert.equal(col.nullable, name.startsWith("UP") ? "YES" : "NO");
    }
    for (const { n, typ } of cols) {
      assert.match(n, /^[A-Z][A-Z0-9_]{0,29}$/);
      if (typ === "boolean") assert.match(n, /_YN$/);
      if (typ.startsWith("timestamp")) assert.match(n, /_DTM$/);
    }
    const pk = await q(
      "select a.attname n from pg_constraint k join pg_class t on t.oid=k.conrelid join pg_attribute a on a.attrelid=t.oid and a.attnum=any(k.conkey) where t.relnamespace='public'::regnamespace and t.relname='" +
        t +
        "' and k.contype='p' and k.conname='PK_" +
        t +
        "'",
    );
    assert.equal(pk.length, 1, t);
    assert.match(pk[0].n, /_ID$/);
  }
  for (const { indexname: i, tablename: t } of await q(
    "select * from pg_indexes where schemaname='public' and tablename like 'TB%'",
  ))
    assert.ok(
      i === "PK_" + t ||
        i.startsWith("UK_" + t + "_") ||
        i.startsWith("IDX_" + t + "_"),
      i,
    );
  for (const { n, t, p } of await q(
    "select k.conname n,t.relname t,p.relname p from pg_constraint k join pg_class t on t.oid=k.conrelid join pg_class p on p.oid=k.confrelid where t.relnamespace='public'::regnamespace and k.contype='f' and t.relname like 'TB%'",
  ))
    assert.ok(n.startsWith("FK_" + t + "_" + p), n);
  console.log("PASS physical DB rules", tables.length, "tables");
  const before = await q("select count(*) n from tbed_word_request");
  const started = performance.now();
  await q(`insert into tbed_word_request(req_id,word_id,std_div_cd,apply_type,status_cd,word_nm,eng_nm,eng_abbr_nm,class_yn,word_desc,applicant,target_cd)
select gen_random_uuid(),gen_random_uuid(),'INST','NEW','TEMP','부하검증'||i,'Example','XX','N','테스트','writer','WORD' from generate_series(1,10000)i`);
  const inserted = performance.now();
  assert.equal(
    (
      await q(
        "select * from tbed_word_request where applicant='writer' and word_nm like '부하검증%' order by apply_dtm desc,req_id limit 20 offset 9980",
      )
    ).length,
    20,
  );
  console.log(
    "PASS 10000 draft inserts (ms)",
    Math.round(inserted - started),
    "last page (ms)",
    Math.round(performance.now() - inserted),
  );
  {
    const { randomUUID } = await import("node:crypto");
    const id = randomUUID();
    const payload = {
      rows: Array.from({ length: 10000 }, (_, i) => [
        "테스트🧩",
        "TABLE_" + i,
        "고객 정보",
        "COL_" + i,
        "번호",
        "VARCHAR",
        "10",
        "0",
      ]),
    };
    const started = performance.now();
    await c.query(
      "insert into tbst_meta_source(id,label,vendor,workspace,updated_by) values($1,$2,'Excel',$3,'test')",
      [id, id, JSON.stringify(payload)],
    );
    const x = (
      await c.query(
        "select mdm_load_json(workspace,id,null,null) data from tbst_meta_source where id=$1",
        [id],
      )
    ).rows[0];
    const assert = (await import("node:assert/strict")).default;
    assert.deepEqual(x.data, payload);
    console.log(
      "PASS large Unicode payload roundtrip (ms)",
      Math.round(performance.now() - started),
    );
    await c.query("update tbst_meta_source set workspace='{}' where id=$1", [
      id,
    ]);
    assert.equal(
      (await c.query('select * from "TBST_JSON_PART" where "DB_ID"=$1', [id]))
        .rowCount,
      0,
    );
  }
  await q("rollback");
  assert.deepEqual(await q("select count(*) n from tbed_word_request"), before);
} finally {
  await c.end();
}
