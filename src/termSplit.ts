import type { Entry } from "./catalog";
export type Part = Pick<
  Entry,
  "wordNm" | "engNm" | "engAbbrNm" | "wordDesc"
> & {
  wordId?: string;
  classYn?: string;
  statusCd?: string;
  source?: string;
};
export type Index = Map<string, Part[]>;
export function dictionary(items: Entry[], division: string) {
  const index: Index = new Map();
  for (const w of items) {
    if (
      w.stdDivCd !== division ||
      w.targetTypeCd !== "WORD" ||
      !w.wordNm ||
      w.applyType === "DELETE"
    )
      continue;
    const group = index.get(w.wordNm) ?? [];
    if (!group.some((p) => p.wordId === w.wordId)) group.push(w);
    index.set(w.wordNm, group);
  }
  return index;
}
type Path = { parts: Part[]; missing: number; unknown: number; drafts: number };
function rank(a: Path, b: Path, final: boolean) {
  const domain = (p: Path) => {
    const end = p.parts[p.parts.length - 1];
    return end.classYn === "Y" ? end.wordNm.length : 0;
  };
  const diff =
    (final ? domain(b) - domain(a) : 0) ||
    a.missing - b.missing ||
    a.unknown - b.unknown ||
    a.drafts - b.drafts;
  if (diff) return diff;
  for (let i = 1; i <= Math.min(a.parts.length, b.parts.length); i++) {
    const x = a.parts[a.parts.length - i],
      y = b.parts[b.parts.length - i];
    if (x.wordNm.length !== y.wordNm.length)
      return y.wordNm.length - x.wordNm.length;
  }
  return a.parts
    .map((w) => w.engAbbrNm)
    .join("_")
    .localeCompare(b.parts.map((w) => w.engAbbrNm).join("_"));
}
// Keep the five best paths for each prefix; a suffix must never displace a better complete split.
export function splitTerm(name: string, words: Index, refs?: Part[]) {
  const lookup = new Map(refs?.map((w) => [w.wordNm, w]));
  const paths: Path[][] = Array.from({ length: name.length + 1 }, () => []);
  paths[0].push({ parts: [], missing: 0, unknown: 0, drafts: 0 });
  for (let end = 1; end <= name.length; end++) {
    const out = paths[end];
    for (let start = 0; start < end; start++) {
      if (!paths[start].length) continue;
      const wordNm = name.slice(start, end);
      let options = words.get(wordNm);
      if (!options && refs) {
        const ref = lookup.get(wordNm);
        options = [ref ?? { wordNm, engNm: "", engAbbrNm: "", wordDesc: "" }];
      }
      for (const part of options ?? [])
        for (const prev of paths[start]) {
          const last = prev.parts[prev.parts.length - 1];
          if (
            !part.wordId &&
            !part.source &&
            last &&
            !last.wordId &&
            !last.source
          )
            continue;
          out.push({
            parts: [...prev.parts, part],
            missing: prev.missing + (part.wordId ? 0 : wordNm.length),
            unknown:
              prev.unknown + (part.wordId || part.source ? 0 : wordNm.length),
            drafts: prev.drafts + Number(part.statusCd === "TEMP"),
          });
        }
    }
    out.sort((a, b) => rank(a, b, end === name.length));
    out.splice(5);
  }
  const best = paths[name.length][0];
  return paths[name.length]
    .filter((p) => p.unknown === best.unknown)
    .map((p) => p.parts);
}
