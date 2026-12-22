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
const config = () => send("settings", null, admin);
const party = (kind, name, members, id) =>
  send("settings/party", { kind, name, members, id }, admin);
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
const save = (nodes, rev, mode = "publish", status = 200) =>
  send(
    "settings/flow/" + mode,
    { div: code, kind: "WORD", rev, plan: { nodes } },
    admin,
    status,
  );
const act = (id, user, stepNo, action = "APPROVE", status = 200) =>
  send(
    "approval/requests/" + id + "/process",
    { action, stepNo, rejectReason: "검증 반려" },
    user,
    status,
  );
const timeline = (id) => send("approval/requests/" + id + "/timeline");
const applyWord = (i, flag = "Y") =>
  send(apply, {
    ...form,
    stdDivCd: code,
    wordNm: "검증" + i,
    engAbbrNm: "V" + i,
    classYn: flag,
  });
const pending = async (user, id) =>
  (await send("approval/pending?stdDivCd=" + code, null, user)).content.find(
    (w) => w.reqId === id,
  );
try {
  assert.equal(
    (
      await db.query(
        "select 1 from tbst_division where code=$1 union select 1 from mdm_party where nm=$1",
        [code],
      )
    ).rowCount,
    0,
  );
  await send("settings/division", { code, label: code }, admin);
  try {
    await send(
      "settings/party",
      { kind: "GROUP", name: code, members: [] },
      writer,
      403,
    );
    await party("GROUP", code, ["USER:alternate", "USER:writer"]);
    const group = (await config()).parties.find((p) => p.name === code);
    await party("PERMISSION", code, ["GROUP:" + group.id, "USER:admin"]);
    const perm = (await config()).parties.find(
      (p) => p.kind === "PERMISSION" && p.name === code,
    );
    const list = [
      "USER:reviewer",
      "GROUP:" + group.id,
      "PERMISSION:" + perm.id,
    ];
    const first = node("entry", "START", "branch"),
      branch = {
        ...node("branch", "BRANCH", "agree", "approve"),
        field: "classYn",
        op: "EQ",
        value: "Y",
      };
    const agree = node("agree", "AGREE", "approve", "reject", [
      "ROLE:inspector",
    ]);
    const approve = node("approve", "APPROVE", "done", "reject", list);
    const nodes = [
      first,
      branch,
      agree,
      approve,
      node("done", "DONE"),
      node("reject", "REJECT"),
    ];
    await save(
      [{ ...first, next: "done" }, ...nodes.slice(1)],
      0,
      "publish",
      400,
    );
    await save(
      nodes.map((n) => (n === agree ? { ...agree, next: "branch" } : n)),
      0,
      "publish",
      400,
    );
    await save(nodes, 0, "draft");
    await save(nodes, 0, "publish", 409);
    await save(nodes, 1);
    const a = await applyWord(1);
    assert.equal((await pending(inspector, a.reqId)).stepType, "AGREE");
    await act(a.reqId, reviewer, 1, "APPROVE", 403);
    const b = await applyWord(2, "N");
    assert.equal((await pending(alternate, b.reqId)).stepName, "approve");
    assert.equal((await timeline(b.reqId)).route.length, 3);
    assert.equal((await pending(admin, b.reqId)).myOrderSeq, 1);
    await act(b.reqId, admin, 1, "REJECT");
    assert.ok(
      (await timeline(b.reqId)).events.some((e) => e.event_cd === "REJECTED"),
    );
    await party("GROUP", code, [], group.id);
    await save(
      nodes.map((n) =>
        n === approve ? { ...approve, actors: ["USER:reviewer"] } : n,
      ),
      2,
    );
    assert.equal((await act(a.reqId, inspector, 1)).statusCd, "IN_REVIEW");
    assert.ok(await pending(alternate, a.reqId));
    assert.equal((await act(a.reqId, alternate, 2)).statusCd, "APPROVED");
    assert.equal(
      (await timeline(a.reqId)).route.filter((r) => r.decision === "SKIP")
        .length,
      2,
    );
    await act(a.reqId, reviewer, 2, "APPROVE", 409);
    const c = await applyWord(3, "N");
    assert.equal((await timeline(c.reqId)).route.length, 1);
    await act(c.reqId, reviewer, 1);
    const all = ["USER:reviewer", "USER:inspector", "USER:alternate"];
    await save(
      nodes.map((n) =>
        n === agree ? { ...agree, actors: all, rule: "MAJORITY" } : n,
      ),
      3,
    );
    const d = await applyWord(4);
    await act(d.reqId, reviewer, 1);
    assert.equal((await pending(inspector, d.reqId)).stepType, "AGREE");
    await act(d.reqId, inspector, 1);
    await act(d.reqId, reviewer, 1, "APPROVE", 409);
    assert.equal((await act(d.reqId, reviewer, 2)).statusCd, "APPROVED");
    await save(
      nodes.map((n) =>
        n === agree
          ? { ...agree, actors: all, rule: "ALL", alt: "approve" }
          : n,
      ),
      4,
    );
    const e = await applyWord(5);
    await act(e.reqId, reviewer, 1);
    await act(e.reqId, alternate, 1);
    assert.ok(await pending(inspector, e.reqId));
    assert.equal(
      (await act(e.reqId, inspector, 1, "REJECT")).statusCd,
      "IN_REVIEW",
    );
    await act(e.reqId, admin, 2, "REJECT");
    await save(nodes, 5, "disable");
    assert.equal(
      (await timeline((await applyWord(6)).reqId)).route[0].owner_id,
      "reviewer",
    );
    console.log(
      "PASS graph validation, draft/publish, OR, group grants, branch, snapshot, ANY/ALL/majority, escalation, rejection, stale vote, fallback",
    );
  } finally {
    await db.query("BEGIN");
    for (const sql of [
      "DELETE FROM tbst_word_audit WHERE req_id IN (SELECT req_id FROM tbed_word_request WHERE std_div_cd=$1)",
      "DELETE FROM tbed_word_request WHERE std_div_cd=$1",
      "DELETE FROM mdm_flow WHERE div=$1",
      "DELETE FROM mdm_party WHERE nm=$1 AND kind='PERMISSION'",
      "DELETE FROM mdm_party WHERE nm=$1 AND kind='GROUP'",
      "DELETE FROM tbst_division WHERE code=$1",
    ])
      await db.query(sql, [code]);
    await db.query("COMMIT");
  }
} finally {
  await db.end();
}
