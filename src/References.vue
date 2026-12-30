<script setup lang="ts">
import AdminSave from "./AdminSave.vue";
import { computed, onMounted, ref } from "vue";
import { useSession } from "./session";
import { kinds, type Row } from "./catalog";
import { Search, BookOpen, Plus } from "lucide-vue-next";
import ReferenceBatch from "./ReferenceBatch.vue";
const importing = ref(false);
type Book = {
  id: number;
  name: string;
  group_nm: string;
  enabled: boolean;
  entries: number;
  source: string | null;
};
type Entry = {
  id?: number;
  name: string;
  english: string;
  abbr: string;
  description: string;
  pos: string;
  enabled: boolean;
  dictionary?: string;
  group_nm?: string;
  original?: string;
  source?: string;
};
const props = defineProps<{ row?: Row }>();
const emit = defineEmits<{ close: [] }>();
const session = useSession(),
  manage = !props.row;
const types = ["WORD", "TERM", "DOMAIN", "CODE"] as const;
const kind = ref(props.row?.targetTypeCd || "WORD"),
  q = ref(props.row?.wordNm || "");
const books = ref<Book[]>([]),
  book = ref(0),
  group = ref(""),
  page = ref(0),
  more = ref(false);
const rows = ref<Entry[]>([]),
  message = ref(""),
  busy = ref(false),
  error = ref("");
const groups = computed(() => [...new Set(books.value.map((b) => b.group_nm))]);
const choices = computed(() =>
  books.value.filter((b) => !group.value || b.group_nm === group.value),
);
const current = computed(() => books.value.find((b) => b.id === book.value));
const editBook = ref<Partial<Book>>(),
  editEntry = ref<Entry>();
async function run(fn: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  message.value = error.value = "";
  try {
    await fn();
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function reload() {
  books.value = await session.call("references?manage=" + manage);
  if (manage && !book.value) book.value = books.value[0]?.id || 0;
}
async function search(index = 0) {
  rows.value = [];
  more.value = false;
  page.value = index;
  editEntry.value = undefined;
  if (!manage && !q.value.trim()) {
    message.value = "검색할 이름을 입력하세요.";
    return;
  }
  const params = new URLSearchParams({
    kind: kind.value,
    book: String(book.value),
    group: group.value,
    q: q.value.trim(),
    page: String(index),
    manage: String(manage),
  });
  const result = await session.call("references/search?" + params);
  rows.value = result.rows;
  more.value = result.more;
  if (!rows.value.length) message.value = "일치하는 항목이 없습니다.";
}
function saveBook() {
  const b = editBook.value!;
  run(async () => {
    book.value = await session.call("references/book", {
      id: b.id,
      group: b.group_nm,
      name: b.name,
      enabled: b.enabled,
    });
    group.value = "";
    q.value = "";
    editBook.value = undefined;
    await reload();
    await search();
    message.value = "사전을 저장했습니다.";
  });
}
function imported(count: number) {
  importing.value = false;
  q.value = "";
  run(async () => {
    await reload();
    await search();
    message.value = count.toLocaleString() + "건을 등록했습니다.";
  });
}
function saveEntry(entry: Entry) {
  run(async () => {
    const { id, name, english, abbr, description, enabled } = entry;
    await session.call("references/entry", {
      id,
      book: book.value,
      kind: kind.value,
      name,
      english,
      abbr,
      description,
      enabled,
    });
    if (!current.value?.source) q.value = name;
    await reload();
    await search(current.value?.source ? page.value : 0);
    message.value = "항목을 저장했습니다.";
  });
}
function apply(e: Entry) {
  const row = props.row!;
  const name = e.source ? e.name.replace(/[-^]/g, "") : e.name;
  const english = e.source ? e.english.split(/[;,]/)[0].trim() : e.english;
  const fields: Partial<
    Record<"wordNm" | "engNm" | "engAbbrNm" | "wordDesc", string>
  > = { engNm: english, wordDesc: e.description };
  if (row.applyType === "NEW") fields.wordNm = name;
  if (row.applyType === "NEW" || !["DOMAIN", "CODE"].includes(kind.value))
    fields.engAbbrNm = e.abbr;
  if (kind.value === "TERM" || kind.value === "CODE") {
    delete fields.engNm;
    delete fields.engAbbrNm;
  }
  const keys = (Object.keys(fields) as (keyof typeof fields)[]).filter(
    (k) => fields[k] && row[k] !== fields[k],
  );
  if (
    keys.some((k) => row[k]) &&
    !confirm("입력된 내용과 다른 값을 참조사전 내용으로 바꾸시겠습니까?")
  )
    return;
  for (const key of keys) row[key] = fields[key]!;
  emit("close");
}
onMounted(() =>
  run(async () => {
    await reload();
    await search();
  }),
);
</script>
<template>
  <div class="refs">
    <div class="top">
      <BookOpen :size="18" /><strong>{{
        manage ? "참조사전 관리" : kinds[kind] + " 참조사전 검색"
      }}</strong>
      <template v-if="manage">
        <button
          v-if="current && !current.source && !editBook && !editEntry"
          :disabled="busy"
          class="primary"
          @click="importing = true"
        >
          일괄 등록
        </button>
        <button
          @click="
            editBook = { group_nm: '', name: '', enabled: true };
            editEntry = undefined;
          "
          :disabled="busy"
        >
          <Plus />사전 추가
        </button>
        <button
          v-if="current"
          @click="
            editBook = { ...current };
            editEntry = undefined;
          "
          :disabled="busy"
        >
          사전 설정
        </button>
      </template>
      <button class="end" v-else @click="emit('close')">닫기</button>
    </div>
    <ReferenceBatch
      v-if="importing && current && !current.source"
      :book="current.id"
      :title="current.name"
      :kind="kind"
      @close="importing = false"
      @registered="imported"
    />
    <fieldset :disabled="busy">
      <div class="controls" v-if="editBook">
        <input
          v-model.trim="editBook.group_nm"
          list="refGroups"
          placeholder="사전 그룹"
          maxlength="60"
          :readonly="!!editBook.source"
        />
        <datalist id="refGroups">
          <option v-for="g in groups" :value="g" />
        </datalist>
        <input
          v-model.trim="editBook.name"
          placeholder="사전명"
          maxlength="100"
          :readonly="!!editBook.source"
        />
        <label><input type="checkbox" v-model="editBook.enabled" /> 사용</label>
        <AdminSave label="사전 저장" class="primary" @click="saveBook" /><button @click="editBook = undefined">취소</button>
      </div>
      <template v-else>
        <div class="controls">
          <select
            v-if="!manage"
            v-model="group"
            aria-label="사전 그룹"
            @change="
              book = 0;
              run(() => search());
            "
          >
            <option value="">전체 그룹</option>
            <option v-for="g in groups">{{ g }}</option>
          </select>
          <select
            v-model="book"
            aria-label="참조사전"
            @change="run(() => search())"
          >
            <option v-if="!manage" :value="0">전체 사전</option>
            <option v-for="b in choices" :value="b.id">
              {{ manage ? b.group_nm + " · " : "" }}{{ b.name
              }}{{ b.enabled ? "" : " (미사용)" }}
              {{ manage ? b.entries.toLocaleString() + "건" : "" }}
            </option>
          </select>
          <select
            v-if="manage"
            aria-label="참조 유형"
            v-model="kind"
            @change="run(() => search())"
          >
            <option v-for="t in types" :value="t">{{ kinds[t] }}</option>
          </select>
          <input
            v-model="q"
            placeholder="이름으로 검색"
            maxlength="200"
            @keydown.enter.prevent="run(() => search())"
          />
          <button class="primary" @click="run(() => search())">
            <Search />검색
          </button>
          <button
            v-if="manage && current && !current.source"
            @click="
              editEntry = {
                name: '',
                english: '',
                abbr: '',
                description: '',
                pos: '',
                enabled: true,
              }
            "
          >
            항목 추가
          </button>
        </div>
        <div v-if="editEntry" class="entry">
          <div class="controls">
            <input
              v-model="editEntry.name"
              placeholder="항목명 (필수)"
              maxlength="100"
            />
            <input
              v-model="editEntry.english"
              placeholder="영문명"
              maxlength="160"
            />
            <input
              v-model="editEntry.abbr"
              placeholder="영문약어명"
              maxlength="32"
            />
            <label
              ><input type="checkbox" v-model="editEntry.enabled" /> 사용</label
            >
            <AdminSave label="항목 저장" class="primary" @click="saveEntry(editEntry)" /><button @click="editEntry = undefined">취소</button>
          </div>
          <textarea
            v-model="editEntry.description"
            placeholder="설명"
            maxlength="2000"
          />
        </div>
        <p class="tip">
          이름이 일치하는 항목부터 시작 글자가 같은 순서로 표시합니다.
          {{
            manage
              ? "국어사전 항목은 네 가지 유형에서 공통으로 사용합니다."
              : "빈 속성은 기존 값을 유지하며 영어가 여러 개면 첫 표현을 사용합니다."
          }}
        </p>
        <div class="results">
          <table>
            <thead>
              <tr>
                <th>출처</th>
                <th>표제어 · 품사</th>
                <th>영문명 · 약어</th>
                <th>뜻풀이 / 설명</th>
                <th>{{ manage ? "관리" : "적용" }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="r in rows" :key="r.id" :class="{ off: !r.enabled }">
                <td>
                  {{ r.dictionary
                  }}<small>{{ r.group_nm }} {{ r.original }}</small>
                </td>
                <td>
                  <b>{{ r.name }}</b><small>{{ r.pos }}</small>
                </td>
                <td>
                  {{ r.english || "—" }}<small>{{ r.abbr }}</small>
                </td>
                <td>{{ r.description }}</td>
                <td>
                  <button v-if="!manage" @click="apply(r)">선택</button>
                  <button
                    v-else-if="r.source"
                    @click="saveEntry({ ...r, enabled: !r.enabled })"
                  >
                    {{ r.enabled ? "사용 중지" : "사용 재개" }}
                  </button>
                  <button v-else @click="editEntry = { ...r }">
                    {{ r.enabled ? "수정" : "미사용 · 수정" }}
                  </button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="foot">
          <small
            >국어사전 출처 · 국립국어원 (2021.08.01) · CC BY-SA 2.0 KR · 뜻별
            가공</small
          >
          <button
            class="end"
            :disabled="!page"
            @click="run(() => search(page - 1))"
          >
            이전</button
          >{{ page + 1
          }}<button :disabled="!more" @click="run(() => search(page + 1))">
            다음
          </button>
        </div>
      </template>
    </fieldset>
    <p role="status" :class="{ reason: error }">
      {{ busy ? "조회 중…" : error || message }}
    </p>
  </div>
</template>
<style scoped>
.refs {
  font-size: 13px;
  color: #203751;
  min-width: 0;
}
.refs fieldset {
  min-width: 0;
  padding: 0;
  border: 0;
}
.top,
.controls,
.foot {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 10px 0;
}
.top strong {
  font-size: 16px;
  margin-right: 12px;
}
.controls {
  background: #f4f7fb;
  padding: 10px;
  flex-wrap: wrap;
}
.controls input:not([type="checkbox"]) {
  flex: 1;
  min-width: 125px;
}
.controls select {
  max-width: 310px;
}
.end {
  margin-left: auto;
}
.entry textarea {
  width: 100%;
  height: 64px;
}
.results {
  overflow: auto;
  max-height: 43vh;
  min-height: 140px;
  border: 1px solid #dbe4ef;
  border-radius: 6px;
}
.refs table {
  border-collapse: separate;
  border-spacing: 0;
  width: 100%;
  table-layout: fixed;
}
.refs th,
.refs td {
  padding: 9px;
  text-align: left;
  border-bottom: 1px solid #e0e7f1;
  white-space: normal;
  overflow-wrap: anywhere;
  line-height: 1.5;
}
.refs th {
  position: sticky;
  top: 0;
  background: #edf2fa;
}
th:first-child {
  width: 17%;
}
th:nth-child(2) {
  width: 15%;
}
th:nth-child(3) {
  width: 19%;
}
th:last-child {
  width: 114px;
}
.refs small,
.tip {
  display: block;
  color: #60748c;
  font-size: 12px;
  margin: 4px 0;
}
.off {
  background: #f5f5f5;
  color: #64748b;
}
.refs tr:hover {
  background: #f2f7ff;
}
</style>
