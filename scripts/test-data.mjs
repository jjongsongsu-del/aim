import pg from "pg";
import { readFileSync } from "node:fs";
export async function removeFixture(id, name) {
  if (!/^검증[0-9]{5}$/.test(name)) throw Error("Expected a test fixture");
  const c = new pg.Client({
    user: "mdm",
    database: "mdm",
    host: "127.0.0.1",
    port: 15438,
    password: readFileSync(".local/pg-app", "utf8"),
  });
  await c.connect();
  try {
    await c.query("BEGIN");
    const keys = await c.query(
      "SELECT req_id FROM tbed_word_request WHERE word_id=$1 AND word_nm=$2 AND eng_nm='Verification' AND NOT current_yn FOR UPDATE",
      [id, name],
    );
    if (keys.rowCount !== 5) throw Error("Unexpected fixture history");
    const ids = keys.rows.map((r) => r.req_id);
    const sheets = await c.query(
      "SELECT DISTINCT sheet_id FROM mdm_sheet_item WHERE req_id=ANY($1::uuid[]) AND sheet_id IS NOT NULL",
      [ids],
    );
    await c.query("DELETE FROM tbst_word_audit WHERE req_id=ANY($1::uuid[])", [
      ids,
    ]);
    await c.query(
      "DELETE FROM tbed_word_request WHERE req_id=ANY($1::uuid[])",
      [ids],
    );
    await c.query(
      "DELETE FROM mdm_sheet s WHERE title=$1 AND id=ANY($2::bigint[]) AND NOT EXISTS(SELECT 1 FROM mdm_sheet_item WHERE sheet_id=s.id)",
      [name, sheets.rows.map((r) => r.sheet_id)],
    );
    await c.query("COMMIT");
  } finally {
    await c.end();
  }
}
