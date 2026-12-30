import assert from "node:assert/strict";
import { chromium } from "playwright-core";
export async function testFields(send, writer, reviewer, admin, url, db) {
  const api = "custom-fields/STANDARD",
    wordApi = api + "/WORD";
  const field = (head, type = "INPUT", options = [], multi = false) => ({
    id: "",
    head,
    type,
    options,
    multi,
    maxLength: 30,
    enabled: true,
    required: true,
    hint: "",
  });
  const initial = {
    revision: 0,
    fields: [
      field("관리 부서"),
      field("공개범위", "COMBO", ["내부", "외부"]),
      field("기밀", "RADIO", ["일반", "보안"]),
      field("채널", "CHECKBOX", ["웹", "앱"], true),
      field("근거", "TEXTAREA"),
      field("사용처", "CHECKBOX", ["공통", "개별"]),
    ],
  };
  await send(wordApi, initial, writer, 403);
  await send(wordApi, { revision: 0, fields: [field("단어명")] }, admin, 400);
  await send(
    wordApi,
    { revision: 0, fields: [field("선택", "COMBO", ["팀", "팀"])] },
    admin,
    400,
  );
  const saved = await send(wordApi, initial, admin);
  await send(wordApi, initial, admin, 409);
  const values = ["기획팀", "내부", "보안", "웹|앱", "지침\n제1조", "공통"];
  const custom = Object.fromEntries(
    saved.fields.map((f, i) => [f.id, values[i]]),
  );
  const base = {
    stdDivCd: "INST",
    statusCd: "APPLIED",
    wordNm: "속성검증",
    engNm: "Test Attribute",
    engAbbrNm: "TSAT",
    wordDesc: "검증용 속성",
    classYn: "N",
    applyType: "NEW",
    detail: { custom },
  };
  const apply = "standard/words/apply";
  await send("sheets/add/words", { ...base, detail: {} }, writer, 400);
  await send(
    apply,
    {
      ...base,
      detail: { custom: { ...custom, [saved.fields[1].id]: "미정" } },
    },
    writer,
    400,
  );
  await send(
    apply,
    {
      ...base,
      detail: { custom: { ...custom, [saved.fields[5].id]: "공통|개별" } },
    },
    writer,
    400,
  );
  await send(
    apply,
    {
      ...base,
      detail: { custom: { ...custom, [saved.fields[0].id]: "A".repeat(31) } },
    },
    writer,
    400,
  );
  const submitted = await send(apply, base);
  assert.deepEqual(submitted.detail.custom, custom);
  await send(
    "approval/requests/" + submitted.reqId + "/process",
    { action: "APPROVE", rejectReason: "" },
    reviewer,
  );
  const current = (await send("standard/words?keyword=TSAT")).content[0];
  assert.deepEqual(current.detail.custom, custom);
  const revised = structuredClone(saved);
  revised.fields[0].head = "소관 부서";
  const renamed = await send(wordApi, revised, admin);
  assert.equal(renamed.fields[0].id, saved.fields[0].id);
  const disabled = structuredClone(renamed);
  disabled.fields[4].enabled = false;
  const paused = await send(wordApi, disabled, admin);
  const changed = await send(apply, {
    ...base,
    applyType: "UPDATE",
    statusCd: "TEMP",
    baseId: current.reqId,
    refWordId: current.wordId,
    detail: { custom: { [saved.fields[0].id]: "품질팀" } },
  });
  assert.equal(changed.detail.custom[saved.fields[4].id], values[4]);
  await send(wordApi, { ...renamed, revision: paused.revision }, admin);
  const roots = {
    WORD: "words",
    TERM: "terms",
    DOMAIN: "domains",
    CODE: "codes",
  };
  for (const [kind, resource] of Object.entries(roots)) {
    const path = "bulk-apply/" + resource + "/";
    const schema =
      kind === "WORD"
        ? renamed
        : await send(
            api + "/" + kind,
            { revision: 0, fields: [field("소관 부서")] },
            admin,
          );
    const file = await fetch(
      url + "bulk-apply/template?targetTypeCd=" + kind + "_BATCH",
      { headers: writer },
    );
    assert.ok(file.ok);
    const form = new FormData();
    form.append("file", await file.blob(), "template.xlsx");
    const preview = await fetch(url + path + "preview", {
      method: "POST",
      headers: { Authorization: writer.Authorization },
      body: form,
    });
    assert.equal(preview.status, 200);
    assert.ok((await preview.json()).data[0].includes("소관 부서"));
    const name = {
      WORD: "속성검증",
      DOMAIN: "금액",
      TERM: "금액",
      CODE: "상태코드",
    }[kind];
    const original = (
      await send(path + "lookup", { stdDivCd: "INST", names: [name] })
    )[0];
    assert.ok(original, kind);
    const row = {
      ...original,
      applyType: "UPDATE",
      custom: { ...original.custom, [schema.fields[0].id]: "품질팀" },
    };
    const stage = (r, validate) =>
      send(path + "stage?validateOnly=" + validate, {
        stdDivCd: "INST",
        rows: [r],
      });
    const missing = await stage(
      { ...row, custom: { [schema.fields[0].id]: "" } },
      true,
    );
    assert.match(missing.errors[0], /소관 부서/, kind);
    const result = await stage(row, false);
    assert.ok(result.draft, kind + " " + JSON.stringify(result));
    const draft = (
      await db.query(
        "select detail from tbed_word_request where word_id=$1 and status_cd='TEMP' order by apply_dtm desc limit 1",
        [row.wordId],
      )
    ).rows[0];
    assert.equal(draft.detail.custom[schema.fields[0].id], "품질팀");
  }
  for(const [kind,name,abbr] of [["FORBIDDEN","제한표현","NEXP"],["SYNONYM","대체표현","AEXP"]]){
    const schema=await send(api+"/"+kind,{revision:0,fields:[field("관리 근거")]},admin);
    const detail={parentId:current.wordId,custom:{[schema.fields[0].id]:"사전 검증"}};
    const entry=await send("standard/aliases/apply",{...base,targetTypeCd:kind,wordNm:name,engAbbrNm:abbr,detail});
    await send("approval/requests/"+entry.reqId+"/process",{action:"APPROVE",rejectReason:""},reviewer);
    const found=(await send("standard/aliases?targetTypeCd="+kind+"&keyword="+abbr)).content[0];
    assert.equal(found.detail.custom[schema.fields[0].id],"사전 검증");
  }
  const browser = await chromium.launch({ channel: "chrome" });
  const p = await browser.newPage({ viewport: { width: 1440, height: 930 } });
  const errors = [];
  p.on("pageerror", (e) => errors.push(e.message));
  p.on("dialog", (d) => d.accept());
  p.setDefaultTimeout(9000);
  const click = (name, root = p) =>
    root.getByRole("button", { name, exact: true }).click();
  try {
    await p.goto(new URL("/", url).href);
    await click("표준 조회");
    assert.equal(
      await p.getByRole("button", { name: "관리자", exact: true }).count(),
      0,
    );
    await p
      .locator(".ag-row")
      .getByText("속성검증", { exact: true })
      .first()
      .click();
    await p
      .locator(".customSection")
      .getByText("기획팀", { exact: true })
      .waitFor();
    const toggle=p.locator(".ag-header .customToggleHeader button");
    const customHeaders=p.locator('.ag-header-cell[col-id^="custom-"]');
    for (const label of ["단어","용어","도메인","코드","금칙어","이음동의어"]){
      if(label!=="단어")await click(label);
      await p.locator("main[aria-busy=false]").waitFor();
      await toggle.waitFor();
      assert.equal(await toggle.innerText(),"");
      assert.ok(await toggle.evaluate(button=>{
        const b=button.getBoundingClientRect(), h=button.closest(".ag-header-cell").getBoundingClientRect();
        return b.left>=h.left && b.right<=h.right && b.top>=h.top && b.bottom<=h.bottom;
      }),"toggle should fit the header");
      assert.equal(await toggle.getAttribute("aria-expanded"),"false");
      assert.equal(await customHeaders.count(),0);
      await toggle.click();
      await customHeaders.first().waitFor();
      assert.equal(await toggle.getAttribute("aria-expanded"),"true");
      if(label==="단어"){
        await p.locator('.ag-cell[col-id^="custom-"]').filter({hasText:"기획팀"}).first().waitFor();
        await p.screenshot({path:".local/custom-expanded.png"});
        assert.ok(await toggle.evaluate(el=>{
          const b=el.getBoundingClientRect();
          return el.contains(document.elementFromPoint(b.right-2,b.top+9));
        }),"scrollbar must not cover the toggle");
        await p.locator('.ag-cell[col-id=wordNm]').first().hover();
        await p.mouse.wheel(1500,0);
        await p.locator('.ag-header-cell[col-id^="custom-"]').filter({hasText:"사용처"}).waitFor();
        await click("용어");
        await p.locator("main[aria-busy=false]").waitFor();
        assert.equal(await toggle.getAttribute("aria-expanded"),"false");
        await click("단어");
        await p.locator("main[aria-busy=false]").waitFor();
        assert.equal(await toggle.getAttribute("aria-expanded"),"true");
      }
      if(["금칙어","이음동의어"].includes(label)){
        await p.locator('.ag-cell[col-id^="custom-"]').filter({hasText:"사전 검증"}).first().click();
        await p.locator(".detail .customSection").getByText("사전 검증",{exact:true}).waitFor();
        await p.locator(".catalogSummary #parentWordNm").waitFor();
      }
      await toggle.click();
      await customHeaders.first().waitFor({state:"detached"});
      assert.equal(await toggle.getAttribute("aria-expanded"),"false");
    }
    console.log("PASS icon-only header toggle for all six dictionaries, alias values persisted");
    await p.getByLabel("개발 계정 전환").selectOption("admin");
    await click("관리자");
    await click("사용자정의속성관리");
    const fm = p.locator(".fm");
    await click("항목 추가", fm);
    await fm.getByLabel("HEAD 명").fill("선택 부서");
    await fm.getByLabel("항목 유형").selectOption("CHECKBOX");
    await fm
      .getByLabel("선택 방식")
      .selectOption({ label: "Multi · 복수 선택" });
    await fm.locator("textarea").first().fill("영업팀\n관리팀");
    await click("저장", fm);
    await fm.getByRole("status").waitFor();
    await p.screenshot({ path: ".local/custom-admin.png" });
    await click("업무 화면으로");
    await p.getByLabel("개발 계정 전환").selectOption("writer");
    await chooseMenu(p,"표준 신청");
    await click("신청항목추가");
    const area = p.locator(".customSection");
    await area.getByLabel("소관 부서").fill("개발팀");
    await area.getByLabel("공개범위").selectOption("내부");
    await area.getByLabel("보안", { exact: true }).check();
    await area.getByLabel("웹", { exact: true }).check();
    await area.getByLabel("앱", { exact: true }).check();
    await area.getByLabel("공통", { exact: true }).check();
    await area.getByLabel("개별", { exact: true }).check();
    assert.ok(!(await area.getByLabel("공통", { exact: true }).isChecked()));
    assert.ok(await area.getByLabel("웹", { exact: true }).isChecked());
    await area.getByLabel("근거").fill("시험");
    await area.getByLabel("관리팀", { exact: true }).check();
    await p.screenshot({ path: ".local/custom-register.png" });
    await chooseMenu(p,"표준 일괄작업");
    const headers = [
      "단어명",
      "영문명",
      "영문약어명",
      "분류어여부",
      "설명",
      "작업구분",
      ...renamed.fields.map((f) => f.head),
      "선택 부서",
    ];
    const row = [
      "신규시험",
      "Example Test",
      "EXTS",
      "N",
      "예제 단어",
      "신규",
      ...values,
      "영업팀|관리팀",
    ];
    await p.locator(".batch .area").evaluate(
      (el, raw) => {
        const d = new DataTransfer();
        d.setData("text/plain", raw);
        el.dispatchEvent(
          new ClipboardEvent("paste", {
            clipboardData: d,
            bubbles: true,
            cancelable: true,
          }),
        );
      },
      headers.join("\t") +
        "\n" +
        row.map((x) => (x.includes("\n") ? '"' + x + '"' : x)).join("\t"),
    );
    const rows = p.locator(".batch tbody tr");
    await rows.first().waitFor();
    assert.equal(
      await rows.first().getByLabel("소관 부서").inputValue(),
      "기획팀",
    );
    assert.ok(await rows.first().getByLabel("앱", { exact: true }).isChecked());
    const excel = await fetch(url + "export/table", {
      method: "POST",
      headers: writer,
      body: JSON.stringify({
        headers,
        rows: [["추가시험", "Second Test", "SCTS", ...row.slice(3)]],
      }),
    });
    await p
      .locator(".batch input[type=file]")
      .setInputFiles({
        name: "custom.xlsx",
        mimeType:
          "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        buffer: Buffer.from(await excel.arrayBuffer()),
      });
    await rows.nth(1).waitFor();
    assert.equal(await rows.nth(1).getByLabel("근거").inputValue(), values[4]);
    assert.ok(
      await rows.nth(1).getByLabel("관리팀", { exact: true }).isChecked(),
    );
    await rows
      .nth(1)
      .getByLabel("관리팀", { exact: true })
      .scrollIntoViewIfNeeded();
    await p.screenshot({ path: ".local/custom-batch.png" });
    await click("신청추가(S)");
    await p.locator("dialog.sheet[open]").waitFor();
    assert.deepEqual(
      (
        await db.query(
          "select detail from tbed_word_request where word_nm='신규시험'",
        )
      ).rows[0].detail.custom[saved.fields[3].id],
      "웹|앱",
    );
    assert.deepEqual(errors, []);
    console.log(
      "PASS roles, definitions, 5 controls, rename, disable, approval, templates, four dictionaries, paste and XLSX staging",
    );
  } catch (e) {
    await p.screenshot({ path: ".local/custom-error.png" });
    console.error(errors);
    throw e;
  } finally {
    await browser.close();
  }
}
import {chooseMenu} from "./nav-test-utils.mjs";
