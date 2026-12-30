import { chromium } from "playwright-core";
import assert from "node:assert/strict";
export async function testRouting(
  send,
  writer,
  reviewer,
  inspector,
  admin,
  url,
) {
  const types = "settings/request-types",
    lines = "settings/request-lines";
  const initial = await send(types, null, admin);
  assert.equal(
    initial.types.find((t) => t.code === "STANDARD").targets.length,
    6,
  );
  const type = {
    code: "BIZ",
    name: "업무신청",
    enabled: true,
    revision: 0,
    targets: ["WORD"],
  };
  await send(types, type, writer, 403);
  await send(types, type, admin);
  await send(types, { ...type, revision: 1 }, admin);
  await send(types, { ...type, revision: 1 }, admin, 409);
  const add = async (wordNm, engAbbrNm) =>
    send("sheets/add/words", {
      wordNm,
      engAbbrNm,
      engNm: "Verification",
      classYn: "N",
      detail: {},
      applyType: "NEW",
      wordDesc: "검증용 표준 단어",
      stdDivCd: "INFO",
    });
  const a = await add("결재시험", "AROUT");
  const form = {
    title: "결재라인 확인",
    note: "검증용",
    ids: [a.reqId],
    requestType: "BIZ",
  };
  await send("sheets", { ...form, requestType: "MODEL" }, writer, 400);
  const browser = await chromium.launch({ channel: "chrome" }),
    p = await browser.newPage({ viewport: { width: 1440, height: 900 } });
  p.setDefaultTimeout(10000);
  p.on("dialog", (d) => d.accept());
  p.on("pageerror", (e) => console.log(e.message));
  const click = (name) => p.getByRole("button", { name, exact: true }).click();
  try {
    await p.goto(new URL("/?login=1", url).href);
    await p.getByLabel("아이디").waitFor();
    assert.equal(await p.title(), "AiM | Ai MetaData Management System");
    assert.ok(await p.locator(".logo img").evaluate((e) => e.naturalWidth > 0));
    await p.screenshot({ path: ".local/aim-login.png" });
    await click("비밀번호 보기");
    assert.equal(await p.locator("#aim-pass").getAttribute("type"), "text");
    await click("개발 계정 사용");
    await p.getByLabel("개발 계정 전환").selectOption("admin");
    await click("관리자");
    await click("신청유형 관리");
    await p.locator(".typeList button").filter({ hasText: "업무신청" }).click();
    await p.getByLabel("결재라인 표준사전").selectOption("INFO");
    await p.getByLabel("결재라인 원본").selectOption("review");
    await p.getByLabel("결재라인 이름").fill("검토 후 승인");
    await click("결재라인 게시");
    await p.getByText("선택 가능한 결재라인을 게시했습니다.").waitFor();
    await p.screenshot({ path: ".local/aim-types.png" });
    const lineId = (await send(types, null, admin)).lines[0].id;
    const opts = await send("request-options", [{ div: "INFO", kind: "WORD" }]);
    const stages = opts.lines.find((l) => l.id === lineId).stages;
    assert.ok(
      stages
        .find((s) => s.type === "AGREE")
        .candidates.some((n) => n.includes("(inspector)")),
    );
    assert.ok(
      stages
        .find((s) => s.type === "APPROVE")
        .actors.includes("권한 · 표준승인"),
    );
    await send(
      "sheets",
      { ...form, requestType: "STANDARD", lineId },
      writer,
      400,
    );
    await p.getByLabel("개발 계정 전환").selectOption("writer");
    await chooseMenu(p,"표준 신청");
    await click("신청서 작성");
    const sheet = p.locator(".sheet[open]");
    await sheet.getByLabel("신청서 제목").fill(form.title);
    await sheet
      .getByRole("combobox", { name: "신청유형", exact: true })
      .selectOption("MODEL");
    await sheet.getByText(/현재 신청 가능한 항목/).waitFor();
    assert.ok(
      await sheet.getByRole("button", { name: "신청서 제출" }).isDisabled(),
    );
    await sheet
      .getByRole("combobox", { name: "신청유형", exact: true })
      .selectOption("BIZ");
    await sheet
      .getByRole("combobox", { name: "결재라인", exact: true })
      .selectOption(lineId);
    await sheet.locator(".strip .AGREE").waitFor();
    await p.screenshot({ path: ".local/aim-form.png" });
    await click("전체 흐름");
    await p
      .locator(".who")
      .getByText(/inspector/)
      .waitFor();
    await p.screenshot({ path: ".local/aim-flow.png" });
    await click("결재라인 닫기");
    await sheet.getByRole("button", { name: "임시저장", exact: true }).click();
    await sheet.getByText(/임시저장 완료/).waitFor();
    const d = (await send("sheets?overview=true")).find((t) => t.draft);
    assert.equal((await send("sheets/forms/" + d.draft)).header.lineId, lineId);
    await click("신청서 제출");
    await sheet.getByText(/제출 완료/).waitFor();
    const id = (await send("sheets"))[0].id;
    const submitted = await send("sheets/" + id);
    assert.equal(submitted.header.typeName, type.name);
    assert.equal(submitted.header.lineName, "검토 후 승인");
    const process = (sheet, req, who, step, action = "APPROVE") =>
      send(
        "sheets/" + sheet + "/process",
        { ids: [req], action, reason: "수정 요청", steps: { [req]: step } },
        who,
      );
    await process(id, a.reqId, inspector, 1, "REJECT");
    const retry = {
      sheet: id,
      requestType: type.code,
      lineId,
      title: "결재선 재신청",
      note: "수정",
      active: a.reqId,
      items: [
        {
          origin: a.reqId,
          wordNm: a.wordNm,
          engNm: a.engNm,
          engAbbrNm: a.engAbbrNm,
          classYn: a.classYn,
          wordDesc: "정정한 설명입니다",
          detail: { parts: [], classifiers: [], sources: [], values: [] },
        },
      ],
    };
    const saved = (await send("sheets/retry-draft", retry)).data;
    assert.equal(saved.lineId, lineId);
    const again = await send("sheets/resubmit", saved);
    const req = (await send("sheets/" + again)).rows[0].reqId;
    await send(lines + "/" + lineId + "/disable", {}, admin);
    const activeType = async () => {
      const progress = await send("sheets/progress/" + req);
      return progress.stages.find(stage => stage.id === progress.active)?.type;
    };
    assert.equal(await activeType(), "AGREE");
    await process(again, req, inspector, 1);
    assert.equal(await activeType(), "APPROVE");
    await process(again, req, reviewer, 2);
    assert.equal(await activeType(), undefined);
    assert.equal((await send("sheets/" + again)).rows[0].statusCd, "APPROVED");
    const b = await add("결재시험후속", "AROUX");
    await send("sheets", { ...form, lineId, ids: [b.reqId] }, writer, 400);
    console.log(
      "PASS AiM login, type permissions, preview, submission, rejection, retry, withdrawal of named option and in-flight approval",
    );
  } catch (e) {
    await p.screenshot({ path: ".local/aim-failed.png" });
    throw e;
  } finally {
    await browser.close();
  }
}
import {chooseMenu} from "./nav-test-utils.mjs";
