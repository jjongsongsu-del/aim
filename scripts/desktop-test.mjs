import { _electron as electron } from "playwright-core";
import assert from "node:assert/strict";
const app = await electron.launch({
  args: ["desktop/main.cjs"],
  timeout: 45000,
});
try {
  const win = await app.firstWindow();
  await win.locator("main > .board").waitFor({ timeout: 15000 });
  assert.equal(await win.title(), "MDM | 데이터 표준관리");
  await win.getByRole("button", { name: "표준 조회" }).click();
  await win.getByText("표준단어 목록").waitFor();
  console.log("PASS Electron loaded application and approved words");
} finally {
  await app.close();
}
