export const headers = [
  "스키마",
  "테이블명",
  "테이블 코멘트",
  "컬럼명",
  "컬럼 코멘트",
  "데이터타입",
  "길이",
  "소수점",
  "표준 한글명",
  "표준 타입",
  "표준 길이",
  "표준 소수점",
];
export const defaults = {
  exclude: "",
  classes: "코드,번호,명,내용,주소,수량,금액,율,날짜,분류,일시,여부",
  mapping:
    "STATUS_CD=처리상태코드\nCUST=고객\nNM=명\nID=식별자\nCD=코드\nNO=번호\nDT=날짜\nAMT=금액\nYN=여부",
  words:
    "처리=Process,PROC\n상태=Status,STS\n코드=Code,CD\n고객=Customer,CUST\n명=Name,NM\n번호=Number,NO\n식별자=Identifier,ID\n일시=Datetime,DTM\n날짜=Date,DT\n금액=Amount,AMT\n여부=Whether,YN",
  types:
    "VARCHAR=VARCHAR,VARCHAR2,NVARCHAR,NVARCHAR2,TEXT,CHARACTER VARYING\nCHAR=CHAR,NCHAR,BPCHAR\nNUMBER=INT,INTEGER,BIGINT,SMALLINT,INT4,INT8,DECIMAL,NUMERIC,NUMBER,FLOAT\nDATE=DATE\nDATETIME=TIMESTAMP,DATETIME,TIMESTAMP WITHOUT TIME ZONE",
};
export type Rules = typeof defaults;
export const key = (r: string[]) => JSON.stringify([r[0], r[1], r[3]]);
const entries = (s: string) =>
  s
    .split("\n")
    .map((l) => l.split("=").map((x) => x.trim()))
    .filter((a) => a[0] && a[1]);
export function engine(rules: Rules) {
  const groups = entries(rules.types),
    map = new Map(entries(rules.mapping).map(([a, b]) => [a, b]));
  const dict = new Map(entries(rules.words).map(([a, b]) => [a, b.split(",")]));
  const classes = rules.classes
    .split(",")
    .map((x) => x.trim())
    .filter(Boolean);
  const vocabulary = [...new Set([...dict.keys(), ...classes])].sort(
    (a, b) => b.length - a.length,
  );
  const type = (value: string) =>
    groups.find(([, v]) => v.split(",").includes(value.toUpperCase()))?.[0] ||
    value.toUpperCase();
  const excluded = (row: string[]) =>
    rules.exclude
      .split("\n")
      .filter(Boolean)
      .some((p) =>
        new RegExp(
          "^" +
            p
              .trim()
              .replace(/[.+?^$(){}|[\]\\]/g, "\\$&")
              .replaceAll("*", ".*") +
            "$",
          "i",
        ).test(row[1]),
      );
  function logical(row: string[]) {
    const col = row[3].toUpperCase(),
      tokens = col.split("_");
    return (
      row[4] ||
      map.get(col) ||
      (tokens.every((t) => map.has(t))
        ? tokens.map((t) => map.get(t)).join("")
        : "")
    )
      .replace(/\([^)]*\)/g, "")
      .replace(/([을를이가])?\s*한다\.?$/, "")
      .replace(/[^가-힣A-Z0-9]/g, "");
  }
  const actual = (r: string[]) => [
    logical(r),
    type(r[5]),
    String(+r[6]),
    String(+r[7]),
  ];
  function refine(rows: string[][]) {
    const freq = new Map<string, Map<string, number>>();
    for (const row of rows) {
      const k = row[3].toUpperCase(),
        counts = freq.get(k) || new Map<string, number>(),
        sig = JSON.stringify(actual(row));
      counts.set(sig, (counts.get(sig) || 0) + 1);
      freq.set(k, counts);
    }
    const top = new Map(
      [...freq].map(([k, counts]) => [
        k,
        JSON.parse(
          [...counts].sort(
            ([a, x], [b, y]) => y - x || a.localeCompare(b, "ko"),
          )[0][0],
        ),
      ]),
    );
    return rows.map((row) => [
      ...row.slice(0, 8),
      ...top.get(row[3].toUpperCase()),
    ]);
  }
  function status(r: string[]) {
    if (!r[8]) return "미정련";
    return actual(r).join("|") === r.slice(8, 12).join("|")
      ? "정상"
      : "표준위배";
  }
  function generate(rows: string[][]) {
    const seeds = new Map<
        string,
        {
          kind: string;
          name: string;
          eng: string;
          abbr: string;
          description: string;
          classifier?: boolean;
          parts?: string[];
          domain?: string;
          detail?: object;
        }
      >(),
      issues = new Set<string>();
    for (const row of rows) {
      const [name, dt, len, dec] = row.slice(8);
      if (!name) {
        issues.add(row[3] + " · 미정련");
        continue;
      }
      let rest = name,
        parts: string[] = [],
        abbrs: string[] = [];
      while (rest) {
        const boundary = Array.from(rest).findIndex(
          (_, i) => i > 0 && vocabulary.some((v) => rest.startsWith(v, i)),
        );
        const w =
          vocabulary.find((v) => rest.startsWith(v)) ||
          rest.slice(0, boundary > 0 ? boundary : rest.length);
        const [eng, custom] = dict.get(w) || [];
        if (!eng) {
          issues.add(w + " · 단어 영문 매핑 필요");
          break;
        }
        const abbr =
          custom ||
          eng
            .toUpperCase()
            .replace(/(?!^)[AEIOU ]/g, "")
            .slice(0, 5);
        seeds.set("W" + w, {
          kind: "WORD",
          name: w,
          eng,
          abbr,
          description: w + "의 업무 의미 (" + eng + ")",
          classifier: classes.includes(w),
        });
        parts.push(w);
        abbrs.push(abbr);
        rest = rest.slice(w.length);
      }
      if (rest) continue;
      const suffix = parts.at(-1)!;
      const group = classes.includes(suffix) ? suffix : "기타";
      const domain = suffix + dt + len + (+dec ? "S" + dec : "");
      const dataType = type(dt);
      if (
        !["VARCHAR", "NUMBER", "NUMERIC", "CHAR", "DATE", "DATETIME"].includes(
          dataType,
        ) ||
        +len < 1 ||
        +dec >= +len ||
        (+dec && !["NUMBER", "NUMERIC"].includes(dataType))
      ) {
        issues.add(domain + " · 타입·길이 조정 필요");
        continue;
      }
      const abbr = abbrs.join("_");
      if (abbr.length > 30) {
        issues.add(name + " · 약어 길이 초과");
        continue;
      }
      seeds.set("D" + domain, {
        kind: "DOMAIN",
        name: domain,
        eng: "",
        abbr: "",
        description: suffix + " 데이터 표현 형식",
        detail: { dataType, groupNm: group, length: +len, scale: +dec },
      });
      seeds.set("T" + name, {
        kind: "TERM",
        name,
        eng: "",
        abbr,
        parts,
        domain,
        description: row[3] + " 표준용어",
      });
    }
    return { rows: [...seeds.values()], issues: [...issues] };
  }
  return { refine, status, generate, excluded };
}
