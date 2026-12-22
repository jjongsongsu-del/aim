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
  const payload = JSON.parse(text);
  assert.equal(payload.success, status === 200);
  return status === 200 ? payload.data : payload.errorCode;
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
const std = "standard/",
  err = async (path, key, body, status = 400) =>
    assert.equal(await send(path, body, writer, status), key);
const flags = {
  personalInfoYn: "N",
  encryptYn: "N",
  screenUseYn: "Y",
  maskingYn: "N",
};
const missing = "00000000-0000-0000-0000-000000000000";
const check = (row, cols) => {
  for (const col of cols.split(" ")) assert.ok(col in row, col);
};
const approve = async (r) => {
  const p = await send("approval/pending?stdDivCd=" + code, null, reviewer);
  const item = p.content.find((v) => v.reqId === r.reqId);
  check(item, "itemNm applicantNm applicantDeptNm myOrderSeq targetTypeCd");
  assert.equal(item.myOrderSeq, 1);
  const result = await send(
    "approval/requests/" + r.reqId + "/process",
    { action: "APPROVE" },
    reviewer,
  );
  assert.equal(result.statusCd, "APPROVED");
  assert.match(result.processedDtm, /Z$/);
  return result;
};
try {
  assert.equal(
    (await db.query("select 1 from tbst_division where code=$1", [code]))
      .rowCount,
    0,
  );
  await send("settings/division", { code, label: code }, admin);
  try {
    Object.assign(form, {
      stdDivCd: code,
      wordNm: "고객",
      engNm: "Customer",
      engAbbrNm: "CUST",
    });
    await err(
      root +
        "/duplicate-check?stdDivCd=" +
        code +
        "&checkType=BAD&checkValue=x",
      "W4002",
    );
    await err(root + "/" + missing, "W4001", null, 404);
    await err(apply, "VAL0001", { ...form, synonymYn: undefined });
    await err(apply, "VAL0002", { ...form, duplicateChecked: false });
    const word = await approve(await send(apply, form));
    const detail = await send(root + "/" + word.wordId);
    check(
      detail,
      "wordId stdDivCd wordNm engNm engAbbrNm classYn forbiddenYn synonymList wordDesc statusCd createdDtm updatedDtm",
    );
    assert.equal(detail.synonymYn, "N");
    assert.equal(
      (
        await send(
          root +
            "/duplicate-check?stdDivCd=" +
            code +
            "&checkType=WORD_NM&checkValue=고객",
        )
      ).duplicateWordId,
      word.wordId,
    );
    await err(apply, "W0001", form);
    await err(apply, "W0002", { ...form, wordNm: "거래처" });
    const end = await approve(
      await send(apply, {
        ...form,
        wordNm: "번호",
        engNm: "Number",
        engAbbrNm: "NO",
        classYn: "Y",
      }),
    );
    const other = await approve(
      await send(apply, {
        ...form,
        wordNm: "명",
        engNm: "Name",
        engAbbrNm: "NM",
        classYn: "Y",
      }),
    );
    const common = {
      ...flags,
      stdDivCd: code,
      applyType: "NEW",
      statusCd: "APPLIED",
    };
    const domain = {
      ...common,
      domainGrpNm: "번호",
      domainNm: "번호",
      dataTypeCd: "VARCHAR",
      dataLen: 12,
      classLimitYn: "Y",
      classWord: "번호",
      domainDesc: "고객 식별 번호",
      autoRegYn: "N",
    };
    const domains = std + "domains",
      terms = std + "terms",
      da = domains + "/apply",
      ta = terms + "/apply";
    await err(da, "D0002", { ...domain, classWord: "" });
    await err(
      domains + "/infotype-preview?domainNm=금액&dataTypeCd=NUMBER&dataLen=no",
      "D0003",
    );
    assert.equal(
      (
        await send(
          domains +
            "/infotype-preview?domainNm=금액&dataTypeCd=NUMBER&dataLen=13&decLen=2",
        )
      ).infoTypeNm,
      "금액 N13,2",
    );
    const dom = await send(da, domain);
    await approve(dom);
    await err(da, "D0001", domain);
    const spec = (
      await send(domains + "?stdDivCd=" + code + "&domainGrpNm=번호")
    ).content[0];
    check(
      spec,
      "domainId stdDivCd domainGrpNm domainNm infoTypeNm dataTypeCd dataLen decLen",
    );
    const path = terms + "/morpheme-analyze";
    await err(path, "T0001", { stdDivCd: code, termNm: "" });
    await err(path, "T0002", { stdDivCd: code, termNm: "미등록" }, 404);
    const analysis = await send(path, { stdDivCd: code, termNm: "고객번호" });
    assert.equal(analysis.candidates[0].engAbbrNm, "CUST_NO");
    const list = (...words) =>
      words.map((w, i) => ({ wordOrd: i + 1, wordId: w.wordId }));
    const term = {
      ...common,
      termNm: "고객번호",
      termDesc: "고객을 구분하는 번호",
      engAbbrNm: "CUST_NO",
      domainId: spec.domainId,
      wordList: list(word, end).reverse(),
    };
    await err(ta, "T0003", { ...term, wordList: list({ wordId: missing }) });
    await err(ta, "T0004", { ...term, wordList: list(word), termNm: "고객" });
    await err(ta, "T0005", {
      ...term,
      wordList: list(word, other),
      termNm: "고객명",
    });
    const submitted = await send(ta, term);
    await approve(submitted);
    await err(ta, "T0001", term);
    const t = (await send(terms + "?stdDivCd=" + code)).content[0];
    check(t, "termId termNm engAbbrNm infoTypeNm domainId");
    assert.deepEqual(t.wordList, list(word, end));
    const search = std + "search-popup?targetType=";
    await err(search + "NONE", "CMN0002");
    const result = await send(
      search + "TERM&stdDivCd=" + code + "&keyword=고객&size=1",
    );
    assert.equal(result.totalPages, 1);
    check(result.content[0], "id nm engAbbrNm infoTypeNm desc");
    await err(std + "codes/" + missing + "/values", "C0001", null, 404);
    assert.equal(
      await send(
        "approval/requests/" + missing + "/process",
        { action: "APPROVE" },
        reviewer,
        404,
      ),
      "A0002",
    );
    await err(terms + "/" + word.wordId + "/impact", "CMN0001", null, 404);
    await err(terms + "/" + word.wordId + "/history", "CMN0001", null, 404);
    await err(std + "unknown/" + word.wordId + "/history", "CMN0003");
    assert.equal(
      (await send(root + "/" + word.wordId + "/impact")).impactedTerms[0]
        .termId,
      t.termId,
    );
    const update = await send(da, {
      ...domain,
      applyType: "UPDATE",
      refDomainId: spec.domainId,
      dataLen: 16,
    });
    await approve(update);
    const hist = await send(domains + "/" + spec.domainId + "/history");
    assert.ok(
      hist.content[0].changedFields.some(
        (c) =>
          c.fieldNm === "dataLen" &&
          c.beforeVal === "12" &&
          c.afterVal === "16",
      ),
    );
    const rows = (
      await db.query(
        'SELECT "WR_SEQ","WR_ID" FROM "TBED7410" WHERE "TEM_ID"=$1 ORDER BY "WR_SEQ"',
        [t.termId],
      )
    ).rows;
    assert.deepEqual(
      rows.map((v) => v.WR_ID),
      [word.wordId, end.wordId],
    );
    assert.equal(
      (
        await db.query('SELECT "DATA_LEN" FROM "TBED7400" WHERE "TEM_ID"=$1', [
          t.termId,
        ])
      ).rows[0].DATA_LEN,
      16,
    );
    const audit = (
      await db.query(
        'SELECT "REGR_ID","UPDR_ID","UPD_DTM" FROM "TBED_REQUEST" WHERE "REQ_ID"=$1',
        [word.reqId],
      )
    ).rows[0];
    assert.equal(audit.REGR_ID, "writer");
    assert.equal(audit.UPDR_ID, "reviewer");
    assert.ok(audit.UPD_DTM);
    console.log(
      "PASS v1.3 flat API, errors, pagination, identity, order, history, relational data, stamps",
    );
  } finally {
    await db.query("BEGIN");
    for (const sql of [
      "DELETE FROM tbst_word_audit WHERE req_id IN (SELECT req_id FROM tbed_word_request WHERE std_div_cd=$1)",
      "DELETE FROM tbed_word_request WHERE std_div_cd=$1",
      "DELETE FROM tbst_division WHERE code=$1",
    ])
      await db.query(sql, [code]);
    await db.query("COMMIT");
  }
} finally {
  await db.end();
}
