import assert from "node:assert/strict";
import { setTimeout as delay } from "node:timers/promises";
export async function testDatabases(
  send,
  admin,
  writer,
  url,
  db,
  schema,
  password,
) {
  const call = (path, body) => send("databases" + path, body, admin);
  const system = await call("/system", { name: "데이터 검증" });
  await call("/environment", { code: "QA", label: "품질계", enabled: true });
  const a = schema + "_a",
    b = schema + "_b";
  assert.match(schema, /^delivery_test_[0-9a-f]{16}$/);
  try {
    await db.query(`create schema ${a}; create schema ${b};
   create table ${a}.customer(id int primary key, name varchar(30));
   create index by_name on ${a}.customer(name);
   create view ${b}.names as select id from ${a}.customer;
   create sequence ${b}.counter;`);
    const input = {
      system,
      revision: 0,
      environment: "QA",
      label: "수집 대상",
      family: "RDBMS",
      vendor: "PostgreSQL",
      description: "검증",
      database: "mdm",
      host: "127.0.0.1",
      port: 15438,
      account: "mdm",
      password,
      schemas: [a, b],
    };
    await send("databases/test", input, writer, 403);
    const probe = await call("/test", input);
    assert.ok(probe.schemas.includes(a) && probe.schemas.includes(b));
    const id = await call("/save", input);
    await call("/save", { ...input, label: "두번째 DB", schemas: [a] });
    const list = async () => (await call("?manage=true")).databases;
    assert.equal((await list()).length, 2);
    assert.ok(
      (await list()).every((d) => !("secret" in d) && !("password" in d)),
    );
    const current = async () => (await list()).find((d) => d.id === id);
    const rev = async () => ({ revision: (await current()).revision });
    const path = "/" + id + "/";
    const collect = async () => call(path + "collect", await rev());
    const objects = async (scope) => call(path + "objects?scope=" + scope);
    const user = async () => send("databases" + path + "objects?scope=M");
    assert.ok((await collect()) >= 8);
    assert.equal((await user()).rows.length, 0);
    await send("databases" + path + "objects?scope=C", null, writer, 403);
    await send("databases" + path + "apply", await rev(), writer, 403);
    await send("databases" + path + "apply", { revision: 0 }, admin, 409);
    await call(path + "apply", await rev());
    const result = await user();
    for (const type of [
      "TABLE",
      "COLUMN",
      "VIEW",
      "SEQUENCE",
      "INDEX",
      "CONSTRAINT",
    ])
      assert.ok(
        result.rows.some((r) => r.kind === type),
        type,
      );
    assert.equal(await collect(), 0);
    await db.query(`alter table ${a}.customer alter column name type varchar(90);
    alter table ${a}.customer add column country text; drop sequence ${b}.counter`);
    await collect();
    const changes = await objects("C");
    for (const t of ["NEW", "UPDATE", "DELETE"])
      assert.ok(
        changes.rows.some((r) => r.change === t),
        t,
      );
    assert.ok(!(await user()).rows.some((r) => r.name === "country"));
    console.log(
      "PASS DB manual capture, object kinds, diffs, permissions and publication",
    );
    const schedule = async (auto) =>
      call(path + "schedule", {
        ...(await rev()),
        cron: "0 */5 * * * *",
        auto,
      });
    const tick = async () => {
      const before = (await current()).revision;
      await db.query(
        "update mdm_database set next_run=now()-interval '1 minute' where id=$1",
        [id],
      );
      for (let i = 0; i < 45; i++) {
        await delay(600);
        const item = await current();
        assert.equal(item.last_error, null);
        if (item.revision > before) return;
      }
      throw Error("Schedule did not run");
    };
    await schedule(false);
    await tick();
    assert.ok(!(await user()).rows.some((r) => r.name === "country"));
    await schedule(true);
    await tick();
    assert.ok((await user()).rows.some((r) => r.name === "country"));
    assert.equal((await call("/dashboard"))[0].removed, 1);
    const history = await objects("H");
    assert.ok(history.rows.every((r) => r.change !== "SAME"));
    assert.ok(history.rows.some((r) => r.action === "AUTO"));
    if (process.argv.includes("--db-ui"))
      await (await import("./db-ui.mjs")).testUI(url, a, password);
    const day = new Date(Date.now() + 9 * 3600000).toISOString().slice(0, 10);
    await call(path + "reset", { from: day, to: day, action: "AUTO" });
    assert.equal((await call("/dashboard")).length, 0);
    assert.ok((await objects("H")).rows.length);
    await call(path + "reset", { from: day, to: day, action: "" });
    assert.equal((await objects("H")).rows.length, 0);
    assert.ok((await user()).rows.length);
    const published = (await user()).rows;
    const prior = await current();
    await call("/save", {
      ...input,
      id,
      revision: prior.revision,
      password: "",
      description: "설명만 변경",
    });
    assert.equal((await current()).cron, prior.cron);
    assert.equal((await current()).collected_at, prior.collected_at);
    await db.query(`alter schema ${b} rename to ${b}_hidden`);
    try {
      await send("databases" + path + "collect", await rev(), admin, 400);
      assert.deepEqual((await user()).rows, published);
      assert.equal((await current()).collected_at, prior.collected_at);
    } finally {
      await db.query(`alter schema ${b}_hidden rename to ${b}`);
    }
    console.log(
      "PASS DB unchanged target retains schedule and failed scan preserves snapshots",
    );
    console.log(
      "PASS DB scheduled collection, automatic publishing, dashboard and date-scoped reset",
    );
  } finally {
    await db.query(
      `drop schema if exists ${b} cascade; drop schema if exists ${a} cascade`,
    );
  }
}
