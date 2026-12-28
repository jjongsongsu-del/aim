import assert from "node:assert/strict";
import { randomInt } from "node:crypto";
import { chromium } from "playwright-core";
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
  return text ? JSON.parse(text).data : null;
}

const code = "Q" + randomInt(1000000, 9999999),
  admin = await headers("admin");
const db = new pg.Client({
  user: "mdm",
  database: "mdm",
  host: "127.0.0.1",
  port: 15438,
  password: readFileSync(".local/pg-app", "utf8"),
});
const b = await chromium.launch({ channel: "chrome" }),
  p = await b.newPage({ viewport: { width: 1440, height: 900 } });
p.on("dialog", (d) => d.accept());
p.on("pageerror", (e) => console.log(e.message));
p.setDefaultTimeout(9000);
const dialog = p.locator(".metaDialog"),
  click = (name) => p.getByRole("button", { name, exact: true }).click();
await db.connect();
assert.equal(
  (await db.query("SELECT 1 FROM tbst_division WHERE code=$1", [code]))
    .rowCount,
  0,
);
await send("settings/division", { code, label: code }, admin);
let id;
try {
  id = await send(
    "meta/source/save",
    { label: code, vendor: "Excel", port: 5432 },
    admin,
  );
  const res = await fetch(url + "export/table", {
    method: "POST",
    headers: writer,
    body: JSON.stringify({
      headers: [
        "스키마",
        "테이블명",
        "테이블 코멘트",
        "컬럼명",
        "컬럼 코멘트",
        "데이터타입",
        "길이",
        "소수점",
      ],
      rows: ["VARCHAR", "VARCHAR2", "CHAR"].map((v, i) => [
        "test",
        "T" + i,
        "",
        "STATUS_CD",
        "처리상태코드",
        v,
        "2",
        "0",
      ]),
    }),
  });
  assert.ok(res.ok);
  await p.goto(process.env.MDM_URL || "http://127.0.0.1:15173");
  await click("표준사전관리");
  await chooseMenu(p,"표준 자동생성");
  await click("기존 정련 작업");
  await dialog.locator(".bar select").selectOption(id);
  await dialog.locator("input[type=file]").setInputFiles({
    name: "test.xlsx",
    mimeType:
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    buffer: Buffer.from(await res.arrayBuffer()),
  });
  await click("정상·경고 비교");
  await click("검색 결과 선택");
  await click("선택 반영");
  await dialog.getByText(/저장했습니다/).waitFor();
  await click("용어정련");
  await click("정련 실행");
  assert.equal(await dialog.locator(".violation").count(), 1);
  await click("결과 저장");
  await dialog.getByText(/저장했습니다/).waitFor();
  await click("표준사전 생성");
  await dialog.locator(".actions select").selectOption(code);
  await click("신청서 생성");
  await dialog.getByText(/임시저장 5건/).waitFor();
  await click("신청서 생성");
  await dialog.getByText(/중복 제외 5건/).waitFor();
  await send("meta/" + id, { revision: 0, workspace: {} }, writer, 409);
  assert.equal(
    (
      await db.query(
        "SELECT * FROM tbed_word_request WHERE std_div_cd=$1 AND status_cd='TEMP'",
        [code],
      )
    ).rowCount,
    5,
  );
  const { content } = await send("approval/requests?stdDivCd=" + code);
  assert.equal(content.length, 5);
  for (const kind of ["WORD", "DOMAIN", "TERM"])
    for (const row of content.filter((r) => r.targetTypeCd === kind)) {
      const resource = { WORD: "words", DOMAIN: "domains", TERM: "terms" }[
        kind
      ];
      await send("standard/" + resource + "/apply", {
        ...row,
        statusCd: "APPLIED",
      });
      await send(
        "approval/requests/" + row.reqId + "/process",
        { action: "APPROVE" },
        reviewer,
      );
      if (kind === "TERM")
        assert.equal(
          (await send("standard/terms/" + row.wordId + "/impact")).usages
            .length,
          3,
        );
    }
  console.log(
    "PASS Excel upload, comparison, frequency, violation, draft generation, duplicate, stale revision",
  );
} catch (e) {
  console.log(
    (await dialog.textContent({ timeout: 1500 }).catch(() => "")).slice(0, 450),
  );
  throw e;
} finally {
  await b.close();
  if (id) {
    const { revision } = await send("meta/" + id);
    await send("meta/" + id + "/delete", { revision }, admin);
  }
  await db.query("BEGIN");
  for (const q of [
    "DELETE FROM tbst_word_audit WHERE req_id IN (SELECT req_id FROM tbed_word_request WHERE std_div_cd=$1 AND applicant='writer')",
    "DELETE FROM tbed_word_request WHERE std_div_cd=$1 AND applicant='writer'",
    "DELETE FROM tbst_division WHERE code=$1",
  ])
    await db.query(q, [code]);
  await db.query("COMMIT");
  await db.end();
}
import {chooseMenu} from "./nav-test-utils.mjs";
