import { chromium } from "playwright-core";
import assert from "node:assert/strict";
const browser = await chromium.launch({ channel: "chrome" });
const p = await browser.newPage({ viewport: { width: 1440, height: 900 } });
p.setDefaultTimeout(12000);
p.on("dialog", (d) => d.accept());
p.on("pageerror", (e) => console.error(e.message));
const click = (name) => p.getByRole("button", { name, exact: true }).click();
try {
  for (const kind of ["WORD", "TERM", "DOMAIN", "CODE"]) {
    await p.goto("http://127.0.0.1:18180/");
    await click("표준 신청");
    await click("신청항목추가");
    await p.locator('select[aria-label="표준대상"]').selectOption(kind);
    await p.locator("#wordNm").fill("고객");
    await click("참조사전 검색");
    const result = p
      .locator(".refs tbody tr")
      .filter({ hasText: "한국어기초사전" })
      .filter({ hasText: /customer|client/i })
      .first();
    await result.waitFor();
    if (kind === "WORD") await p.screenshot({ path: ".local/reference.png" });
    await result.getByRole("button", { name: "선택" }).click();
    if(kind==="TERM"){
      await click("분할");
      await p.locator(".termSplit .trigger").waitFor();
      assert.ok(await p.locator("#engNm").evaluate(el=>el.readOnly));
    } else if(kind==="CODE"){
      assert.equal(await p.locator("#engNm").count(),0);
      assert.ok(await p.locator("#engAbbrNm").evaluate(el=>el.readOnly));
    }else assert.match(await p.locator("#engNm").inputValue(), /customer|client/i);
    assert.ok(await p.locator("#description").inputValue());
    console.log("PASS", kind);
  }
  await p.reload();
  await p.getByLabel("개발 계정 전환").selectOption("admin");
    await click("관리자");
  await click("참조사전");
  await p.locator(".refs tbody tr").first().waitFor();
  await p.screenshot({ path: ".local/reference-admin.png" });
  await click("사전 추가");
  await p.getByPlaceholder("사전명", { exact: true }).waitFor();
  console.log("PASS admin");
} catch (e) {
  console.error((await p.locator("body").innerText()).slice(-450));
  throw e;
} finally {
  await browser.close();
}
