<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted } from "vue";
import {
  ClipboardPaste,
  FileUp,
  Download,
  Plus,
  Trash2,
  WandSparkles,
  ListChecks,
  Table2,
} from "lucide-vue-next";
import { useSession } from "./session";
import StageButton from "./StageButton.vue";
import { useBatch, layouts, parseClipboard, type BatchKind } from "./wordBatch";
import FieldInput from "./FieldInput.vue";
const session = useSession(),
  emit = defineEmits<{ staged: [id: string] }>();
const {
  kind,
  fields,
  labels,
  target,
  buckets,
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
} = useBatch();
const file = ref<HTMLInputElement>(),
  area = ref<HTMLDivElement>();
const tabs = {
  WORD: "표준단어",
  DOMAIN: "표준도메인",
  CODE: "표준코드",
  TERM: "표준용어",
};
const hasWork = computed(() =>
  Object.values(buckets.value).some((list) => list.length),
);
const help = {
  WORD: "단어명부터 설명까지 엑셀 범위를 복사해 표에 붙여넣으세요.",
  DOMAIN: "그룹, 데이터타입, 길이를 입력하세요. 구성단어는 쉼표로 구분합니다.",
  CODE: "단일은 A=정상|B=중지, 계층은 A=본사|B=지사=A 형식입니다. 유효값 입력 시 목록 전체를 교체합니다.",
  TERM: "도메인명에 승인된 도메인 또는 코드명을 입력하세요. 구성단어는 쉼표로 구분하며 신규 약어를 비우면 자동 조합합니다.",
};
const hints: Record<string, string> = {
  구성단어: "상태,코드",
  데이터타입: "VARCHAR",
  길이: "10",
  소수점: "0",
  코드유형: "단일",
  유효값: "A=정상|B=중지",
  코드구분: "공통",
  참조코드: "코드명,코드명",
};
const widths: Record<string, number> = {
  길이: 62,
  소수점: 69,
  그룹: 87,
  데이터타입: 108,
  코드구분: 91,
  코드유형: 90,
  유효값: 170,
  설명: 146,
};
const details = ref(false);
const extraColumns = computed(() =>
  layouts[kind.value].slice(2).filter((c) => {
    if(c==="작업구분")return false;
    if (kind.value !== "CODE" || details.value) return true;
    if (c === "그룹")
      return rows.value.some((r) => r.extra.그룹 && r.extra.그룹 !== "코드");
    if (c === "소수점")
      return rows.value.some((r) => r.extra.소수점 && r.extra.소수점 !== "0");
    if (c === "구성단어") return false;
    if (["시스템", "데이터베이스", "테이블","코드컬럼","코드ID"].includes(c))
      return rows.value.some(
        (r) =>
          r.extra[c] ||
          ["개별", "개별코드", "INDIVIDUAL"].includes(
            r.extra.코드구분?.toUpperCase(),
          ),
      );
    if (c === "참조코드")
      return rows.value.some(
        (r) =>
          r.extra[c] ||
          [
            "참조",
            "통합",
            "참조코드",
            "통합코드",
            "REFERENCE",
            "MERGE",
          ].includes(r.extra.코드유형?.toUpperCase()),
      );
    return true;
  }),
);
function switchTab(next: BatchKind) {
  if (busy.value || next === kind.value) return;
  kind.value = next;
  details.value = false;
  error.value = notice.value = "";
  onlyErrors.value = false;
  area.value?.scrollTo(0, 0);
  area.value?.focus({ preventScroll: true });
}
const ops = { NEW: "신규", UPDATE: "변경", DELETE: "폐기" };
const counts = computed(() =>
  Object.keys(ops).map(
    (op) => rows.value.filter((r) => r.applyType === op).length,
  ),
);
function change(e: Event) {
  const el = e.target as HTMLSelectElement;
  if (
    hasWork.value &&
    !confirm(
      "표준구분을 변경하면 모든 유형의 작업 표가 비워집니다. 변경할까요?",
    )
  ) {
    el.value = division.value;
    return;
  }
  division.value = el.value;
  session.selectDivision(el.value);
  buckets.value = { WORD: [], DOMAIN: [], CODE: [], TERM: [] };
  error.value = notice.value = "";
  onlyErrors.value = false;
}
function onPaste(e: ClipboardEvent) {
  if (
    !busy.value &&
    !document.querySelector(".adminPage") &&
    !document.querySelector("dialog[open]") &&
    (e.target === document.body ||
      (e.target instanceof Element && e.target.closest(".batch,nav")))
  )
    paste(e);
}
onMounted(() => {
  document.addEventListener("paste", onPaste);
  area.value?.focus({ preventScroll: true });
});
onUnmounted(() => document.removeEventListener("paste", onPaste));
function readClipboard() {
  area.value?.focus();
  run(async () => {
    let raw = "";
    try {
      raw = await navigator.clipboard.readText();
    } catch {
      throw Error("작업 표에서 Ctrl+V를 눌러 붙여넣으세요.");
    }
    await append(parseClipboard(raw));
  });
}
function load() {
  const f = file.value?.files?.[0];
  if (!f) return;
  file.value!.value = "";
  run(() => excel(f));
}
function discard() {
  if (
    confirm("선택한 " + selected.value.length + "행을 작업 표에서 삭제할까요?")
  )
    remove();
}
defineExpose({
  leave: () =>
    !busy.value &&
    (!hasWork.value ||
      confirm("신청 추가하지 않은 작업 행을 버리고 이동할까요?")),
});
</script>
<template>
  <div class="batch">
    <div class="heading">
      <h1>표준 일괄 작업</h1>
      <div class="batchTabs">
        <button
          v-for="(label, key) in tabs"
          :aria-pressed="kind === key"
          :disabled="busy"
          @click="switchTab(key)"
        >
          {{ label
          }}<small v-if="buckets[key].length">{{ buckets[key].length }}</small>
        </button>
      </div>
      <span class="end">데이터 표준관리　/　표준 일괄 작업</span>
    </div>
    <div class="paper" :inert="busy">
      <div class="tools">
        <label
          >표준구분
          <select
            aria-label="일괄 작업 표준구분"
            :value="division"
            @change="change"
          >
            <option v-for="(name, code) in session.writableDivisions" :value="code">
              {{ name }}
            </option>
          </select></label
        >
        <button @click="readClipboard"><ClipboardPaste />붙여넣기</button>
        <button @click="file?.click()"><FileUp />엑셀 불러오기</button
        ><input
          ref="file"
          hidden
          type="file"
          accept=".xls,.xlsx"
          @change="load"
        />
        <button @click="run(() => excel())"><Download />양식 다운로드</button>
        <button
          class="right"
          :disabled="!selected.length"
          v-if="kind === 'WORD'"
          @click="run(generate)"
        >
          <WandSparkles />영문약어명 일괄 생성
        </button>
        <button
          :disabled="!selected.length"
          :class="{ right: kind !== 'WORD' }"
          @click="run(() => stage(true, () => {}))"
        >
          <ListChecks />검증
        </button>
        <StageButton :disabled="busy || !selected.length" @click="run(() => stage(false, (id) => emit('staged', id)))" />
      </div>
      <div class="info">
        {{ fields.length?'추가 속성은 기본 양식의 마지막 열 다음부터 입력하세요. 복수 선택은 | 로 구분합니다.':help[kind] }} 등록된 항목은 변경으로 분류하며, 폐기는 직접
        지정합니다.
      </div>
      <div class="tools line2">
        <strong>전체 {{ rows.length }}건</strong>
        <span v-for="(label, key, i) in ops" :class="key"
          >{{ label }} {{ counts[i] }}</span
        >
        <button
          :class="{ bad: errors.length, on: onlyErrors }"
          :aria-pressed="onlyErrors"
          @click="toggleErrors"
        >
          {{ onlyErrors ? "전체 보기" : "오류 " + errors.length + "건만 보기" }}
        </button>
        <button
          v-if="kind === 'CODE'"
          :aria-pressed="details"
          @click="details = !details"
        >
          {{ details ? "기본 열 보기" : "상세 열 보기" }}
        </button>
        <button
          class="right"
          :disabled="!selected.length"
          @click="run(() => resolve(selected, true))"
        >
          등록 {{ target }} 대조
        </button>
        <button @click="add" :disabled="rows.length >= 500">
          <Plus />행 추가</button
        ><button :disabled="!selected.length" @click="discard">
          <Trash2 />행 삭제
        </button>
      </div>
      <div
        ref="area"
        class="area"
        tabindex="0"
        :aria-label="target + ' 일괄 편집 표'"
      >
        <table
          :class="{ wide: kind !== 'WORD' || fields.length }"
          :style="
            kind === 'WORD'
              ? fields.length
                ? { minWidth: 1100 + fields.length * 210 + 'px' }
                : {}
              : {
                  minWidth:
                    660 +
                    fields.length * 210 +
                    extraColumns.reduce((n, c) => n + (widths[c] || 145), 0) +
                    'px',
                }
          "
        >
          <colgroup>
            <col style="width: 38px" />
            <col style="width: 44px" />
            <col style="width: 100px" />
            <template v-if="kind === 'WORD'"
              ><col :style="{ width: fields.length ? '155px' : '15%' }" />
              <col :style="{ width: fields.length ? '165px' : '17%' }" />
              <col style="width: 125px" />
              <col style="width: 86px" />
              <col :style="{ width: fields.length ? '200px' : undefined }" />
              <col v-for="f in fields" :key="f.id" style="width: 210px" />
              <col :style="{ width: fields.length ? '185px' : '19%' }"
            /></template>
            <template v-else
              ><col style="width: 150px" />
              <col style="width: 124px" />
              <col
                v-for="key in extraColumns"
                :style="{ width: (widths[key] || 145) + 'px' }" />
              <col v-for="f in fields" :key="f.id" style="width: 210px" />
              <col
            /></template>
          </colgroup>
          <thead>
            <tr>
              <th>
                <input
                  type="checkbox"
                  v-model="all"
                  aria-label="표시 행 전체 선택"
                />
              </th>
              <th>번호</th>
              <th>작업구분</th>
              <th>{{ labels[0] }} <em>*</em></th>
              <template v-if="kind === 'WORD'">
                <th>영문명</th>
                <th>영문약어명</th>
                <th>분류어</th>
                <th>설명</th> </template
              ><template v-else
                ><th>영문약어명</th>
                <th v-for="col in extraColumns">{{ col }}</th></template
              >
              <th v-for="f in fields" :key="f.id" :title="f.hint">
                {{ f.head }}{{ f.required ? " *" : "" }}
              </th>
              <th>검증 결과</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in visible" :key="r.key" :class="{ invalid: r.error }">
              <td>
                <input
                  type="checkbox"
                  v-model="r.checked"
                  :aria-label="r.wordNm + ' 선택'"
                />
              </td>
              <td>{{ rows.indexOf(r) + 1 }}</td>
              <td>
                <select
                  v-model="r.applyType"
                  aria-label="작업구분"
                  :class="r.applyType"
                  @change="
                    r.explicit = true;
                    classify(r);
                  "
                >
                  <option v-for="(label, op) in ops" :value="op">
                    {{ label }}
                  </option>
                </select>
              </td>
              <td>
                <input
                  v-model="r.wordNm"
                  :aria-label="labels[0]"
                  @input="rename(r)"
                  :placeholder="labels[0] + ' 입력'"
                />
                <select
                  v-if="r.choices.length > 1 && r.applyType !== 'NEW'"
                  aria-label="원본 선택"
                  :value="r.source?.wordId || ''"
                  @change="
                    reset(r);
                    pick(r, ($event.target as HTMLSelectElement).value);
                  "
                >
                  <option value="">원본 선택</option>
                  <option v-for="c in r.choices" :value="c.wordId">
                    {{ c.engAbbrNm }} · {{ c.wordDesc }}
                  </option>
                </select>
              </td>
              <td v-if="kind === 'WORD'">
                <input
                  aria-label="영문명"
                  v-model="r.engNm"
                  @input="reset(r)"
                  :disabled="r.applyType === 'DELETE'"
                />
              </td>
              <td>
                <input
                  aria-label="영문약어명"
                  v-model="r.engAbbrNm"
                  :readonly="
                    r.applyType === 'UPDATE' &&
                    ['CODE', 'DOMAIN'].includes(kind) &&
                    r.engAbbrNm === r.source?.engAbbrNm
                  "
                  @input="reset(r)"
                  :disabled="r.applyType === 'DELETE'"
                />
              </td>
              <template v-if="kind === 'WORD'"
                ><td>
                  <select
                    aria-label="분류어 여부"
                    v-model="r.classYn"
                    @change="reset(r)"
                    :disabled="r.applyType === 'DELETE'"
                  >
                    <option
                      v-if="!['Y', 'N'].includes(r.classYn)"
                      :value="r.classYn"
                    >
                      {{ r.classYn || "선택" }}
                    </option>
                    <option>Y</option>
                    <option>N</option>
                  </select>
                </td>
                <td>
                  <textarea
                    aria-label="설명"
                    v-model="r.wordDesc"
                    :title="r.wordDesc"
                    @input="reset(r)"
                    :disabled="r.applyType === 'DELETE'"
                  />
                </td>
              </template>
              <template v-else
                ><td v-for="col in extraColumns" :key="col">
                  <textarea
                    v-if="col === '설명'"
                    v-model="r.wordDesc"
                    :title="r.wordDesc"
                    aria-label="설명"
                    @input="reset(r)"
                    :disabled="r.applyType === 'DELETE'"
                  />
                  <textarea
                    v-else-if="col === '유효값'"
                    v-model="r.extra[col]"
                    :title="r.extra[col]"
                    :placeholder="hints[col]"
                    :aria-label="col"
                    @input="reset(r)"
                    :disabled="r.applyType === 'DELETE'"
                  />
                  <input
                    v-else
                    v-model="r.extra[col]"
                    :aria-label="col"
                    :title="r.extra[col]"
                    :placeholder="hints[col]"
                    :list="'batch-' + col"
                    @input="reset(r)"
                    :disabled="r.applyType === 'DELETE'"
                  /></td
              ></template>
              <td v-for="f in fields" :key="f.id">
                <FieldInput
                  :field="f"
                  v-model="r.custom[f.id]"
                  :readonly="r.applyType === 'DELETE'"
                  @update:model-value="reset(r)"
                />
              </td>
              <td class="result" :class="{ bad: r.error, good: r.valid }">
                {{
                  r.error ||
                  (r.valid
                    ? "검증 완료"
                    : r.source
                      ? "원본 · " + r.source.engAbbrNm
                      : "검증 전")
                }}
              </td>
            </tr>
          </tbody>
        </table>
        <div v-if="!visible.length" class="blank">
          <Table2 /><b>{{
            onlyErrors
              ? "표시할 오류가 없습니다"
              : "엑셀에서 복사한 항목을 여기에 붙여넣으세요"
          }}</b>
          <template v-if="!onlyErrors"
            ><span class="order">{{ labels.join(" · ") }}</span
            ><button @click="area?.focus()">Ctrl + V</button></template
          >
        </div>
      </div>
      <datalist
        v-for="(options, col) in {
          데이터타입: [
            'CHAR',
            'VARCHAR',
            'NUMBER',
            'NUMERIC',
            'DATE',
            'DATETIME',
          ],
          코드구분: ['공통', '개별'],
          코드유형: ['단일', '계층', '참조', '통합'],
        }"
        :id="'batch-' + col"
      >
        <option v-for="op in options" :value="op" />
      </datalist>
      <div class="bottom">
        <strong>선택 {{ selected.length }}건</strong
        ><span :class="{ bad: error }" role="status">{{
          busy
            ? "처리 중…"
            : error ||
              notice ||
              "신청추가(S) 시 선택한 행을 검증하고 하나의 신청서로 엽니다."
        }}</span
        ><span class="right">최대 500행</span>
      </div>
    </div>
  </div>
</template>
<style scoped>
.batch {
  height: calc(100vh - 90px);
  display: flex;
  flex-direction: column;
  font-size: 13px;
  color: #344963;
}
.paper {
  background: #fff;
  border: 1px solid #d9e2ef;
  border-radius: 9px;
  min-height: 0;
  flex: 1;
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.batchTabs {
  display: flex;
  gap: 4px;
  padding: 3px;
  background: #e3eaf6;
  border-radius: 6px;
}
.batchTabs button {
  height: 28px;
  border: none;
  background: none;
  color: #53647a;
}
.batchTabs button[aria-pressed="true"] {
  background: white;
  color: #2358bb;
}
.batchTabs small {
  color: #2453a4;
}
.order {
  max-width: 90%;
  text-align: center;
  line-height: 2;
}
.wide input:read-only {
  color: #64748b;
  background: #eef3fa;
}
.wide td:nth-child(4),
.wide th:nth-child(4) {
  position: sticky;
  left: 0;
}
.wide td:last-child,
.wide th:last-child {
  position: sticky;
  right: 0;
}
.wide td:nth-child(4),
.wide td:last-child {
  background: #f7faff;
  z-index:1;
}
.wide th:nth-child(4),.wide th:last-child{z-index:3}
.wide th{z-index:2}
.wide .invalid td:last-child {
  background: #fff4f3;
}
.tools,
.bottom,
.tools label {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.tools label,
.bottom strong {
  margin-right: 12px;
  font-weight: 600;
}
.right {
  margin-left: auto;
}
.info {
  background: #f2f6fd;
  border-radius: 5px;
  padding: 10px 14px;
  color: #49617f;
}
.tools svg {
  width: 16px;
  height: 16px;
}
.line2 span,
.line2 button.on {
  padding: 4px 9px;
  background: #f1f5fa;
  border-radius: 4px;
}
.line2 button {
  height: 30px;
}
.NEW,
.good {
  color: #04775d;
}
.UPDATE {
  color: #295ec4;
}
.DELETE,
.bad,
em {
  color: #bf353c;
}
.area {
  border: 1px solid #d6dfeb;
  border-radius: 6px;
  overflow: auto;
  flex: 1;
  min-height: 140px;
  outline-color: #497cdc;
}
table {
  width: 100%;
  min-width: 1040px;
  table-layout: fixed;
  border-collapse: separate;
  border-spacing: 0;
  font-size: 13px;
}
td,
th {
  border-right: 1px solid #e0e6f1;
  border-bottom: 1px solid #e0e6f1;
  text-align: center;
  padding: 3px;
  overflow-wrap: anywhere;
}
th {
  position: sticky;
  top: 0;
  background: #edf2f9;
  height: 38px;
  z-index: 1;
}
td input:not([type="checkbox"]),
td textarea,
td select {
  display: block;
  width: 100%;
  min-width: 0;
  padding: 5px 6px;
  border: 1px solid transparent;
  border-radius: 3px;
  background: transparent;
  height: 33px;
}
td textarea {
  resize: vertical;
  min-height: 33px;
  line-height: 20px;
}
td input:focus,
td textarea:focus,
td select:focus {
  background: white;
  outline: 1px solid #3b71ce;
}
input[type="checkbox"] {
  width: 15px;
  height: 15px;
  vertical-align: middle;
}
td.result {
  text-align: left;
  padding: 7px;
  white-space: pre-line;
  font-size: 12px;
}
tr.invalid {
  background: #fff4f3;
}
tr:focus-within {
  box-shadow: inset 3px 0 #3372db;
}
.blank {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 14px;
  flex-direction: column;
  min-height: 230px;
  height: 75%;
  color: #687e9c;
}
.blank b {
  font-size: 16px;
  color: #385373;
}
.blank svg {
  width: 42px;
  height: 42px;
  color: #6388c5;
}
.bottom {
  min-height: 26px;
}
</style>
