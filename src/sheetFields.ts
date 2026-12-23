import { codeTypes } from "./catalog";
export const labels: Record<string, string> = {
  sheetTitle: "신청서 제목",
  sheetNote: "신청 내용",
  wordNm: "이름",
  engNm: "영문명",
  engAbbrNm: "영문약어명",
  wordDesc: "설명",
  classYn: "분류어 여부",
  groupNm: "도메인그룹",
  infoType: "인포타입명",
  dataType: "자료형",
  length: "길이",
  scale: "소수점",
  values: "유효값",
  parts: "구성 단어",
  domainId: "도메인",
  classifiers: "분류어",
  parentId: "대응 단어",
  sources: "참조 코드",
  personal: "개인신용정보",
  mask: "마스킹",
  visible: "화면 사용",
  encrypt: "암호화 대상",
  category: "코드구분",
  codeType: "코드유형",
  storage: "저장형식",
  display: "표현형식",
  unit: "단위",
  minimum: "최소값",
  maximum: "최대값",
  systemNm: "시스템",
  dbNm: "데이터베이스",
  tableNm: "코드테이블",
  columnNm: "코드컬럼",
  codeId: "코드ID",
  codeSources: "개별코드 연결",
  restrictClass: "분류어 제한",

  autoTerm: "용어 자동등록",
  usages: "사용처",
  synonym: "이음동의어 여부",
  value: "코드값",
  name: "값 이름",
  description: "설명",
  start: "시작일",
  end: "종료일",
  position: "순서",
  parent: "상위 코드",
  subject: "주제영역",
  physicalModel: "물리 모델",
  system: "시스템",
  model: "모델",
  entity: "엔터티",
  attribute: "속성",
  db: "DB",
  table_name: "테이블",
  column_name: "컬럼",
};
export function formatField(
  field: string,
  v: unknown,
  names?: Record<string,string>,
): string {
  if (v == null || v === "") return "—";
  if (typeof v === "boolean") return v ? "예" : "아니요";
  if (Array.isArray(v))
    return v.map((x) => formatField(field, x, names)).join(" · ") || "—";
  if (typeof v === "object")
    return Object.entries(v)
      .filter(([, x]) => x !== "" && x != null)
      .map(([k, x]) => (labels[k] || k) + " " + formatField(k, x, names))
      .join("\n");
  const raw = String(v);
  if (field === "category")
    return raw === "COMMON"
      ? "공통코드"
      : raw === "INDIVIDUAL"
        ? "개별코드"
        : raw;
  if (field === "codeType")
    return codeTypes[raw as keyof typeof codeTypes] || raw;
  if (field === "classYn") return raw === "Y" ? "예" : "아니요";
  return ["parts", "domainId", "classifiers", "parentId", "sources"].includes(
    field,
  )
    ? names?.[raw] || raw
    : raw;
}
