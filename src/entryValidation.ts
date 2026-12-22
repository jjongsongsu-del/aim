import type { Row, Entry } from "./catalog";
export function entryErrors(f: Row, submit: boolean, items: Entry[]) {
  const kind = f.targetTypeCd,
    isWord = kind === "WORD",
    wordLike = isWord || kind === "SYNONYM" || kind === "FORBIDDEN";
  const bad: Record<string, string> = {};
  if (!f.wordNm.trim()) bad.wordNm = "이름을 입력하세요.";
  if ((isWord || kind === "FORBIDDEN") && !f.engNm.trim())
    bad.engNm = "영문명을 입력하세요.";
  if (
    !f.engAbbrNm.trim() &&
    (wordLike || kind === "TERM" || f.detail.parts.length > 0)
  )
    bad.engAbbrNm = "약어를 입력하세요.";
  if (kind !== "SYNONYM" && !f.wordDesc.trim())
    bad.wordDesc = "설명을 입력하세요.";
  if (submit) {
    if (
      !isWord &&
      kind !== "SYNONYM" &&
      !/^[가-힣A-Z0-9]+$/.test(f.wordNm.trim())
    )
      bad.wordNm = "한글, 영문 대문자, 숫자만 사용할 수 있습니다.";
    if (isWord && !/^[A-Z0-9]+$/.test(f.engAbbrNm.trim()))
      bad.engAbbrNm = "영문 대문자와 숫자만 입력하세요.";
    if (f.wordDesc.trim() === f.wordNm.trim())
      bad.wordDesc = "설명은 항목명과 달라야 합니다.";
  }
  if (submit) {
    const d = f.detail,
      find = (id: string) => items.find((w) => w.wordId === id);
    if (kind === "TERM") {
      if (!d.parts.length || d.parts.some((id) => !find(id)))
        bad.parts = "구성 단어를 선택하세요.";
      else if (
        d.parts.map((id) => find(id)?.wordNm).join("") !== f.wordNm.trim()
      )
        bad.wordNm = "구성 단어 순서와 용어명을 확인하세요.";
      else if (find(d.parts[d.parts.length - 1])?.classYn !== "Y")
        bad.parts = "마지막 단어는 분류어여야 합니다.";
      if (!find(d.domainId)) bad.domainId = "도메인을 연결하세요.";
    }
    if (kind === "DOMAIN" || kind === "CODE") {
      if (!d.groupNm) bad.groupNm = "도메인그룹을 선택하세요.";
      if (!Number.isInteger(d.length) || d.length <= 0)
        bad.length = "길이는 양의 정수로 입력하세요.";
      if (!Number.isInteger(d.scale) || d.scale < 0 || d.scale >= d.length)
        bad.scale = "소수점은 0 이상, 길이 미만으로 입력하세요.";
      if (d.restrictClass && !d.classifiers.length)
        bad.classifiers = "분류어 제한에 사용할 분류어를 선택하세요.";
    }
  }
  return bad;
}
