import { chromium } from "playwright-core";
import assert from "node:assert/strict";
export async function testTermSplit(send, admin, url, db) {
  await db.query(`insert into tbed_word_request(req_id,word_id,std_div_cd,apply_type,status_cd,word_nm,eng_nm,eng_abbr_nm,class_yn,word_desc,applicant,target_cd,current_yn)
    select gen_random_uuid(),gen_random_uuid(),'INST','NEW','APPROVED',name,eng,abbr,flag,eng,'writer','WORD',true from (values
    ('통화','Call','CALL','N'),('통화','Currency','CRRN','N'),('기록','Record','RCRD','N'),
    ('순번','Sequence','SQNC','Y'),('기록순번','Record Sequence','RSQN','Y'),('통화기록','Call Record','CLRC','N'),
    ('통화기록순번','Combined','CMB','N')) v(name,eng,abbr,flag)`);
  const book = await send(
    "references/book",
    { name: "분할사전", group: "분할", enabled: true },
    admin,
  );
  await send(
    "references/entry",
    {
      book,
      kind: "WORD",
      name: "우주선",
      english: "Spaceship",
      description: "우주를 비행하는 배",
      enabled: true,
    },
    admin,
  );
  const browser = await chromium.launch({ channel: "chrome" });
  const p = await browser.newPage({ viewport: { width: 1440, height: 950 } });
  p.setDefaultTimeout(9000);
  const click = (name) => p.getByRole("button", { name, exact: true }).click();
  try {
    await p.goto(new URL("/", url).href);
    await click("표준 신청");
    await click("신규");
    await p.locator('[aria-label="표준대상"]').selectOption("TERM");
    const name = p.locator("#wordNm"),
      abbr = p.locator("#engAbbrNm"),
      eng = p.locator("#engNm");
    await name.fill("통화기록순번");
    await click("분할");
    await p.locator(".trigger .domain").waitFor();
    assert.match(await p.locator(".trigger .domain").innerText(), /기록순번/);
    assert.equal(await abbr.inputValue(), "CALL_RSQN");
    assert.match(await p.locator(".trigger .domain").innerText(),/기록순번\s*\(RSQN\)/);
    const domain=await p.locator(".termDomain input").boundingBox();
    assert.ok(domain.y>(await name.boundingBox()).y && domain.y<(await eng.boundingBox()).y);
    assert.equal((await eng.boundingBox()).y,(await abbr.boundingBox()).y);
    assert.equal(await eng.inputValue(), "Call Record Sequence");
    for (const el of [abbr, eng])
      assert.ok(await el.evaluate((e) => e.readOnly));
    assert.match(await p.locator(".meanings").innerText(), /CRRN/);
    await click("분할 후보 선택");
    const options = p.locator(".termSplit [role=option]");
    assert.equal(await options.count(), 5);
    await p.screenshot({ path: ".local/term-combo.png" });
    await options.nth(1).click();
    assert.equal(await abbr.inputValue(), "CRRN_RSQN");
    assert.equal(await eng.inputValue(), "Currency Record Sequence");
    await p.locator("#description").fill("통화 기록을 구분하는 번호");
    await click("임시저장");
    await p.getByText("임시저장했습니다.",{exact:true}).waitFor();
    await p.locator(".termSplit .trigger").filter({hasText:"CRRN"}).waitFor();
    assert.equal(await eng.inputValue(),"Currency Record Sequence");
    await click("신규");
    await p.locator('[aria-label="표준대상"]').selectOption("TERM");
    await name.fill("통화");
    assert.equal(await abbr.inputValue(), "");
    await click("분할");
    await p.getByText(/도메인어로 끝나지/).waitFor();
    await name.fill("우주선순번");
    await click("분할");
    await p.locator(".missing").filter({ hasText: "분할사전" }).waitFor();
    await click("신규 단어 신청");
    const dialog = p.locator("dialog.newWord");
    assert.equal(
      await dialog.locator("#missing-engNm").inputValue(),
      "Spaceship",
    );
    await dialog.locator("#missing-engAbbrNm").fill("SPSH");
    await dialog.locator('[data-check="available"]').waitFor();
    await dialog.getByRole("button", { name: "신청추가(S)" }).waitFor();
    await p.keyboard.press("Control+s");
    await dialog.waitFor({ state: "hidden" });
    assert.equal(await name.inputValue(), "우주선순번");
    assert.equal(await abbr.inputValue(), "SPSH_SQNC");
    assert.equal(await eng.inputValue(), "Spaceship Sequence");
    assert.ok(
      (await send("sheets/drafts")).rows.some((r) => r.wordNm === "우주선"),
    );
    console.log(
      "PASS term five paths, domain priority, homonyms, readonly, warning, reference and inline word staging",
    );
  } catch (e) {
    console.error((await p.locator("body").innerText()).slice(-650));
    await p.screenshot({ path: ".local/term-split-error.png" });
    throw e;
  } finally {
    await browser.close();
  }
}
