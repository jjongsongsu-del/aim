export const kinds = {
  WORD: "단어",
  TERM: "용어",
  DOMAIN: "도메인",
  CODE: "코드",
  FORBIDDEN: "금칙어",
  SYNONYM: "이음동의어",
};
export type Kind = keyof typeof kinds;
export const resources = {
  WORD: "words",
  FORBIDDEN: "aliases",
  SYNONYM: "aliases",
  DOMAIN: "domains",
  CODE: "codes",
  TERM: "terms",
};
export const codeTypes = {
  SINGLE: "단일코드",
  TREE: "계층코드",
  REFERENCE: "참조코드",
  MERGE: "통합코드",
};
export const dataTypes: Record<string, string> = {
  VARCHAR: "VC",
  CHAR: "C",
  NUMBER: "N",
  NUMERIC: "N",
  DATE: "DT",
  DATETIME: "DTM",
};
export type Usage = {
  subject?: string;
  physicalModel?: string;
  dataType?: string;
  system: string;
  model: string;
  entity: string;
  attribute: string;
  db: string;
  table_name: string;
  column_name: string;
};
export type CodeSource = { tableNm:string; columnNm:string; codeId:string; systemNm?:string; dbNm?:string };
export type CodeValue = {
  value: string;
  name: string;
  position: number;
  parent: string;
  description: string;
  start: string;
  end: string;
};
export function attributes(kind: Kind) {
  return {
    custom: {} as Record<string,string>,
    autoTermCustom: {} as Record<string,string>,
    usages: [] as Usage[],
    parentId: "",
    domainId: "",
    groupNm: kind === "CODE" ? "코드" : "",
    dataType: kind === "CODE" ? "CHAR" : "VARCHAR",
    length: kind === "CODE" ? 2 : 10,
    scale: 0,
    infoType: "",
    storage: "",
    display: "",
    unit: "",
    minimum: "",
    maximum: "",
    category: "COMMON",
    codeType: "SINGLE",
    systemNm: "",
    dbNm: "",
    tableNm: "",
    restrictClass: false,
    autoTerm: false,
    personal: false,
    encrypt: false,
    visible: false,
    mask: false,
    parts: [] as string[],
    classifiers: [] as string[],
    sources: [] as string[],
    values: [] as CodeValue[],
    codeSources: [] as CodeSource[],
  };
}
export type Detail = ReturnType<typeof attributes>;
export type InfoType = Pick<Detail,"dataType"|"length"|"scale">;
export type Row = {
  sheetId?: number;
  staged?: boolean;
  applicantNm?: string;
  applicantDeptNm?: string;
  processor?: string;
  myOrderSeq?: number;
  stepName?: string;
  stepType?: string;
  voteRule?: string;
  changedFields?: { fieldNm: string; beforeVal: unknown; afterVal: unknown }[];
  reqId?: string;
  wordId?: string;
  baseId?: string;
  wordNm: string;
  engNm: string;
  engAbbrNm: string;
  wordDesc: string;
  stdDivCd: string;
  classYn: string;
  statusCd: string;
  applyType: string;
  applyDtm?: string;
  processedDtm?: string;
  rejectReason?: string;
  targetTypeCd: Kind;
  detail: Detail;
};
export type Entry = Row & { wordId: string };
export function requestName(row:Pick<Row,"wordNm"|"targetTypeCd"> & {detail?:Detail;infoType?:string|null}){
  return row.targetTypeCd==="DOMAIN" ? row.detail?.infoType||row.infoType||row.wordNm : row.wordNm;
}
export type Impact = {
  items: {
    stdDivCd: string;
    domainGrpNm: string;
    dataTypeCd: string;
    dataLen: number;
    decLen: number;
    id: string;
    kind: Kind;
    name: string;
    abbr: string;
    info: string;
    depth: number;
  }[];
  usages: {
    subject?: string;
    physicalModel?: string;
    dataType?: string;
    term: string;
    system: string;
    model: string;
    entity: string;
    attribute: string;
    db: string;
    table_name: string;
    column_name: string;
  }[];
  totalImpactCount: number;
};
export function warnings(f: Row, items: Entry[]) {
  const d = f.detail,
    notes: string[] = [];
  if (f.applyType === "DELETE") return notes;
  if (f.targetTypeCd === "WORD") {
    if (/^(.)\1\1/.test(f.wordNm))
      notes.push("같은 접두사를 세 번 이상 반복하지 않는 표현을 권장합니다.");
    if (/^(JUSO|GEUMAEK|IREUM|BEONHO|ILJA)$/.test(f.engAbbrNm))
      notes.push("한글 발음보다 영문 의미를 바탕으로 약어를 작성하세요.");
  }
  if (["CODE", "DOMAIN"].includes(f.targetTypeCd)) {
    if (d.dataType === "CHAR")
      notes.push("문자형은 가변 길이 VARCHAR를 권장합니다.");
    if (d.groupNm === "코드" && !/(코드|여부|유무)$/.test(f.wordNm))
      notes.push("코드 도메인은 이름 끝에 코드 사용을 권장합니다.");
    if (
      d.groupNm === "날짜" &&
      !["YYYYMMDD", "YYYYMM", "YYYY-MM-DD HH24:MI:SS"].includes(d.storage)
    )
      notes.push("날짜 저장형식을 확인하세요.");
    if (d.groupNm === "날짜" && ["NUMBER", "NUMERIC"].includes(d.dataType))
      notes.push(
        "날짜는 일자 VARCHAR(8), 일시 DATE 또는 DATETIME을 권장합니다.",
      );
    if (!d.parts.length)
      notes.push(
        "단어를 연결하지 않으면 단어 변경영향에 이 도메인이 표시되지 않습니다.",
      );
  }
  if (f.targetTypeCd === "TERM") {
    const domain = items.find((w) => w.wordId === d.domainId);
    if (/현재|전체/.test(f.wordNm))
      notes.push("현재·전체 수식어는 사용을 지양하세요.");
    const names = d.parts.map(
      (id) => items.find((w) => w.wordId === id)?.wordNm || "",
    );
    const compound = items.find(
      (w) =>
        w.targetTypeCd === "WORD" &&
        !d.parts.includes(w.wordId) &&
        names.some((_, i) =>
          names
            .slice(i)
            .some(
              (_, j) =>
                j > 0 && names.slice(i, i + j + 1).join("") === w.wordNm,
            ),
        ),
    );
    if (compound)
      notes.push(
        "등록된 복합어 " + compound.wordNm + " 우선 사용을 권장합니다.",
      );
    if (/금금액|수량수량|개수건수/.test(f.wordNm))
      notes.push("유사 의미의 단어가 반복되는지 확인하세요.");
    if (f.wordNm.length > 20) notes.push("용어명은 20자 이내를 권장합니다.");
    if (/^\d/.test(f.wordNm)) notes.push("숫자로 시작하는 용어를 확인하세요.");
    if (/부터|까지/.test(f.wordNm))
      notes.push("시작과 종료의 의미가 분명한 이름을 권장합니다.");
    if (f.wordNm.includes("기간"))
      notes.push("기간은 년수·월수·일수 등의 표현을 권장합니다.");
    if (
      f.wordNm.endsWith("일자") &&
      (domain?.wordNm !== "일자" ||
        domain.detail.groupNm !== "날짜" ||
        domain.detail.dataType !== "VARCHAR" ||
        domain.detail.length !== 8 ||
        domain.detail.storage !== "YYYYMMDD")
    )
      notes.push("일자에는 YYYYMMDD 형식을 권장합니다.");
    if (
      f.wordNm.endsWith("일시") &&
      (domain?.detail.groupNm !== "날짜" ||
        !["DATE", "DATETIME"].includes(domain?.detail.dataType || ""))
    )
      notes.push("일시는 DATE 또는 DATETIME을 권장합니다.");
    if (new Set(d.parts).size < d.parts.length)
      notes.push("구성 단어가 반복됩니다.");
    if (
      d.parts
        .map((id) => items.find((w) => w.wordId === id)?.engAbbrNm)
        .join("_") !== f.engAbbrNm
    )
      notes.push("추천 영문약어와 입력한 값이 다릅니다.");
  }
  return notes;
}
