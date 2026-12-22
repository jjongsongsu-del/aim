import { defaults, engine } from "../src/refine.ts";
import assert from "node:assert/strict";
const e = engine({ ...defaults, exclude: "TMP_*\n*_BACKUP" });
const row = (
  table,
  col,
  comment = "",
  type = "VARCHAR",
  length = 12,
  scale = 0,
) => ["PUBLIC", table, "", col, comment, type, String(length), String(scale)];
const samples = [
  row("ORDER", "STATUS_CD"),
  row("SALE", "status_cd", "처리 상태 코드", "VARCHAR2"),
  row("ORDER_V", "STATUS_CD", "진행코드", "CHAR"),
  row("CUSTOMER", "CUST_NO"),
  row("OTHER", "ACTION", "처리를 한다"),
  row("MISS", "UNMAPPED"),
  row("PAY", "AMT", "", "NUMBER", 13, 2),
];
const rows = e.refine(samples);
assert.deepEqual(
  rows.map((r) => r[8]),
  [
    "처리상태코드",
    "처리상태코드",
    "처리상태코드",
    "고객번호",
    "처리",
    "",
    "금액",
  ],
);
assert.deepEqual(rows.map(e.status), [
  "정상",
  "정상",
  "표준위배",
  "정상",
  "정상",
  "미정련",
  "정상",
]);
assert.ok(
  e.excluded(row("tmp_db", "FOO")) &&
    e.excluded(row("B_BACKUP", "FOO")) &&
    !e.excluded(row("TMP", "FOO")),
);
const tie = [row("A", "X", "고객"), row("B", "X", "번호")];
assert.equal(e.refine(tie)[0][8], e.refine(tie.reverse())[0][8]);
const seeds = e.generate(rows);
assert.equal(
  seeds.rows.filter((v) => v.kind === "TERM" && v.name === "처리상태코드")
    .length,
  1,
);
assert.ok(seeds.issues.some((x) => x.includes("UNMAPPED")));
assert.equal(
  seeds.rows.find((v) => v.name === "처리상태코드").abbr,
  "PROC_STS_CD",
);
const large = Array.from({ length: 10000 }, (_, i) => row("T" + i, "CUST_NO"));
const start = performance.now(),
  result = e.refine(large);
assert.equal(result.filter((r) => e.status(r) === "정상").length, 10000);
console.log(
  "PASS comment, grouping, violation, missing value, tie, exclusion, seed, 10k synthetic rows (ms)",
  Math.round(performance.now() - start),
);
