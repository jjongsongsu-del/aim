import assert from "node:assert/strict";
import { chromium } from "playwright-core";
export async function testBatch(send, writer, reviewer, url, db) {
  await db.query(`insert into tbed_word_request(req_id,word_id,std_div_cd,apply_type,status_cd,word_nm,eng_nm,eng_abbr_nm,class_yn,word_desc,applicant,target_cd,current_yn)
select gen_random_uuid(),gen_random_uuid(),'INST','NEW','APPROVED',name,eng,abbr,'N','기존 설명','writer','WORD',true from (values ('원본배송','Shipping','SHP'),('과거지점','Branch','BRNC')) v(name,eng,abbr)`);
  const path = "bulk-apply/words/";
  const item = {
    wordNm: "검증항목",
    engNm: "Status",
    engAbbrNm: "SBT",
    wordDesc: "일괄검증",
    classYn: "N",
    applyType: "NEW",
  };
  const batch = {
    stdDivCd: "INST",
    rows: [item, { ...item, wordNm: "검증둘" }],
  };
  await send(path + "stage", batch, reviewer, 403);
  const collision = await send(path + "stage", batch);
  assert.match(collision.errors[1], /중복/);
  const gen = await send(path + "generate", batch);
  assert.notEqual(gen[0].abbr, gen[1].abbr);
  const template = await fetch(
    url + "bulk-apply/template?targetTypeCd=WORD_BATCH",
    { headers: writer },
  );
  assert.ok(template.ok);
  const xlsx = await fetch(url + "export/table", {
    method: "POST",
    headers: writer,
    body: JSON.stringify({
      headers: [
        "단어명",
        "영문명",
        "영문약어명",
        "분류어여부",
        "설명",
        "작업구분",
      ],
      rows: [
        ["원본배송", "", "", "", "새로운 설명", ""],
        ["과거지점", "", "", "", "", "폐기"],
      ],
    }),
  });
  assert.ok(xlsx.ok);
  const browser = await chromium.launch({ channel: "chrome" });
  const p = await browser.newPage({ viewport: { width: 1440, height: 900 } });
  p.setDefaultTimeout(8000);
  p.on("dialog", (d) => d.accept());
  p.on("pageerror", (e) => console.error(e.message));
  const click = (name) => p.getByRole("button", { name, exact: true }).click();
  try {
    await p.goto(new URL("/", url).href);
    await click("표준 일괄 작업");
    const grid = p.locator(".batch tbody tr");
    await p.locator(".batch .area").evaluate((el) => {
      const d = new DataTransfer();
      d.setData(
        "text/plain",
        "단어명\t영문명\t영문약어명\t분류어 여부\t설명\n배송하다\tDelivery\t\tN\t배송 처리\n교통카드\tTraffic Card\t\tY\t대중교통 결제 수단",
      );
      el.dispatchEvent(
        new ClipboardEvent("paste", {
          clipboardData: d,
          bubbles: true,
          cancelable: true,
        }),
      );
    });
    await grid.nth(1).waitFor();
    await click("영문약어명 일괄 생성");
    await p.getByText(/2건의 약어/).waitFor();
    assert.equal(
      await grid.nth(1).getByLabel("영문약어명").inputValue(),
      "TRCD",
    );
    await p.locator(".batch input[type=file]").setInputFiles({
      name: "test.xlsx",
      mimeType:
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
      buffer: Buffer.from(await xlsx.arrayBuffer()),
    });
    await grid.nth(3).waitFor();
    assert.equal(
      await grid.nth(2).getByLabel("작업구분").inputValue(),
      "UPDATE",
    );
    assert.equal(
      await grid.nth(2).getByLabel("영문약어명").inputValue(),
      "SHP",
    );
    assert.equal(
      await grid.nth(3).getByLabel("작업구분").inputValue(),
      "DELETE",
    );
    await click("신청추가(S)");
    await p.getByText(/동사형/).waitFor();
    await p.screenshot({ path: ".local/batch-error.png" });
    const count = async () =>
      Number(
        (
          await db.query(
            "select count(*) from tbed_word_request where word_nm in ('검증항목','검증둘','배송하다','배송처','교통카드','원본배송','과거지점') and status_cd='TEMP'",
          )
        ).rows[0].count,
      );
    assert.equal(await count(), 0);
    await p.getByRole("button", { name: /오류 1건/ }).click();
    assert.equal(await grid.count(), 1);
    await grid.first().getByLabel("단어명").fill("배송처");
    assert.equal(
      await grid.first().getByLabel("단어명").inputValue(),
      "배송처",
    );
    await click("검증");
    await p.getByText(/4건 모두 검증/).waitFor();
    assert.equal(await count(), 0);
    await p.screenshot({ path: ".local/word-batch.png" });
    await click("신청추가(S)");
    await p.getByLabel("신청서 제목").waitFor();
    await p.waitForFunction(
      () =>
        document.querySelectorAll("dialog.sheet tbody input:checked").length ===
        4,
    );
    assert.equal(await count(), 4);
    await click("신청서 제출");
    await p.getByText(/제출 완료/).waitFor();
    assert.equal(await count(), 0);
    console.log(
      "PASS word batch paste, Excel, generation, duplicate and validation rollback, correction, new/change/delete, one submitted sheet",
    );
  } catch (e) {
    console.log((await p.locator("body").innerText()).slice(-650));
    await p.screenshot({ path: ".local/batch-failed.png" });
    throw e;
  } finally {
    await browser.close();
  }
}
