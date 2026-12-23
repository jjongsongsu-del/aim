export const labels = {
  WORD: "단어",
  TERM: "용어",
  DOMAIN: "도메인",
  CODE: "코드",
} as const;
export type Dictionary = keyof typeof labels;
export const dictionaries = Object.keys(labels) as Dictionary[];
export const levels = { ERROR: "오류", WARN: "주의", OFF: "사용 안 함" };
export type Level = keyof typeof levels;
export type Rule = {
  id: string;
  kind: Dictionary;
  label: string;
  help: string;
};
export type Config = {
  revision: number;
  levels: Record<string, Level>;
  minDescription: number;
  types: Record<string, string>;
  suffixes: Record<string, string>;
};
export type Setup = {
  config: Config;
  rules: Rule[];
  word: {
    nameMin: number;
    nameMax: number;
    unit: string;
    min: number;
    max: number;
    characters: string;
  };
};
export type Finding = {
  kind: Dictionary;
  rule: string;
  level: Level;
  location: string;
  name: string;
  abbr: string;
  message: string;
};
export type Report = {
  total: number;
  affected: number;
  counts: Partial<Record<Dictionary, number>>;
  issues: Finding[];
};
export function wordSummary(w: Setup["word"]) {
  return (
    w.characters +
    " · 단어명 " +
    w.nameMin +
    "~" +
    w.nameMax +
    (w.unit === "BYTE" ? "바이트" : "자") +
    " · 약어 " +
    w.min +
    "~" +
    w.max +
    "자"
  );
}
export function download(blob: Blob, filename: string) {
  const a = document.createElement("a");
  a.href = URL.createObjectURL(blob);
  a.download = filename + ".xlsx";
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 10000);
}
