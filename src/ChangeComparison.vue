<script setup lang="ts">
import { ref, computed } from "vue";
import { GitCompareArrows, X } from "lucide-vue-next";
import { kinds, codeTypes } from "./catalog";
import type { Line } from "./sheetSelection";
const props = defineProps<{
  line: Pick<
    Line,
    "targetTypeCd" | "wordNm" | "changes" | "referenceNames" | "retryComparison"
  >;
  retry?: boolean;
  rounds?: { from: number; to: number };
}>();
const source = computed(() =>
  props.retry ? props.line.retryComparison : undefined,
);
const heading = computed(() =>
  source.value ? "반려 당시 · 재신청 비교" : "변경 전후 비교",
);
const allFields = ref(props.rounds?.to === 1);
const fields = computed(() => {
  const c = source.value;
  if (!c) return props.line.changes || [];
  const before = {
    ...c.before,
    sheetTitle: c.title,
    sheetNote: c.note,
  } as Record<string, unknown>;
  const after = {
    ...c.after,
    sheetTitle: c.newTitle,
    sheetNote: c.newNote,
  } as Record<string, unknown>;
  return [
    ...new Set([
      "wordNm",
      "engNm",
      "engAbbrNm",
      "wordDesc",
      ...Object.keys(before),
      ...Object.keys(after),
    ]),
  ]
    .filter(
      (k) =>
        ![before[k], after[k]].every(
          (v) => v == null || v === "" || (Array.isArray(v) && !v.length),
        ),
    )
    .map((field) => ({ field, before: before[field], after: after[field] }));
});
const dialog = ref<HTMLDialogElement>();
const labels: Record<string, string> = {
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
function show(
  field: string,
  v: unknown,
  names = props.line.referenceNames,
): string {
  if (v == null || v === "") return "—";
  if (typeof v === "boolean") return v ? "예" : "아니요";
  if (Array.isArray(v))
    return v.map((x) => show(field, x, names)).join(" · ") || "—";
  if (typeof v === "object")
    return Object.entries(v)
      .filter(([, x]) => x !== "" && x != null)
      .map(([k, x]) => (labels[k] || k) + " " + show(k, x, names))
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
const diffs = computed(() => {
  const result: { title: string; old: string; next: string }[] = [];
  for (const { field, before, after } of fields.value) {
    const title = labels[field] || field;
    const oldValue = show(field, before, source.value?.oldNames);
    const newValue = show(field, after, source.value?.newNames);
    const same =
      JSON.stringify(before) === JSON.stringify(after) && oldValue === newValue;
    if (source.value && same && !allFields.value) continue;
    if (
      (field === "values" || field === "usages" || field==="codeSources") &&
      Array.isArray(before) &&
      Array.isArray(after)
    ) {
      const keyed = (values: Record<string, unknown>[]) =>
        new Map(
          values.map((v, i) => [
            field === "values" ? String(v.value) : String(i + 1),
            v,
          ]),
        );
      const a = keyed(before),
        b = keyed(after);
      for (const key of new Set([...a.keys(), ...b.keys()])) {
        const old = a.get(key),
          next = b.get(key);
        if (!old || !next)
          result.push({
            title: title + " " + key + (old ? " 삭제" : " 추가"),
            old: show(field, old),
            next: show(field, next),
          });
        else
          for (const k of new Set([...Object.keys(old), ...Object.keys(next)]))
            if (allFields.value || old[k] !== next[k])
              result.push({
                title: title + " " + key + " · " + (labels[k] || k),
                old: show(k, old[k]),
                next: show(k, next[k]),
              });
      }
    } else
      result.push({
        title,
        old: oldValue,
        next: newValue,
      });
  }
  return result;
});
</script>
<template>
  <button
    v-if="!rounds"
    class="compare"
    type="button"
    @click.stop="dialog?.showModal()"
  >
    <GitCompareArrows />{{ source ? "재신청 비교" : "변경 비교" }}
  </button>
  <component
    :is="rounds ? 'div' : 'dialog'"
    ref="dialog"
    :class="rounds ? 'inlineComparison' : 'comparison'"
    :aria-label="heading"
    @click.stop
    @keydown.stop
  >
    <div v-if="!rounds" class="head">
      <GitCompareArrows /><strong>{{ heading }}</strong
      ><button aria-label="비교 닫기" @click="dialog?.close()"><X /></button>
    </div>
    <div class="caption">
      {{ kinds[line.targetTypeCd] }} · {{ line.wordNm }}
      <label v-if="source && rounds?.to !== 1"
        ><input type="checkbox" v-model="allFields" /> 동일 항목 포함</label
      ><b>{{ allFields ? "전체" : "변경" }} {{ diffs.length }}건</b>
    </div>
    <div class="diffs">
      <div v-if="source && !rounds" class="rejection">
        <strong
          >원 신청서 {{ source.sheet ? "#" + source.sheet : "단건" }} ·
          {{ source.processor }}
          {{
            source.processedAt
              ? new Date(source.processedAt).toLocaleString("ko-KR")
              : ""
          }}
          반려</strong
        >
        <div>반려 사유 · {{ source.reason || "기록 없음" }}</div>
      </div>
      <table>
        <thead>
          <tr>
            <th>{{ allFields ? "항목" : "변경 항목" }}</th>
            <th v-if="rounds?.to !== 1">
              {{
                rounds
                  ? rounds.from + "차 제출값"
                  : source
                    ? "반려 당시"
                    : "변경 전"
              }}
            </th>
            <th>
              {{
                rounds
                  ? rounds.to + "차 제출값"
                  : source
                    ? "재신청 시"
                    : "변경 후"
              }}
            </th>
          </tr>
        </thead>
        <tbody>
          <tr
            :class="{ same: source && r.old === r.next }"
            v-for="(r, i) in diffs"
            :key="i"
          >
            <td>{{ r.title }}</td>
            <td v-if="rounds?.to !== 1">{{ r.old }}</td>
            <td>{{ r.next }}</td>
          </tr>
        </tbody>
      </table>
      <p v-if="!diffs.length">
        {{
          source || line.changes
            ? "변경된 필드가 없습니다."
            : "신청 당시 원본을 찾을 수 없습니다."
        }}
      </p>
    </div>
  </component>
</template>
<style scoped>
.inlineComparison .diffs {
  max-height: none;
  overflow: visible;
}
.inlineComparison td,
.inlineComparison th {
  padding: 9px 12px;
}
.inlineComparison .caption {
  padding: 12px 0;
}
.rejection {
  padding: 12px 15px;
  margin-bottom: 12px;
  background: #fff5f2;
  border-left: 3px solid #ca5a45;
  color: #903c2c;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  line-height: 1.7;
}
.caption label {
  margin-left: auto;
  white-space: nowrap;
  font-size: 13px;
}
.caption label + b {
  margin-left: 8px;
}
.same td {
  color: #5f7083;
  background: white;
}
button.compare {
  color: #245fce;
  font-size: 12px;
  padding: 0 6px;
  height: 26px;
  display: inline-flex;
  gap: 4px;
  vertical-align: middle;
}
.comparison {
  width: min(920px, 91vw);
  padding: 0 20px 20px;
  max-height: 85vh;
  border-radius: 10px;
  border: 1px solid #dae2ef;
  color: #223850;
  white-space: normal;
  text-align: left;
  font-size: 14px;
  cursor: auto;
}
.comparison::backdrop {
  background: #1e314969;
}
.head,
.caption {
  display: flex;
  align-items: center;
  gap: 9px;
}
.head {
  font-size: 17px;
  padding: 15px 0;
  border-bottom: 1px solid #dee5ef;
}
.head button,
.caption b {
  margin-left: auto;
}
.caption {
  padding: 16px 0;
  overflow-wrap: anywhere;
}
.caption b {
  font-size: 13px;
  color: #215aca;
  white-space: nowrap;
}
.diffs {
  max-height: 58vh;
  overflow: auto;
}
table {
  width: 100%;
  border-spacing: 0;
  table-layout: fixed;
}
th,
td {
  padding: 13px 15px;
  vertical-align: top;
  white-space: pre-wrap;
  line-height: 1.6;
  overflow-wrap: anywhere;
  border-bottom: 1px solid #dee5ef;
  text-align: left;
}
th {
  position: sticky;
  top: 0;
  background: #edf2f9;
}
th:first-child {
  width: 24%;
}
td:first-child {
  font-weight: 600;
}
td:nth-child(2) {
  background: #fcf5f4;
  color: #863729;
}
td:last-child {
  background: #eef8f5;
  color: #086653;
}
</style>
