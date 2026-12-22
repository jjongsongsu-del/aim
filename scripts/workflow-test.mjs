import assert from "node:assert/strict";
import { randomInt } from "node:crypto";
import pg from "pg";
import { readFileSync } from "node:fs";
const url = "http://127.0.0.1:18180/api/v1/";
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
const code = "Q" + randomInt(1000000, 9999999);
const db = new pg.Client({
  user: "mdm",
  database: "mdm",
  host: "127.0.0.1",
  port: 15438,
  password: readFileSync(".local/pg-app", "utf8"),
});
await db.connect();
try {
  assert.equal(
    (
      await db.query(
        "SELECT 1 FROM tbst_division WHERE code=$1 UNION SELECT 1 FROM tbst_template WHERE name=$1",
        [code],
      )
    ).rowCount,
    0,
  );
  await send("settings", null, writer, 403);
  await send("settings/division", { code, label: code }, admin);
  try {
    const route = {
      div: code,
      kind: "WORD",
      template: code,
      stages: "inspector>reviewer",
      majority: false,
    };
    await send(
      "settings/route",
      { ...route, stages: "inspector>inspector" },
      admin,
      400,
    );
    await send("settings/route", route, admin);
    form.stdDivCd = code;
    const { reqId } = await send(apply, form);
    const path = "approval/requests/" + reqId;
    const act = (who, status = 200, action = "APPROVE") =>
      send(path + "/process", { action }, who, status);
    await send("settings/route", { ...route, stages: "reviewer" }, admin);
    await act(reviewer, 403);
    assert.ok(
      (await send("notices", null, inspector)).some((n) => n.req_id === reqId),
    );
    await act(inspector);
    await act(writer, 409, "WITHDRAW");
    await send(apply, form, writer, 400);
    await send(
      "settings/transfer",
      { reqId, from: "reviewer", to: "alternate" },
      admin,
    );
    await act(reviewer, 403);
    await act(alternate);
    const { route: steps, events } = await send(path + "/timeline");
    assert.deepEqual(
      steps.map((s) => s.owner_id),
      ["inspector", "alternate"],
    );
    assert.ok(events.some((e) => e.event_cd === "TRANSFER"));
    assert.ok((await send("notices")).some((n) => n.req_id === reqId));
    console.log(
      "PASS review snapshot, turn enforcement, duplicate, withdrawal lock, reassignment, notices, audit",
    );
  } finally {
    await db.query("BEGIN");
    for (const sql of [
      "DELETE FROM tbst_word_audit WHERE req_id IN (SELECT req_id FROM tbed_word_request WHERE std_div_cd=$1 AND eng_nm='Verification')",
      "DELETE FROM tbed_word_request WHERE std_div_cd=$1 AND eng_nm='Verification'",
      "DELETE FROM tbst_route WHERE div=$1",
      "DELETE FROM tbst_template WHERE name=$1",
      "DELETE FROM tbst_division WHERE code=$1",
    ])
      await db.query(sql, [code]);
    await db.query("COMMIT");
  }
} finally {
  await db.end();
}
