import assert from "node:assert/strict";
import { chromium } from "playwright-core";

const browser = await chromium.launch({ channel: "chrome" });
const page = await browser.newPage();
page.setDefaultTimeout(10000);
const click = async (name) => {
  if(["표준 신청","표준 일괄작업","표준 점검","표준 자동생성","결재 대기"].includes(name))await chooseMenu(page,name);
  else if(["테이블","컬럼","기타오브젝트","자동 동기화 이력"].includes(name))await chooseMenu(page,name,"데이터베이스관리");
  else await page.getByRole("button", { name, exact: true }).click();
  await page.locator(name === "관리자" ? ".adminPage" : "main[aria-busy=false]").waitFor({ state: "visible" });
};
async function check(view, selector) {
  await page.locator(selector).first().waitFor();
  for (const [width, height] of [
    [1080, 600],
    [1280, 720],
    [1440, 900],
    [1920, 1080],
  ]) {
    await page.setViewportSize({ width, height });
    const result = await page.evaluate(async (selector) => {
      await new Promise((resolve) =>
        requestAnimationFrame(() => requestAnimationFrame(resolve)),
      );
      const root = document.documentElement;
      const rect = document.querySelector(selector).getBoundingClientRect();
      const grid = document.querySelector("main > section .grid");
      return {
        rowsFit: Array.from(document.querySelectorAll(".initialRow")).every(
          (row) =>
            !row.clientHeight ||
            (row.scrollWidth <= row.clientWidth &&
              row.clientHeight === row.firstElementChild.offsetHeight),
        ),
        extra: root.scrollHeight - root.clientHeight,
        remaining: root.clientHeight - rect.bottom,
        height: rect.height,
        grid: grid?.getClientRects().length ? grid.clientHeight : undefined,
      };
    }, selector);
    const info =
      view + " " + width + "×" + height + " " + JSON.stringify(result);
    assert.equal(result.extra, 0, info);
    assert.ok(result.rowsFit, info);
    if (view === "db-permission") {
      assert.ok(await page.locator(selector).evaluate(el => {
        const panel = el.closest(".panel").getBoundingClientRect();
        const rect = el.getBoundingClientRect();
        return rect.top >= panel.top && rect.bottom <= panel.bottom;
      }), "DB permission notice clipped at " + width + "×" + height);
    }
    if (view === "expanded" && height === 600) {
      for (const panel of [".list .grid", ".detail .body"]) {
        const scrolled = await page
          .locator(panel)
          .first()
          .evaluate((el) => {
            const viewport = [el, ...el.querySelectorAll("*")].find(
              (node) =>
                /auto|scroll/.test(getComputedStyle(node).overflowY) &&
                node.clientHeight > 0 &&
                node.scrollHeight > node.clientHeight,
            );
            if (!viewport) return false;
            viewport.scrollTop = viewport.scrollHeight;
            const moved = viewport.scrollTop > 0 && window.scrollY === 0;
            viewport.scrollTop = 0;
            return moved;
          });
        assert.ok(scrolled, panel + " should scroll independently");
      }
    }
    assert.ok(result.remaining >= -1 && result.height > 0, info);
    if (result.grid != null) assert.ok(result.grid >= 85, info);
    if (height === 720)
      await page.screenshot({ path: ".local/layout-" + view + ".png" });
  }
  console.log("PASS", view, "no page scroll and bottom controls visible");
}
try {
  await page.goto(process.env.MDM_URL || "http://127.0.0.1:18180/");
  await click("표준 조회");
  const standardMenu = ["표준 조회", "표준 신청", "표준 일괄작업", "표준 점검", "표준 자동생성"];
  const menuLabels = async () => {
    const panel = await openMenu(page);
    const labels = await panel.getByRole("button").allInnerTexts();
    await page.keyboard.press("Escape");
    await page.mouse.move(5,120);
    return labels;
  };
  assert.deepEqual((await menuLabels()).slice(0, 5), standardMenu);
  await check("lookup", "main .list > .pager");
  assert.equal(await page.locator('.classifierHeader .ag-header-cell-text').innerText(),"분류어");
  const classes=await page.locator('.ag-cell.classifierCell').evaluateAll(cells=>cells.map(cell=>{
    const badge=cell.querySelector(".classifierBadge");
    if (!badge) return cell.textContent;
    const box=cell.getBoundingClientRect(), pill=badge.getBoundingClientRect();
    return Math.abs(box.left+box.width/2-pill.left-pill.width/2)<2 &&
      Math.abs(box.top+box.height/2-pill.top-pill.height/2)<2 && badge.textContent==="분류" ? "centered" : "invalid";
  }));
  assert.ok(classes.every(value=>value==="" || value==="centered"));
  console.log("PASS classifier header and cells", classes);
  await click("펼치기");
  await check("expanded", "main .list > .pager");
  await click("용어");
  await check("terms", "main .list > .pager");
  await click("표준 신청");
  await check("requests", "main .stack > .listing");
  await click("신청항목추가");
  await check("items", "main .list > .pager");
  await click("표준 일괄작업");
  await check("batch", "main .paper > .bottom");
  await click("표준 점검");
  await check("quality", ".quality .choices");
  await click("점검 실행");
  await page.locator(".quality .metrics").waitFor();
  await check("report", ".quality .result");
  await click("작업 엑셀");
  await check("excel", ".quality .result");
  await click("표준 자동생성");
  await check("generation", "main .generation .panel");
  await click("표준자동생성작업 생성");
  await check("wizard", "main .generation .bottom");
  await page.getByRole("button", { name: /DB연결.*스키마/ }).click();
  const permissionAlert = page.locator(".generation .connectionNotice");
  await permissionAlert.waitFor();
  const contrast = await permissionAlert.evaluate((el) => {
    const luminance = (rgb) => rgb.match(/\d+/g).map(Number)
      .map(n => n / 255)
      .map(n => n <= .04045 ? n / 12.92 : ((n + .055) / 1.055) ** 2.4)
      .reduce((sum, n, i) => sum + n * [.2126, .7152, .0722][i], 0);
    const {color, backgroundColor} = getComputedStyle(el);
    return (luminance(backgroundColor) + .05) / (luminance(color) + .05);
  });
  assert.ok(contrast >= 4.5);
  console.log("PASS DB permission message contrast", contrast.toFixed(2));
  await check("db-permission", ".generation .connectionNotice");
  await click("데이터베이스관리");
  await check("database", "main .dbLayout");
  for (const [label, id] of [
    ["테이블", "tables"],
    ["컬럼", "columns"],
    ["기타오브젝트", "other"],
  ]) {
    await click(label);
    await check(id, "main .dbBody");
  }
  await click("자동 동기화 이력");
  await check("sync", "main .dbDesk fieldset");
  await page.getByLabel("개발 계정 전환").selectOption("admin");
  await page.locator("main > .dashboard").waitFor();
  await click("표준 조회");
  assert.deepEqual(await menuLabels(), [...standardMenu, "결재 대기"]);
  console.log("PASS standard dictionary menu order");
  await click("관리자");
  await check("admin", ".adminBody .content");
  const menu = page.locator(".adminPage > aside");
  await menu.getByText("표준 점검 기준", { exact: true }).click();
  await page.locator(".policy .rule").first().waitFor();
  await check("settings", ".adminBody .content");
  await page.setViewportSize({ width: 1280, height: 600 });
  await page
    .locator(".policy .tabs")
    .getByText("도메인", { exact: true })
    .click();
  for (const selector of [".adminPage > aside", ".adminBody .content"]) {
    assert.ok(
      await page.locator(selector).evaluate((el) => {
        el.scrollTop = el.scrollHeight;
        return el.scrollTop > 0 && window.scrollY === 0;
      }),
      selector,
    );
  }
  await menu.getByText("데이터베이스", { exact: true }).click();
  await check("admin-db", ".adminBody .dbLayout");
  await page.getByLabel("개발 계정 전환").selectOption("reviewer");
  await page.locator("main > .dashboard").waitFor();
  await click("표준 조회");
  await click("결재 대기");
  await check("review", "main .stack > .listing");
  await click("항목별 조회");
  await check("review-items", "main .list > .pager");
} finally {
  await browser.close();
}
import {chooseMenu,openMenu} from "./nav-test-utils.mjs";
