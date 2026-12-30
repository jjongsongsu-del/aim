import { ref, computed } from "vue";
import { useSession } from "./session";
import {useBatchTerms, type Missing, type TermResult} from "./batchTerms";
import { resources, kinds } from "./catalog";
import { active, type Field } from "./customFields";
export const layouts = {
  DOMAIN: [
    "도메인명",
    "영문약어명",
    "그룹",
    "데이터타입",
    "길이",
    "소수점",
    "설명",
    "구성단어",
    "작업구분",
  ],
  CODE: [
    "코드명",
    "영문약어명",
    "그룹",
    "데이터타입",
    "길이",
    "코드구분",
    "코드유형",
    "유효값",
    "설명",
    "구성단어",
    "참조코드",
    "시스템",
    "데이터베이스",
    "테이블",
    "소수점",
    "작업구분",
    "코드컬럼",
    "코드ID",
  ],
  TERM: ["용어명", "영문약어명", "도메인명", "구성단어", "설명", "작업구분"],
  WORD: ["단어명", "영문명", "영문약어명", "분류어여부", "설명", "작업구분"],
};
export type BatchKind = keyof typeof layouts;
const operations: Record<string, string> = {
  신규: "NEW",
  변경: "UPDATE",
  폐기: "DELETE",
  삭제: "DELETE",
  NEW: "NEW",
  UPDATE: "UPDATE",
  DELETE: "DELETE",
};
type Fields = {
  custom: Record<string, string>;
  extra: Record<string, string>;
  wordNm: string;
  engNm: string;
  engAbbrNm: string;
  classYn: string;
  wordDesc: string;
};
type Candidate = Fields & { wordId: string; baseId: string };
export type Line = Fields & {
  split?:TermResult;
  placeholder?:boolean;
  key: number;
  checked: boolean;
  applyType: string;
  source?: Candidate;
  choices: Candidate[];
  error: string;
  valid: boolean;
  resolved: string;
  explicit: boolean;
};
let serial = 0;
function line(kind: BatchKind, fields: Field[], values: string[] = []): Line {
  const cols = layouts[kind];
  const extra = Object.fromEntries(
    cols.map((key, i) => [key, values[i] || ""]),
  );
  const {
    영문명: engNm = "",
    영문약어명: engAbbrNm = "",
    분류어여부: flag = "",
    설명: wordDesc = "",
    작업구분: op = "",
  } = extra;
  const wordNm = extra[cols[0]];
  for (const key of [
    cols[0],
    "영문명",
    "영문약어명",
    "분류어여부",
    "설명",
    "작업구분",
  ])
    delete extra[key];
  return {
    custom: Object.fromEntries(
      fields.map((f, i) => [f.id, values[cols.length + i] || ""]),
    ),
    extra,
    key: ++serial,
    checked: true,
    wordNm,
    engNm,
    engAbbrNm,
    classYn:
      ({ 예: "Y", 아니요: "N" } as Record<string, string>)[flag] ||
      flag.toUpperCase(),
    wordDesc,
    applyType: operations[op] || op || "NEW",
    explicit: !!op,
    choices: [],
    error: "",
    valid: false,
    resolved: "",
  };
}
// Excel uses doubled quotes and quoted line breaks inside tab-separated cells.
export function parseClipboard(raw: string) {
  const rows: string[][] = [];
  let row: string[] = [],
    value = "",
    quoted = false;
  const text = raw.replace(/\r\n?/g, "\n");
  for (let i = 0; i < text.length; i++) {
    const c = text[i];
    if (c === '"' && quoted && text[i + 1] === '"') {
      value += '"';
      i++;
    } else if (c === '"' && (quoted || !value)) quoted = !quoted;
    else if (!quoted && (c === "\t" || c === "\n")) {
      row.push(value);
      value = "";
      if (c === "\n") {
        rows.push(row);
        row = [];
      }
    } else value += c;
  }
  if (quoted)
    throw Error("닫히지 않은 따옴표가 있습니다. 복사한 범위를 확인하세요.");
  row.push(value);
  rows.push(row);
  return rows;
}
export function useBatch() {
  const session = useSession(),
    division = ref(session.requestDivision),
    kind = ref<BatchKind>("WORD"),
    buckets = ref<Record<BatchKind, Line[]>>({
      WORD: [],
      DOMAIN: [],
      CODE: [],
      TERM: [],
    }),
    rows = computed({
      get: () => buckets.value[kind.value],
      set: (value: Line[]) => (buckets.value[kind.value] = value),
    }),
    fields = computed(() => active(session.schemas[kind.value])),
    labels = computed(() => [
      ...layouts[kind.value],
      ...fields.value.map((f) => f.head),
    ]),
    target = computed(() => kinds[kind.value]),
    prefix = computed(() => "bulk-apply/" + resources[kind.value] + "/"),
    busy = ref(false),
    error = ref(""),
    notice = ref(""),
    onlyErrors = ref(false);
  const selected = computed(() => rows.value.filter((r) => r.checked && !r.placeholder)),
    errors = computed(() => rows.value.filter((r) => r.error));
  const errorKeys = ref(new Set<number>());
  const visible = computed(() =>
    onlyErrors.value
      ? rows.value.filter((r) => errorKeys.value.has(r.key))
      : rows.value,
  );
  function toggleErrors() {
    errorKeys.value = new Set(errors.value.map((r) => r.key));
    onlyErrors.value = !onlyErrors.value;
  }
  const all = computed({
    get: () => visible.value.some(r=>!r.placeholder) && visible.value.every((r) => r.placeholder||r.checked),
    set: (v: boolean) => visible.value.forEach((r) => (r.checked = !r.placeholder&&v)),
  });
  function reset(r: Line) {
    r.error = "";
    r.valid = false;
    notice.value = "";
    error.value = "";
  }
  const termTools=useBatchTerms(division,reset);
  function transferWords(items:Missing[]){
    const bucket=buckets.value.WORD;
    const existing=new Set(bucket.map(r=>r.wordNm.trim()));
    const list=items.filter(part=>!existing.has(part.wordNm));
    if(bucket.length+list.length>500)throw Error("단어 작업 표는 최대 500행입니다. 선택 개수를 줄이세요.");
    for(const part of list){
      const english=part.engNm.split(/[;,]/)[0].trim().replace(/\b[a-z]/g,c=>c.toUpperCase());
      bucket.push(line("WORD",active(session.schemas.WORD),[part.wordNm,english,part.engAbbrNm,part.classifier?"Y":"N",part.wordDesc,"신규"]));
    }
    return list.length;
  }
  function rename(r: Line) {
    reset(r);
    if(r.placeholder&&r.wordNm.trim()){r.placeholder=false;r.checked=true;}
    if(r.split){
      if(r.extra.도메인명===r.split.suggested)r.extra.도메인명="";
      r.extra.구성단어=r.engAbbrNm=r.engNm="";
      r.split=undefined;
    }
    r.source = undefined;
    r.choices = [];
    r.resolved = "";
    r.explicit = false;
    r.applyType = "NEW";
  }
  function pick(r: Line, id: string, replace = false) {
    r.source = r.choices.find((x) => x.wordId === id);
    const original = r.source;
    if (!original) return;
    for (const f of fields.value)
      if (replace || !r.custom[f.id])
        r.custom[f.id] = original.custom?.[f.id] || "";
    for (const key of Object.keys(r.extra))
      if (replace || !r.extra[key]) r.extra[key] = original.extra?.[key] || "";
    for (const key of ["engNm", "engAbbrNm", "wordDesc", "classYn"] as const)
      if (replace || !r[key]) r[key] = original[key];
  }
  function classify(r: Line) {
    reset(r);

    if (r.applyType === "NEW") {
      r.source = undefined;
      r.classYn ||= "N";
    } else if (r.choices.length === 1) pick(r, r.choices[0].wordId);
    if (!operations[r.applyType]) r.error = "작업구분 확인";
    else if (r.applyType !== "NEW" && !r.source)
      r.error = r.choices.length ? "원본 선택 필요" : "등록 항목 없음";
  }
  async function resolve(list: Line[], force = false) {
    const fresh = list.filter(
      (r) => force || !r.resolved || r.resolved !== r.wordNm.trim(),
    );
    if (!fresh.length) return;
    const options: Candidate[] = await session.call(prefix.value + "lookup", {
      stdDivCd: division.value,
      names: fresh.map((r) => r.wordNm),
    });
    for (const r of fresh) {
      r.wordNm = r.wordNm.trim();
      r.resolved = r.wordNm;
      r.choices = options.filter((c) => c.wordNm === r.wordNm);
      if (force) r.source = undefined;
      const byType=kind.value==="DOMAIN" && r.extra.데이터타입 && r.extra.길이
        ? r.choices.filter(c=>c.extra?.데이터타입===r.extra.데이터타입.toUpperCase() &&
            Number(c.extra.길이)===Number(r.extra.길이)&&Number(c.extra.소수점||0)===Number(r.extra.소수점||0))
        : undefined;
      if (!r.explicit) r.applyType = (byType??r.choices).length ? "UPDATE" : "NEW";
      if (r.applyType !== "NEW" && r.choices.length > 1) {
        const matching = byType??r.choices.filter((c) => c.engAbbrNm === r.engAbbrNm);
        if (matching.length === 1) pick(r, matching[0].wordId);
      }
      classify(r);
      if (!r.wordNm) r.error = labels.value[0] + " 필수";
      if (r.applyType === "NEW" && kind.value === "CODE") {
        const groups=session.groupsFor(division.value,true);
        r.extra.그룹 ||= groups.includes("코드")?"코드":groups.length===1?groups[0]:"";
        r.extra.코드구분 ||= "공통";
        r.extra.코드유형 ||= "단일";
      }
    }
  }
  async function run(fn: () => Promise<void>) {
    if (busy.value) return;
    busy.value = true;
    error.value = notice.value = "";
    try {
      await fn();
    } catch (e) {
      error.value = (e as Error).message;
    } finally {
      busy.value = false;
    }
  }
  async function append(matrix: string[][], file = false) {
    const data = matrix
      .map((row) => row.map((c) => c.trim()))
      .filter((row) => row.some(Boolean));
    if (!data.length) throw Error("입력할 데이터가 없습니다.");
    const labels = [
      ...layouts[kind.value],
      ...fields.value.map((f) => f.head.replace(/\s/g, "")),
    ];
    const header = data[0].map((c) =>
      c
        .replace(/\s|\*|\(필수\)/g, "")
        .replace(/^영문약어$/, "영문약어명")
        .replace(/^구성단어\(쉼표\)$/, "구성단어")
        .replace(/^도메인그룹$/, "그룹"),
    );
    const headings =
      header.includes(labels[0]) &&
      (file ||
        header.length === 1 ||
        header.some((h) => h !== labels[0] && labels.includes(h)));
    if (
      !headings &&
      (file ||
        Object.values(layouts).some(
          (cols) => header[0] === cols[0] && header.includes("영문약어명"),
        ))
    )
      throw Error(target.value + " 양식을 사용하세요.");
    if (headings && header.some((h, i) => h && header.indexOf(h) !== i))
      throw Error("머리글이 중복됩니다.");
    if (
      headings &&
      header.some((h) => h && h !== "표준구분" && !labels.includes(h))
    )
      throw Error("지원하지 않는 열이 있습니다. 일괄 작업 양식을 확인하세요.");
    const divIndex = headings ? header.indexOf("표준구분") : -1;
    if (headings) data.shift();
    if (!data.length) throw Error("머리글 아래에 항목을 입력하세요.");
    if (data.length + rows.value.length > 500)
      throw Error("한 번에 500행까지 작업할 수 있습니다.");
    const incoming = data.map((row, i) => {
      if (headings && row.some((cell, j) => cell && !header[j]))
        throw Error(i + 2 + "행에 머리글이 없는 값이 있습니다.");
      if (
        divIndex >= 0 &&
        row[divIndex] &&
        ![division.value, session.divisions[division.value]].includes(
          row[divIndex],
        )
      )
        throw Error(i + 2 + "행의 표준구분이 선택한 사전과 다릅니다.");
      if (!headings && row.slice(labels.length).some(Boolean))
        throw Error(
          labels[0] +
            "부터 마지막 항목까지 최대 " +
            labels.length +
            "열을 복사하세요.",
        );
      return line(
        kind.value,
        fields.value,
        headings ? labels.map((h) => row[header.indexOf(h)] || "") : row,
      );
    });
    await resolve(incoming);
    rows.value.push(...incoming);
    onlyErrors.value = false;
    notice.value = incoming.length + "행을 불러왔습니다.";
  }
  function paste(e: ClipboardEvent) {
    const raw = e.clipboardData?.getData("text/plain") || "";
    if (
      (e.target instanceof HTMLInputElement ||
        e.target instanceof HTMLTextAreaElement) &&
      !/[\t\n\r]/.test(raw)
    )
      return;
    e.preventDefault();
    run(() => append(parseClipboard(raw)));
  }
  function add(after?:Line) {
    if(rows.value.length>=500)return;
    onlyErrors.value=false;
    const next=line(kind.value,fields.value);
    if(after){
      next.placeholder=true;
      next.checked=false;
      rows.value.splice(rows.value.indexOf(after)+1,0,next);
    }else rows.value.push(next);
    return next;
  }
  function remove() {
    rows.value = rows.value.filter((r) => !r.checked);
    if(rows.value.every(r=>r.placeholder))rows.value=[];
    onlyErrors.value = false;
    notice.value = error.value = "";
  }
  async function excel(file?: File) {
    const body = new FormData();
    if (file) body.append("file", file);
    const res = await fetch(
      "/api/v1/" +
        (file
          ? prefix.value + "preview"
          : "bulk-apply/template?targetTypeCd=" + kind.value + "_BATCH"),
      {
        method: file ? "POST" : "GET",
        headers: { Authorization: "Bearer " + session.token },
        body: file ? body : undefined,
      },
    );
    if (!res.ok)
      throw Error((await res.json()).message || "Excel 파일을 확인하세요.");
    if (file) await append((await res.json()).data, true);
    else {
      const link = document.createElement("a");
      link.href = URL.createObjectURL(await res.blob());
      link.download = "표준" + target.value + "_일괄작업.xlsx";
      link.click();
      setTimeout(() => URL.revokeObjectURL(link.href), 1000);
    }
  }
  function payload(r: Line) {
    return {
      custom: r.custom,
      extra: r.extra,
      wordNm: r.wordNm,
      engNm: r.engNm,
      engAbbrNm: r.engAbbrNm,
      classYn: r.classYn,
      wordDesc: r.wordDesc,
      applyType: r.applyType,
      wordId: r.source?.wordId,
      baseId: r.source?.baseId,
    };
  }
  async function generate() {
    const list = selected.value.filter((r) => r.applyType !== "DELETE");
    if (!list.length) throw Error("신규 또는 변경할 단어를 선택하세요.");
    await resolve(list);
    if (
      list.some((r) => r.engAbbrNm) &&
      !confirm("선택한 행의 기존 영문약어도 다시 생성할까요?")
    )
      return;
    const data = await session.call("bulk-apply/words/generate", {
      stdDivCd: division.value,
      rows: list.map(payload),
      reserved: rows.value
        .filter((r) => !list.includes(r))
        .map((r) => r.engAbbrNm)
        .filter(Boolean),
    });
    let count = 0;
    list.forEach((r, i) => {
      reset(r);
      if (data[i].error) r.error = data[i].error;
      else {
        r.engAbbrNm = data[i].abbr;
        r.engNm = r.engNm
          .trim()
          .replace(/\s+/g, " ")
          .replace(/\b[a-z]/g, (c) => c.toUpperCase());
        count++;
      }
    });
    onlyErrors.value = false;
    notice.value = count + "건의 약어를 생성했습니다.";
  }
  async function stage(validateOnly: boolean, done: (draft: string) => void) {
    const list = selected.value;
    await resolve(list);
    const response = await session.call(
      prefix.value + "stage?validateOnly=" + validateOnly,
      { stdDivCd: division.value, rows: list.map(payload) },
    );
    list.forEach((r, i) => {
      r.error = response.errors?.[i] || "";
      r.valid = !r.error;
    });
    onlyErrors.value = false;
    if (response.errors) {
      const n = Object.keys(response.errors).length;
      if (n)
        error.value =
          n + "건을 수정하세요. 선택한 항목은 아직 추가되지 않았습니다.";
      else notice.value = list.length + "건 모두 검증을 통과했습니다.";
    } else {
      remove();
      done(response.draft);
    }
  }
  return {
    kind,
    fields,
    labels,
    buckets,
    target,
    division,
    rows,
    busy,
    error,
    notice,
    onlyErrors,
    toggleErrors,
    selected,
    visible,
    errors,
    all,
    reset,
    rename,
    pick,
    classify,
    resolve,
    run,
    append,
    paste,
    add,
    remove,
    excel,
    generate,
    stage,
    transferWords,
    ...termTools,
  };
}
