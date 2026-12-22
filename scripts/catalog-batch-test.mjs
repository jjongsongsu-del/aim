import assert from "node:assert/strict";
import { chromium } from "playwright-core";
export async function testCatalogBatch(send, writer, reviewer, url, db) {
  const cases = [
    [
      "DOMAIN",
      "도메인",
      "금액",
      "정산수량\tQTY\t수량\tNUMBER\t0\t0\t정산한 수량",
      "길이",
      "12",
      "길이",
    ],
    [
      "CODE",
      "코드",
      "상태코드",
      "구역코드\tZONE_CD\t코드\tCHAR\t1\t공통\t계층\tA=본사|A=지점=A\t영업 구역",
      "유효값",
      "A=본사|B=지점=A",
      "중복",
    ],
    [
      "TERM",
      "용어",
      "금액",
      "상태코드\t\t상태코드\t상태,누락\t상태 표시",
      "구성단어",
      "상태,코드",
      "누락",
    ],
  ];
  const browser = await chromium.launch({ channel: "chrome" });
  const p = await browser.newPage({ viewport: { width: 1440, height: 900 } });
  p.setDefaultTimeout(9000);
  p.on("dialog", (d) => d.accept());
  p.on("pageerror", (e) => console.log(e.message));
  const click = (name) => p.getByRole("button", { name, exact: true }).click();
  try {
    await p.goto(new URL("/", url).href);
    await click("표준 일괄 작업");
    for (const [kind, label, old, raw, field, fix, problem] of cases) {
      const drop = "폐기검증" + label;
      await db.query(
        "insert into tbed_word_request(req_id,word_id,std_div_cd,apply_type,status_cd,word_nm,eng_nm,eng_abbr_nm,class_yn,word_desc,applicant,target_cd,current_yn,detail) select gen_random_uuid(),gen_random_uuid(),std_div_cd,'NEW','APPROVED',$1,'','ZZDEL','N','폐기 검증','writer',target_cd,true,detail from tbed_word_request where std_div_cd='INST' and current_yn and word_nm=$2 and target_cd=$3",
        [drop, old, kind],
      );
      const root =
        "bulk-apply/" +
        { DOMAIN: "domains", CODE: "codes", TERM: "terms" }[kind];
      await send(
        root + "/stage",
        { stdDivCd: "INST", rows: [] },
        reviewer,
        403,
      );
      const template = await fetch(
        url + "bulk-apply/template?targetTypeCd=" + kind + "_BATCH",
        { headers: writer },
      );
      assert.ok(template.ok);
      const file = await fetch(url + "export/table", {
        method: "POST",
        headers: writer,
        body: JSON.stringify({
          headers: [label + "명", "설명", "작업구분"],
          rows: [
            [old, "일괄 변경 설명", ""],
            [drop, "", "폐기"],
          ],
        }),
      });
      assert.ok(file.ok);
      await p
        .locator(".batchTabs button")
        .filter({ hasText: "표준" + label })
        .click();
      const grid = p.locator(".batch tbody tr");
      await p.locator(".batch .area").evaluate((el, raw) => {
        const d = new DataTransfer();
        d.setData("text/plain", raw);
        el.dispatchEvent(
          new ClipboardEvent("paste", {
            clipboardData: d,
            bubbles: true,
            cancelable: true,
          }),
        );
      }, raw);
      await grid.first().waitFor();
      await p
        .locator(".batch input[type=file]")
        .setInputFiles({
          name: "items.xlsx",
          mimeType:
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
          buffer: Buffer.from(await file.arrayBuffer()),
        });
      await grid.nth(2).waitFor();
      assert.deepEqual(
        await grid
          .getByLabel("작업구분")
          .evaluateAll((nodes) => nodes.map((n) => n.value)),
        ["NEW", "UPDATE", "DELETE"],
      );
      await click("신청추가(S)");
      await grid
        .first()
        .locator(".result")
        .filter({ hasText: problem })
        .waitFor();
      assert.equal(
        (
          await db.query(
            "select count(*) from tbed_word_request where target_cd=$1 and status_cd='TEMP' and word_nm=$2",
            [kind, drop],
          )
        ).rows[0].count,
        "0",
      );
      await grid.first().getByLabel(field, { exact: true }).fill(fix);
      await click("검증");
      await p.getByText(/3건 모두 검증/).waitFor();
      await p.screenshot({ path: ".local/batch-" + kind + ".png" });
      await p.keyboard.press("Control+s");
      await p.getByLabel("신청서 제목").waitFor();
      await p.waitForFunction(
        () =>
          document.querySelectorAll("dialog.sheet tbody input:checked")
            .length === 3,
      );
      await click("신청서 제출");
      await p.getByText(/제출 완료/).waitFor();
      await click("신청서 닫기");
      const result = (
        await db.query(
          "select req_id,apply_type,word_nm,eng_abbr_nm,detail,word_desc from tbed_word_request where target_cd=$1 and std_div_cd='INST' and status_cd in ('APPLIED','IN_REVIEW') and word_nm=any($2)",
          [kind, [raw.split("\t")[0], old, drop]],
        )
      ).rows;
      assert.equal(result.length, 3);
      assert.equal(
        result.find((r) => r.apply_type === "UPDATE").word_desc,
        "일괄 변경 설명",
      );
      const addition = result.find((r) => r.apply_type === "NEW");
      if (kind === "TERM") assert.equal(addition.eng_abbr_nm, "STS_CD");
      if (kind === "CODE") assert.equal(addition.detail.values[1].parent, "A");
      const turns = (
        await db.query(
          "select i.sheet_id,t.owner_id,t.step_no,i.req_id from mdm_sheet_item i join tbst_turn t using(req_id) where i.req_id=any($1::uuid[])",
          [result.map((x) => x.req_id)],
        )
      ).rows;
      assert.equal(turns.length, 3);
      assert.ok(turns.every((t) => t.owner_id === "reviewer"));
      await send(
        "sheets/" + turns[0].sheet_id + "/process",
        {
          action: "APPROVE",
          ids: turns.map((t) => t.req_id),
          steps: Object.fromEntries(turns.map((t) => [t.req_id, t.step_no])),
        },
        reviewer,
      );
      assert.equal(
        (
          await db.query(
            "select count(*) from tbed_word_request where current_yn and req_id=any($1::uuid[])",
            [result.map((x) => x.req_id)],
          )
        ).rows[0].count,
        "2",
      );
      console.log(
        "PASS",
        kind,
        "approval",
        "clipboard, Excel preview, validation rollback, correction, new/update/delete, draft and submission",
      );
    }
  } catch (e) {
    console.log((await p.locator("body").innerText()).slice(-800));
    await p.screenshot({ path: ".local/catalog-batch-failed.png" });
    throw e;
  } finally {
    await browser.close();
  }
}
