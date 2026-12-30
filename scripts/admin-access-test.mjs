import { chromium } from "playwright-core";
import assert from "node:assert/strict";

export async function testAccess(send, writer, reviewer, admin, url) {
  const grant = "settings/users/admin";
  const check = (who) => send("session", null, who);
  assert.equal((await check(writer)).canAdmin, false);
  assert.equal((await check(admin)).canAdmin, true);
  await send("settings", null, writer, 403);
  await send(grant, { login: "writer", enabled: true }, writer, 403);
  await send(grant, { login: "admin", enabled: false }, admin, 400);
  const browser = await chromium.launch({ channel: "chrome" });
  const errors = [];
  async function launch() {
    const p = await browser.newPage({ viewport: { width: 1440, height: 900 } });
    p.setDefaultTimeout(12000);
    p.on("pageerror", (e) => errors.push(e.message));
    p.on("dialog", (d) => d.accept());
    await p.goto(new URL("/", url).href);
    await p.getByLabel("개발 계정 전환").waitFor();
    return p;
  }
  const button = (p, name) => p.getByRole("button", { name, exact: true });
  const click = (p, name) => button(p, name).click();
  try {
    const user = await launch(),
      manager = await launch();
    assert.equal(await button(user, "관리자").count(), 0);
    await chooseMenu(user, "표준 신청");
    await click(user, "신청항목추가");
    await user.locator("#wordNm").fill("권한검증");
    await manager.getByLabel("개발 계정 전환").selectOption("admin");
    await click(manager, "관리자");
    await click(manager, "역할 관리");
    await click(manager, "역할 추가");
    await manager.getByLabel("역할명").fill("검증 승인");
    await click(manager, "권한 추가");
    await manager
      .getByLabel("업무 권한", { exact: true })
      .selectOption("STANDARD_APPROVE");
    await manager.getByLabel("적용 범위").selectOption("DIV");
    await manager.getByLabel("적용 대상").selectOption("INFO");
    await manager.keyboard.press("Control+s");
    await manager.locator(".access [role=status]").waitFor();
    await click(manager, "사용자별 역할");
    await manager
      .locator(".directory button")
      .filter({ hasText: "writer" })
      .click();
    await click(manager, "역할 배정");
    await manager
      .getByLabel("배정 역할")
      .last()
      .selectOption({ label: "검증 승인" });
    await click(manager, "설정 저장");
    await manager.locator(".access [role=status]").waitFor();
    await manager.screenshot({ path: ".local/role-editor.png" });
    assert.deepEqual((await check(writer)).reviewDivisions, ["INFO"]);
    assert.ok((await check(writer)).canRequest);
    await click(manager, "권한 변경 이력");
    await manager.locator(".access tbody tr").nth(1).waitFor();
    await click(manager, "계정·권한 관리");
    const row = manager
      .locator(".accounts tbody tr")
      .filter({ hasText: "writer" });
    await click(row, "권한 부여");
    await button(row, "권한 회수").waitFor();
    await manager.screenshot({ path: ".local/access-accounts.png" });
    assert.equal((await check(writer)).role, "writer");
    assert.equal((await check(writer)).canAdmin, true);
    await send("settings", null, writer);
    await send("databases?manage=true", null, writer);
    await send(grant, { login: "writer", enabled: false }, writer, 400);
    await user.evaluate(() => window.dispatchEvent(new Event("focus")));
    await click(user, "관리자");
    await user.locator(".adminPage aside button:enabled").first().waitFor();
    assert.equal(
      await user.getByLabel("개발 계정 전환").inputValue(),
      "writer",
    );
    await user.screenshot({ path: ".local/access-admin.png" });
    await user.setViewportSize({ width: 1100, height: 720 });
    assert.ok(
      await user
        .locator("header")
        .evaluate((h) => h.scrollWidth <= h.clientWidth),
    );
    assert.ok(
      await user
        .locator("header nav")
        .evaluate((h) => h.scrollWidth <= h.clientWidth),
    );
    await user.setViewportSize({ width: 1440, height: 900 });
    const menu = user.locator(".adminPage aside");
    assert.equal(await menu.locator("button").count(), 21);
    for (const name of [
      "결재선",
      "표준사전",
      "도메인그룹",
      "코드 원본",
      "담당자 변경",
      "단어사전 기준",
      "참조사전",
      "발송 관리",
      "사용자정의속성관리",
      "메타데이터",
      "시스템 관리",
      "DB연결드라이버 관리",
      "DB연결정보 관리",
      "데이터베이스",
      "계정·권한 관리",
    ]) {
      // Close completed admin tabs before the eight-tab limit evicts the draft.
      const previous = await user.locator(".workTab.selected .closeTab").getAttribute("aria-label");
      await click(menu, name);
      await user
        .locator(".adminHead h2")
        .getByText(name, { exact: true })
        .or(user.locator(".adminHead h2").filter({ hasText: name }))
        .first()
        .waitFor();
      assert.equal(await user.locator("dialog[open]").count(), 0, name);
      const oldTab=user.locator(".workTab:not(.selected)").getByRole("button",{name:previous,exact:true});
      if(await oldTab.count()) await oldTab.click();
      if (name === "사용자정의속성관리")
        await user.screenshot({ path: ".local/access-fields.png" });
      if (name === "데이터베이스") {
        await user
          .locator(".adminPage .dbDesk fieldset:not([disabled])")
          .first()
          .waitFor();
        await user.screenshot({ path: ".local/access-db.png" });
      }
    }
    await click(user, "업무 화면으로");
    assert.equal(await user.locator("#wordNm").inputValue(), "권한검증");
    await click(user, "관리자");
    await click(manager, "계정·권한 관리");
    await click(row, "권한 회수");
    await button(row, "권한 부여").waitFor();
    await send("settings", null, writer, 403);
    await send("databases?manage=true", null, writer, 403);
    await user.evaluate(() => window.dispatchEvent(new Event("focus")));
    await user.locator(".adminPage").waitFor({ state: "detached" });
    assert.equal(await button(user, "관리자").count(), 0);
    assert.equal(await user.locator("#wordNm").inputValue(), "권한검증");
    await send(grant, { login: "reviewer", enabled: true }, admin);
    const access = await check(reviewer);
    assert.ok(
      access.canAdmin && access.canReview && access.role === "reviewer",
    );
    await user.getByLabel("개발 계정 전환").selectOption("reviewer");
    await button(user, "관리자").waitFor();
    await button(await openMenu(user), "결재 대기").waitFor();
    await send(grant, { login: "reviewer", enabled: false }, admin);
    assert.deepEqual(errors, []);
    console.log(
      "PASS administrator grant, revoke, existing sessions, reviewer and writer roles, draft continuity and 15 inline pages",
    );
  } catch (e) {
    for (const [i, page] of browser
      .contexts()
      .flatMap((c) => c.pages())
      .entries())
      await page.screenshot({ path: ".local/access-error-" + i + ".png" });
    console.error(errors);
    throw e;
  } finally {
    await browser.close();
  }
}
import {chooseMenu,openMenu} from "./nav-test-utils.mjs";
