import { chromium } from "playwright-core";
import assert from "node:assert/strict";
import { randomInt } from "node:crypto";
import pg from "pg";
import { readFileSync } from "node:fs";
const testSchema=process.env.MDM_GRAPH_TEST_SCHEMA;
if(testSchema)assert.match(testSchema,/^delivery_test_[0-9a-f]{16}$/);
const url = testSchema?"http://127.0.0.1:18185/api/v1/":"http://127.0.0.1:18180/api/v1/";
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
const root = "standard/words",
  apply = root + "/apply";
const suffix = randomInt(10000, 99999);
const name = "검증" + suffix,
  abbr = "V" + suffix;
const form = {
  wordNm: name,
  engNm: "Verification",
  engAbbrNm: abbr,
  stdDivCd: "INFO",
  wordDesc: "통합 테스트 전용 데이터",
  applyType: "NEW",
  classYn: "N",
  synonymYn: "N",
  statusCd: "APPLIED",
};

const admin = await headers("admin"),
  inspector = await headers("inspector"),
  alternate = await headers("alternate");
const code = "Q" + randomInt(1000000, 9999999);
const db = new pg.Client({
  user: "mdm",
  database: "mdm",
  host: "127.0.0.1",
  port: 15438,
  password: readFileSync(".local/pg-app", "utf8"),
});

await db.connect();
if(testSchema)await db.query("SET search_path TO "+testSchema);
const b = await chromium.launch({ channel: "chrome" });
const p = await b.newPage({ viewport: { width: 1440, height: 900 } });
p.setDefaultTimeout(13000);
p.on("dialog", (d) => d.accept());
const errors = [];
p.on("pageerror", (e) => errors.push(e.message));
const click = (name) => p.getByRole("button", { name, exact: true }).click();
const designer = p.locator("dialog.designer");
const status = designer.locator("[role=status]");
const waitText = async (text) => {
  await status.filter({ hasText: text }).waitFor();
};
const account = async (role) => {
  await p.getByLabel("개발 계정 전환").selectOption(role);
  await p.locator("main[aria-busy=false]").waitFor();
};
try {
  assert.equal(
    (
      await db.query(
        "select 1 from tbst_division where code=$1 union select 1 from mdm_party where nm=$1",
        [code],
      )
    ).rowCount,
    0,
  );
  await send("settings/division", { code, label: code }, admin);
  try {
    await p.goto(process.env.MDM_URL || "http://127.0.0.1:15173");
    await account("admin");
    await click("관리자");
    await click("워크플로우 설계");
    await p.getByLabel("설계 표준사전").selectOption(code);
    await click("그룹·권한 관리");
    await designer.getByPlaceholder("이름 입력").fill(code);
    await designer
      .locator(".memberGrid label")
      .filter({ hasText: "alternate" })
      .click();
    await click("그룹 저장");
    await waitText("저장했습니다");
    await click("프로세스 설계");
    await click("삭제 시 추가 합의");
    const board = p.locator(".board");
    const palette = p.locator(".palette");
    await palette
      .getByRole("button", { name: "합의", exact: true })
      .dragTo(board, { targetPosition: { x: 130, y: 455 } });
    assert.equal(await p.locator(".wfNode").count(), 7);
    await designer.getByTitle("단계 삭제").click();
    const condition = p.locator("[data-node=condition]");
    const box = await condition.boundingBox();
    await p.mouse.move(box.x + 35, box.y + 32);
    await p.mouse.down();
    await p.mouse.move(box.x + 35, box.y + 62, { steps: 8 });
    await p.mouse.up();
    assert.ok((await condition.boundingBox()).y > box.y);
    const approval = p.locator("[data-node=approve]");
    await approval.click();
    await designer
      .locator(".pickTabs")
      .getByText("그룹", { exact: true })
      .click();
    await designer.locator(".options label").filter({ hasText: code }).click();
    await designer.locator(".tags button").filter({ hasText: code }).waitFor();
    await designer
      .locator(".tags button")
      .filter({ hasText: "승인자" })
      .click();
    await approval
      .locator(".port.next")
      .dragTo(p.locator("[data-node=reject]"));
    await click("게시");
    await waitText("경로");
    await approval.locator(".port.next").dragTo(p.locator("[data-node=done]"));
    await click("경로 미리보기");
    await click("경로 확인");
    await designer
      .locator(".routeRow")
      .filter({ hasText: "승인 완료" })
      .waitFor();
    assert.equal(await designer.locator(".lit").count(), 4);
    await designer.locator(".inspect select").nth(1).selectOption("DELETE");
    await click("경로 확인");
    await designer
      .locator(".routeRow")
      .filter({ hasText: "삭제 사전 합의" })
      .waitFor();
    assert.equal(await designer.locator(".lit").count(), 5);
    await click("설계로 돌아가기");
    await p.keyboard.press("Control+s");
    await waitText("저장했습니다");
    await click("게시");
    await waitText("게시했습니다");
    await designer.locator(".tags button").filter({ hasText: code }).waitFor();
    await p.screenshot({ path: ".local/published-flow.png" });
    await designer.getByLabel("설계 닫기").click();
    await click("업무 화면으로");
    const req = await send(apply, { ...form, stdDivCd: code });
    await account("alternate");
    await chooseMenu(p,"결재 대기");
    await p.getByText(name, { exact: true }).first().waitFor();
    await click("항목별 조회");
    await p.getByText(/후보 1인 결정/).waitFor();
    await click("승인");
    await p.getByText("처리했습니다.").waitFor();
    assert.equal((await send(root + "?stdDivCd=" + code)).totalElements, 1);
    assert.deepEqual(errors, []);
    console.log(
      "PASS Chrome designer, group, palette drag, move, link, invalid endpoint, draft, publish, approve",
    );
  } catch (e) {
    console.log((await p.locator("body").innerText()).slice(-650), errors);
    await p.screenshot({ path: ".local/flow-error.png" });
    throw e;
  } finally {
    await db.query("BEGIN");
    for (const sql of [
      "DELETE FROM tbst_word_audit WHERE req_id IN (SELECT req_id FROM tbed_word_request WHERE std_div_cd=$1)",
      "DELETE FROM tbed_word_request WHERE std_div_cd=$1",
      "DELETE FROM mdm_flow WHERE div=$1",
      "DELETE FROM mdm_party WHERE nm=$1 AND kind='GROUP'",
      "DELETE FROM tbst_division WHERE code=$1",
    ])
      await db.query(sql, [code]);
    await db.query("COMMIT");
  }
} finally {
  await b.close();
  await db.end();
}
import {chooseMenu} from "./nav-test-utils.mjs";
