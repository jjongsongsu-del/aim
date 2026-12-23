<script setup lang="ts">
import { ref, computed } from "vue";
import { GitCompareArrows, X } from "lucide-vue-next";
import { kinds } from "./catalog";
import { labels, formatField } from "./sheetFields";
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
function show(field:string, value:unknown, names=props.line.referenceNames){
  return formatField(field,value,names);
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
