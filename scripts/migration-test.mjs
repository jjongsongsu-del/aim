import pg from "pg";
import { randomBytes } from "node:crypto";
import { readFileSync, readdirSync } from "node:fs";
import assert from "node:assert/strict";
const c = new pg.Client({
  host: "127.0.0.1",
  port: 15438,
  user: "mdm",
  database: "mdm",
  password: readFileSync(".local/pg-app", "utf8"),
});
const root = "backend/src/main/resources/db/";
await c.connect();
try {
  for (const mode of ["migration", "demo"]) {
    await c.query("BEGIN");
    const schema = "check_" + randomBytes(8).toString("hex");
    await c.query("CREATE SCHEMA " + schema);
    await c.query("SET LOCAL search_path TO " + schema);
    const files = ["migration", ...(mode === "demo" ? ["demo"] : [])]
      .flatMap((dir) =>
        readdirSync(root + dir)
          .filter((x) => x.endsWith(".sql"))
          .map((x) => ({
            dir,
            name: x,
            version: Number(x.split("__")[0].slice(1).replace("_", ".")),
          })),
      )
      .sort((a, b) => a.version - b.version);
    for (const file of files)
      await c.query(readFileSync(root + file.dir + "/" + file.name, "utf8"));
    const result = await c.query(
      "select count(*)::int n from tbed_word_request",
    );
    assert.equal(result.rows[0].n, mode === "demo" ? 17 : 0);
    for (const [name, kind] of [
      ["TBED7300", "WORD"],
      ["TBED7400", "TERM"],
      ["TBED7200", "DOMAIN"],
    ]) {
      const where =
        kind === "DOMAIN"
          ? "target_cd in ('DOMAIN','CODE')"
          : "target_cd='" + kind + "'";
      const r = await c.query(
        'SELECT (SELECT count(*) FROM "' +
          name +
          '" WHERE "USE_YN")=(SELECT count(*) FROM tbed_word_request WHERE current_yn and ' +
          where +
          ") as same",
      );
      assert.ok(r.rows[0].same);
    }
    await c.query("rollback");
    console.log("PASS isolated SQL installation", mode, files.length);
  }
} finally {
  await c.end();
}
