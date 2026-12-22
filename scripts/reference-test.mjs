import assert from "node:assert/strict";
import { chromium } from "playwright-core";
export async function testReferences(send, writer, admin, url) {
  const config = { group: "업무", name: "검증사전", enabled: true };
  await send("references/book", config, writer, 403);
  await send("references?manage=true", null, writer, 403);
  const book = await send("references/book", config, admin);
  const search = async (kind) =>
    (await send("references/search?kind=" + kind + "&q=고객&book=" + book))
      .rows;
  for (const kind of ["WORD", "TERM", "DOMAIN", "CODE"]) {
    const row = {
      kind,
      book,
      name: "고객",
      description: kind,
      english: "Customer",
      abbr: "CUST",
      enabled: true,
    };
    await send("references/entry", row, writer, 403);
    const id = await send("references/entry", row, admin);
    assert.deepEqual(
      (await search(kind)).map((e) => e.description),
      [kind],
    );
    await send("references/entry", { ...row, id, enabled: false }, admin);
    assert.equal((await search(kind)).length, 0);
    await send("references/entry", { ...row, id, description: "수정" }, admin);
    assert.equal((await search(kind))[0].description, "수정");
  }
  await testBatch(send, writer, admin, url, book);
  await send("references/book", { ...config, id: book, enabled: false }, admin);
  assert.equal((await search("WORD")).length, 0);
  console.log(
    "PASS reference dictionary access, four kinds, editing and visibility",
  );
}
async function testBatch(send, writer, admin, url, book) {
  const path = "references/batch?validateOnly=false";
  const sample = { book, kind: "WORD", rows: [{ name: "검사" }] };
  await send(path, sample, writer, 403);
  const original = (await send("references")).find((r) => r.source);
  await send(path, { ...sample, book: original.id }, admin, 400);
  await send(
    path,
    { ...sample, rows: Array(501).fill(sample.rows[0]) },
    admin,
    400,
  );
  assert.ok(
    (
      await send(
        path,
        { ...sample, rows: [...sample.rows, ...sample.rows] },
        admin,
      )
    ).errors[1],
  );
  const browser = await chromium.launch({ channel: "chrome" });
  const p = await browser.newPage({ viewport: { width: 1440, height: 900 } });
  p.setDefaultTimeout(10000);
  const click = (name) => p.getByRole("button", { name, exact: true }).click();
  try {
    await p.goto(new URL("/", url).href);
    await p.getByLabel("개발 계정 전환").selectOption("admin");
    await click("관리자");
    await click("참조사전");
    await p
      .locator('.refs select[aria-label="참조사전"]')
      .selectOption(String(book));
    const modal = p.locator(".refBatch");
    for (const [kind, label] of Object.entries({
      WORD: "단어",
      TERM: "용어",
      DOMAIN: "도메인",
      CODE: "코드",
    })) {
      await p.getByLabel("참조 유형").selectOption(kind);
      await click("일괄 등록");
      const download = p.waitForEvent("download");
      await click("엑셀 양식 다운로드");
      const file = await download;
      assert.equal(
        file.suggestedFilename(),
        "참조사전_" + label + "_양식.xlsx",
      );
      await file.saveAs(".local/reference-" + kind + ".xlsx");
      const picker = modal.locator("input[type=file]");
      await picker.setInputFiles(".local/reference-" + kind + ".xlsx");
      await modal.getByText(/머리글 아래/).waitFor();
      const headers = [
        label + "명 (필수)",
        "영문명",
        "영문약어명",
        "설명",
        "사용여부",
      ];
      const response = await fetch(url + "export/table", {
        method: "POST",
        headers: writer,
        body: JSON.stringify({
          headers,
          rows: [["신규파일", "File", "FILE", "파일 등록", "Y"]],
        }),
      });
      assert.ok(response.ok);
      await picker.setInputFiles({
        name: "ref.xlsx",
        mimeType:
          "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        buffer: Buffer.from(await response.arrayBuffer()),
      });
      await modal.locator("tbody tr").first().waitFor();
      await modal.locator(".pasteZone").evaluate(
        (el, text) => {
          const d = new DataTransfer();
          d.setData("text/plain", text);
          el.dispatchEvent(
            new ClipboardEvent("paste", {
              clipboardData: d,
              bubbles: true,
              cancelable: true,
            }),
          );
        },
        headers.join("\t") + "\n신규입력\tInput\tinp\t붙여넣기\tX",
      );
      await click("전체 2건 등록");
      await modal.getByText("사용여부 Y/N", { exact: true }).waitFor();
      const lookup = () =>
        send("references/search?book=" + book + "&kind=" + kind + "&q=신규");
      assert.equal((await lookup()).rows.length, 0);
      await modal.getByLabel("사용여부").fill("Y");
      await click("검증");
      await modal.getByText(/모두 검증/).waitFor();
      assert.equal((await lookup()).rows.length, 0);
      if (kind === "WORD")
        await p.screenshot({ path: ".local/reference-batch.png" });
      await click("전체 2건 등록");
      await p.getByText("2건을 등록했습니다.", { exact: true }).waitFor();
      assert.deepEqual((await lookup()).rows.map((r) => r.abbr).sort(), [
        "FILE",
        "INP",
      ]);
      const duplicate = await send(
        path,
        {
          book,
          kind,
          rows: [
            {
              name: "신규파일",
              english: "File",
              abbr: "FILE",
              description: "파일 등록",
            },
          ],
        },
        admin,
      );
      assert.ok(duplicate.errors[0]);
      console.log(
        "PASS reference template, upload, paste, validation, correction, commit",
        kind,
      );
    }
    assert.equal(
      (await send("references")).find((r) => r.id === book).entries,
      12,
    );
  } catch (e) {
    console.log((await p.locator("body").innerText()).slice(-600));
    await p.screenshot({ path: ".local/ref-batch-error.png" });
    throw e;
  } finally {
    await browser.close();
  }
}
