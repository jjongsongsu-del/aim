<script setup lang="ts">
import { onMounted, ref, computed } from "vue";
import { Download, FileSpreadsheet, Trash2 } from "lucide-vue-next";
import { useSession } from "./session";
import { kinds, type Kind } from "./catalog";
import { parseClipboard } from "./wordBatch";
const props = defineProps<{ book: number; title: string; kind: Kind }>();
const emit = defineEmits<{ close: []; registered: [count: number] }>();
const session = useSession(),
  dialog = ref<HTMLDialogElement>(),
  file = ref<HTMLInputElement>();
const headers = [
  kinds[props.kind] + "명",
  "영문명",
  "영문약어명",
  "설명",
  "사용여부",
];
type Line = { id: number; values: string[]; error: string };
const rows = ref<Line[]>([]),
  busy = ref(false),
  error = ref(""),
  notice = ref(""),
  onlyErrors = ref(false);
let serial = 0;
const errors = computed(() => rows.value.filter((r) => r.error));
const visible = computed(() => (onlyErrors.value ? errors.value : rows.value));
onMounted(() => dialog.value?.showModal());
function close() {
  if (
    !busy.value &&
    (!rows.value.length ||
      confirm("등록하지 않은 입력 행을 버리고 닫으시겠습니까?"))
  )
    emit("close");
}
function reset() {
  error.value = notice.value = "";
  onlyErrors.value = false;
}
function appendBlank() {
  if (rows.value.length < 500) append([["", "", "", "", "Y"]]);
}
function clearRows() {
  if (confirm("입력한 행을 모두 지우시겠습니까?")) {
    rows.value = [];
    reset();
  }
}
function remove(row: Line) {
  rows.value = rows.value.filter((r) => r !== row);
  reset();
}
function append(matrix: string[][], fromFile = false) {
  const data = matrix
    .map((r) => r.map((c) => c.trim()))
    .filter((r) => r.some(Boolean));
  if (!data.length) throw Error("입력할 데이터가 없습니다.");
  const header = data[0].map((c) =>
    c.replace(/\s|\*|\(필수\)/g, "").replace(/^영문약어$/, "영문약어명"),
  );
  const hasHeader =
    header.includes(headers[0]) &&
    (fromFile ||
      header.length === 1 ||
      header.some((c) => c !== headers[0] && headers.includes(c)));
  if (
    !hasHeader &&
    (fromFile ||
      (/^(단어|용어|도메인|코드)명$/.test(header[0]) &&
        header.includes("영문명")))
  )
    throw Error(headers[0] + " 양식을 사용하세요.");
  if (hasHeader) {
    if (
      header.some(
        (c, i) => c && (!headers.includes(c) || header.indexOf(c) !== i),
      )
    )
      throw Error("지원하지 않거나 중복된 머리글이 있습니다.");
    data.shift();
  }
  if (!data.length) throw Error("머리글 아래에 항목을 입력하세요.");
  if (rows.value.length + data.length > 500)
    throw Error("한 번에 최대 500행까지 등록할 수 있습니다.");
  const incoming = data.map((r, i) => {
    if (r.some((v, j) => v && !(hasHeader ? header[j] : headers[j])))
      throw Error(i + 1 + "번째 항목의 열 수를 확인하세요.");
    const values = headers.map(
      (h, j) => r[hasHeader ? header.indexOf(h) : j] || "",
    );
    values[4] = values[4].toUpperCase() || "Y";
    return { values, id: ++serial, error: "" };
  });
  rows.value.push(...incoming);
  reset();
  notice.value = incoming.length + "건을 불러왔습니다.";
}
function paste(e: ClipboardEvent) {
  const text = e.clipboardData?.getData("text/plain") || "";
  if (
    (e.target instanceof HTMLInputElement ||
      e.target instanceof HTMLTextAreaElement) &&
    !text.includes("\t")
  )
    return;
  e.preventDefault();
  if (busy.value) return;
  try {
    append(parseClipboard(text));
  } catch (e) {
    error.value = (e as Error).message;
    notice.value = "";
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
async function excel(upload?: File) {
  const body = new FormData();
  if (upload) body.append("file", upload);
  const res = await fetch(
    "/api/v1/references/" +
      (upload ? "preview" : "template") +
      "?kind=" +
      props.kind,
    {
      method: upload ? "POST" : "GET",
      headers: { Authorization: "Bearer " + session.token },
      body: upload ? body : undefined,
    },
  );
  if (!res.ok)
    throw Error(
      (await res.json().catch(() => null))?.message ||
        "엑셀 요청을 처리할 수 없습니다.",
    );
  if (upload) append((await res.json()).data, true);
  else {
    const link = document.createElement("a");
    link.href = URL.createObjectURL(await res.blob());
    link.download = "참조사전_" + kinds[props.kind] + "_양식.xlsx";
    link.click();
    setTimeout(() => URL.revokeObjectURL(link.href), 1000);
  }
}
function upload() {
  const selected = file.value?.files?.[0];
  if (!selected || !file.value) return;
  file.value.value = "";
  if (selected.size > 10485760) {
    error.value = "10MB 이하의 파일을 선택하세요.";
    return;
  }
  run(() => excel(selected));
}
async function submit(validateOnly: boolean) {
  const result = await session.call(
    "references/batch?validateOnly=" + validateOnly,
    {
      book: props.book,
      kind: props.kind,
      rows: rows.value.map(
        ({ values: [name, english, abbr, description, enabled] }) => ({
          name,
          english,
          abbr,
          description,
          enabled,
        }),
      ),
    },
  );
  if (result.added) {
    emit("registered", result.added);
    return;
  }
  rows.value.forEach((r, i) => (r.error = result.errors[i] || ""));
  onlyErrors.value = !!errors.value.length;
  if (onlyErrors.value)
    error.value =
      errors.value.length + "건을 수정하세요. 등록된 항목은 없습니다.";
  else notice.value = rows.value.length + "건 모두 검증을 통과했습니다.";
}
</script>
<template>
  <dialog ref="dialog" class="refBatch" @cancel.prevent="close" @paste="paste">
    <div class="toolbar">
      <h2>{{ title }} · {{ kinds[kind] }} 일괄 등록</h2>
      <button class="end" :disabled="busy" @click="close">닫기</button>
    </div>
    <fieldset :disabled="busy">
      <div class="toolbar">
        <button @click="run(() => excel())">
          <Download />엑셀 양식 다운로드
        </button>
        <button @click="file?.click()"><FileSpreadsheet />엑셀 불러오기</button>
        <input
          hidden
          ref="file"
          type="file"
          accept=".xlsx,.xls"
          @change="upload"
        />
        <button @click="appendBlank" :disabled="rows.length >= 500">
          행 추가
        </button>
        <button v-if="rows.length" @click="clearRows">초기화</button>
        <b class="end">전체 {{ rows.length }}건</b>
        <button v-if="errors.length" @click="onlyErrors = !onlyErrors">
          {{ onlyErrors ? "전체 보기" : "오류 " + errors.length + "건" }}
        </button>
      </div>
      <div class="pasteZone" tabindex="0" autofocus>
        엑셀에서 {{ headers.join(" · ") }} 순서로 복사한 뒤 여기를 클릭하고
        Ctrl+V를 누르세요.
        <small
          >이름 필수 · 사용여부 기본 Y · 최대 500행 · xls / xlsx 첫 시트 10MB
          이하 · 추가 입력은 아래에 이어집니다.</small
        >
      </div>
      <div class="gridArea">
        <table>
          <thead>
            <tr>
              <th>행</th>
              <th v-for="(h, i) in headers">
                {{ h }}{{ i === 0 ? " *" : "" }}
              </th>
              <th>검증 결과</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="row in visible"
              :key="row.id"
              :class="{ invalid: row.error }"
            >
              <td>{{ rows.indexOf(row) + 1 }}</td>
              <td v-for="(h, i) in headers">
                <textarea
                  v-if="i === 3"
                  v-model="row.values[i]"
                  rows="1"
                  :aria-label="h"
                  @input="notice = ''"
                />
                <input
                  v-else
                  v-model="row.values[i]"
                  :aria-label="h"
                  @input="notice = ''"
                />
              </td>
              <td>{{ row.error }}</td>
              <td>
                <button aria-label="행 삭제" @click="remove(row)">
                  <Trash2 />
                </button>
              </td>
            </tr>
          </tbody>
        </table>
        <p v-if="!rows.length">불러온 항목이 여기에 표시됩니다.</p>
      </div>
      <div class="toolbar">
        <span role="status" :class="{ failure: error }">{{
          busy ? "처리 중…" : error || notice
        }}</span>
        <button
          class="end"
          :disabled="!rows.length"
          @click="run(() => submit(true))"
        >
          검증
        </button>
        <button
          class="primary"
          :disabled="!rows.length"
          @click="run(() => submit(false))"
        >
          전체 {{ rows.length }}건 등록
        </button>
      </div>
    </fieldset>
  </dialog>
</template>
<style scoped>
.refBatch {
  width: min(1170px, 96vw);
  color: #203751;
}
.refBatch fieldset {
  border: 0;
  min-width: 0;
  padding: 0;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 12px 0;
  flex-wrap: wrap;
}
.end {
  margin-left: auto;
}
.pasteZone {
  background: #f4f8ff;
  border: 1px dashed #83a9dc;
  padding: 12px;
  border-radius: 6px;
}
small {
  display: block;
  margin-top: 6px;
  color: #506782;
}
.gridArea {
  margin: 12px 0;
  max-height: 45vh;
  min-height: 150px;
  overflow: auto;
  border: 1px solid #dbe4ef;
}
.refBatch table {
  width: 100%;
  min-width: 920px;
  table-layout: fixed;
  border-spacing: 0;
}
.refBatch th,
.refBatch td {
  padding: 4px;
  text-align: left;
  white-space: normal;
  border-bottom: 1px solid #dbe4ef;
}
.refBatch th {
  position: sticky;
  top: 0;
  background: #edf2fa;
  padding: 9px 4px;
}
.refBatch th:first-child,
.refBatch th:last-child {
  width: 48px;
}
.refBatch th:nth-child(5) {
  width: 27%;
}
.refBatch th:nth-child(6) {
  width: 80px;
}
.refBatch td input,
.refBatch td textarea {
  width: 100%;
  min-width: 0;
  vertical-align: middle;
  min-height: 34px;
}
.refBatch td button {
  padding: 4px;
  min-width: 30px;
}
.invalid {
  background: #fff2ef;
  color: #ad3425;
}
.failure {
  color: #ad3425;
}
.gridArea p {
  text-align: center;
  color: #657893;
  margin: 40px;
}
</style>
