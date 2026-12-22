import assert from "node:assert/strict";
import { randomInt } from "node:crypto";
import pg from "pg";
import { readFileSync } from "node:fs";
const url = "http://127.0.0.1:18180/api/v1/";
const headers = async (role) => {
  const res = await fetch(url + "local/session", {
    method: "POST",
    headers: { "X-MDM-Local": role },
  });
  return {
    Authorization: "Bearer " + (await res.json()).data,
    "Content-Type": "application/json",
  };
};
const writer = await headers("writer"),
  reviewer = await headers("reviewer");
async function send(path, body, headers = writer, status = 200) {
  const res = await fetch(url + path, {
    headers,
    method: body ? "POST" : "GET",
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  assert.equal(res.status, status, path + " " + text.slice(0, 200));
  const payload = JSON.parse(text);
  assert.equal(payload.success, status === 200);
  return status === 200 ? payload.data : payload.errorCode;
}
const admin = await headers("admin");
const code = "Q" + randomInt(1000000, 9999999);
const db = new pg.Client({
  user: "mdm",
  database: "mdm",
  host: "127.0.0.1",
  port: 15438,
  password: readFileSync(".local/pg-app", "utf8"),
});

const rootPath = url + "bulk-apply/";
async function upload(blob, filename = "test.xlsx") {
  const body = new FormData();
  body.append("file", blob, filename);
  body.append("targetTypeCd", "WORD");
  body.append("stdDivCd", code);
  const res = await fetch(rootPath + "upload", {
    method: "POST",
    headers: { Authorization: writer.Authorization },
    body,
  });
  const payload = await res.json();
  if (!res.ok) {
    assert.equal(res.status, 400);
    return payload.errorCode;
  }
  return payload.data;
}
async function excel(rows) {
  const res = await fetch(url + "export/table", {
    method: "POST",
    headers: writer,
    body: JSON.stringify({
      headers: [
        "표준구분",
        "단어명",
        "영문명",
        "영문약어명",
        "분류어여부",
        "설명",
      ],
      rows,
    }),
  });
  assert.ok(res.ok);
  return res.blob();
}
await db.connect();
try {
  for (const type of ["WORD", "DOMAIN", "TERM"]) {
    const res = await fetch(rootPath + "template?targetTypeCd=" + type, {
      headers: writer,
    });
    assert.ok(res.ok);
    assert.ok(
      res.headers
        .get("content-disposition")
        .includes("template_" + type + ".xlsx"),
    );
    if (type === "DOMAIN")
      assert.equal(await upload(await res.blob()), "IF1003");
  }
  assert.equal(await upload(new Blob(["bad"]), "bad.txt"), "IF1001");
  assert.equal(await upload(new Blob([new Uint8Array(10485761)])), "IF1002");
  assert.equal(
    (await db.query("select 1 from tbst_division where code=$1", [code]))
      .rowCount,
    0,
  );
  await send("settings/division", { code, label: code }, admin);
  try {
    const good = ["", "검증", "Verification", "VRF", "N", "일괄신청 검증"];
    const result = await upload(
      await excel([
        good,
        ["INST", ...good.slice(1)],
        ["", "", "Invalid", "IV", "N", "누락"],
      ]),
    );
    assert.equal(result.successCount, 1);
    assert.equal(result.failCount, 2);
    assert.deepEqual(
      result.errors.map((e) => e.rowNo),
      [3, 4],
    );
    assert.equal(result.errors[1].fieldNm, "단어명");
    assert.equal(
      (await send("approval/requests?stdDivCd=" + code)).content[0].statusCd,
      "TEMP",
    );
    console.log(
      "PASS Excel templates, division, row errors, IF1001/2/3, 10MB limit",
    );
  } finally {
    await db.query("BEGIN");
    for (const sql of [
      "DELETE FROM tbst_word_audit WHERE req_id IN (SELECT req_id FROM tbed_word_request WHERE std_div_cd=$1)",
      "DELETE FROM tbed_word_request WHERE std_div_cd=$1",
      "DELETE FROM tbst_division WHERE code=$1",
    ])
      await db.query(sql, [code]);
    await db.query("COMMIT");
  }
} finally {
  await db.end();
}
