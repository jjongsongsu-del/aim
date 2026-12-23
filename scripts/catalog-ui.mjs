import { chromium } from "playwright-core";
import assert from "node:assert/strict";
const b = await chromium.launch({ channel: "chrome" });
const p = await b.newPage({ viewport: { width: 1920, height: 1080 } });
const errors = [];
p.setDefaultTimeout(8000);
p.on("pageerror", (e) => errors.push(e.message));
p.on("dialog", (d) => d.accept());
const click = async (name) => {
  await p.getByRole("button", { name, exact: true }).click();
  await p.locator("main[aria-busy=false]").waitFor();
};
const ready = () => p.locator("main[aria-busy=false]").waitFor();
try {
  await p.goto(process.env.MDM_URL || "http://127.0.0.1:15173");
  await p.locator("main > .dashboard").waitFor();
  await click("표준 조회");
  await p
    .locator(".ag-cell[col-id=wordNm]")
    .getByText("금액", { exact: true })
    .or(p.locator(".ag-cell[col-id=wordNm]").filter({ hasText: /^금액$/ }))
    .first()
    .click();
  await click("변경영향");
  await p
    .getByText(/DEMO.CONTRACT.AMT/)
    .first()
    .waitFor();
  await p.screenshot({ path: ".local/impact.png" });
  await click("도메인");

  assert.equal(
    await p.locator(".attrs input[readonly]").first().inputValue(),
    "금액 N13,2",
  );
  await click("코드");
  assert.equal(await p.locator(".valueRow").count(), 2);
  await click("수정 신청");
  await p.locator('[data-check="available"]').waitFor();
  await click("행 추가");
  assert.equal(await p.locator(".valueRow").count(), 3);
  const add = p.getByRole("button", { name: "신청추가(S)", exact: true });
  for (const [kind, existing, abbr, cross] of [
    ["도메인", "금액", "AMT", "상태코드"],
    ["코드", "상태코드", "STS_CD", "금액"],
    ["용어", "금액", "AMT", ""],
  ]) {
    await click(kind);
    await click("신청항목추가");
    assert.equal(
      await p.getByRole("button", { name: "중복확인", exact: true }).count(),
      0,
    );
    const name = p.locator("#wordNm"),
      short = p.locator("#engAbbrNm");
    for (const value of [existing, cross].filter(Boolean)) {
      await name.fill(value);
      await p
        .locator(".bubble strong")
        .getByText(value, { exact: true })
        .or(p.locator(".bubble strong").filter({ hasText: value }))
        .first()
        .waitFor();
      await p.locator('[data-check="duplicate"]').waitFor();
      assert.ok(await add.isDisabled());
    }
    await name.fill("유일검증" + kind);
    await p.locator(".bubble").waitFor({ state: "hidden" });
    await p
      .locator(
        kind === "용어" ? '[data-check="idle"]' : '[data-check="available"]',
      )
      .waitFor();
    assert.equal(await add.isEnabled(), kind !== "용어");
    if(kind==="코드"){
      assert.ok(await short.evaluate(el=>el.readOnly));
      assert.equal(await p.locator("#engNm").count(),0);
      await name.fill("상태코드");
      await p.waitForFunction(()=>document.querySelector("#engAbbrNm")?.value==="STS_CD");
      assert.ok(await add.isDisabled());
      continue;
    }
    if(kind==="용어"){
      assert.ok(await short.evaluate(el=>el.readOnly));
      assert.ok(await p.locator("#engNm").evaluate(el=>el.readOnly));
      continue;
    }
    await short.fill(abbr);
    await p
      .locator(".bubble strong")
      .filter({ hasText: existing })
      .first()
      .waitFor();
    await p.locator('[data-check="duplicate"]').waitFor();
    assert.ok(await add.isDisabled());
    await short.fill("NEW_TEST");
    assert.ok(await add.isDisabled());
    await p.locator('[data-check="available"]').waitFor();
    assert.ok(await add.isEnabled());
    console.log(
      "PASS",
      kind,
      "name, abbreviation, scope, automatic check and button state",
    );
  }
  await click("신청항목추가");
  await p.locator("#wordNm").fill("상태코드");
  await click("분할");
  await p.locator(".termSplit .trigger").waitFor();
  assert.equal(await p.locator("#engAbbrNm").inputValue(), "STS_CD");
  await click("도메인 검색");
  await p
    .locator("dialog[open] tbody tr")
    .filter({ hasText: "상태코드" })
    .first()
    .dblclick();
  await p.locator("#description").fill("처리 상태를 표현하는 값");
  await p.locator('[data-check="available"]').waitFor();
  assert.equal(
    await p.getByRole("button", { name: "신청추가(S)", exact: true }).isEnabled(),
    true,
  );

  await p.screenshot({ path: ".local/term.png" });
  await click("금칙어");
  await click("신청항목추가");
  await click("검색");
  await p.locator("dialog[open] tbody tr").first().dblclick();
  await click("단어");
  await click("신청항목추가");
  await click("공공표준 검색");
  await p.locator("dialog[open] input").fill("금액");
  await p.locator("dialog[open] button.primary").click();
  await p
    .locator("dialog[open] p")
    .filter({ hasText: /서비스키/ })
    .waitFor();
  await click("닫기");
  await click("일괄신청");
  const download = p.waitForEvent("download");
  await click("양식 다운로드");
  await (await download).saveAs(".local/word-template.xlsx");
  await click("닫기");
  assert.deepEqual(errors, []);
  console.log(
    "PASS browser: impact, domain, code rows, term split, lookup, public-key feedback, Excel template",
  );
} catch (e) {
  console.error((await p.locator("body").innerText()).slice(-600), errors);
  await p.screenshot({ path: ".local/failed.png" });
  throw e;
} finally {
  await b.close();
}
