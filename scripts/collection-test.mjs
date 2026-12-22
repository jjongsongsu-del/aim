import { spawn } from "node:child_process";
import { readFileSync } from "node:fs";
import { randomBytes } from "node:crypto";
import assert from "node:assert/strict";
import { setTimeout as pause } from "node:timers/promises";
const password = readFileSync(".local/pg-app", "utf8");
const env = {
  ...process.env,
  MDM_DB_PASSWORD: password,
  MDM_META_HOSTS: "127.0.0.1:15438",
  MDM_META_KEY: randomBytes(32).toString("base64"),
};
delete env.MDM_ADMIN_PASSWORD;
const server = spawn(
  process.env.JAVA_HOME + "/bin/java.exe",
  [
    "-jar",
    "backend/build/libs/mdm.jar",
    "--spring.profiles.active=local",
    "--server.port=18181",
  ],
  { env, windowsHide: true, stdio: "ignore" },
);
const url = "http://127.0.0.1:18181/api/v1/";
let id, token;
async function call(path, body) {
  const res = await fetch(url + "meta/" + path, {
    method: body ? "POST" : "GET",
    headers: {
      Authorization: "Bearer " + token,
      "Content-Type": "application/json",
    },
    body: body && JSON.stringify(body),
  });
  const r = await res.json();
  assert.ok(res.ok, r.message);
  return r.data;
}
try {
  for (let i = 0; i < 90 && !token; i++) {
    if (server.exitCode !== null) throw Error("test server failed");
    await pause(1000);
    try {
      token = (
        await (
          await fetch(url + "local/session", {
            method: "POST",
            headers: { "X-MDM-Local": "admin" },
          })
        ).json()
      ).data;
    } catch {}
  }
  assert.ok(token);
  const source = {
    label: "LOCAL-" + randomBytes(8).toString("hex"),
    vendor: "PostgreSQL",
    host: "127.0.0.1",
    port: 15438,
    database: "mdm",
    account: "mdm",
    password,
  };
  await call("source/test", source);
  id = await call("source/save", source);
  const job = await call(id + "/collect?schema=public", {});
  for (let i = 0; i < 30; i++) {
    const data = await call("jobs/" + job);
    if (data.progress < 0) throw Error(data.message);
    if (data.progress === 100) {
      assert.ok(
        data.rows.some(
          (r) => r[1] === "tbed_word_request" && r[3] === "word_nm",
        ),
      );
      console.log(
        "PASS PostgreSQL metadata, AES-GCM round trip, schema filter, progress",
        data.rows.length,
      );
      break;
    }
    if (i === 29) throw Error("timed out");
    await pause(500);
  }
} finally {
  try {
    if (id) await call(id + "/delete", { revision: 0 });
  } finally {
    server.kill();
  }
}
