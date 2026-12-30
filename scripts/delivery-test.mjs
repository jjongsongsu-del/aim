import assert from "node:assert/strict";
import { randomInt } from "node:crypto";
import pg from "pg";
import { readFileSync } from "node:fs";
import { spawn } from "node:child_process";
import { createServer as http } from "node:http";
import { createServer as smtp } from "node:net";
import { once } from "node:events";
import { setTimeout as delay } from "node:timers/promises";
import { randomBytes } from "node:crypto";
const mails = [],
  messages = [];
const hook = http(async (req, res) => {
  let data = "";
  req.setEncoding("utf8");
  for await (const part of req) data += part;
  messages.push({
    ...JSON.parse(data),
    auth: req.headers.authorization,
    key: req.headers["idempotency-key"],
  });
  res.end("ok");
});
const mail = smtp((s) => {
  s.setEncoding("utf8");
  let input = "",
    data = false,
    lines = [];
  const reply = (x) => s.write(x + "\r\n");
  reply("220 local ESMTP");
  s.on("data", (chunk) => {
    input += chunk;
    while (input.includes("\r\n")) {
      const line = input.slice(0, input.indexOf("\r\n"));
      input = input.slice(line.length + 2);
      if (data && line !== ".") {
        lines.push(line);
        continue;
      }
      if (data) {
        data = false;
        mails.push(lines);
        lines = [];
      } else if (line === "DATA") {
        reply("354 send");
        data = true;
        continue;
      } else if (line === "QUIT") {
        s.end("221 bye\r\n");
        return;
      } else if (line.startsWith("RCPT")) lines.push(line);
      reply("250 OK");
    }
  });
});
const port = process.argv.includes("--graph-ui") ? 18185 : 18184;
const url = "http://127.0.0.1:"+port+"/api/v1/";
if (await fetch(url + "mode").catch(() => null)) throw Error(port+" in use");
const schema = "delivery_test_" + randomBytes(8).toString("hex"),
  password = readFileSync(".local/pg-app", "utf8");
const db = new pg.Client({
  user: "mdm",
  database: "mdm",
  host: "127.0.0.1",
  port: 15438,
  password,
});
await db.connect();
await db.query("CREATE SCHEMA " + schema);
let child,
  logs = "";
try {
  for (const s of [mail, hook])
    await once(s.listen(0, "127.0.0.1"), "listening");
  child = spawn(
    process.env.JAVA_HOME + "/bin/java.exe",
    [
      "-jar",
      "backend/build/libs/mdm.jar",
      "--spring.profiles.active=local",
      "--server.port="+port,
      "--spring.datasource.url=jdbc:postgresql://127.0.0.1:15438/mdm?currentSchema=" +
        schema,
      "--spring.flyway.default-schema=" + schema,
    ],
    {
      windowsHide: true,
      env: {
        ...process.env,
        MDM_DB_PASSWORD: password,
        MDM_META_HOSTS: process.argv.includes("--generation") ? "" : "127.0.0.1:15438",
        MDM_META_KEY: randomBytes(32).toString("base64"),
        MDM_DELIVERY_KEY: randomBytes(32).toString("base64"),
        MDM_SMTP_HOST: "",
        MDM_SMTP_PORT: String(mail.address().port),
        MDM_SMTP_FROM: "noreply@example.test",
        MDM_SMTP_USER: "",
        MDM_SMTP_PASSWORD: "",
        MDM_CHAT_WEBHOOK: "",
        MDM_CHAT_TOKEN: "",
        MDM_ADMIN_PASSWORD: "",
      },
    },
  );
  for (const stream of [child.stdout, child.stderr])
    stream.on("data", (buf) => (logs = (logs + buf).slice(-8000)));
  for (let i = 0; i < 120; i++) {
    if (child.exitCode !== null) throw Error("startup failed");
    if (logs.includes("Started Mdm")) break;
    await delay(500);
  }
  assert.match(logs, /Started Mdm/);
  await db.query("SET search_path TO " + schema);
  const headers = async (role) => {
    const res = await fetch(url + "local/session", {
      method: "POST",
      headers: { "X-MDM-Local": role },
    });
    return {
      Authorization: "Bearer " + (await res.json()).data,
      "Content-Type": "application/json",
    };
  };
  const writer = await headers("writer"),
    reviewer = await headers("reviewer");
  async function send(path, body, headers = writer, status = 200) {
    const res = await fetch(url + path, {
      headers,
      method: body ? "POST" : "GET",
      body: body ? JSON.stringify(body) : undefined,
    });
    const text = await res.text();
    assert.equal(res.status, status, path + " " + text.slice(0, 200));
    return text ? JSON.parse(text).data : null;
  }
  if(process.argv.includes("--graph-ui")){
    process.env.MDM_GRAPH_TEST_SCHEMA=schema;
    process.env.MDM_URL=new URL("/",url).href;
    await import("./graph-ui.mjs");
    await (await import("./admin-access-test.mjs")).testAccess(send,writer,reviewer,await headers("admin"),url);
  } else if(process.argv.includes("--tabs")){
    process.env.MDM_URL=new URL("/",url).href;
    await import("./work-tabs-test.mjs");
  } else if(process.argv.includes("--domain-groups")){
    await (await import("./domain-groups-test.mjs")).testDomainGroups(send,writer,reviewer,await headers("admin"),url,db);
  } else if(process.argv.includes("--search")){
    await (await import("./catalog-search-test.mjs")).testSearch(send,writer,await headers("admin"),url,db);
  } else if(process.argv.includes("--catalog-entry")){
    await (await import("./catalog-entry-test.mjs")).testCatalogEntry(send,writer,url,db,reviewer);
    await (await import("./term-split-test.mjs")).testTermSplit(send,await headers("admin"),url,db);
  } else if(process.argv.includes("--generation")){
    await (await import("./generation-test.mjs")).testGeneration(send,writer,reviewer,await headers("admin"),url,db,schema,password);
  } else if(process.argv.includes("--board")){
    await (await import("./board-test.mjs")).testBoard(send,writer,reviewer,await headers("admin"),url);
  } else if(process.argv.includes("--routing")){
    await (await import("./routing-test.mjs")).testRouting(send,writer,reviewer,await headers("inspector"),await headers("admin"),url);
  } else if(process.argv.includes("--sheets")){
    await (await import("./sheet-test.mjs")).testSheets(send,writer,reviewer,await headers("alternate"));
  } else if(process.argv.includes("--quality")){
    await (await import("./quality-test.mjs")).testQuality(send,writer,await headers("admin"),url,db);
  } else if(process.argv.includes("--dashboard")){
    await (await import("./dashboard-test.mjs")).testDashboard(send,writer,reviewer,await headers("admin"),url,db);
  } else if(process.argv.includes("--admin-access")){
    await (await import("./admin-access-test.mjs")).testAccess(send,writer,reviewer,await headers("admin"),url);
  } else if(process.argv.includes("--custom-fields")){
    await (await import("./custom-fields-test.mjs")).testFields(send,writer,reviewer,await headers("admin"),url,db);
  } else if(process.argv.includes("--standard-reports")){
    await (await import("./standard-reports-test.mjs")).testReports(send,writer,url,db);
  } else if(process.argv.includes("--database")){
    await (await import("./database-test.mjs")).testDatabases(send,await headers("admin"),writer,url,db,schema,password);
  } else if(process.argv.includes("--term-split")){
    await (await import("./term-split-test.mjs")).testTermSplit(send,await headers("admin"),url,db);
  } else {
  if(!process.argv.includes("--catalog-batch")){
  const root = "standard/words",
    apply = root + "/apply";
  const suffix = randomInt(10000, 99999);
  const name = "검증" + suffix,
    abbr = "V" + suffix;
  const form = {
    wordNm: name,
    engNm: "Verification",
    engAbbrNm: abbr,
    stdDivCd: "INFO",
    wordDesc: "통합 테스트 전용 데이터",
    applyType: "NEW",
    classYn: "N",
    synonymYn: "N",
    statusCd: "APPLIED",
  };

  const admin = await headers("admin"),
    inspector = await headers("inspector"),
    alternate = await headers("alternate");
  await (await import("./reference-test.mjs")).testReferences(send,writer,admin,url);
  const secondAccount = {
    login: "writer2",
    password: randomBytes(16).toString("hex"),
    role: "writer",
    name: "두번째신청자",
    department: "검증팀",
  };
  await send("settings/users", secondAccount, admin);
  const otherWriter = {
    ...writer,
    Authorization: "Bearer " + (await send("login", secondAccount)),
  };
  await (
    await import("./word-rules-test.mjs")
  ).testWordRules(send, writer, admin, form, url, otherWriter, db);
  await (
    await import("./sheet-test.mjs")
  ).testSheets(send, writer, reviewer, alternate);
  const node = (id, type, next = "", alt = "", actors = [], rule = "ANY") => ({
    id,
    type,
    next,
    alt,
    actors,
    rule,
    label: id,
    x: 40,
    y: 40,
  });
  const act = (id, user, stepNo, action = "APPROVE", status = 200) =>
    send(
      "approval/requests/" + id + "/process",
      { action, stepNo, rejectReason: "검증 반려" },
      user,
      status,
    );

  const plan = {
    nodes: [
      node("start", "START", "a"),
      node("a", "APPROVE", "done", "reject", ["USER:reviewer"]),
      node("done", "DONE", "mail"),
      node("reject", "REJECT", "chat"),
      node("mail", "MAIL", "app", "", ["APPLICANT"]),
      {
        ...node("chat", "CHAT", "app", "", ["APPLICANT"]),
        body: "{결과} {사유}",
      },
      node("app", "NOTICE", "", "", ["APPLICANT", "USER:writer"]),
    ],
  };
  const path = "settings/delivery/config/";
  const config = async () =>
    (await send("settings/delivery", null, admin)).channels;
  assert.equal((await config()).MAIL.mode, "ENV");
  const smtpConfig = {
    mode: "ADMIN",
    host: "127.0.0.1",
    port: mail.address().port,
    from: "system@example.test",
    rev: 0,
  };
  const chatConfig = {
    mode: "ADMIN",
    webhook: "http://127.0.0.1:" + hook.address().port + "/private-hook",
    token: "mock-key",
    rev: 0,
  };
  await send(path + "MAIL", smtpConfig, writer, 403);
  await send(path + "MAIL", { ...smtpConfig, port: 70000 }, admin, 400);
  await send(
    path + "CHAT",
    { ...chatConfig, webhook: "http://example.test" },
    admin,
    400,
  );
  await send(
    path + "MAIL",
    { ...smtpConfig, user: "demo", password: "mock-password" },
    admin,
  );
  await send(path + "CHAT", chatConfig, admin);
  const info = await config();
  assert.equal(info.CHAT.hasSecret, true);
  assert.equal(info.MAIL.hasSecret, true);
  for (const str of [
    JSON.stringify(info),
    JSON.stringify(
      (await db.query("select payload from mdm_delivery_config")).rows,
    ),
  ])
    assert.doesNotMatch(str, /mock-password|mock-key|private-hook/);
  await send(path + "MAIL", smtpConfig, admin, 409);
  await send(
    path + "MAIL",
    { ...smtpConfig, rev: 1, user: "demo", host: "localhost" },
    admin,
    400,
  );
  await send(path + "MAIL", { ...smtpConfig, rev: 1 }, admin);
  await send(
    path + "CHAT",
    { mode: "ADMIN", rev: 1, webhook: chatConfig.webhook + "2" },
    admin,
    400,
  );
  await send(path + "CHAT", { mode: "ADMIN", rev: 1 }, admin);
  const rows = async () => (await send("settings/delivery", null, admin)).rows;
  await send("settings/delivery", null, writer, 403);
  await send(
    "settings/flow/simulate",
    { plan, facts: { applicant: "writer" }, decisions: { a: "REJECT" } },
    admin,
  );
  assert.equal((await rows()).length, 0);
  await send(
    "settings/flow/publish",
    { div: "INFO", kind: "WORD", rev: 0, plan },
    admin,
  );
  const first = await send(apply, form);
  assert.equal((await act(first.reqId, reviewer, 1)).statusCd, "APPROVED");
  async function waitFor(fn) {
    for (let i = 0; i < 45; i++) {
      let r = await rows();
      if (fn(r)) return r;
      await delay(300);
    }
    throw Error(JSON.stringify(await rows()));
  }
  const pending = (
    await waitFor((r) => r.some((v) => v.status === "WAITING"))
  ).find((v) => v.channel === "MAIL");
  await send(
    "settings/contact",
    { login: "writer", email: "writer@example.test", messenger: "mock-writer" },
    admin,
  );
  const retry = "settings/delivery/" + pending.id + "/retry";
  await send(retry, {}, admin);
  const second = await send(apply, {
    ...form,
    wordNm: name + "이",
    engAbbrNm: "B" + suffix,
    engNm: "Second",
  });
  assert.equal(
    (await act(second.reqId, reviewer, 1, "REJECT")).statusCd,
    "REJECTED",
  );
  await waitFor((r) => r.length === 4 && r.every((v) => v.status === "SENT"));
  await send(retry, {}, admin, 409);
  assert.equal(mails.length, 1);
  assert.match(mails[0].join(" "), /RCPT TO:<writer@example.test>/i);
  assert.equal(messages.length, 1);
  assert.equal(messages[0].auth, "Bearer mock-key");
  await send(path + "CHAT", { mode: "OFF", rev: 2 }, admin);
  assert.equal((await config()).CHAT.ready, false);
  await send(path + "MAIL", { mode: "ENV", rev: 2 }, admin);
  assert.equal((await config()).MAIL.ready, false);
  assert.equal(messages[0].recipient, "mock-writer");
  assert.equal(messages[0].key, messages[0].deliveryId);
  assert.match(messages[0].text, /반려.*검증 반려/);
  assert.equal(
    (
      await db.query(
        "select * from tbst_notice where recipient='writer' and req_id in ($1,$2)",
        [first.reqId, second.reqId],
      )
    ).rowCount,
    2,
  );
  const { chromium } = await import("playwright-core");
  const browser = await chromium.launch({ channel: "chrome" });
  try {
    const p = await browser.newPage({ viewport: { width: 1440, height: 900 } });
    p.setDefaultTimeout(8000);
    await p.goto(new URL("/", url).href);
    await p.getByLabel("개발 계정 전환").selectOption("admin");
    const click = (name) =>
      p.getByRole("button", { name, exact: true }).click();
    await click("관리자");
    await click("발송 관리");
    const fields = p.locator(".integration");
    await click("직접 설정");
    await fields.getByLabel("SMTP 호스트").fill(smtpConfig.host);
    await fields
      .getByLabel("포트", { exact: true })
      .fill(String(smtpConfig.port));
    await fields.getByLabel("발신 메일 주소").fill(smtpConfig.from);
    await click("메일 설정 저장");
    await p.getByText("발송 설정을 저장했습니다.").waitFor();
    assert.equal((await config()).MAIL.ready, true);
    await fields.getByRole("button", { name: /메신저 연동/ }).click();
    await fields.locator("select").selectOption("ADMIN");
    await fields.getByLabel("웹훅 URL").fill(chatConfig.webhook);
    await fields.getByLabel(/인증 토큰/).fill(chatConfig.token);
    await click("메신저 설정 저장");
    await fields
      .locator(".selected small")
      .filter({ hasText: "설정됨" })
      .waitFor();
    assert.equal(await fields.getByLabel("웹훅 URL").inputValue(), "");
    assert.equal((await config()).CHAT.hasSecret, true);
    console.log("PASS Chrome administrator SMTP and webhook settings");
  } finally {
    await browser.close();
  }
  console.log(
    "PASS isolated delivery, preview, SMTP, messenger, inbox, deduplication, permission and retry",
  );
  await (
    await import("./word-batch-test.mjs")
  ).testBatch(send, writer, reviewer, url, db);
  }
  await (await import("./catalog-batch-test.mjs")).testCatalogBatch(send,writer,reviewer,url,db);
  await (await import("./term-split-test.mjs")).testTermSplit(send,await headers("admin"),url,db);
  }
} catch (error) {
  if(process.argv.includes("--custom-fields"))console.error(logs.split("\n").filter(line=>/Exception:|at kr\.aod\.mdm\./.test(line)).slice(-8).join("\n"));
  console.error(logs.slice(-1100));
  throw error;
} finally {
  if (child?.pid && child.exitCode === null) {
    const closed = once(child, "exit");
    child.kill();
    await closed;
  }
  mail.close();
  hook.close();
  if (/^delivery_test_[0-9a-f]{16}$/.test(schema))
    await db.query("DROP SCHEMA " + schema + " CASCADE");
  await db.end();
}
