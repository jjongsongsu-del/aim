import assert from "node:assert/strict";
import { chromium } from "playwright-core";
export async function testDashboard(send, writer, reviewer, admin, url, db) {
  const base = await send("dashboard");
  assert.equal(base.systems.length, 0);
  const inst = await send("dashboard?stdDivCd=INST");
  const approved = await db.query(
    "select count(*)::int n from tbed_word_request where current_yn and std_div_cd='INST' and target_cd in ('WORD','TERM','DOMAIN','CODE')",
  );
  assert.equal(
    inst.standards.reduce((x, s) => x + s.total, 0),
    approved.rows[0].n,
  );
  const save = async (who, category, title, status = 200, extra = {}) => {
    const form = new FormData();
    for (const [key, value] of Object.entries({
      category,
      title,
      body: "대시보드 검증",
      ...extra,
    }))
      form.set(key, value);
    const response = await fetch(url + "posts", {
      method: "POST",
      headers: { Authorization: who.Authorization },
      body: form,
    });
    const json = await response.json();
    assert.equal(response.status, status, JSON.stringify(json));
    return json.data;
  };
  await save(writer, "NOTICE", "공지", 403);
  await save(writer, "LIBRARY", "첨부 없음", 400);
  const { id } = await save(writer, "BOARD", "게시판 테스트");
  await send("posts/" + id + "/delete", { revision: 1 }, reviewer, 403);
  await save(writer, "BOARD", "수정", 200, { id, revision: "1" });
  await save(writer, "BOARD", "동시 수정", 409, { id, revision: "1" });
  await send("posts/" + id + "/delete", { revision: 2 });
  assert.equal((await send("posts?category=BOARD")).total, 0);
  const browser = await chromium.launch({ channel: "chrome" });
  const p = await browser.newPage({ viewport: { width: 1440, height: 900 } });
  p.setDefaultTimeout(10000);
  const errors = [];
  p.on("pageerror", (e) => errors.push(e.message));
  p.on("dialog", (d) => d.accept());
  const click = (name, area = p) =>
    area.getByRole("button", { name, exact: true }).click();
  const nav = p.locator("header nav");
  const modal = p.locator(".postsDialog");
  try {
    await p.goto(new URL("/", url).href);
    await p
      .locator("main>.dashboard .blank")
      .filter({ hasText: "반영된 데이터베이스" })
      .waitFor();
    await p.locator(".noPost").first().waitFor();
    await p.screenshot({ path: ".local/dashboard-empty.png" });
    assert.equal(await p.locator(".community .write").count(), 0);
    await db.query(`INSERT INTO mdm_db_system(id,name,code) VALUES(gen_random_uuid(),'고객관리','CRM'),(gen_random_uuid(),'정보계','INF'),(gen_random_uuid(),'회계관리','ACC');
 INSERT INTO mdm_database(id,system_id,label,environment,family,vendor,description,host,port,database_nm,account,secret,version,schemas,published_at)
 SELECT gen_random_uuid(),id,name||n,'DEV','RDBMS','POSTGRESQL','','localhost',5432,'test','test','','','["public"]',case when n<4 then now() end FROM mdm_db_system CROSS JOIN generate_series(1,4) n WHERE name='고객관리' OR n=1;
 INSERT INTO mdm_db_object SELECT id,scope,'public',kind,'',kind||i,'{}' FROM mdm_database
 CROSS JOIN (VALUES('M','TABLE',21),('M','COLUMN',214),('M','VIEW',8),('C','TABLE',5)) AS x(scope,kind,qty)
 CROSS JOIN LATERAL generate_series(1,qty) i;`);
    const { systems } = await send("dashboard");
    assert.equal(systems.length, 3);
    assert.deepEqual(
      { ...systems[0], id: null },
      {
        id: null,
        name: "고객관리",
        databases: 3,
        tables: 63,
        columns: 642,
        others: 24,
        schemas: 3,
      },
    );
    for (const name of [
      "표준사전 이용 안내",
      "메타데이터 관리시스템 정기 점검 안내",
      "정보계 표준용어 등록 가이드",
      "표준 신청 및 결재 절차 안내",
    ])
      await save(admin, "NOTICE", name);
    await click("대시보드", nav);
    await p
      .getByText("표준 신청 및 결재 절차 안내", { exact: true })
      .first()
      .waitFor();
    await p.locator(".sysRow").nth(3).waitFor();
    await p.screenshot({ path: ".local/dashboard.png" });
    for (const [width, height] of [
      [1366, 768],
      [1920, 1080],
      [1440, 900],
    ]) {
      await p.setViewportSize({ width, height });
      await p.screenshot({ path: ".local/dashboard-" + width + ".png" });
      assert.ok(
        await p.evaluate(
          () =>
            document.documentElement.scrollWidth <= innerWidth &&
            document.documentElement.scrollHeight <= innerHeight,
        ),
        "overflow " + width,
      );
    }
    await click("자료실");
    await click("글쓰기", p.locator(".community"));
    await modal.getByLabel("제목").fill("표준 등록 안내서");
    await modal.getByLabel("내용").fill("내용");
    await modal.locator("input[type=file]").setInputFiles({
      name: "문서.txt",
      mimeType: "text/plain",
      buffer: Buffer.from("테스트"),
    });
    await click("등록", modal);
    await modal.getByText("표준 등록 안내서").click();
    const [download] = await Promise.all([
      p.waitForEvent("download"),
      modal.locator(".attachment").click(),
    ]);
    assert.equal(download.suggestedFilename(), "문서.txt");
    const { readFile } = await import("node:fs/promises");
    assert.equal(await readFile(await download.path(), "utf8"), "테스트");
    await click("수정", modal);
    await modal.getByLabel("제목").fill("표준 등록 안내서 수정");
    await click("수정 저장", modal);
    await modal.getByText("표준 등록 안내서 수정").click();
    await click("삭제", modal);
    await modal.getByText("조회된 게시물이 없습니다.").waitFor();
    await click("닫기", modal);
    await p
      .locator(".taskList button")
      .filter({ hasText: "임시저장 신청서" })
      .click();
    assert.equal(await p.getByLabel("신청서 상태").inputValue(), "draft");
    await click("대시보드", nav);
    await p.locator(".taskList button").filter({ hasText: "미재신청" }).click();
    assert.equal(await p.getByLabel("신청서 상태").inputValue(), "unretried");
    await click("대시보드", nav);
    await p.locator(".topline select").selectOption("INST");
    await p.locator(".legend button").first().click();
    await p.getByText("표준단어 목록").waitFor();
    await p.getByLabel("개발 계정 전환").selectOption("reviewer");
    await p
      .locator(".taskList button")
      .filter({ hasText: "결재 대기" })
      .click();
    await p.getByText("결재 대기 목록").first().waitFor();
    const account = {
      login: "testwriter",
      password: (await import("node:crypto")).randomBytes(16).toString("hex"),
      role: "writer",
      name: "검증신청자",
      department: "검증팀",
    };
    await send("settings/users", account, admin);
    const accessPath = "settings/access";
    const getAccess = () => send(accessPath, null, admin);
    await send(accessPath, null, writer, 403);
    const rule = (code, scope = "ALL", target = "*") => ({
      code,
      scope,
      target,
    });
    const create = {
      type: "ROLE",
      id: "",
      name: "정보계 승인 담당",
      revision: (await getAccess()).revision,
      rules: [rule("STANDARD_APPROVE", "DIV", "INFO")],
    };
    await send(accessPath, { ...create, preview: true }, admin);
    assert.equal(
      (await getAccess()).roles.some((r) => r.name === create.name),
      false,
    );
    const role = (await send(accessPath, create, admin)).id;
    const assign = async (rules) =>
      send(
        accessPath,
        {
          type: "USER",
          id: "writer",
          rules,
          revision: (await getAccess()).revision,
        },
        admin,
      );
    const assignedRules = [rule("writer", "DIV", "INFO"), rule(role)];
    await assign(assignedRules);
    await send(accessPath, create, admin, 409);
    const access = await send("session/access");
    assert.deepEqual(access.requestDivisions, ["INFO"]);
    assert.deepEqual(access.reviewDivisions, ["INFO"]);
    await send(
      "standard/words/apply",
      {
        stdDivCd: "INST",
        wordNm: "범위외검증",
        synonymYn: "N",
        engNm: "Denied",
        engAbbrNm: "DND",
        wordDesc: "범위 검증",
        applyType: "NEW",
        statusCd: "TEMP",
        classYn: "N",
      },
      writer,
      403,
    );
    const other = {
      ...writer,
      Authorization: "Bearer " + (await send("login", account)),
    };
    const node = (id, type, next = "", alt = "", actors = []) => ({
      id,
      type,
      next,
      alt,
      actors,
      rule: "ANY",
      label: id,
      x: 40,
      y: 40,
    });
    const plan = {
      nodes: [
        node("start", "START", "a"),
        node("a", "APPROVE", "done", "reject", [
          "ROLE:" + role,
          "USER:reviewer",
        ]),
        node("done", "DONE"),
        node("reject", "REJECT"),
      ],
    };
    await send(
      "settings/flow/publish",
      { div: "INFO", kind: "WORD", rev: 0, plan },
      admin,
    );
    const submit = (who, wordNm, engAbbrNm) =>
      send(
        "standard/words/apply",
        {
          wordNm,
          engNm: "Verification",
          engAbbrNm,
          stdDivCd: "INFO",
          wordDesc: "겸임 검증",
          applyType: "NEW",
          classYn: "N",
          synonymYn: "N",
          statusCd: "APPLIED",
        },
        who,
      );
    const own = await submit(writer, "겸임본인", "TOWN");
    const incoming = await submit(other, "겸임검증", "TOTH");
    assert.equal((await send("dashboard")).tasks.pending, 1);
    assert.equal((await send("dashboard?stdDivCd=INST")).tasks.pending, 0);
    const assigned = await db.query(
      "select owner_id from tbst_turn where req_id=$1",
      [own.reqId],
    );
    assert.deepEqual(
      assigned.rows.map((x) => x.owner_id),
      ["reviewer"],
    );
    await p.getByLabel("개발 계정 전환").selectOption("writer");
    await p.locator(".topline select").selectOption("");
    await p
      .locator(".taskList button")
      .filter({ hasText: "결재 대기" })
      .filter({ hasText: "1건" })
      .waitFor();
    assert.equal(await p.locator(".taskList button").count(), 4);
    for (const width of [1100, 1366, 1600, 1920, 1440]) {
      await p.setViewportSize({ width, height: 900 });
      assert.ok(
        await p.evaluate(
          () =>
            document.documentElement.scrollWidth <= innerWidth &&
            [
              ...document.querySelectorAll(
                ".taskList, .taskList button, .todo",
              ),
            ].every((el) => el.scrollWidth <= el.clientWidth + 1),
        ),
        "combined roles at " + width,
      );
    }
    await p.screenshot({ path: ".local/dashboard-dual.png" });
    await assign([rule("writer")]);
    assert.equal((await send("dashboard")).tasks.pending, 0);
    assert.ok((await getAccess()).conflicts.length > 0);
    await send(
      "approval/requests/" + incoming.reqId + "/process",
      { action: "APPROVE", stepNo: 1 },
      writer,
      403,
    );
    await assign(assignedRules);
    const approval = await send(
      "approval/requests/" + incoming.reqId + "/process",
      { action: "APPROVE", stepNo: 1 },
    );
    assert.equal(approval.statusCd, "APPROVED");
    assert.equal((await send("dashboard")).tasks.pending, 0);
    console.log(
      "PASS dual-role dashboard and approval of another applicant only",
    );
    assert.deepEqual(errors, []);
    console.log(
      "PASS dashboard, publication, navigation, post permissions, revisions and attachment roundtrip",
    );
  } catch (e) {
    await p.screenshot({ path: ".local/dashboard-error.png" });
    throw e;
  } finally {
    await browser.close();
  }
}
