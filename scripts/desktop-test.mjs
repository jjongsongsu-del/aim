import { _electron as electron } from "playwright-core";
import assert from "node:assert/strict";
const app = await electron.launch({
  args: ["desktop/main.cjs"],
  timeout: 45000,
});
try {
  const win = await app.firstWindow();
  await win.locator("main > .dashboard").waitFor({ timeout: 15000 });
  assert.equal(await win.title(), "AiM | Ai MetaData Management System");
  await win.getByRole("button", { name: "표준 조회" }).click();
  await win.getByText("표준단어 목록").waitFor();
  await win.locator('main[aria-busy="false"]').waitFor();
  console.log("PASS Electron loaded application and approved words");
  const checkHeight = async () => {
    assert.equal(
      await win.evaluate(
        () =>
          document.documentElement.scrollHeight -
          document.documentElement.clientHeight,
      ),
      0,
    );
  };
  await win.getByRole("button", { name: "표준 점검", exact: true }).click();
  await win.getByRole("button", { name: "점검 실행", exact: true }).click();
  await win.locator(".quality .metrics").waitFor();
  await checkHeight();
  await win
    .getByRole("button", { name: "데이터베이스관리", exact: true })
    .click();
  await win.locator("main .dbLayout").waitFor();
  await checkHeight();
  console.log("PASS Electron standard audit and database layout");
  await win.getByLabel("개발 계정 전환").selectOption("admin");
  await win.getByRole("button", { name: "관리자", exact: true }).click();
  await win.locator(".adminPage > aside").getByText("표준 점검 기준").click();
  await win.locator(".policy .rule").first().waitFor();
  await checkHeight();
  await win.locator(".adminPage aside").getByText("계정·권한 관리").click();
  await win.locator(".accounts tbody tr").first().waitFor();
  assert.equal(await win.locator("dialog[open]").count(), 0);
  await win.getByRole("button", { name: "업무 화면으로" }).click();
  await win.locator("main > .dashboard").waitFor();
  console.log("PASS Electron inline administration and return");
} finally {
  await app.close();
}
