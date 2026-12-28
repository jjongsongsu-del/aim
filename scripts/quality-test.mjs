import assert from "node:assert/strict";
import { chromium } from "playwright-core";

export async function testQuality(send, writer, admin, url, db) {
  const path = "quality/INST";
  const { config, rules } = await send(path);
  const count = async () =>
    (await db.query("SELECT count(*) AS n FROM tbed_word_request")).rows[0].n;
  const before = await count();
  const all = rules.map((r) => r.id);
  assert.equal(new Set(all).size, all.length);
  async function run(files = [], selected = all, revision = 0, status = 200) {
    const form = new FormData();
    form.set("source", files.length ? "EXCEL" : "CATALOG");
    form.set("selected", selected.join(","));
    form.set("revision", String(revision));
    for (const file of files) form.append("files", file.blob, file.name);
    const res = await fetch(url + path + "/run", {
      method: "POST",
      headers: { Authorization: writer.Authorization },
      body: form,
    });
    const text = await res.text();
    assert.equal(res.status, status, text.slice(0, 350));
    return JSON.parse(text).data;
  }
  const catalog = await run();
  assert.ok(catalog.counts.WORD > 0);
  console.log("catalog", catalog.counts, "rules", all.length);
  async function xlsx(name, headers, rows) {
    const res = await fetch(url + "export/table", {
      method: "POST",
      headers: writer,
      body: JSON.stringify({ headers, rows }),
    });
    assert.equal(res.status, 200);
    return { name: name + ".xlsx", blob: await res.blob() };
  }
  const files = [
    await xlsx(
      "단어",
      ["단어명", "영문명", "영문약어명", "분류어여부", "설명"],
      [
        ["통화", "Call", "CALL", "N", "통화"],
        ["통화", "Currency", "CRR", "N", "화폐의 단위"],
        ["호출", "Call", "CALL", "N", "호출하는 동작"],
        ["호출", "Call", "CALL", "N", "호출하는 동작"],
        ["이상!", "", "x", "Y", ""],
        ["미정코드", "Code", "CDX", "Y", "등록용 분류어"],
      ],
    ),
    await xlsx(
      "용어",
      ["용어명", "구성단어", "도메인명", "영문약어명"],
      [
        ["통화미정코드", "통화[CALL],미정코드", "검증코드", "BAD"],
        ["미정코드통화", "미정코드,통화[CALL]", "검증코드", "CDX_CALL"],
        ["없는말", "", "검증코드", "NONE"],
        ["없는말", "", "검증코드", "NONE"],
        ["통화미정코드", "", "검증코드", "CRR_CDX"],
      ],
    ),
    await xlsx(
      "도메인",
      ["도메인명", "도메인그룹", "데이터타입", "데이터길이", "소수점길이"],
      [
        ["검증코드", "금액", "BAD", "", "문자"],
        ["검증코드", "금액", "BAD", "", "문자"],
        ["검증금액", "금액", "NUMBER", "", "0"],
      ],
    ),
    await xlsx(
      "코드",
      [
        "코드명",
        "코드구분",
        "코드유형",
        "유효값",
        "그룹",
        "데이터타입",
        "길이",
      ],
      [
        ["개별코드", "개별", "", "", "코드", "CHAR", "2"],
        ["공통코드", "공통", "단일", "A=가|A=나", "코드", "CHAR", "2"],
      ],
    ),
  ];
  const report = await run(files);
  assert.equal(report.total, 16);
  const found = new Set(report.issues.map((i) => i.rule));
  for (const id of [
    "WORD.homonym",
    "WORD.synonym",
    "WORD.duplicate",
    "WORD.required",
    "WORD.abbr",
    "WORD.description",
    "WORD.mapping",
    "WORD.allowed",
    "TERM.split",
    "TERM.abbr",
    "TERM.homonym",
    "TERM.classifier",
    "TERM.similar",
    "TERM.duplicate",
    "TERM.mapping",
    "DOMAIN.duplicate",
    "DOMAIN.type",
    "DOMAIN.length",
    "DOMAIN.group",
    "DOMAIN.scale",
    "CODE.links",
    "CODE.values",
  ])
    assert.ok(found.has(id), id + " " + [...found].join(","));
  assert.ok(
    !report.issues.some((i) => i.rule === "TERM.abbr" && i.abbr === "CRR_CDX"),
  );
  assert.ok(report.issues.every((r) => r.location.endsWith("행")));
  const valid = [
    await xlsx(
      "단어확인",
      ["단어명", "영문명", "영문약어명", "분류어", "설명"],
      [
        ["과금", "Charging", "CHG", "N", "이용에 따른 비용 부과"],
        ["금액", "Amount", "AMT", "Y", "화폐 단위 기준 금액"],
      ],
    ),
    await xlsx(
      "도메인확인",
      [
        "도메인명",
        "도메인그룹",
        "데이터타입",
        "길이",
        "소수점",
        "분류어목록",
        "설명",
      ],
      [
        [
          "과금금액",
          "금액",
          "NUMBER",
          "12",
          "2",
          "금액",
          "비용 부과 금액의 범위",
        ],
      ],
    ),
    await xlsx(
      "용어확인",
      ["용어명", "도메인명", "영문약어명", "설명"],
      [["과금금액", "과금금액", "CHG_AMT", "이용자가 납부할 금액"]],
    ),
  ];
  assert.deepEqual((await run(valid)).issues, []);
  const invalid = await xlsx("머리글오류", ["표준명"], [["오류"]]);
  await run([invalid], all, 0, 400);
  const limit = await xlsx(
    "길이검사",
    ["단어명"],
    [["별".repeat(101)], ["등록하다"]],
  );
  const checks = await run([limit], ["WORD.length", "WORD.verb"]);
  assert.deepEqual(
    checks.issues.map((f) => f.rule),
    ["WORD.length", "WORD.verb"],
  );
  const bulk = await xlsx(
    "대량",
    ["단어명", "영문약어명"],
    Array.from({ length: 2000 }, (_, i) => [
      "검증" + (i % 1000),
      "A" + (i % 1000),
    ]),
  );
  const many = await run([bulk], ["WORD.duplicate"]);
  assert.equal(many.total, 2000);
  assert.equal(many.affected, 2000);
  const subset = await run(files, ["WORD.homonym"]);
  assert.equal(subset.total, 6);
  assert.equal(subset.affected, 2);
  assert.equal(subset.issues.length, 2);
  assert.equal(await count(), before);
  await send(path + "/settings", config, writer, 403);
  const next = await send(
    path + "/settings",
    {
      ...config,
      minDescription: 9,
      types: { ...config.types, NUMBER: "OFF" },
      suffixes: { ...config.suffixes, 금액: "가격" },
      levels: {
        ...config.levels,
        "WORD.synonym": "OFF",
        "WORD.homonym": "ERROR",
      },
    },
    admin,
  );
  await send(path + "/settings", config, admin, 409);
  await run([], all, 0, 409);
  await run(files, ["WORD.synonym"], next.revision, 400);
  assert.ok(
    (await run(files, ["WORD.homonym"], next.revision)).issues.every(
      (r) => r.level === "ERROR",
    ),
  );
  const changed = await run(
    valid,
    ["DOMAIN.type", "DOMAIN.group"],
    next.revision,
  );
  assert.deepEqual(
    changed.issues.map((r) => r.rule),
    ["DOMAIN.type", "DOMAIN.group"],
  );
  assert.equal((await send(path)).config.minDescription, 9);
  console.log(
    "PASS catalog, workbook, rules, selection, authorization, stale configuration, read-only run",
  );
  const browser = await chromium.launch({ channel: "chrome" });
  const p = await browser.newPage({ viewport: { width: 1280, height: 720 } });
  p.setDefaultTimeout(12000);
  const click = (name) => p.getByRole("button", { name, exact: true }).click();
  p.on("pageerror", (e) => console.error(e.message));
  try {
    await p.goto(new URL("/", url).href);
    await click("표준 조회");
    await chooseMenu(p,"표준 점검");
    await p.locator(".quality .choices").waitFor();
    assert.equal(
      await p
        .locator(".quality .choices")
        .getByText("이음동의어", { exact: false })
        .count(),
      0,
    );
    await click("전체 해제");
    assert.ok(await p.getByRole("button", { name: "점검 실행" }).isDisabled());
    await click("전체 선택");
    await click("점검 실행");
    await p.locator(".metrics").waitFor();
    await click("작업 엑셀");
    const download = p.waitForEvent("download");
    await click("단어 양식");
    assert.ok((await download).suggestedFilename().endsWith(".xlsx"));
    await p
      .locator(".quality input[type=file]")
      .setInputFiles(
        await Promise.all(
          files.map(async (f) => ({
            name: f.name,
            mimeType: f.blob.type,
            buffer: Buffer.from(await f.blob.arrayBuffer()),
          })),
        ),
      );
    await click("점검 실행");
    await p.locator(".quality tbody").waitFor();
    assert.match(await p.locator(".metrics").innerText(), /16건/);
    await p.screenshot({ path: ".local/quality.png" });
    await p.getByLabel("사전 필터").selectOption("TERM");
    assert.ok((await p.locator(".quality tbody tr").count()) > 0);
    assert.ok(
      (
        await p.locator(".quality tbody tr td:nth-child(2)").allInnerTexts()
      ).every((s) => s === "용어"),
    );
    const result = p.waitForEvent("download");
    await click("결과 엑셀");
    await result;
    await p.getByLabel("개발 계정 전환").selectOption("admin");
    await p.locator("main > .dashboard").waitFor();
    await click("관리자");
    await click("표준 점검 기준");
    await p.locator(".policy input[type=number]").first().fill("6");
    await click("기준 저장");
    await p.getByText(/저장했습니다. 다음 점검/).waitFor();
    await p.screenshot({ path: ".local/quality-admin.png" });
    console.log("PASS check UI, upload, filters, export, settings");
  } catch (e) {
    await p.screenshot({ path: ".local/quality-fail.png" });
    throw e;
  } finally {
    await browser.close();
  }
}
import {chooseMenu} from "./nav-test-utils.mjs";
