export const controls = {
  INPUT: "한 줄 입력",
  COMBO: "콤보",
  RADIO: "라디오",
  TEXTAREA: "여러 줄 입력",
  CHECKBOX: "체크박스",
};
export type Field = {
  id: string;
  head: string;
  type: keyof typeof controls;
  multi: boolean;
  options: string[];
  maxLength: number;
  required: boolean;
  enabled: boolean;
  hint: string;
};
export type Schema = { revision: number; fields: Field[] };
export type FieldValues = Record<string, string>;
export function active(schema?: Schema) {
  return (schema?.fields || []).filter((f) => f.enabled);
}
export function selected(raw: string) {
  return (raw || "")
    .split(/[|,]/)
    .map((s) => s.trim())
    .filter(Boolean);
}
export function issue(field: Field, raw: string) {
  const value = (raw || "").trim();
  if (!value) return field.required ? field.head + " 항목은 필수입니다." : "";
  if (field.type === "INPUT" || field.type === "TEXTAREA")
    return value.length > field.maxLength
      ? field.head + " 항목은 " + field.maxLength + "자까지 입력하세요."
      : "";
  const parts = selected(value);
  return !parts.length ||
    (!field.multi && parts.length > 1) ||
    parts.some((v) => !field.options.includes(v)) ||
    new Set(parts).size !== parts.length
    ? field.head + " 선택값을 확인하세요."
    : "";
}
