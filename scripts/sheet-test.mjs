import assert from "node:assert/strict";
const sheetNumber = (board, id) => board.locator(".listing .number").filter({hasText:new RegExp("^"+id+"$")});
const closeDetail = board => board.getByRole("button",{name:"신청서 상세 닫기"}).click();
export async function testSheets(send, writer, reviewer, alternate) {
  const baseline=(await send("dashboard",undefined,reviewer)).tasks.pending;
  const add = (resource, wordNm, engAbbrNm, detail = {}) =>
    send("sheets/add/" + resource, {
      wordNm,
      engNm: "Verification",
      engAbbrNm,
      stdDivCd: "INFO",
      wordDesc: "신청서 검증 항목",
      applyType: "NEW",
      classYn: "Y",
      detail,
    });
  const a = await add("words", "연결검증", "RVAL");
  const d = await add("domains", "검증영역", "", {
    groupNm: "명",
    dataType: "VARCHAR",
    length: 10,
  });
  const t = await add("terms", "연결검증", "RVAL", {
    domainId: d.wordId,
    parts: [a.wordId],
  });
  const c = await add("codes", "검증코드", "", {
    dataType: "CHAR",
    length: 2,
    groupNm: "코드",
    category: "COMMON",
    codeType: "SINGLE",
    values: [
      {
        value: "01",
        name: "개시",
        parent: "",
        position: 1,
        start: "2025-01-01",
        end: "9999-12-31",
        description: "",
      },
    ],
  });
  const ids = (rows) => rows.map((r) => r.reqId);
  const submit = (rows, status = 200) =>
    send(
      "sheets",
      { title: "혼합 신청", note: "검증", ids: ids(rows) },
      writer,
      status,
    );
  await submit([d, t], 400);
  assert.equal((await send("sheets")).length, 0);
  const { chromium } = await import("playwright-core");
  const browser = await chromium.launch({ channel: "chrome" });
  const p = await browser.newPage({ viewport: { width: 1440, height: 900 } });
  p.setDefaultTimeout(12000);
  p.on("dialog", (d) => d.accept());
  p.on("pageerror", (e) => console.log(e.message));
  const click = (name) => p.getByRole("button", { name, exact: true }).click();
  try {
    await p.goto("http://127.0.0.1:18184");
    await click("표준 신청");
    await click("신청서 작성");
    await p.getByLabel("신청서 제목").fill("정보 표준 신규 등록");
    await p
      .getByLabel("신청 내용")
      .fill("단어·도메인·코드·용어 일괄 검토 요청");
    const pick = p.locator("dialog.sheet").getByLabel("연결검증 단어 선택");
    await pick.uncheck();
    await click("선행 항목 포함");
    assert.ok(await pick.isChecked());
    await p.screenshot({ path: ".local/sheet-compose.png" });
    const compose = p.locator("dialog.sheet[open]");
    await compose
      .getByRole("button", { name: "임시저장", exact: true })
      .click();
    await compose.getByText(/임시저장 완료/).waitFor();
    const drafts = async () =>
      (await send("sheets?overview=true")).filter((r) => r.draft);
    const [original] = await drafts();
    assert.equal(original.total, 4);
    const pathForm = "sheets/forms/" + original.draft;
    await send(pathForm, null, reviewer, 403);
    await send(
      "sheets",
      {
        title: "잘못된 신청",
        ids: [d.reqId, t.reqId],
        draft: original.draft,
        revision: original.revision,
      },
      writer,
      400,
    );
    assert.equal((await send(pathForm)).rows.length, 4);
    await compose.getByLabel("신청서 제목").fill("정보 표준 신규 등록 수정");
    await click("신청서 닫기");
    await compose.waitFor({ state: "hidden" });
    await send(
      pathForm + "/delete",
      { revision: original.revision },
      writer,
      409,
    );
    await p.reload();
    await p.locator(".taskList button").filter({hasText:"임시저장 신청서"}).filter({hasText:"1건"}).click();
    const board = p.locator("main>.board");
    await board.getByLabel("신청서 상태").selectOption("draft");
    const resume = board.getByRole("button", { name: "이어서 작성" });
    await resume.waitFor();
    await board.locator(".listing tbody tr").getByText("4",{exact:true}).waitFor();
    await p.screenshot({ path: ".local/form-draft.png" });
    await board.getByRole("button", { name: "신청서 작성" }).click();
    await compose.getByLabel("신청서 제목").fill("삭제할 초안");
    await pick.uncheck();
    await p.keyboard.press("Escape");
    await compose.waitFor({ state: "hidden" });
    await board
      .locator(".listing tbody tr")
      .getByText("삭제할 초안")
      .waitFor();
    assert.equal((await drafts()).length, 2);
    await board.locator(".listing tr").filter({hasText:"삭제할 초안"}).getByRole("button", { name: "초안 삭제" }).click();
    await board.getByText(/임시저장 신청서를 삭제했습니다/).waitFor();
    assert.equal((await drafts()).length, 1);
    await resume.click();
    await compose.getByText(/임시저장 완료/).waitFor();
    assert.equal(
      await compose.getByLabel("신청서 제목").inputValue(),
      "정보 표준 신규 등록 수정",
    );
    assert.equal(
      await compose.getByLabel("신청 내용").inputValue(),
      "단어·도메인·코드·용어 일괄 검토 요청",
    );
    assert.ok(await pick.isChecked());
    await compose.getByLabel("신청서 제목").fill("정보 표준 신규 등록");
    await click("신청서 제출");
    await p.getByText(/제출 완료/).waitFor();
    assert.equal((await drafts()).length, 0);
    console.log(
      "PASS application drafts save, rollback, conflict, reload, delete, resume and submit",
    );
    await click("신청서 닫기");
    await click("정보 표준 신규 등록");
    const selected = p.locator(
      ".board .listing tbody tr[aria-selected=true]",
    );
    await p.locator(".board .items tbody tr").nth(3).waitFor();
    assert.deepEqual(
      (await selected.locator("td").allTextContents()).slice(5),
      ["4", "0", "0", "0", "4", "0"],
    );
    await click("용어 1");
    assert.equal(await p.locator(".board .items tbody tr").count(), 1);
    await p.locator(".board .route .step").nth(1).waitFor();
    await p.screenshot({ path: ".local/board-writer.png" });
    await closeDetail(board);
    await p.getByLabel("개발 계정 전환").selectOption("reviewer");
    await p.locator(".taskList button").filter({hasText:"결재 대기"}).filter({hasText:(baseline+1)+"건"}).click();
    await click("정보 표준 신규 등록");
    await p.locator(".board .items tbody tr").nth(3).waitFor();
    await p.locator(".board .items tbody tr").last().click();
    await p.screenshot({ path: ".local/board-review.png" });
    await board.getByLabel("연결검증 단어 선택").check();
    await board.getByLabel("일괄 반려 사유").fill("구성 단어를 보완해 주세요.");
    await p.screenshot({ path: ".local/sheet-review.png" });
    assert.ok(
      await p
        .locator("dialog.sheetDetail")
        .getByRole("button", { name: "선택 반려" })
        .isDisabled(),
    );
    await click("연관 항목 포함");
    assert.ok(
      await p
        .locator("dialog.sheetDetail")
        .getByLabel("연결검증 용어 선택")
        .isChecked(),
    );
  } catch (e) {
    await p.screenshot({ path: ".local/sheet-error.png" });
    throw e;
  } finally {
    await browser.close();
  }
  const n = (await send("sheets"))[0].id;
  const path = "sheets/" + n;
  await send(path, null, alternate, 403);
  assert.equal((await send("sheets?review=true", null, reviewer))[0].id, n);
  const read = async () => (await send(path, null, reviewer)).rows;
  assert.equal((await read()).find((x) => x.reqId === t.reqId).needs.length, 2);
  const act = (sheet, action, rows, status = 200) =>
    send(
      "sheets/" + sheet + "/process",
      {
        action,
        ids: ids(rows),
        steps: Object.fromEntries(rows.map((r) => [r.reqId, 1])),
        reason: "단어 수정",
      },
      reviewer,
      status,
    );
  await send(
    "approval/requests/" + a.reqId + "/process",
    { action: "APPROVE" },
    reviewer,
    400,
  );
  await act(n, "APPROVE", [t], 400);
  await act(n, "REJECT", [a], 400);
  async function onBoard(sheet, fn) {
    const browser = await chromium.launch({ channel: "chrome" });
    const page = await browser.newPage({
      viewport: { width: 1440, height: 900 },
    });
    page.setDefaultTimeout(9000);
    page.on("dialog", (d) => d.accept());
    page.on("pageerror", (e) => console.error(e.message));
    try {
      await page.goto("http://127.0.0.1:18184");
      await page.getByLabel("개발 계정 전환").selectOption("reviewer");
      await chooseMenu(page,"결재 대기");
      const board = page.locator("main>.board");
      await board.getByRole("heading", { name: "결재 대기 목록" }).waitFor();
      await sheetNumber(board,sheet).click();
      await board.locator(".items tbody tr").first().waitFor();
      await fn(page, board, (name) =>
        board.getByRole("button", { name, exact: true }),
      );
    } catch (e) {
      await page.screenshot({ path: ".local/direct-error.png" });
      throw e;
    } finally {
      await browser.close();
    }
  }
  await onBoard(n, async (page, board, button) => {
    await board.getByLabel("연결검증 용어 선택").check();
    assert.ok(await button("선택 승인").isDisabled());
    await button("해제").click();
    await board.getByLabel("검증코드 코드 선택").check();
    await board.getByLabel("검증영역 도메인 선택").check();
    await button("선택 승인").click();
    await board.getByText(/2건 승인 처리 완료/).waitFor();
    assert.ok(await board.getByLabel("검증코드 코드 선택").isDisabled());
    assert.deepEqual(
      (
        await board
          .locator(".listing tr[aria-selected=true] td")
          .allTextContents()
      ).slice(5),
      ["4", "2", "0", "2", "0"],
    );
  });
  const counts = async (review = false) => {
    const x = (
      await send("sheets?review=" + review, null, review ? reviewer : writer)
    ).find((x) => x.id === n);
    return x && [x.total, x.approved, x.rejected, x.waiting, x.withdrawn];
  };
  assert.deepEqual(await counts(true), [4, 2, 0, 2, 0]);
  await onBoard(n, async (page, board, button) => {
    await board.getByLabel("연결검증 단어 선택").check();
    assert.ok(await button("선택 반려").isDisabled());
    await board.getByLabel("일괄 반려 사유").fill("단어 수정");
    assert.ok(await button("선택 반려").isDisabled());
    await button("연관 항목 포함").click();
    assert.ok(await board.getByLabel("연결검증 용어 선택").isChecked());
    await page.screenshot({ path: ".local/direct-review.png" });
    await button("선택 반려").click();
    await board.getByText(/2건 반려 처리 완료/).waitFor();
    assert.equal(await sheetNumber(board,n).count(), 0);
  });
  assert.deepEqual(await counts(), [4, 2, 2, 0, 0]);
  assert.equal((await send("dashboard")).tasks.rejected,2);
  assert.equal((await send("dashboard",undefined,reviewer)).tasks.pending,baseline);
  assert.equal(await counts(true), undefined);
  assert.equal(
    (await read()).filter((x) => x.statusCd === "REJECTED").length,
    2,
  );
  const retry = (r) => send("sheets/retry/" + r.reqId, {});
  const aa = await retry(a);
  assert.equal(aa.wordId, a.wordId);
  assert.notEqual(aa.reqId, a.reqId);
  await send("sheets/add/words", { ...aa, wordDesc: "수정 중 초안" });
  const retryItem = (r) => ({ ...r, origin: r.reqId });
  const request = {
    sheet: n,
    title: "반려 항목 보완",
    note: "테스트",
    items: [retryItem(t)],
  };
  await send("sheets/resubmit", request, reviewer, 403);
  await send(
    "sheets/resubmit",
    { ...request, items: [retryItem(d)] },
    writer,
    409,
  );
  await send("sheets/resubmit", { ...request, sheet: n + 1 }, writer, 400);
  await send("sheets/resubmit", request, writer, 400);
  assert.equal((await send("sheets")).length, 1);
  assert.ok(
    !(await send(path)).rows.find((r) => r.reqId === t.reqId).retryDraft,
  );
  async function verifyRetryComparison(page, board, kind, expected, file) {
    await board
      .locator(".items tbody tr")
      .filter({ hasText: kind })
      .first()
      .click();
    await board
      .getByRole("button", { name: "재신청 비교", exact: true })
      .click();
    const dialog = board.getByRole("dialog", {
      name: "반려 당시 · 재신청 비교",
    });
    await dialog.getByText(/반려 사유 · 단어 수정/).waitFor();
    assert.ok((await dialog.innerText()).includes("원 신청서 #" + n));
    assert.deepEqual(
      await dialog
        .locator("tbody tr")
        .filter({ hasText: expected })
        .locator("td")
        .allTextContents(),
      ["설명", "신청서 검증 항목", expected],
    );
    await dialog.getByText("신청 내용", { exact: true }).waitFor();
    await page.screenshot({ path: ".local/" + file + ".png" });
    await dialog.getByLabel("동일 항목 포함").check();
    await dialog.getByText("이름", { exact: true }).waitFor();
    await dialog.getByLabel("비교 닫기").click();
  }
  const retryBrowser = await chromium.launch({ channel: "chrome" });
  const rp = await retryBrowser.newPage({
    viewport: { width: 1440, height: 900 },
  });
  rp.on("dialog", (d) => d.accept());
  rp.on("pageerror", (e) => console.log(e.message));
  rp.setDefaultTimeout(9000);
  try {
    await rp.goto("http://127.0.0.1:18184");
    await rp.getByRole("button", {name:"표준 신청",exact:true}).click();
    const board = rp.locator("main>.board");
    await sheetNumber(board,n).click();
    const button = (name) => rp.getByRole("button", { name, exact: true });
    await board.getByLabel("연결검증 용어 선택").check();
    assert.ok(await board.getByLabel("검증코드 코드 선택").isDisabled());
    await button("선행 항목 포함").click();
    assert.ok(await board.getByLabel("연결검증 단어 선택").isChecked());
    await rp.screenshot({ path: ".local/retry-board.png" });
    await button("선택 수정 후 재신청").click();
    const modal = rp.locator("dialog.retrySheet[open]");
    const desc = modal.locator(".description textarea");
    await modal.getByLabel("새 신청서 제목").fill("정보 표준 단어·용어 보완");
    await modal
      .getByLabel("신청 내용")
      .fill("반려 사유에 따라 설명과 사용 기준을 보완했습니다.");
    await modal.locator(".side button").filter({ hasText: "단어" }).click();
    assert.equal(await desc.inputValue(), "수정 중 초안");
    await desc.fill("수정된 설명");
    await modal.locator(".side button").filter({ hasText: "용어" }).click();
    await desc.fill("보완한 용어 설명");
    await modal.locator(".reason").filter({ hasText: "단어 수정" }).waitFor();
    await desc.fill("");
    await modal.getByRole("button", { name: "임시저장", exact: true }).click();
    await modal.getByText(/임시저장 완료/).waitFor();
    const saved = (await send(path)).retry.data;
    assert.equal(saved.items.length, 2);
    assert.equal(saved.items.find((r) => r.origin === t.reqId).wordDesc, "");
    assert.equal((await send(path, null, reviewer)).retry.data, undefined);
    await send("sheets/retry-draft", saved, reviewer, 403);
    await send("sheets/retry-draft", { ...saved, revision: null }, writer, 409);
    await send("sheets/resubmit", saved, writer, 400);
    assert.equal((await send(path)).retry.data.revision, saved.revision);
    await desc.fill("보완한 용어 설명");
    await modal.getByRole("button", { name: "재신청 닫기" }).click();
    await modal.waitFor({ state: "hidden" });
    await send("sheets/retry-draft", saved, writer, 409);
    assert.equal((await send("sheets")).length, 1);
    await rp.reload();
    await button("표준 신청").click();
    await sheetNumber(board,n).click();
    await button("재신청 이어서 작성").waitFor();
    assert.equal(await board.locator(".items tbody input:checked").count(), 2);
    const latest = (await send(path)).retry.data;
    const retryDelete = "sheets/retry-draft/S:" + n + "/delete";
    await send(retryDelete, { revision: saved.revision }, writer, 409);
    await send(retryDelete, { revision: latest.revision }, reviewer, 403);
    const normal = await send("sheets/forms", {
      title: "일반 신청 초안",
      note: "별도 작업",
      ids: [],
      filter: "",
    });
    const showDrafts = async () => {
      await rp.reload();
      await button("표준 신청").click();
      await board.getByLabel("신청서 상태").selectOption("draft");
      const table = board.getByRole("table", { name: "신청서 목록" });
      await table.locator(".sub").filter({hasText:/^일반 신청/}).waitFor();
      await table.locator(".sub").filter({hasText:/^재신청/}).waitFor();
      assert.equal(await table.locator("tbody tr").count(), 2);
      await table.getByText("정보 표준 단어·용어 보완",{exact:true}).waitFor();
    };
    await showDrafts();
    await rp.screenshot({ path: ".local/mixed-drafts.png" });
    await board.locator(".listing tr").filter({hasText:"정보 표준 단어·용어 보완"}).getByRole("button",{name:"초안 삭제"}).click();
    await board.getByText(/재신청 초안을 삭제했습니다/).waitFor();
    const retained = await send(path);
    assert.equal(retained.retry.data, undefined);
    assert.equal(
      retained.rows.filter((r) => r.statusCd === "REJECTED").length,
      2,
    );
    assert.ok(retained.rows.find((r) => r.reqId === a.reqId).retryDraft);
    await send("sheets/retry-draft", { ...latest, revision: null });
    await showDrafts();
    await button("정보 표준 단어·용어 보완").click();
    assert.equal(
      await modal.getByLabel("새 신청서 제목").inputValue(),
      "정보 표준 단어·용어 보완",
    );
    assert.equal(
      await modal.getByLabel("신청 내용").inputValue(),
      "반려 사유에 따라 설명과 사용 기준을 보완했습니다.",
    );
    assert.equal(await desc.inputValue(), "보완한 용어 설명");
    await modal.locator(".side button").filter({ hasText: "단어" }).click();
    assert.equal(await desc.inputValue(), "수정된 설명");
    await modal.locator(".side button").filter({ hasText: "용어" }).click();
    await modal.locator(".reason").filter({ hasText: "단어 수정" }).waitFor();
    await rp.screenshot({ path: ".local/retry-edit.png" });
    await button("2건 재신청").click();
    await board.locator(".notice").filter({ hasText: "재신청 완료" }).waitFor();
    const remaining = (await send("sheets?overview=true")).filter(
      (r) => r.draft,
    );
    assert.deepEqual(
      remaining.map((r) => r.draft),
      [normal.draft],
    );
    await send("sheets/forms/" + normal.draft + "/delete", {
      revision: normal.revision,
    });
    console.log(
      "PASS mixed drafts, retry delete, source preservation, resume and isolated cleanup",
    );
    await button("정보 표준 단어·용어 보완").click();
    await board.locator(".items tbody tr").nth(1).waitFor();
    assert.equal(await board.locator(".items tbody tr").count(), 2);
    await verifyRetryComparison(
      rp,
      board,
      "단어",
      "수정된 설명",
      "retry-comparison-writer",
    );
  } catch (e) {
    await rp.screenshot({ path: ".local/retry-error.png" });
    throw e;
  } finally {
    await retryBrowser.close();
  }
  assert.equal((await send(path)).retry.data, undefined);
  console.log(
    "PASS retry draft incomplete save, auto close, reload, selection, active item, content, stale guard, isolation and submit cleanup",
  );
  const n2 = (await send("sheets"))[0].id;
  const newRows = (await send("sheets/" + n2)).rows;
  const tt = newRows.find((r) => r.wordId === t.wordId);
  assert.equal(tt.wordDesc, "보완한 용어 설명");
  assert.equal(
    newRows.find((r) => r.reqId === aa.reqId).wordDesc,
    "수정된 설명",
  );
  assert.equal(tt.detail.parts[0], aa.wordId);
  assert.equal(
    (await send(path)).rows.filter(
      (r) => r.retried && r.statusCd === "REJECTED",
    ).length,
    2,
  );
  await send("sheets/resubmit", request, writer, 409);
  console.log(
    "PASS board resubmission, draft reuse, rollback, permissions, references and duplicate guard",
  );
  await send("sheets/" + n2, null, alternate, 403);
  assert.equal(tt.retryComparison.origin, t.reqId);
  await onBoard(n2, async (page, board) =>
    verifyRetryComparison(
      page,
      board,
      "용어",
      "보완한 용어 설명",
      "retry-comparison-reviewer",
    ),
  );
  await act(n2, "APPROVE", [tt, aa]);
  assert.deepEqual(
    (await send("sheets/" + n2)).rows.find((r) => r.reqId === tt.reqId)
      .retryComparison,
    tt.retryComparison,
  );
  console.log(
    "PASS retry comparison applicant, reviewer, permission and post-approval history",
  );
  assert.ok(
    (await send("sheets/" + n2)).rows.every((x) => x.statusCd === "APPROVED"),
  );
  const change = (resource, r, applyType) =>
    send("sheets/add/" + resource, {
      ...r,
      applyType,
      reqId: undefined,
      refWordId: r.wordId,
      baseId: r.reqId,
      wordDesc: "검증 변경 내용",
    });
  const revision = await change(
    "terms",
    { ...tt, detail: { ...tt.detail, domainId: c.wordId } },
    "UPDATE",
  );
  const refSheet = await submit([revision]);
  const updatedTerm = (await send("sheets/" + refSheet, null, reviewer))
    .rows[0];
  assert.equal(updatedTerm.referenceNames[d.wordId], "검증영역");
  assert.equal(updatedTerm.referenceNames[c.wordId], "검증코드");
  await send("sheets/" + refSheet + "/process", {
    ids: [revision.reqId],
    action: "WITHDRAW",
  });
  const delWord = await change("words", aa, "DELETE");
  await submit([delWord], 400);
  const delTerm = await change("terms", tt, "DELETE");
  const update = await change(
    "domains",
    { ...d, detail: { ...d.detail, length: 32 } },
    "UPDATE",
  );
  const updateCode = await change(
    "codes",
    {
      ...c,
      detail: {
        ...c.detail,
        values: [{ ...c.detail.values[0], name: "시작" }],
      },
    },
    "UPDATE",
  );
  const created = await add("words", "시험항목", "ZQA");
  const mixed = await submit([delWord, delTerm, update, created, updateCode]);
  await act(mixed, "APPROVE", [delWord], 400);
  await onBoard(mixed, async (page, board, button) => {
    await board.getByLabel("검증영역 도메인 선택").check();
    await button("변경 비교").click();
    const compare = board.locator("dialog.comparison[open]");
    await compare.getByText("신청서 검증 항목", { exact: true }).waitFor();
    await compare.getByText("검증 변경 내용", { exact: true }).waitFor();
    const length = compare.locator("tr").filter({ hasText: "길이" });
    assert.deepEqual(await length.locator("td").allTextContents(), [
      "길이",
      "10",
      "32",
    ]);
    await page.screenshot({ path: ".local/direct-compare.png" });
    await button("비교 닫기").click();
    await board.getByLabel("검증코드 코드 선택").check();
    await button("변경 비교").click();
    await compare.getByText("개시", { exact: true }).waitFor();
    await compare.getByText("시작", { exact: true }).waitFor();
    await button("비교 닫기").click();
    await board.getByLabel("현재 영역 전체 선택").check();
    await button("선택 승인").click();
    await board.getByText(/5건 승인 처리 완료/).waitFor();
  });
  const history = (await send("sheets/" + mixed)).rows.find(
    (r) => r.reqId === update.reqId,
  );
  assert.equal(
    history.changes.find((c) => c.field === "wordDesc").before,
    "신청서 검증 항목",
  );
  console.log(
    "PASS direct approval, rejection, dependencies, counts, revision comparison",
  );
  assert.equal(
    (await send("sheets/" + mixed)).rows.filter((r) => r.statusCd === "EXPIRED")
      .length,
    2,
  );
  const res = (await send("sheets")).find((h) => h.id === mixed);
  assert.equal(res.approved, 5);
  const undone = await add("words", "철회검증", "WCXL");
  const last = await submit([undone]);
  await send("sheets/" + last + "/process", {
    ids: [undone.reqId],
    action: "WITHDRAW",
  });
  const lastHeader = (await send("sheets"))[0];
  assert.equal(lastHeader.withdrawn, 1);
  assert.equal(lastHeader.waiting, 0);
  const secondBrowser = await chromium.launch({ channel: "chrome" });
  try {
    const w = await secondBrowser.newPage({
      viewport: { width: 1440, height: 900 },
    });
    w.setDefaultTimeout(10000);
    await w.goto("http://127.0.0.1:18184");
    await w.getByRole("button", {name:"표준 신청",exact:true}).click();
    const board = w.locator("main>.board");
    await sheetNumber(board,n).click();
    await board.locator(".items tbody tr").filter({ hasText: "용어" }).click();
    await board.getByText("반려 사유 · 단어 수정").waitFor();
    await w.screenshot({ path: ".local/board-result.png" });
    await closeDetail(board);
    await board.getByLabel("신청서 상태").selectOption("rejected");
    assert.equal(
      await board.locator("article:first-child tbody tr").count(),
      1,
    );
    await board.getByLabel("신청서 검색").fill("존재하지않는제목");
    await board.getByText("검색 결과가 없습니다.").waitFor();
    assert.equal(await board.locator(".items tbody tr").count(), 0);
  } finally {
    await secondBrowser.close();
  }
  const original = await add("words", "차수검증", "HRND");
  const firstSheet = await submit([original]);
  const historyURL = (r) => "sheets/history/" + r.reqId;
  const rejectRound = (id, r, reason) =>
    send(
      "sheets/" + id + "/process",
      { action: "REJECT", ids: [r.reqId], reason, steps: { [r.reqId]: 1 } },
      reviewer,
    );
  async function another(sheet, r, wordDesc, title) {
    const id = await send("sheets/resubmit", {
      sheet,
      title,
      note: wordDesc,
      items: [{ ...retryItem(r), wordDesc }],
    });
    return [id, (await send("sheets/" + id)).rows[0]];
  }
  await rejectRound(firstSheet, original, "사용 목적을 작성해 주세요");
  const [mid, middle] = await another(
    firstSheet,
    original,
    "조회 시 사용",
    "조회를 위한 표준단어 등록",
  );
  await rejectRound(mid, middle, "조회 대상을 구체적으로 작성해 주세요");
  const [lastSheet, finalItem] = await another(
    mid,
    middle,
    "고객 정보 조회 시 사용",
    "고객 조회 표준단어 등록",
  );
  await send(historyURL(finalItem), null, alternate, 403);
  await onBoard(lastSheet, async (page, board, button) => {
    await button("전체 이력").click();
    const modal = page.getByRole("dialog", { name: "전체 신청 이력" });
    await modal.getByText("조회 시 사용", { exact: true }).first().waitFor();
    await modal.getByLabel("비교 기준 차수").selectOption("0");
    await modal.getByText("신청서 검증 항목", { exact: true }).waitFor();
    await modal.getByLabel("이력 닫기").click();
  });
  await act(lastSheet, "APPROVE", [finalItem]);
  const chain = await send(historyURL(original));
  assert.deepEqual(
    chain.map((r) => r.sheet),
    [firstSheet, mid, lastSheet],
  );
  assert.deepEqual(
    chain.map((r) => r.status),
    ["REJECTED", "REJECTED", "APPROVED"],
  );
  assert.deepEqual(
    chain.map((r) => r.fields.wordDesc),
    ["신청서 검증 항목", "조회 시 사용", "고객 정보 조회 시 사용"],
  );
  assert.deepEqual(chain, await send(historyURL(middle)));
  assert.deepEqual(chain, await send(historyURL(finalItem)));
  assert.equal((await send(historyURL(update))).length, 1);
  const view = await chromium.launch({ channel: "chrome" });
  try {
    const page = await view.newPage({ viewport: { width: 1440, height: 900 } });
    page.setDefaultTimeout(9000);
    await page.goto("http://127.0.0.1:18184");
    await page.getByRole("button", {name:"표준 신청",exact:true}).click();
    const board = page.locator("main>.board");
    await sheetNumber(board,firstSheet).click();
    await board.getByRole("button", { name: "전체 이력", exact: true }).click();
    const modal = page.getByRole("dialog", { name: "전체 신청 이력" });
    await modal
      .getByText("2차 반려 사유 · 조회 대상을 구체적으로 작성해 주세요", {
        exact: true,
      })
      .waitFor();
    await modal
      .locator("td")
      .filter({ hasText: "고객 정보 조회 시 사용" })
      .first()
      .waitFor();
    const cards = modal.locator(".history-nav button");
    const top = await cards.first().boundingBox();
    const bottom = await cards.last().boundingBox();
    assert.ok(top.width > 190 && bottom.y > top.y + top.height);
    assert.ok((await modal.locator("table").boundingBox()).width > 600);
    await page.screenshot({ path: ".local/full-history.png" });
    await modal.getByRole("button", { name: /2차 재신청/ }).click();
    await modal
      .getByText("1차 반려 사유 · 사용 목적을 작성해 주세요", { exact: true })
      .waitFor();
    await modal.getByRole("button", { name: /1차 최초 신청/ }).click();
    await modal.getByText("신청서 검증 항목", { exact: true }).waitFor();
  } finally {
    await view.close();
  }
  const alpha = await add("words", "회원번호", "MBNO");
  const beta = await add("words", "가입일자", "JNDT");
  const gamma = await add("words", "고객등급", "CSTGRD");
  const delta = await add("words", "관리부서", "MNGDPT");
  const originalSheet = await send("sheets", {
    title: "회원 관리 표준 정비",
    note: "회원 정보 표준화",
    ids: ids([alpha, beta, gamma, delta]),
  });
  const trailPath = (id) => "sheets/" + id + "/history";
  await send(trailPath(originalSheet), null, alternate, 403);
  await act(originalSheet, "APPROVE", [alpha]);
  await rejectRound(originalSheet, beta, "일자 표기 기준 보완");
  await rejectRound(originalSheet, gamma, "등급 기준 명시");
  await rejectRound(originalSheet, delta, "담당 조직을 명시해 주세요");
  const pair = await send("sheets/resubmit", {
    sheet: originalSheet,
    title: "회원 속성 정의 보완",
    note: "일자와 등급 정의 보완",
    items: [retryItem(beta), retryItem(gamma)],
  });
  const pairRows = (await send("sheets/" + pair)).rows;
  const day = pairRows.find((r) => r.wordId === beta.wordId),
    grade = pairRows.find((r) => r.wordId === gamma.wordId);
  const [dept, deptItem] = await another(
    originalSheet,
    delta,
    "고객 관리 담당 부서",
    "관리 부서 정의 보완",
  );
  await act(pair, "APPROVE", [day]);
  await rejectRound(pair, grade, "등급별 적용 범위를 추가해 주세요");
  const countsFor = async () =>
    (await send("sheets?overview=true")).find(
      (r) => r.id === originalSheet && !r.draft,
    ).outcomes;
  assert.deepEqual(await countsFor(), {
    resubmitted: 3,
    final_approved: 2,
    unretried: 1,
    progressing: 1,
    final_withdrawn: 0,
  });
  await send("sheets/outcomes?sheet=" + originalSheet, null, alternate, 403);
  const metricsBrowser = await chromium.launch({ channel: "chrome" });
  const mp = await metricsBrowser.newPage({
    viewport: { width: 1440, height: 900 },
  });
  mp.setDefaultTimeout(8000);
  try {
    await mp.goto("http://127.0.0.1:18184");
    await mp.getByRole("button", {name:"표준 신청",exact:true}).click();
    const board = mp.locator("main>.board");
    const entry = board
      .getByRole("table", { name: "신청서 목록" })
      .locator("tr")
      .filter({ hasText: "회원 관리 표준 정비" });
    const items = board.locator(".items tbody tr");
    async function verifyCount(label, n, names) {
      if(await board.locator("dialog.sheetDetail[open]").count())await closeDetail(board);
      await entry
        .getByRole("button", { name: label + " " + n + "건", exact: true })
        .click();
      if (n) await items.nth(n - 1).waitFor();
      else await board.getByText("해당 조건에 맞는 항목이 없습니다.").waitFor();
      const actual = await items.locator("strong").allTextContents();
      assert.deepEqual(actual.sort(), names.sort());
    }
    await verifyCount("최종 승인", 2, ["회원번호", "가입일자"]);
    await verifyCount("결재 진행", 1, ["관리부서"]);
    await verifyCount("철회", 0, []);
    await verifyCount("반려 후 미재신청", 1, ["고객등급"]);
    await board
      .locator(".outcome")
      .getByText(/등급별 적용 범위/)
      .waitFor();
    await verifyCount("재신청", 3, ["가입일자", "고객등급", "관리부서"]);
    await items.filter({ hasText: "고객등급" }).click();
    await mp.screenshot({ path: ".local/sheet-counts.png" });
    await board.getByRole("button", { name: "건수 필터 해제" }).click();
    await items.nth(3).waitFor();
  } catch (e) {
    await mp.screenshot({ path: ".local/counts-error.png" });
    throw e;
  } finally {
    await metricsBrowser.close();
  }
  console.log(
    "PASS applicant outcome metrics and drilldown, zero results, reset, pending and permission",
  );
  const [gradeSheet, gradeItem] = await another(
    pair,
    grade,
    "회원 등급별 혜택 적용 범위",
    "고객 등급 기준 확정",
  );
  await act(dept, "APPROVE", [deptItem]);
  await onBoard(gradeSheet, async (page, board, button) => {
    await button("신청서 전체 이력").click();
    const trail = page.getByRole("dialog", { name: "신청서 전체 이력" });
    await trail.getByText("고객등급", { exact: true }).waitFor();
    assert.equal(await trail.locator("tbody tr").count(), 1);
    await trail.getByRole("button", { name: "신청서 이력 닫기" }).click();
  });
  const during = (await send(trailPath(originalSheet))).items;
  assert.equal(during.filter((p) => p.at(-1).status === "APPROVED").length, 3);
  await act(gradeSheet, "APPROVE", [gradeItem]);
  const paths = (await send(trailPath(originalSheet))).items;
  assert.equal(paths.length, 4);
  assert.deepEqual(await countsFor(), {
    resubmitted: 3,
    final_approved: 4,
    unretried: 0,
    progressing: 0,
    final_withdrawn: 0,
  });
  const routeFor = (r) =>
    paths.find((p) => p[0].id === r.reqId).map((h) => h.sheet);
  assert.deepEqual(routeFor(alpha), [originalSheet]);
  assert.deepEqual(routeFor(beta), [originalSheet, pair]);
  assert.deepEqual(routeFor(gamma), [originalSheet, pair, gradeSheet]);
  assert.deepEqual(routeFor(delta), [originalSheet, dept]);
  assert.ok(paths.every((p) => p.at(-1).status === "APPROVED"));
  const trailBrowser = await chromium.launch({ channel: "chrome" });
  try {
    const page = await trailBrowser.newPage({
      viewport: { width: 1440, height: 900 },
    });
    page.setDefaultTimeout(9000);
    await page.goto("http://127.0.0.1:18184");
    await page.getByRole("button", {name:"표준 신청",exact:true}).click();
    const board = page.locator("main>.board");
    await sheetNumber(board,originalSheet).click();
    await board.getByRole("button", { name: "신청서 전체 이력" }).click();
    const trail = page.getByRole("dialog", { name: "신청서 전체 이력" });
    const pairEdge = trail.locator(
      '[data-link="' + originalSheet + "-" + pair + '"]',
    );
    await pairEdge.click();
    const pairDetails = trail.locator(".flowDetails>table>tbody>tr");
    assert.equal(await pairDetails.count(), 2);
    await pairDetails.filter({ hasText: "가입일자" }).click();
    assert.equal(await trail.locator(".sheetNode.lit").count(), 2);
    assert.equal(await trail.locator("path.lit").count(), 1);
    await pairDetails.filter({ hasText: "고객등급" }).press("Enter");
    assert.equal(await trail.locator(".sheetNode.lit").count(), 3);
    assert.equal(await trail.locator("path.lit").count(), 2);
    await trail.getByRole("button", { name: "강조 해제" }).click();
    assert.equal(await pairDetails.count(), 2);
    await trail.getByRole("button", { name: "필터 해제" }).click();
    assert.equal(await pairEdge.getAttribute("aria-pressed"), "false");
    await trail
      .getByRole("button", { name: "항목별 신청 경로", exact: true })
      .click();
    await trail.getByRole("button", { name: /최종 승인\s*4/ }).waitFor();
    await page.screenshot({ path: ".local/sheet-trail.png" });
    await trail
      .getByRole("button", { name: "#" + pair + " · 2건", exact: true })
      .click();
    assert.equal(await trail.locator("tbody tr").count(), 2);
    await trail.getByRole("searchbox").fill("고객등급");
    assert.equal(await trail.locator("tbody tr").count(), 1);
    await trail.getByRole("button", { name: "전체 이력", exact: true }).click();
    await page
      .getByRole("dialog", { name: "전체 신청 이력" })
      .getByText(/2차 반려 사유 · 등급별/)
      .waitFor();
  } finally {
    await trailBrowser.close();
  }
  const joinA = await add("words", "납부일자", "PAYDT");
  const joinB = await add("words", "납부금액", "PAYAMT");
  const joinC = await add("words", "납부방법", "PAYMTD");
  const rootSheet = await send("sheets", {
    title: "납부 표준 정비",
    note: "통합 검토",
    ids: ids([joinA, joinB, joinC]),
  });
  await act(rootSheet, "REJECT", [joinA, joinB, joinC]);
  const [leftId, leftItem] = await another(
    rootSheet,
    joinA,
    "납부가 이뤄진 일자",
    "납부일자 보완",
  );
  const [rightId, rightItem] = await another(
    rootSheet,
    joinB,
    "실제 납부한 금액",
    "납부금액 보완",
  );
  await rejectRound(leftId, leftItem, "일자 기준을 명시해 주세요");
  await rejectRound(rightId, rightItem, "금액 단위를 명시해 주세요");
  const unrelated = await add("words", "제외항목", "XITEM");
  const otherId = await submit([unrelated]);
  await rejectRound(otherId, unrelated, "확인 필요");
  const invalidMix = {
    sheet: rootSheet,
    title: "다른 원 신청서",
    note: "",
    items: [retryItem(leftItem), retryItem(unrelated)],
    active: leftItem.reqId,
  };
  await send("sheets/retry-draft", invalidMix, writer, 400);
  await send("sheets/resubmit", invalidMix, writer, 400);
  const joinBrowser = await chromium.launch({ channel: "chrome" });
  const jp = await joinBrowser.newPage({
    viewport: { width: 1440, height: 900 },
  });
  jp.setDefaultTimeout(10000);
  jp.on("dialog", (d) => d.accept());
  try {
    await jp.goto("http://127.0.0.1:18184");
    await jp.getByRole("button", {name:"표준 신청",exact:true}).click();
    const board = jp.locator("main>.board");
    const entry = board
      .getByRole("table", { name: "신청서 목록" })
      .locator("tr")
      .filter({ hasText: "납부 표준 정비" });
    const metric = entry.getByRole("button", {
      name: "반려 후 미재신청 3건",
      exact: true,
    });
    await metric.click();
    const items = board.locator(".items");
    await items.getByLabel("납부일자 단어 선택").check();
    await items.getByLabel("납부금액 단어 선택").check();
    assert.ok(
      (await items.getByRole("columnheader", { name: "항목명" }).boundingBox())
        .width > 120,
    );
    await jp.screenshot({ path: ".local/combined-selection.png" });
    await board.getByRole("button", { name: "선택 수정 후 재신청" }).click();
    const modal = jp.locator("dialog.retrySheet[open]");
    await modal.getByLabel("새 신청서 제목").fill("납부 기준 통합 보완");
    await modal
      .getByLabel("신청 내용")
      .fill("납부 기준과 단위를 보완했습니다.");
    const edit = async (name) =>
      modal.locator(".side button").filter({ hasText: name }).click();
    const desc = modal.locator(".description textarea");
    await edit("납부일자");
    await desc.fill("입금 처리 완료일");
    await edit("납부금액");
    await desc.fill("원 단위 납부금액");
    await jp.screenshot({ path: ".local/combined-editor.png" });
    await modal.getByRole("button", { name: "임시저장", exact: true }).click();
    await modal.getByText(/임시저장 완료/).waitFor();
    await modal.getByRole("button", { name: "재신청 닫기" }).click();
    await modal.waitFor({ state: "hidden" });
    await jp.reload();
    await jp.getByRole("button",{name:"표준 신청",exact:true}).click();
    await metric.click();
    await board.getByRole("button", { name: "재신청 이어서 작성" }).waitFor();
    assert.equal(await items.locator("tbody input:checked").count(), 2);
    await closeDetail(board);
    await board.getByLabel("신청서 상태").selectOption("draft");
    await board
      .getByRole("button", { name: "이어서 작성", exact: true })
      .click();
    assert.equal(await desc.inputValue(), "원 단위 납부금액");
    await edit("납부일자");
    assert.equal(await desc.inputValue(), "입금 처리 완료일");
    await modal.getByRole("button", { name: "2건 재신청" }).click();
    await board.locator(".notice").filter({ hasText: "재신청 완료" }).waitFor();
  } catch (e) {
    await jp.screenshot({ path: ".local/combined-error.png" });
    throw e;
  } finally {
    await joinBrowser.close();
  }
  const merged = (await send("sheets")).find(
    (r) => r.title === "납부 기준 통합 보완",
  );
  assert.equal(merged.total, 2);
  const combined = (await send("sheets/" + merged.id)).rows;
  assert.deepEqual(
    combined.map((r) => r.retryComparison.sheet).sort(),
    [leftId, rightId].sort(),
  );
  assert.equal((await send("sheets/" + rootSheet)).retry.data, undefined);
  await send(
    "sheets/resubmit",
    { ...invalidMix, items: [retryItem(leftItem), retryItem(rightItem)] },
    writer,
    409,
  );
  await act(merged.id, "APPROVE", combined);
  const summary = (await send("sheets?overview=true")).find(
    (r) => r.id === rootSheet,
  ).outcomes;
  assert.equal(summary.unretried, 1);
  assert.equal(summary.final_approved, 2);
  assert.equal(
    (await send(trailPath(rootSheet))).items.filter(
      (p) => p.at(-1).sheet === merged.id,
    ).length,
    2,
  );
  const graphReport = await send(trailPath(leftId));
  assert.equal(new Set(graphReport.flow.map((h) => h.sheet)).size, 4);
  assert.ok(!graphReport.flow.some((h) => h.sheet === otherId));
  const flowBrowser = await chromium.launch({ channel: "chrome" });
  const fp = await flowBrowser.newPage({
    viewport: { width: 1440, height: 900 },
  });
  fp.setDefaultTimeout(9000);
  try {
    await fp.goto("http://127.0.0.1:18184");
    await fp.getByRole("button", {name:"표준 신청",exact:true}).click();
    const board = fp.locator("main>.board");
    await sheetNumber(board,leftId).click();
    await board.getByRole("button", { name: "신청서 전체 이력" }).click();
    const trail = fp.getByRole("dialog", { name: "신청서 전체 이력" });
    const node = (id) =>
      trail.getByRole("button", { name: new RegExp("^신청서 #" + id + " ") });
    await node(leftId).waitFor();
    assert.equal(await trail.locator(".sheetNode").count(), 4);
    const svgSize = await trail.locator("svg.links").boundingBox();
    assert.ok(
      svgSize.width > 900 && svgSize.height > 270,
      JSON.stringify(svgSize),
    );
    for (const link of await trail.locator("[data-link] text").all())
      assert.ok(await link.isVisible());
    await trail.getByRole("button", { name: "전체 맞춤", exact: true }).click();
    await trail.getByRole("button", { name: "기본 배율", exact: true }).click();
    const edges = await trail
      .locator("[data-link]")
      .evaluateAll((els) => els.map((el) => el.dataset.link).sort());
    assert.deepEqual(
      edges,
      [
        rootSheet + "-" + leftId,
        rootSheet + "-" + rightId,
        leftId + "-" + merged.id,
        rightId + "-" + merged.id,
      ].sort(),
    );
    const rows = trail
      .getByRole("table", { name: "신청서별 처리 내역" })
      .locator("tbody tr");
    await node(rootSheet).click();
    assert.equal(await rows.count(), 3);
    await rows
      .filter({ hasText: "납부일자" })
      .getByRole("button", { name: "#" + leftId, exact: true })
      .click();
    assert.equal(await rows.count(), 1);
    await rows.getByText("일자 기준을 명시해 주세요").waitFor();
    await node(rightId).click();
    await rows.getByText("금액 단위를 명시해 주세요").waitFor();
    await node(merged.id).click();
    assert.equal(await rows.count(), 2);
    assert.equal(await rows.getByText("승인", { exact: true }).count(), 2);
    await fp.screenshot({ path: ".local/sheet-flow.png" });
    const segment = (a, b) =>
      trail.locator('[data-link="' + a + "-" + b + '"]');
    await segment(leftId, merged.id).click();
    assert.equal(await rows.count(), 1);
    await rows.getByText("납부일자", { exact: true }).click();
    assert.equal(
      await node(rightId).evaluate((el) => el.classList.contains("lit")),
      false,
    );
    assert.equal(await trail.locator(".sheetNode.lit").count(), 3);
    assert.equal(await trail.locator("path.lit").count(), 2);
    assert.equal(
      await trail.locator(".pathText").textContent(),
      "#" + rootSheet + " → #" + leftId + " → #" + merged.id,
    );
    await fp.screenshot({ path: ".local/flow-trace.png" });
    const panel = trail.getByRole("region", { name: "선택 항목 차수별 비교" });
    const compareRow = panel
      .locator("tbody tr")
      .filter({ hasText: "설명" })
      .first();
    await node(merged.id).click();
    await panel.getByText("입금 처리 완료일", { exact: true }).waitFor();
    assert.deepEqual(await compareRow.locator("td").allTextContents(), [
      "설명",
      "납부가 이뤄진 일자",
      "입금 처리 완료일",
    ]);
    await node(rootSheet).click();
    await panel.getByText("1차 제출값", { exact: true }).waitFor();
    await panel.locator(".roundNote").getByText("통합 검토").waitFor();
    assert.equal(await panel.locator(".reasonBox").count(), 1);
    await node(leftId).click();
    await panel.getByText("2차 제출값", { exact: true }).waitFor();
    assert.equal(await panel.locator(".reasonBox").count(), 2);
    assert.deepEqual(await compareRow.locator("td").allTextContents(), [
      "설명",
      "신청서 검증 항목",
      "납부가 이뤄진 일자",
    ]);
    await panel.getByLabel("동일 항목 포함").check();
    await panel.getByText("이름", { exact: true }).waitFor();
    assert.equal(await trail.locator("path.lit").count(), 2);
    await panel.getByRole("button", { name: "항목 목록" }).click();
    assert.equal(await rows.count(), 1);
    await segment(rootSheet, rightId).press("Enter");
    assert.equal(await rows.count(), 1);
    await rows.getByText("납부금액", { exact: true }).click();
    assert.equal(
      await trail.locator(".pathText").textContent(),
      "#" + rootSheet + " → #" + rightId + " → #" + merged.id,
    );
    await node(merged.id).click();
    await panel.getByText("3차 제출값", { exact: true }).waitFor();
    assert.deepEqual(await compareRow.locator("td").allTextContents(), [
      "설명",
      "실제 납부한 금액",
      "원 단위 납부금액",
    ]);
    await panel
      .locator(".reasonBox")
      .getByText(/금액 단위를 명시/)
      .waitFor();
    assert.ok(
      (await panel.locator(".roundNote").innerText()).includes(
        "납부 기준과 단위를 보완했습니다.",
      ),
    );
    assert.equal(await trail.locator(".sheetNode.lit").count(), 3);
    assert.equal(await trail.locator("path.lit").count(), 2);
    assert.equal(await trail.locator(".sheetNode.inspecting").count(), 1);
    await fp.screenshot({ path: ".local/flow-round.png" });
    await trail.getByRole("button", { name: "강조 해제" }).click();
    await node(merged.id).click();
    assert.equal(await rows.count(), 2);
    assert.equal(await trail.locator(".pathText").count(), 0);
    console.log(
      "PASS inline flow comparison, original, rejected, merged previous revisions, reasons and return",
    );
    console.log(
      "PASS edge filtering, two-item split, merged item trace in both directions, keyboard and reset",
    );
    await rows
      .first()
      .getByRole("button", { name: "전체 이력", exact: true })
      .click();
    await fp
      .getByRole("dialog", { name: "전체 신청 이력" })
      .getByText(/2차 반려 사유/)
      .waitFor();
  } catch (e) {
    await fp.screenshot({ path: ".local/flow-error.png" });
    throw e;
  } finally {
    await flowBrowser.close();
  }
  console.log(
    "PASS split and merged flow diagram, sibling navigation, sheet decisions, round details",
  );
  console.log(
    "PASS combined retry from different sheets, isolation, draft resume, direct origins, duplicate guard and approvals",
  );
  console.log(
    "PASS sheet paths, split retries, multiple rounds, filters, detail and final approval",
  );
  console.log(
    "PASS full history, two rejections, final approval, applicant, reviewer and arbitrary comparison",
  );
  console.log(
    "PASS sheet status, section navigation, pending ownership and counts",
  );
  console.log(
    "PASS mixed sheet, rollback, partial decisions, dependency checks, retry, approval order",
  );
}
import {chooseMenu} from "./nav-test-utils.mjs";
