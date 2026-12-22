import { spawn } from "node:child_process";
import { randomBytes } from "node:crypto";
import { readFileSync } from "node:fs";
import { setTimeout as pause } from "node:timers/promises";
import pg from "pg";
import assert from "node:assert/strict";
const password = readFileSync(".local/pg-app", "utf8");
const db = new pg.Client({
  user: "mdm",
  database: "mdm",
  host: "127.0.0.1",
  port: 15438,
  password,
});
const local = "http://127.0.0.1:18180/api/v1/",
  url = "http://127.0.0.1:18182/api/v1/";
const account = {
  login: "test" + randomBytes(10).toString("hex"),
  password: randomBytes(24).toString("base64"),
  name: "인증 검증",
  department: "QA",
  role: "writer",
};
const env = { ...process.env, MDM_DB_PASSWORD: password };
delete env.MDM_ADMIN_PASSWORD;
const server = spawn(
  process.env.JAVA_HOME + "/bin/java.exe",
  [
    "-jar",
    "backend/build/libs/mdm.jar",
    "--spring.profiles.active=authcheck",
    "--spring.flyway.enabled=false",
    "--server.port=18182",
  ],
  { env, windowsHide: true, stdio: "ignore" },
);
const post = (path, data, headers = {}) =>
  fetch(path, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...headers },
    body: JSON.stringify(data),
  });
let created = false;
try {
  await db.connect();
  const admin = (
    await (
      await post(local + "local/session", {}, { "X-MDM-Local": "admin" })
    ).json()
  ).data;
  assert.ok(
    (
      await post(local + "settings/users", account, {
        Authorization: "Bearer " + admin,
      })
    ).ok,
  );
  created = true;
  for (let n = 0; n < 75; n++) {
    if (server.exitCode !== null) throw Error("test server failed");
    try {
      if ((await fetch(url + "mode")).ok) break;
    } catch {}
    await pause(1000);
  }
  assert.equal((await (await fetch(url + "mode")).json()).data, false);
  assert.ok(
    !(await post(url + "local/session", {}, { "X-MDM-Local": "admin" })).ok,
  );
  assert.equal(
    (await post(url + "login", { ...account, password: "incorrect" })).status,
    401,
  );
  const res = await post(url + "login", account);
  assert.equal(res.status, 200);
  const headers = { Authorization: "Bearer " + (await res.json()).data };
  assert.equal(
    (await (await fetch(url + "session", { headers })).json()).data.role,
    "writer",
  );
  assert.equal((await fetch(url + "settings", { headers })).status, 403);
  console.log(
    "PASS authenticated profile, dev account restriction, BCrypt login, authorization",
  );
} finally {
  server.kill();
  if (created)
    await db.query(
      "DELETE FROM tbst_person WHERE login=$1 AND display_nm='인증 검증'",
      [account.login],
    );
  await db.end();
}
