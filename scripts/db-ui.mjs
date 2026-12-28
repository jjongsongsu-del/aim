import assert from "node:assert/strict";
import { chromium } from "playwright-core";
export async function testUI(url, schema, password) {
  const browser = await chromium.launch({ channel: "chrome" });
  const p = await browser.newPage({ viewport: { width: 1520, height: 980 } });
  const click = (name) => p.getByRole("button", { name, exact: true }).click();
  const desk = p.locator(".dbDesk:visible");
  p.setDefaultTimeout(12000);
  p.on("pageerror", (e) => console.log(e.message));
  try {
    await p.goto(new URL("/", url).href);
    await click("관리스키마");
    await desk.locator(".node").filter({ hasText: "수집 대상" }).click();
    await chooseMenu(p,"컬럼","데이터베이스관리");
    await desk
      .locator("tbody tr")
      .filter({ hasText: "country" })
      .first()
      .waitFor();
    await p.screenshot({ path: ".local/db-inventory.png" });
    assert.equal(await desk.getByText("수집스키마").count(), 1);
    assert.equal(await desk.getByText("메타수집").count(), 0);
    assert.equal(await desk.locator(".node").count(), 2);
    await chooseMenu(p,"자동 동기화 이력","데이터베이스관리");
    await desk.getByText("수집 대상", { exact: true }).waitFor();
    await p.screenshot({ path: ".local/db-dashboard.png" });
    await click("대시보드");
    await p.getByLabel("개발 계정 전환").selectOption("admin");
    await click("관리자");
    await click("데이터베이스");
    await desk.locator(".node").filter({ hasText: "수집 대상" }).click();
    await click("변경 이력");
    await desk
      .locator("tbody tr")
      .filter({ hasText: "자동 동기화" })
      .first()
      .waitFor();
    await p.screenshot({ path: ".local/db-history.png" });
    await click("수집 스케줄");
    assert.equal(await p.getByLabel("실행 주기").inputValue(), "0 */5 * * * *");
    await click("취소");
    await click("DB 추가");
    const fill = (name, value) =>
      desk.getByLabel(name, { exact: true }).fill(value);
    await fill("데이터베이스명", "화면 테스트 DB");
    await fill("호스트", "127.0.0.1");
    await fill("포트", "15438");
    await fill("DB / 서비스명", "mdm");
    await fill("계정", "mdm");
    await fill("비밀번호", password);
    await click("연결 테스트");
    await desk.getByLabel(schema, { exact: true }).check();
    await desk.getByLabel(schema.slice(0, -1) + "b", { exact: true }).check();
    await click("데이터베이스 저장");
    await desk.getByText(/DB와 대상 스키마를 등록/).waitFor();
    await click("메타수집");
    await desk.getByText(/수집 완료/).waitFor();
    await desk
      .locator("tbody tr")
      .filter({ hasText: "country" })
      .first()
      .click();
    await desk.getByLabel("country 적용 선택").check();
    await p.screenshot({ path: ".local/db-collection.png" });
    p.once("dialog", (d) => d.accept());
    await click("선택 적용 1건");
    await desk.getByText("관리스키마에 1건을 반영했습니다.").waitFor();
    await desk
      .locator("tbody tr")
      .filter({ hasText: "country" })
      .filter({ hasText: "동일" })
      .first()
      .waitFor();
    p.once("dialog", (d) => d.accept());
    await click("관리스키마 반영");
    await desk.getByText(/건을 반영했습니다/).waitFor();
    console.log(
      "PASS DB browser roles, dashboard, history, schedule, live connection, multi schema, collect and apply",
    );
  } catch (e) {
    console.log((await desk.innerText()).slice(0, 380));
    throw e;
  } finally {
    await browser.close();
  }
}
import {chooseMenu} from "./nav-test-utils.mjs";
