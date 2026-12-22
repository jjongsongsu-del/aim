import pg from "pg";
import { createReadStream, readFileSync } from "node:fs";
import { createInterface } from "node:readline";
const db = new pg.Client({
  host: "127.0.0.1",
  port: 15438,
  user: "mdm",
  database: "mdm",
  password: readFileSync(".local/pg-app", "utf8").trim(),
});
await db.connect();
try {
  for (const source of ["krdict", "stdict", "opendict"]) {
    await db.query("begin");
    const {
      rows: [book],
    } = await db.query(
      "select id,entries from mdm_ref_book where source=$1 for update",
      [source],
    );
    if (
      book.entries ||
      (
        await db.query("select 1 from mdm_ref_entry where book=$1 limit 1", [
          book.id,
        ])
      ).rowCount
    ) {
      console.log(source, "already populated, skipped");
      await db.query("rollback");
      continue;
    }
    let count = 0,
      batch = [];
    async function flush() {
      if (!batch.length) return;
      const result = await db.query(
        `insert into mdm_ref_entry(book,kind,original,sense,name,english,description,pos)
        select $1,'ALL',r->>0,(r->>1)::int,btrim(r->>2),btrim(r->>3),btrim(r->>4),btrim(r->>5)
        from jsonb_array_elements($2::jsonb) r`,
        [book.id, "[" + batch.join(",") + "]"],
      );
      count += result.rowCount;
      batch = [];
    }
    const seen = new Set();
    for await (const line of createInterface({
      input: createReadStream(".local/" + source + ".jsonl"),
      crlfDelay: Infinity,
    })) {
      if (source === "opendict") {
        const key = JSON.parse(line)[0];
        if (seen.has(key)) continue;
        seen.add(key);
      }
      batch.push(line);
      if (batch.length === 5000) await flush();
    }
    await flush();
    if (!count) throw Error("Empty dictionary");
    await db.query("update mdm_ref_book set entries=$1 where id=$2", [
      count,
      book.id,
    ]);
    await db.query("commit");
    console.log(source, count);
  }
  await db.query("analyze mdm_ref_entry");
} finally {
  await db.end();
}
