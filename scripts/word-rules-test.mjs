import assert from "node:assert/strict";
import { chromium } from "playwright-core";
export async function testWordRules(send, writer, admin, form, url, other, db) {
  const path = "settings/word-rules/INFO",
    base = await send(path, null, admin);
  const save = (change, status = 200) =>
    send(path, { ...base, ...change }, admin, status);
  const gen = (engNm, wordNm = "", status = 200) =>
    send(
      "standard/words/generate-abbreviation",
      { stdDivCd: "INFO", engNm, wordNm },
      writer,
      status,
    );
  const apply = (wordNm, engNm, engAbbrNm, status = 200, extra = {}) =>
    send(
      "standard/words/apply",
      {
        ...form,
        wordNm,
        engNm,
        engAbbrNm,
        wordDesc: wordNm + " 정의",
        ...extra,
      },
      writer,
      status,
    );
  await send(path, base, writer, 403);
  await save({ min: 6, preferred: 4 }, 400);
  for (const [name, value] of Object.entries({
    "Traffic Card": "TRCD",
    "Relation Company": "RELCO",
    "ETC Document Forwarding": "EDCFW",
    "Finish Postal Number Sequence": "FPNSQ",
    "Additional Danger Burden Special Contract Extra": "ADBSC",
    "The Traffic and a Card": "TRCD",
    "Application Programming Interface": "API",
    Data: "DATA",
  }))
    assert.equal(await gen(name), value, name);
  await save({
    lower: true,
    special: "-",
    nameMin: 4,
    nameMax: 5,
    unit: "BYTE",
    synonyms: false,
    min: 3,
    preferred: 4,
    max: 5,
  });
  assert.equal(
    (await send("settings/word-rules/INST", null, admin)).lower,
    false,
  );
  for (const name of ["한", "한글", "x!한"])
    await apply(name, "Test", "XTEST", 400);
  await apply("한-x", "Test", "XT", 400);
  await apply("한-x", "Test", "XXTEST", 400);
  await apply("한-x", "Test", "XTEST", 400, { synonymYn: "Y" });
  await apply("한-x", "Test", "XTEST");
  await save({});
  await apply("등록하다", "Register", "REG", 400);
  await apply("한-x", "Test", "OTHER", 400);
  await apply("카드신청", "Traffic Card", "TRCD");
  assert.notEqual(await gen("Traffic Card"), "TRCD");
  await apply("카드신청", "Request", "RQST", 400, { wordDesc: "다른 의미" });
  await save({
    homonyms: true,
    dictionary: base.dictionary + "\nCUSTOMER=CUST=고객,거래처",
  });
  await apply("카드신청", "Request", "RQST", 200, { wordDesc: "다른 의미" });
  await apply("고객", "Customer", "CUST");
  await apply("고객사", "Customer", "CUST", 400);
  await apply("거래처", "Other", "CUST", 400);
  assert.equal(await gen("Customer", "거래처"), "CUST");
  await apply("거래처", "Customer", "CUST");
  await save({});
  console.log(
    "PASS word policy, generation, permissions, lengths, collisions and exceptions",
  );
  const shared = {
    ...form,
    wordNm: "공동검사",
    engNm: "Shared Check",
    engAbbrNm: "SHCHK",
    statusCd: "TEMP",
  };
  const hint = (field, value) =>
    send("standard/words/exact-matches", { stdDivCd: "INFO", field, value });
  const a = await send("sheets/add/words", shared, other);
  assert.deepEqual(await hint("wordNm", shared.wordNm), []);
  const b = await send("sheets/add/words", shared);
  const remove = (row, headers = writer, status = 200) =>
    send(
      "sheets/drafts/" + row.reqId + "/delete",
      { applyDtm: row.applyDtm },
      headers,
      status,
    );
  await remove(a, writer, 409);
  const submit = (row, headers, status = 200) =>
    send(
      "sheets",
      { title: "중복 검사", note: "검증", ids: [row.reqId] },
      headers,
      status,
    );
  await submit(a, other);
  await submit(b, writer, 400);
  await send("sheets/add/words", shared, writer, 400);
  assert.equal((await hint("wordNm", shared.wordNm))[0].person, "두번째신청자");
  assert.equal((await hint("engAbbrNm", "SHCHK"))[0].department, "검증팀");
  assert.deepEqual(await hint("wordNm", "공동검"), []);
  assert.deepEqual(await hint("engAbbrNm", "SHCH"), []);
  const check = await send(
    "standard/words/duplicate-check?stdDivCd=INFO&checkType=ENG_ABBR_NM&checkValue=SHCHK",
  );
  assert.match(check.message, /두번째신청자/);
  const draft = await send("sheets/forms", {
    title: "보존",
    note: "유지",
    ids: [b.reqId],
    active: b.reqId,
  });
  await remove({ ...b, applyDtm: "2020-01-01T00:00:00Z" }, writer, 409);
  await remove(b);
  const restored = await send("sheets/forms/" + draft.draft);
  assert.equal(restored.header.total, 0);
  assert.equal(restored.header.note, "유지");
  await send("sheets/forms/" + draft.draft + "/delete", {
    revision: restored.header.revision,
  });
  assert.ok(
    !(await send("sheets/drafts")).rows.some((x) => x.reqId === b.reqId),
  );
  console.log(
    "PASS separate writers, private drafts, first submitter, exact matches, owned deletion and form cleanup",
  );
  const browser = await chromium.launch({ channel: "chrome" });
  try {
    const p = await browser.newPage({ viewport: { width: 1440, height: 900 } });
    p.setDefaultTimeout(10000);
    await p.goto(new URL("/", url).href);
    const click = (name) =>
      p.getByRole("button", { name, exact: true }).click();
    await p.getByLabel("개발 계정 전환").selectOption("admin");
    await click("관리자");
    await click("단어사전 기준");
    await p.getByLabel("관용 약어", { exact: true }).waitFor();
    await click("기준 저장");
    await p.getByText(/기준을 저장했습니다/).waitFor();
    await p.screenshot({ path: ".local/word-policy.png" });
    await p.keyboard.press("Escape");
    await p.reload();
    await chooseMenu(p,"표준 신청");
    await click("신청항목추가");
    const name = p.locator("#wordNm"),
      abbr = p.locator("#engAbbrNm"),
      bubble = p.locator(".bubble");
    const addButton = p.getByRole("button", { name: "신청추가(S)", exact: true });
    assert.equal(
      await p.getByRole("button", { name: "중복확인", exact: true }).count(),
      0,
    );
    const requests = [];
    p.on("request", (r) => {
      if (r.url().endsWith("/availability"))
        requests.push(r.postDataJSON().value);
    });
    await name.fill("금");
    await name.fill("금액");
    await bubble.getByText("금액", { exact: true }).waitFor();
    assert.deepEqual(requests, ["금액"]);
    assert.ok(await addButton.isDisabled());
    await p.screenshot({ path: ".local/word-hint.png" });
    await name.fill("금액번");
    await bubble.waitFor({ state: "hidden" });
    await abbr.fill("AMT");
    await bubble.getByText("금액", { exact: true }).waitFor();
    await p.locator('[data-check="duplicate"]').waitFor();
    assert.ok(await addButton.isDisabled());
    await abbr.fill("AMTX");
    await bubble.waitFor({ state: "hidden" });
    await p.locator("#wordNm").fill("관계사");
    await p.locator("#engNm").fill("Relation Company");
    await click("약어생성");
    await p.waitForFunction(
      () => document.querySelector("#engAbbrNm")?.value === "RELCO",
    );
    await p.locator('[data-check="available"]').waitFor();
    assert.ok(await addButton.isEnabled());
    const options = p.getByRole("group", { name: "추천 영문약어" }).getByRole("button");
    assert.equal(await options.count(), 5);
    assert.equal(new Set(await options.allTextContents()).size, 5);
    assert.equal(await options.first().getAttribute("aria-pressed"), "true");
    await options.nth(1).click();
    assert.equal(await abbr.inputValue(), await options.nth(1).innerText());
    await abbr.fill("AMTX");
    assert.equal(await p.locator('.suggestions [aria-pressed=true]').count(), 0);
    await options.first().click();
    assert.equal(await abbr.inputValue(), "RELCO");
    await p.locator('[data-check="available"]').waitFor();
    await p.screenshot({ path: ".local/generate.png" });
    await p.locator(".detail textarea").first().fill("검증용 임시 항목");
    await click("임시저장");
    await p.getByText("임시저장했습니다.", { exact: true }).waitFor();
    await p.locator('[data-check="available"]').waitFor();
    await abbr.fill("AMT");
    assert.ok(await addButton.isDisabled());
    await p.locator('[data-check="duplicate"]').waitFor();
    await abbr.fill("RELCO");
    await click("신청추가(S)");
    await p.getByText("신청대기에 추가했습니다.").waitFor();
    await p.locator(".detail .status.STAGED").waitFor();
    const staged = await send("approval/requests?statusCd=STAGED&keyword=관계사", null, writer);
    assert.ok(staged.content.some(r => r.staged && r.wordNm === "관계사"));
    const saved = await send("approval/requests?statusCd=SAVED&keyword=관계사", null, writer);
    assert.ok(!saved.content.some(r => r.wordNm === "관계사"));
    p.once("dialog", (dialog) => dialog.accept());
    await click("항목 삭제");
    await p.getByText("신청서에 담은 항목을 삭제했습니다.").waitFor();
    console.log(
      "PASS Chrome settings, exact word and abbreviation hints, generation and draft deletion",
    );
    const select = (label) => p.getByLabel(label, { exact: true });
    await chooseMenu(p,"표준 조회");
    await select("목록 필터").selectOption("INFO");
    await click("도메인");
    assert.equal(await select("목록 필터").inputValue(), "INFO");
    await chooseMenu(p,"표준 신청");
    assert.equal(await select("신청서 표준구분").inputValue(), "INFO");
    await click("신청항목추가");
    assert.equal(await select("신청 항목 표준구분").inputValue(), "INFO");
    assert.equal(await select("신청 목록 표준구분").inputValue(), "INFO");
    await click("일괄신청");
    assert.equal(await select("일괄신청 표준구분").inputValue(), "INFO");
    await p.keyboard.press("Escape");
    await p.reload();
    await click("표준 신청");
    assert.equal(await select("신청서 표준구분").inputValue(), "INFO");
    await select("신청서 표준구분").selectOption("INST");
    await chooseMenu(p,"표준 조회");
    assert.equal(await select("목록 필터").inputValue(), "INST");
    await select("목록 필터").selectOption("");
    await chooseMenu(p,"표준 신청");
    assert.equal(await select("신청서 표준구분").inputValue(), "");
    console.log(
      "PASS standard scope across tabs, board, new item, bulk, reload, switch and reset",
    );
  } finally {
    await browser.close();
  }
  const available = (resource, field, value, extra = {}) =>
    send("standard/" + resource + "/availability", {
      field,
      value,
      stdDivCd: "INST",
      ...extra,
    });
  for (const [kind, resource, name, abbr] of [
    ["DOMAIN", "domains", "금액", "AMT"],
    ["CODE", "codes", "상태코드", "STS_CD"],
    ["TERM", "terms", "금액", "AMT"],
  ]) {
    const id = (
      await db.query(
        "select word_id from tbed_word_request where std_div_cd='INST' and target_cd=$1 and word_nm=$2 and current_yn",
        [kind, name],
      )
    ).rows[0].word_id;
    for (const [field, value] of [
      ["wordNm", name],
      ["engAbbrNm", abbr],
    ]) {
      assert.ok((await available(resource, field, value)).duplicate);
      assert.ok(
        !(await available(resource, field, value, { excludeWordId: id }))
          .duplicate,
      );
      assert.ok(
        !(await available(resource, field, value, { stdDivCd: "INFO" }))
          .duplicate,
      );
    }
    if (kind !== "TERM") {
      const otherResource = kind === "CODE" ? "domains" : "codes";
      assert.ok((await available(otherResource, "wordNm", name)).duplicate);
      assert.ok(!(await available(otherResource, "engAbbrNm", abbr)).duplicate);
    }
  }
  console.log(
    "PASS domain/code/term availability, division, own revision, shared names and separate abbreviations",
  );
  await send("settings/division", { code: "PERF", label: "성능검증" }, admin);
  await db.query(`insert into tbed_word_request(req_id,word_id,std_div_cd,apply_type,status_cd,word_nm,eng_nm,eng_abbr_nm,class_yn,word_desc,applicant,target_cd,current_yn)
  select gen_random_uuid(),gen_random_uuid(),'PERF','NEW','APPROVED','성능검증'||i,'Example','X'||i,'N','검증','writer','WORD',true from generate_series(1,10000)i`);
  await db.query('ANALYZE "TBED_REQUEST"');
  const timings = [];
  for (let i = 0; i < 120; i++) {
    const field = i % 2 ? "wordNm" : "engAbbrNm",
      hit = i % 4 < 2;
    const value = (i % 2 ? "성능검증" : "X") + (hit ? 9000 + i : 11000 + i);
    const start = performance.now();
    const r = await send("standard/words/availability", {
      field,
      value,
      stdDivCd: "PERF",
    });
    if (i >= 20) timings.push(performance.now() - start);
    assert.equal(r.duplicate, hit);
    assert.equal(r.matches.length, hit ? 1 : 0);
  }
  timings.sort((a, b) => a - b);
  console.log(
    "PASS 10k approved words, 100 sequential local API calls (50 hits/50 misses), median",
    timings[49].toFixed(1),
    "ms, p95",
    timings[94].toFixed(1),
    "ms",
  );
  await db.query("delete from tbed_word_request where std_div_cd='PERF'");
  await db.query("delete from tbst_division where code='PERF'");
}
import {chooseMenu} from "./nav-test-utils.mjs";
