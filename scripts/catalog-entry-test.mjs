import { chromium } from "playwright-core";
import assert from "node:assert/strict";

export async function testCatalogEntry(send, writer, url, db, reviewer) {
  await db.query(`insert into tbed_word_request(req_id,word_id,std_div_cd,apply_type,status_cd,word_nm,eng_nm,eng_abbr_nm,class_yn,word_desc,applicant,target_cd,current_yn)
    select gen_random_uuid(),gen_random_uuid(),'INST','NEW','APPROVED',name,abbr,abbr,'N',abbr,'writer','WORD',true from (values
    ('검증','VRFY'),('개인별','PSNL'),('Alpha','AXX'),('8자리','EIGT'),('꼬리','TLXX')) v(name,abbr)
    union all select gen_random_uuid(),gen_random_uuid(),'INST','NEW','APPROVED','가나다'||n,'Test','QQ'||n,'N','테스트','writer','WORD',true from generate_series(1,23) n`);
  const search = (initial, page = 0) =>
    send(
      "standard/words?" +
        new URLSearchParams({ initial, page, keyword: "가나다" }),
    );
  assert.equal((await search("ㄱ")).totalElements, 23);
  assert.equal((await search("ㄱ", 1)).content.length, 3);
  assert.equal((await search("ㄲ")).totalElements, 0);
  for (const [initial, name] of [
    ["ㄲ", "꼬리"],
    ["8", "8자리"],
    ["a", "Alpha"],
  ]) {
    assert.ok(
      (
        await send("standard/words?initial=" + encodeURIComponent(initial))
      ).content.some((w) => w.wordNm === name),
    );
  }
  const browser = await chromium.launch({ channel: "chrome" });
  const p = await browser.newPage({ viewport: { width: 1440, height: 960 } });
  p.setDefaultTimeout(10000);
  p.on("dialog", (d) => d.accept());
  const errors = [];
  p.on("pageerror", (e) => errors.push(e.message));
  const click = async (name) => {
    await p.getByRole("button", { name, exact: true }).click();
    await p.locator("main[aria-busy=false]").waitFor();
  };
  const paste = async (text) =>
    p.getByLabel("유효값 붙여넣기").evaluate((el, text) => {
      const data = new DataTransfer();
      data.setData("text/plain", text);
      el.dispatchEvent(
        new ClipboardEvent("paste", {
          clipboardData: data,
          bubbles: true,
          cancelable: true,
        }),
      );
    }, text);
  const name = p.locator("#wordNm");
  try {
    await p.goto(new URL("/", url).href);
    await click("표준 조회");
    await p.locator(".ag-header-cell[col-id=classYn]").waitFor();
    const initials = p.getByRole("group", { name: "첫 글자 검색" });
    const toggle = initials.locator(".toggleInitials");
    const letters = initials.locator("button[aria-pressed]:visible");
    const checkCollapsed = async () => {
      assert.equal(await toggle.getAttribute("aria-expanded"), "false");
      assert.deepEqual(await letters.allTextContents(), [
        "전체",
        ..."ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ",
      ]);
    };
    await checkCollapsed();
    await toggle.click();
    assert.equal(await letters.count(), 56);
    await click("a");
    await p
      .locator(".ag-cell[col-id=wordNm]")
      .filter({ hasText: "Alpha" })
      .waitFor();
    await toggle.click();
    await checkCollapsed();
    assert.equal(await toggle.locator("b").innerText(), "a");
    assert.equal(
      await p.locator(".ag-cell[col-id=wordNm]").first().innerText(),
      "Alpha",
    );
    await toggle.click();
    assert.equal(
      await initials.locator("[aria-pressed=true]").innerText(),
      "a",
    );
    await click("8");
    await p
      .locator(".ag-cell[col-id=wordNm]")
      .filter({ hasText: "8자리" })
      .waitFor();
    await toggle.click();
    await click("ㄱ");
    await p.locator(".ag-cell[col-id=wordNm]").first().waitFor();
    assert.ok(
      (await p.locator(".ag-cell[col-id=wordNm]").allTextContents()).every(
        (n) => /^[가-깋]/.test(n),
      ),
    );
    const top = async (selector) =>
      (await p.locator(selector).first().boundingBox()).y;
    const checkSummary = async (kind, groups) => {
      await p.locator('.catalogSummary[data-kind="'+kind+'"]').waitFor();
      assert.equal(await p.locator(".detail .meta").count(),0);
      let prev=-1;
      for(const group of groups){
        const positions=await Promise.all(group.map(selector=>top(selector)));
        assert.ok(positions.every(y=>y===positions[0] && y>prev),kind+" "+group.join(",")+" "+positions.join(","));
        prev=positions[0];
      }
      await p.screenshot({path:".local/summary-"+kind+".png"});
    };
    await checkSummary("WORD",[["#standardDivision","#wordNm"],["#engAbbrNm","#engNm"],["#description"],[".classifier"]]);
    assert.equal(
      await top(".wordLinks .line:first-child"),
      await top(".wordLinks .line:last-child"),
    );
    await p.screenshot({ path: ".local/catalog-initials.png" });
    await toggle.click();
    await click("용어");
    await p
      .locator(".ag-header-cell[col-id=wordNm]")
      .filter({ hasText: "용어명" })
      .waitFor();
    await checkCollapsed();
    await checkSummary("TERM",[["#standardDivision","#wordNm"],["#termDomain","#termDataType"],["#engAbbrNm","#engNm"]]);
    await p.waitForFunction(()=>document.querySelector("#termDataType")?.value!=="–");
    await toggle.click();
    assert.equal(await letters.count(), 56);
    await click("8");
    await toggle.click();
    assert.equal(await toggle.locator("b").innerText(), "8");
    await click("ㄱ");
    assert.equal(
      await p.locator(".initials [aria-pressed=true]").innerText(),
      "ㄱ",
    );
    await click("도메인");
    const physicalLayout=[["#standardDivision","#groupNm"],["#wordNm","#engNm"],["#engAbbrNm","#infoType"],
      ["#dataType","#length","#scale"],["#unit","#minimum","#maximum"],["#storage","#display"],
      ["#description"],[".catalogSummary .flags"],[".extra .subtitle"]];
    await checkSummary("DOMAIN",physicalLayout);
    assert.equal(await p.locator(".ag-header-cell[col-id=wordNm] .ag-header-cell-text").first().innerText(),"도메인명");
    assert.equal(await p.locator('[aria-label="그룹 필터"] option:checked').innerText(),"도메인그룹");
    assert.equal(await p.locator(".detail .flags").count(),1);
    await click("코드");
    assert.equal(await p.locator(".ag-header-cell[col-id=wordNm] .ag-header-cell-text").first().innerText(),"도메인명");
    await checkSummary("CODE",[...physicalLayout,[".codeDefinition label:first-child input",".codeDefinition label:last-child input"],
      [".codeDefinition + .related"]]);
    assert.equal(await p.locator(".codeDefinition + .related .relTitle strong").innerText(),"유효값 상세");
    for (const width of [1080,1280,1440,1920]) {
      await p.setViewportSize({width,height:900});
      const flags=p.locator(".catalogSummary .flags");
      assert.equal(await flags.getByRole("checkbox").count(),6);
      assert.ok(await flags.evaluate(el=>el.scrollWidth<=el.clientWidth+1 &&
        new Set([...el.querySelectorAll("label")].map(n=>n.offsetTop)).size===1),"checkbox layout "+width);
    }
    await p.setViewportSize({width:1440,height:960});
    await click("신규");
    await p.locator(".detail .meta").waitFor();
    assert.equal(await p.locator("#engNm").count(), 0);
    await name.fill("검증코드");
    await p.waitForFunction(
      () => document.querySelector("#engAbbrNm").value === "VRFY_CD",
    );
    assert.ok(await p.locator("#engAbbrNm").evaluate((el) => el.readOnly));
    assert.equal(
      (await name.boundingBox()).y,
      (await p.locator("#engAbbrNm").boundingBox()).y,
    );
    const rows = await p
      .locator(".triples label")
      .evaluateAll((els) => els.map((el) => el.offsetTop));
    assert.deepEqual(rows, [
      rows[0],
      rows[0],
      rows[0],
      rows[3],
      rows[3],
      rows[3],
    ]);
    await p.locator("#description").fill("검증용 코드의 정의");
    await p.screenshot({ path: ".local/catalog-code.png" });
    await paste("01\t서울\r\n02\t대전");
    await paste("03\t세종\n01\t중복");
    await p
      .locator(".importBox [role=alert]")
      .filter({ hasText: "2행" })
      .waitFor();
    assert.equal(await p.locator(".valueRow").count(), 2);
    const download = p.waitForEvent("download");
    await click("엑셀 양식");
    assert.match((await download).suggestedFilename(), /xlsx$/);
    const excel = await fetch(url + "export/table", {
      method: "POST",
      headers: writer,
      body: JSON.stringify({
        headers: ["유효값", "유효값명", "설명"],
        rows: [["03", "세종", "행정"]],
      }),
    });
    assert.ok(excel.ok);
    await p.locator(".importBox input[type=file]").setInputFiles({
      name: "test.xlsx",
      mimeType:
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
      buffer: Buffer.from(await excel.arrayBuffer()),
    });
    await p.locator(".valueRow").nth(2).waitFor();
    await click("행 추가");
    const last = p.locator(".valueRow").last();
    await last.getByLabel("유효값", { exact: true }).fill("04");
    await last.getByLabel("유효값명").fill("부산");
    await p.locator('[data-check="available"]').waitFor();
    const stage = p.getByRole("button", { name: "신청추가(S)", exact: true });
    await stage.hover();
    assert.equal(await stage.getAttribute("title"), "Ctrl+S를 누르면 신청 대상에 추가됩니다.");
    assert.equal(await stage.locator("u").innerText(), "S");
    assert.equal(await stage.locator("u").evaluate(el=>getComputedStyle(el).textDecorationLine), "underline");
    await p.keyboard.press("Control+s");
    await p.locator(".detail .status.STAGED").waitFor();
    const drafts = async () => (await send("sheets/drafts")).rows;
    const common = (await drafts()).find((r) => r.wordNm === "검증코드");
    assert.deepEqual(
      common.detail.values.map((v) => v.value),
      ["01", "02", "03", "04"],
    );
    assert.equal(common.detail.values[2].description, "행정");
    assert.equal(common.engAbbrNm, "VRFY_CD");
    await click("신규");
    await name.fill("개인별코드");
    await p.locator("#description").fill("개인별 코드 관리");
    await p.getByLabel("코드구분").selectOption("INDIVIDUAL");
    assert.equal(await p.locator(".importBox").count(), 0);
    await click("연결 추가");
    for (let i = 0; i < 2; i++) {
      const row = p.locator(".valueRow").nth(i);
      await row.getByLabel("코드테이블").fill("SYS_CODE");
      await row.getByLabel("코드컬럼").fill("CD");
      await row.getByLabel("코드ID").fill("KEY" + i);
    }
    await p.screenshot({ path: ".local/catalog-links.png" });
    await click("신청추가(S)");
    const individual = (await drafts()).find((r) => r.wordNm === "개인별코드");
    assert.deepEqual(
      individual.detail.codeSources.map((x) => x.codeId),
      ["KEY0", "KEY1"],
    );
    assert.equal(individual.detail.values.length, 0);
    const bad = {
      ...individual,
      reqId: undefined,
      wordId: undefined,
      wordNm: "중복검증코드",
      engAbbrNm: "DOUBLE_CD",
      statusCd: "APPLIED",
      detail: { ...individual.detail, parts: [] },
    };
    bad.detail.codeSources[1].codeId = "KEY0";
    await send("sheets/add/codes", bad, writer, 400);
    const ids = [common.reqId, individual.reqId];
    const sheet = await send("sheets", {
      title: "코드 검증",
      note: "일괄 등록",
      ids,
    });
    await send(
      "sheets/" + sheet + "/process",
      {
        action: "APPROVE",
        ids,
        steps: Object.fromEntries(ids.map((id) => [id, 1])),
      },
      reviewer,
    );
    const codes = (await send("standard/codes?stdDivCd=INST")).content;
    assert.deepEqual(
      codes
        .find((r) => r.wordNm === "개인별코드")
        .detail.codeSources.map((r) => r.codeId),
      ["KEY0", "KEY1"],
    );
    assert.equal(
      codes.find((r) => r.wordNm === "검증코드").detail.values.length,
      4,
    );
    assert.deepEqual(errors, []);
    console.log(
      "PASS initials, paging, field layout, code abbreviation, Excel, paste, manual editing, code links and duplicate protection",
    );
  } catch (e) {
    console.error(errors, (await p.locator("body").innerText()).slice(-580));
    await p.screenshot({ path: ".local/catalog-entry-error.png" });
    throw e;
  } finally {
    await browser.close();
  }
}
