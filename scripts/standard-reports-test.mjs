import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { chromium } from "playwright-core";
export async function testReports(send, writer, url, db) {
  const args = (x = {}) =>
    new URLSearchParams({
      mode: "search",
      page: 0,
      excludeWord: false,
      stdDivCd: "INFO",
      ...x,
    });
  const report = (x, status) =>
    send("standard/report?" + args(x), null, writer, status);
  const insert = async (
    name,
    abbr,
    {
      id = randomUUID(),
      kind = "WORD",
      date = "2022-02-01 12:00:00",
      live = true,
      action = "NEW",
      status = "APPROVED",
      detail = {},
      div = "INFO",
    } = {},
  ) => {
    await db.query(
      `insert into tbed_word_request
      (req_id,word_id,std_div_cd,apply_type,status_cd,word_nm,eng_nm,eng_abbr_nm,class_yn,word_desc,applicant,target_cd,current_yn,apply_dtm,processed_dtm,detail)
      values(gen_random_uuid(),$1,$2,$3,$4,$5,$6,$7,'N',$8,'writer',$9,$10,$11,$11,$12)`,
      [
        id,
        div,
        action,
        status,
        name,
        abbr + " full",
        abbr,
        "종합검증 " + name,
        kind,
        live,
        date + "+09",
        detail,
      ],
    );
    return id;
  };
  const changed = await insert("기준고객", "OLD", {
    live: false,
    date: "2022-01-31 23:59:59",
  });
  await insert("기준고객", "BASE", {
    id: changed,
    action: "UPDATE",
    date: "2022-02-01 00:00:00",
  });
  const retired = await insert("폐기고객", "GONE", {
    live: false,
    date: "2022-01-28 09:00",
  });
  await insert("폐기고객", "GONE", {
    id: retired,
    action: "DELETE",
    status: "EXPIRED",
    live: false,
    date: "2022-02-01 23:59:59",
  });
  await insert("다음고객", "NEXT", { date: "2022-02-02 00:00:00" });
  await insert("반려고객", "RJCT", { status: "REJECTED", live: false });
  await insert("타표준고객", "OUTSIDE", { div: "WEB" });
  const domain = await insert("고객구분", "GROUP", {
    kind: "DOMAIN",
    detail: { groupNm: "분류", dataType: "CHAR", length: 2, scale: 0 },
  });
  await insert("기준고객구분", "BASE_GROUP", {
    kind: "TERM",
    detail: { domainId: domain, parts: [changed], usages: [{ system: "CRM" }] },
  });
  const pending = await insert("예약고객", "WAIT");
  await insert("예정고객", "PENDING", {
    kind: "TERM",
    status: "APPLIED",
    live: false,
    detail: { domainId: domain, parts: [pending] },
  });
  await insert("독립고객", "FREE");
  await report({ mode: "bad" }, 400);
  await report({ page: -1 }, 400);
  assert.equal((await report({ keyword: "base" })).totalElements, 2);
  assert.equal(
    (await report({ keyword: "고객", excludeWord: true })).totalElements,
    2,
  );
  assert.equal(
    (await report({ keyword: "고객", stdDivCd: "" })).totalElements,
    7,
  );
  assert.deepEqual(
    (await report({ mode: "unused" })).content.map((r) => r.name).sort(),
    ["거래", "건수", "다음고객", "독립고객"],
  );
  const changes = { mode: "changes", period: "day", date: "2022-02-01" };
  const daily = await report(changes);
  assert.deepEqual(daily.stats[0], {
    kind: "WORD",
    before: 2,
    added: 2,
    edited: 1,
    deleted: 1,
    after: 3,
  });
  assert.equal(
    (await report({ ...changes, action: "DELETE", targetTypeCd: "WORD" }))
      .content[0].name,
    "폐기고객",
  );
  assert.equal(
    (await report({ ...changes, period: "week" })).start,
    "2022-01-31",
  );
  assert.equal(
    (await report({ ...changes, period: "month" })).end,
    "2022-02-28",
  );
  assert.equal(
    (await report({ ...changes, period: "year" })).stats[0].after,
    4,
  );
  const res = await fetch(url + "export/standard-report?" + args(changes), {
    headers: writer,
  });
  assert.equal(res.status, 200);
  assert.ok(
    Buffer.from(await res.arrayBuffer()).includes(
      Buffer.from("xl/worksheets/sheet2.xml"),
    ),
  );
  await db.query(`insert into tbed_word_request(req_id,word_id,std_div_cd,apply_type,status_cd,word_nm,eng_nm,eng_abbr_nm,class_yn,word_desc,applicant,target_cd,current_yn)
   select gen_random_uuid(),gen_random_uuid(),'INFO','NEW','APPROVED','테스트'||n,'Check','TEST'||n,'N','페이지','writer','WORD',true from generate_series(1,24) n`);
  assert.equal((await report({ page: 1 })).content.length, 12);
  assert.equal((await report({ keyword: "FREE" })).content[0].listPage, 1);
  const division = { div: "SUP" };
  const synonymParent = await insert("권장표현", "PRFR", division);
  const forbiddenParent = await insert("대체표현", "REPL", division);
  const classifier = await insert("분류표현", "CLSF", division);
  for (const [kind, parentId, name, abbr] of [
    ["SYNONYM", synonymParent, "동의표현", "SYNO"],
    ["FORBIDDEN", forbiddenParent, "금지표현", "FRBD"],
  ]) {
    await insert(name, abbr, { ...division, kind, detail: { parentId } });
  }
  const code = {
    groupNm: "코드",
    dataType: "CHAR",
    length: 2,
    scale: 0,
    category: "COMMON",
    codeType: "SINGLE",
    restrictClass: true,
    classifiers: [classifier],
    values: [],
  };
  const source = await insert("원천표현", "SRCE", {
    ...division,
    kind: "CODE",
    detail: code,
  });
  await insert("참조표현", "REFR", {
    ...division,
    kind: "CODE",
    detail: { ...code, codeType: "REFERENCE", sources: [source] },
  });
  const aliases = { stdDivCd: "SUP", keyword: "표현" };
  assert.deepEqual((await report(aliases)).counts, {
    WORD: 3,
    CODE: 2,
    SYNONYM: 1,
    FORBIDDEN: 1,
  });
  assert.deepEqual(
    (await report({ ...aliases, mode: "unused" })).content.map((r) => r.name),
    ["참조표현"],
  );
  assert.equal(
    (await send("standard/report?mode=search&keyword=PRFR")).totalElements,
    1,
  );
  assert.equal((await fetch(url + "standard/report?mode=search")).status, 401);
  const browser = await chromium.launch({ channel: "chrome" });
  const p = await browser.newPage({ viewport: { width: 1440, height: 900 } });
  const errors = [];
  p.on("pageerror", (e) => errors.push(e.message));
  p.setDefaultTimeout(9000);
  const dialog = p.locator("dialog.reports");
  const click = (name, root = p) =>
    root.getByRole("button", { name, exact: true }).click();
  try {
    await p.goto(new URL("/", url).href);
    await click("표준 조회");
    await click("통합검색");
    await dialog.getByLabel("조회 표준구분").selectOption("INFO");
    await dialog.getByLabel("표준 통합검색어").fill("고객");
    await click("조회", dialog);
    await dialog.getByText("전체 유형 · 6건").waitFor();
    await p.screenshot({ path: ".local/standard-search.png" });
    await click("독립고객", dialog);
    await p
      .locator(".ag-row.picked")
      .getByText("독립고객", { exact: true })
      .waitFor();
    assert.equal(await p.getByLabel("목록 필터").inputValue(), "INFO");
    await click("미사용 후보");
    await dialog.getByText("전체 유형 · 28건").waitFor();
    await click("다음 페이지", dialog);
    await dialog.getByText("독립고객", { exact: true }).waitFor();
    await click("변경통계", dialog);
    await dialog.getByLabel("기준일").fill("2022-02-01");
    await dialog.getByText("2022-02-01 ~ 2022-02-28").waitFor();
    await dialog
      .locator(".matrix tbody tr")
      .first()
      .locator("button")
      .nth(2)
      .click();
    await dialog.getByText("단어 폐기 · 1건").waitFor();
    await dialog.getByText("폐기고객", { exact: true }).waitFor();
    await p.screenshot({ path: ".local/standard-changes.png" });
    const [download] = await Promise.all([
      p.waitForEvent("download"),
      click("엑셀", dialog),
    ]);
    assert.equal(await download.failure(), null);
    assert.deepEqual(errors, []);
    console.log(
      "PASS standard report API, KST boundaries, dependencies, filtering, paging, navigation and XLSX",
    );
  } catch (e) {
    await p.screenshot({ path: ".local/standard-error.png" });
    console.error(errors);
    throw e;
  } finally {
    await browser.close();
  }
}
