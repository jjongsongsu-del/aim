<script setup lang="ts">
import { computed, ref } from "vue";
import { Download, FileSpreadsheet, ClipboardPaste } from "lucide-vue-next";
import { useSession } from "./session";
import type { Detail, CodeValue } from "./catalog";
import { parseClipboard } from "./wordBatch";

const props = defineProps<{ detail: Detail }>();
const emit = defineEmits<{ changed: [] }>();
const session = useSession(),
  file = ref<HTMLInputElement>(),
  pending = ref(false),
  error = ref(""),
  notice = ref("");
const headers = computed(() => [
  "유효값",
  "유효값명",
  "순서",
  "설명",
  "시작일",
  "종료일",
  ...(props.detail.codeType === "TREE" ? ["상위 유효값"] : []),
]);
async function template() {
  error.value = "";
  try {
    const data = await session.call("export/table", {
      headers: headers.value,
      rows: [],
    });
    const a = document.createElement("a");
    a.href = URL.createObjectURL(data);
    a.download = "공통코드_유효값.xlsx";
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 10000);
  } catch (e) {
    error.value = (e as Error).message;
  }
}
function append(raw: string[][]) {
  const data = raw
    .map((row) => row.map((s) => s.trim()))
    .filter((row) => row.some(Boolean));
  const names = headers.value.map((s) => s.replaceAll(" ", ""));
  const head =
    data[0]?.map((s) =>
      s.replace(/\s|\*|\(필수\)/g, "").replace(/^값설명$/, "설명"),
    ) ?? [];
  while (head.length && !head.at(-1)) head.pop();
  const hasHeader = head.includes("유효값") || head.includes("유효값명");
  if (hasHeader) {
    if (
      !head.includes("유효값") ||
      !head.includes("유효값명") ||
      head.some((h) => !names.includes(h)) ||
      new Set(head).size !== head.length
    )
      throw Error("열 제목을 확인하세요. " + headers.value.join(" · "));
    data.shift();
  }
  if (!data.length || data.length > 500)
    throw Error("유효값을 1~500행씩 입력하세요.");
  const list = props.detail.values;
  const seen = new Set(list.map((v) => v.value));
  const today = new Date().toLocaleDateString("sv-SE");
  let order = list.reduce((n, v) => Math.max(n, Number(v.position) || 0), 0);
  const values = data.map((row, i): CodeValue => {
    const label = String(i + (hasHeader ? 2 : 1)) + "행 · ";
    if (row.slice(hasHeader ? head.length : names.length).some(Boolean))
      throw Error(label + "열 개수를 확인하세요.");
    const [value, name, seq, description, start, end, parent] = names.map(
      (key, j) => row[hasHeader ? head.indexOf(key) : j] || "",
    );
    if (!value || !name) throw Error(label + "유효값과 유효값명을 입력하세요.");
    if (seen.has(value)) throw Error(label + "중복 유효값 " + value);
    seen.add(value);
    const position = seq ? Number(seq) : order + 1;
    if (!Number.isInteger(position) || position < 1 || position > 2147483647)
      throw Error(label + "순서는 양의 정수로 입력하세요.");
    order = Math.max(order, position);
    function date(s: string) {
      const m = /^(\d{4})[-./]?(\d{1,2})[-./]?(\d{1,2})$/.exec(s);
      if (m) {
        const str =
          m[1] + "-" + m[2].padStart(2, "0") + "-" + m[3].padStart(2, "0");
        const date = new Date(str);
        if (!isNaN(date.valueOf()) && date.toISOString().startsWith(str))
          return str;
      }
      throw Error(label + "날짜는 YYYY-MM-DD 형식으로 입력하세요.");
    }
    const from = date(start || today),
      to = date(end || "9999-12-31");
    if (from > to) throw Error(label + "시작일이 종료일보다 늦습니다.");
    return {
      value,
      name,
      position,
      description,
      start: from,
      end: to,
      parent: parent || "",
    };
  });
  list.push(...values);
  emit("changed");
  notice.value = values.length + "행을 추가했습니다.";
}
function paste(e: ClipboardEvent) {
  e.preventDefault();
  error.value = notice.value = "";
  try {
    append(parseClipboard(e.clipboardData?.getData("text/plain") || ""));
  } catch (e) {
    error.value = (e as Error).message;
  }
}
async function read(input: HTMLInputElement) {
  const selected = input.files?.[0];
  if (!selected) return;
  input.value = "";
  const detail = props.detail,
    kind = detail.codeType;
  error.value = notice.value = "";
  pending.value = true;
  try {
    const body = new FormData();
    body.append("file", selected);
    const rows = await session.call("bulk-apply/code-values/preview", body);
    if (
      detail === props.detail &&
      detail.category === "COMMON" &&
      kind === detail.codeType
    )
      append(rows);
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    pending.value = false;
  }
}
</script>
<template>
  <div class="importBox">
    <div class="actions">
      <button @click="template"><Download />엑셀 양식</button>
      <button :disabled="pending" @click="file?.click()">
        <FileSpreadsheet />{{ pending ? "읽는 중…" : "엑셀 불러오기" }}
      </button>
      <input
        type="file"
        hidden
        ref="file"
        accept=".xls,.xlsx"
        @change.stop="read($event.target as HTMLInputElement)"
        @input.stop
      />
    </div>
    <label
      ><ClipboardPaste /><textarea
        aria-label="유효값 붙여넣기"
        placeholder="엑셀에서 복사한 셀을 여기에 붙여넣으세요 (Ctrl+V)"
        rows="1"
        @paste="paste"
        @beforeinput.prevent
        @input.stop
      />
    </label>
    <div>열 순서 · {{ headers.join(" / ") }}</div>
    <div>
      앞 두 열은 필수입니다. 순서와 기간을 비우면 자동 순번과 오늘부터
      9999-12-31까지가 적용됩니다.
    </div>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-else-if="notice" role="status">{{ notice }}</p>
  </div>
</template>
<style scoped>
.importBox {
  font-size: 12px;
  color: #596b84;
  line-height: 1.7;
  margin: 12px 0 16px;
}
.actions,
label {
  display: flex;
  align-items: center;
  gap: 6px;
}
label {
  background: #f5f8ff;
  border: 1px dashed #93afd9;
  border-radius: 6px;
  padding: 0 10px;
  margin: 9px 0;
  color: #2757ae;
}
label:focus-within {
  outline: 2px solid #4c76d9;
}
textarea {
  background: transparent;
  border: none;
  height: 40px;
  resize: none;
  padding: 9px 0;
  font-size: 12px;
  outline: none;
}
p {
  margin: 4px 0;
  color: #167154;
}
[role="alert"] {
  color: #af3034;
}
</style>
