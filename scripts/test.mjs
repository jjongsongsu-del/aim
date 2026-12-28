import assert from "node:assert/strict";
import { randomInt } from "node:crypto";
import { chromium } from "playwright-core";
import { removeFixture } from "./test-data.mjs";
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
assert.equal((await fetch(url + root)).status, 401);
await send("approval/pending", null, writer, 403);
await send(apply, { ...form, engNm: "bad" }, writer, 400);
await send(apply, form, reviewer, 403);
const b = await chromium.launch({ channel: "chrome" });
try {
  const p = await b.newPage({ viewport: { width: 1440, height: 900 } });
  p.setDefaultTimeout(7000);
  p.on("pageerror", (err) => console.error(err));
  p.on("dialog", (d) => d.accept());
  const button = (name) => p.getByRole("button", { name, exact: true });
  await p.goto(process.env.MDM_URL || "http://127.0.0.1:15173");
  await button("표준 신청").click();
  await p.locator("main > .board").waitFor();
  await button("신청항목추가").click();
  await p.locator('main[aria-busy="false"]').waitFor();
  await p.locator("#wordNm").fill(name);
  await p.locator(".meta select").first().selectOption("INFO");
  await p.locator("#engNm").fill(form.engNm);
  await p.locator("#engAbbrNm").fill(abbr);
  await p.locator("textarea").fill(form.wordDesc);
  await button("임시저장").click();
  await p
    .getByText(name, { exact: true })
    .first()
    .waitFor()
    .catch(async (e) => {
      console.error((await p.locator("body").innerText()).slice(-400));
      throw e;
    });
  assert.equal(await button("중복확인").count(),0);
  await p.locator('[data-check="available"]').waitFor();
  await button("신청추가(S)").click();
  await p.getByText("신청대기에 추가했습니다.").waitFor();
  await button("신청서 작성").click();
  assert.equal(await p.getByLabel("신청서 작성 표준구분").inputValue(),"INFO");
  await p.getByLabel("신청서 작성 표준구분").selectOption("");
  await p.getByLabel("신청서 제목").fill(name);
  await p.getByLabel(name + " 단어 선택").waitFor();
  const testItem = p.getByLabel(name + " 단어 선택");
  assert.ok(await testItem.isChecked());
  // Other staged items belong to the local user. Submit only this fixture.
  for (const item of await p.locator(".sheet tbody input[type=checkbox]").all()) {
    if ((await item.getAttribute("aria-label")) !== name + " 단어 선택") await item.uncheck();
  }
  assert.ok(await testItem.isChecked());
  assert.equal(await p.locator(".sheet tbody input:checked").count(), 1);
  await button("신청서 제출").click();
  await p.getByText(/제출 완료/).waitFor();
  await button("신청서 닫기").click();
  await p.locator(".board .items tbody tr").filter({ hasText: name }).waitFor();
  assert.equal((await send(root + "?keyword=" + name)).totalElements, 0);
  await send(apply, form, writer, 400);
  await p.locator(".role").click();
  await chooseMenu(p,"결재 대기");
  await p.getByRole("heading", { name: "결재 대기 목록" }).waitFor();
  await p.locator(".board .items tbody tr").filter({ hasText: name }).waitFor();
  await button("신청서 결재").click();
  await p
    .locator("dialog.sheet")
    .getByLabel(name + " 단어 선택")
    .check();
  await p
    .locator("dialog.sheet")
    .getByRole("button", { name: "선택 승인" })
    .click();
  await p.getByText("합의·승인 처리 완료").waitFor();
  await button("신청서 닫기").click();
  await chooseMenu(p,"표준 조회");
  await p.getByText(name, { exact: true }).first().waitFor();
  const download = p.waitForEvent("download");
  await button("엑셀").click();
  assert.equal((await download).suggestedFilename(), "표준 조회.xlsx");
  const w = (await send(root + "?keyword=" + name)).content[0];
  assert.equal(w.engAbbrNm, abbr);
  const change = {
    ...form,
    applyType: "UPDATE",
    baseId: w.reqId,
    refWordId: w.wordId,
    wordDesc: "변경 검증용",
  };
  const processReq = (
    id,
    action,
    actor = reviewer,
    status = 200,
    rejectReason = "",
  ) =>
    send(
      "approval/requests/" + id + "/process",
      { action, rejectReason },
      actor,
      status,
    );
  const r = await send(apply, change);
  await processReq(r.reqId, "APPROVE", writer, 403);
  await processReq(r.reqId, "REJECT", reviewer, 400);
  await processReq(r.reqId, "REJECT", reviewer, 200, "수정 요청");
  const resubmit = await send(apply, change);
  await processReq(resubmit.reqId, "APPROVE");
  await processReq(resubmit.reqId, "APPROVE", reviewer, 409);
  const current = await send(root + "/" + w.wordId);
  assert.equal(current.wordDesc, change.wordDesc);
  const remove = { ...change, baseId: current.reqId, applyType: "DELETE" };
  await processReq((await send(apply, remove)).reqId, "WITHDRAW", writer);
  await processReq((await send(apply, remove)).reqId, "APPROVE");
  assert.equal((await send(root + "?keyword=" + name)).totalElements, 0);
  assert.equal(
    (await send(root + "/" + w.wordId + "/history")).totalElements,
    5,
  );
  await removeFixture(w.wordId, name);
  console.log(
    "PASS browser, XLSX, roles, validation, duplicate, draft, submit, approval, rejection, update, withdrawal, expiration, history",
  );
} finally {
  await b.close();
}
import {chooseMenu} from "./nav-test-utils.mjs";
