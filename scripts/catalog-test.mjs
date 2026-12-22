import assert from "node:assert/strict";
import { randomInt } from "node:crypto";
import { chromium } from "playwright-core";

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

import pg from "pg";
import { readFileSync } from "node:fs";
const marker = "실행검증" + randomInt(10000, 99999);
const db = new pg.Client({
  host: "127.0.0.1",
  port: 15438,
  database: "mdm",
  user: "mdm",
  password: readFileSync(".local/pg-app", "utf8"),
});
const resources = {
  WORD: "words",
  FORBIDDEN: "aliases",
  SYNONYM: "aliases",
  TERM: "terms",
  CODE: "codes",
  DOMAIN: "domains",
};
const data = (kind, name, abbr, detail = {}) => ({
  stdDivCd: "INST",
  applyType: "NEW",
  statusCd: "APPLIED",
  targetTypeCd: kind,
  wordNm: name,
  engNm: kind === "WORD" || kind === "FORBIDDEN" ? "Verification" : "",
  engAbbrNm: abbr,
  classYn: "N",
  wordDesc: marker + " 설명",
  detail,
});
const apply = (f, status = 200) =>
  send("standard/" + resources[f.targetTypeCd] + "/apply", f, writer, status);
async function approve(f) {
  const r = await apply(f);
  return send(
    "approval/requests/" + r.reqId + "/process",
    { action: "APPROVE" },
    reviewer,
  );
}
const values = [
  {
    value: "01",
    name: "개시",
    parent: "",
    position: 1,
    start: "2025-01-01",
    end: "9999-12-31",
    description: "",
  },
];
const code = {
  dataType: "CHAR",
  length: 2,
  groupNm: "코드",
  category: "COMMON",
  codeType: "SINGLE",
  values,
};
await db.connect();
try {
  const entries = (await send("standard/search?stdDivCd=INST")).content;
  const id = (name) =>
    entries.find((w) => w.targetTypeCd === "WORD" && w.wordNm === name).wordId;
  const amount = id("금액");
  const suffix = marker.slice(-5);
  const word = await approve(data("WORD", marker, "Q" + suffix));
  await apply(data("FORBIDDEN", marker, "XXX", { parentId: amount }), 400);
  await apply(data("SYNONYM", marker + "동의", "SYN"), 400);
  const syn = await approve(
    data("SYNONYM", marker + "동의", "SYN", { parentId: word.wordId }),
  );
  await approve(
    data("FORBIDDEN", marker + "금지", "BAN", { parentId: word.wordId }),
  );
  assert.equal(
    (await send("standard/words?keyword=" + syn.wordNm)).content[0].wordId,
    word.wordId,
  );
  const termNm = marker + "금액";
  const groups = await send("standard/terms/morpheme-analyze", {
    termNm,
    stdDivCd: "INST",
  });
  assert.deepEqual(
    groups.candidates[0].words.map((v) => v.wordId),
    [word.wordId, amount],
  );
  const spec = {
    groupNm: "금액",
    dataType: "NUMBER",
    length: 13,
    scale: 2,
    parts: [word.wordId, amount],
    restrictClass: true,
    classifiers: [amount],
  };
  await apply(data("DOMAIN", termNm, "TEST", { ...spec, scale: 13 }), 400);
  const domain = await approve(
    data("DOMAIN", termNm, "Q" + suffix + "_AMT", spec),
  );
  assert.equal(domain.detail.infoType, termNm + " N13,2");
  const term = data("TERM", termNm, "Q" + suffix + "_AMT", {
    parts: spec.parts,
    domainId: domain.wordId,
    usages: [
      { system: "테스트", db: "DB", table_name: "T", column_name: "AMT" },
    ],
  });
  await apply(
    {
      ...term,
      wordNm: marker,
      detail: { ...term.detail, parts: [word.wordId] },
    },
    400,
  );
  await approve(term);
  const base = await approve(data("CODE", marker + "코드", "XX", code));
  const today = new Intl.DateTimeFormat("sv-SE", {
    timeZone: "Asia/Seoul",
  }).format(new Date());
  const expired = await approve(
    data("CODE", marker + "만료코드", "END", {
      ...code,
      values: [{ ...values[0], start: today, end: today }],
    }),
  );
  const expiredPath = "standard/codes/" + expired.wordId + "/values";
  assert.equal((await send(expiredPath)).values.length, 0);
  const [entry] = (await send(expiredPath + "?activeOnly=false")).values;
  for (const key of [
    "codeValueId",
    "validValue",
    "validValueNm",
    "displayOrd",
    "parentValue",
    "validStartDt",
    "validEndDt",
  ])
    assert.ok(key in entry, key);
  assert.equal(entry.validEndDt, today);
  const linked = await approve(
    data("CODE", marker + "참조코드", "REF", {
      ...code,
      codeType: "REFERENCE",
      sources: [base.wordId],
      values: [],
    }),
  );
  await apply(
    data("CODE", marker + "계층코드", "TRE", {
      ...code,
      codeType: "TREE",
      values: [{ ...values[0], parent: "01" }],
    }),
    400,
  );
  const tree = await approve(
    data("CODE", marker + "계층코드", "TRE", {
      ...code,
      codeType: "TREE",
      values: [
        { ...values[0], value: "02" },
        { ...values[0], position: 2, value: "03", parent: "02" },
      ],
    }),
  );
  const merged = await approve(
    data("CODE", marker + "통합코드", "MRG", {
      ...code,
      codeType: "MERGE",
      sources: [tree.wordId, linked.wordId],
      values: [],
    }),
  );
  assert.equal(
    (await send("standard/codes/" + merged.wordId + "/values")).values.length,
    3,
  );
  assert.equal(
    (await send("standard/codes/" + base.wordId + "/impact")).items.find(
      (i) => i.id === merged.wordId,
    ).depth,
    2,
  );
  const query = await send(
    "standard/codes?codeDivCd=COMMON&codeTypeCd=INTEGRATED&keyword=" + marker,
  );
  assert.equal(query.content[0].codeDomainId, merged.wordId);
  assert.equal(query.content[0].codeTypeCd, "INTEGRATED");
  console.log("PASS code response, filters and Seoul date boundary");
  await approve(
    data("CODE", marker + "개별코드", "IND", {
      ...code,
      category: "INDIVIDUAL",
      systemNm: "ERP",
      dbNm: "test",
      codeSources: [{tableNm:"SYS_CD",columnNm:"CD",codeId:"STATE"},{tableNm:"SYS_CD",columnNm:"CD",codeId:"KIND"}],
      values: [],
    }),
  );
  const auto = marker + "번호";
  await approve(
    data("DOMAIN", auto, "Q" + suffix + "_NO", {
      ...spec,
      groupNm: "번호",
      parts: [word.wordId, id("번호")],
      classifiers: [id("번호")],
      autoTerm: true,
    }),
  );
  assert.equal((await send("standard/terms?keyword=" + auto)).totalElements, 1);
  const result = await send("standard/words/" + word.wordId + "/impact");
  assert.equal(result.totalImpactCount, 7);
  assert.equal(result.usages[0].table_name, "T");
  assert.ok(
    (await send("standard/words/" + amount + "/impact")).usages.some(
      (v) => v.table_name === "CONTRACT",
    ),
  );
  console.log(
    "PASS alias, forbidden, domain, validation, term, code variants, auto registration, impact",
  );
} finally {
  await db.query("BEGIN");
  const ids = (
    await db.query(
      "select req_id from tbed_word_request where word_desc=$1 and word_nm like $2",
      [marker + " 설명", marker + "%"],
    )
  ).rows.map((v) => v.req_id);
  await db.query("delete from tbst_word_audit where req_id=any($1::uuid[])", [
    ids,
  ]);
  await db.query("delete from tbed_word_request where req_id=any($1::uuid[])", [
    ids,
  ]);
  await db.query("COMMIT");
  await db.end();
}
