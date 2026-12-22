<script setup lang="ts">
import { computed, ref, onUnmounted } from "vue";
import {
  Search,
  ScanSearch,
  ChartColumn,
  X,
  Download,
  ChevronLeft,
  ChevronRight,
  ArrowUpRight,
} from "lucide-vue-next";
import { kinds, type Kind } from "./catalog";
import { useSession } from "./session";

const tabs = { search: "통합검색", unused: "미사용 후보", changes: "변경통계" };
const icons = { search: Search, unused: ScanSearch, changes: ChartColumn };
const actions = { NEW: "신규", UPDATE: "변경", DELETE: "폐기" };
type Mode = keyof typeof tabs;
type Action = keyof typeof actions;
type Item = {
  custom: Record<string,string>;
  reqId: string;
  listPage: number;
  division: string;
  kind: Kind;
  name: string;
  english: string;
  abbr: string;
  description: string;
  info: string;
  action: Action;
  processor: string;
  changed: string;
};
type Summary = {
  kind: Kind;
  before: number;
  added: number;
  edited: number;
  deleted: number;
  after: number;
};
type Result = {
  content: Item[];
  counts: Partial<Record<Kind, number>>;
  totalElements: number;
  stats: Summary[];
  start: string;
  end: string;
};
const emit = defineEmits<{ open: [row: Item] }>();
const session = useSession(),
  dialog = ref<HTMLDialogElement>(),
  mode = ref<Mode>("search");
const stats = computed(() => mode.value === "changes");
const keyword = ref(""),
  exclude = ref(false),
  kind = ref<Kind | "">(""),
  action = ref<Action | "">("");
const date = ref(
    new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Seoul" }).format(
      new Date(),
    ),
  ),
  period = ref("month");
const page = ref(0),
  result = ref<Result>(),
  busy = ref(false),
  error = ref(""),
  applied = ref("");
const types = computed(() =>
  (Object.keys(kinds) as Kind[]).filter(
    (k) =>
      (mode.value !== "unused" || !["SYNONYM", "FORBIDDEN"].includes(k)) &&
      (!exclude.value || k !== "WORD"),
  ),
);
const counts = computed(() => result.value?.counts || {});
const total = computed(() =>
  Object.values(counts.value).reduce((a, b) => a + b, 0),
);
const pages = computed(() =>
  Math.max(1, Math.ceil((result.value?.totalElements || 0) / 20)),
);
const nf = (n: number) => n.toLocaleString("ko-KR");
const metrics = [
  ["NEW", "added"],
  ["UPDATE", "edited"],
  ["DELETE", "deleted"],
] as const;
function params() {
  return new URLSearchParams({
    mode: mode.value,
    stdDivCd: session.standard,
    keyword: stats.value ? "" : keyword.value.trim(),
    targetTypeCd: kind.value,
    excludeWord: String(!stats.value && exclude.value),
    date: date.value,
    period: period.value,
    action: action.value,
    page: String(page.value),
  }).toString();
}
let request: AbortController | undefined;
function stop() {
  request?.abort();
  busy.value = false;
}
onUnmounted(stop);
async function load(n = 0) {
  stop();
  const controller = (request = new AbortController());
  page.value = n;
  error.value = "";
  busy.value = true;
  result.value = undefined;
  const query = params();
  try {
    const data: Result = await session.call(
      "standard/report?" + query,
      undefined,
      controller.signal,
    );
    if (controller.signal.aborted) return;
    if (n && !data.content.length) {
      await load();
      return;
    }
    result.value = data;
    applied.value = query;
  } catch (e) {
    if (!controller.signal.aborted) error.value = (e as Error).message;
  } finally {
    if (request === controller) busy.value = false;
  }
}
function filter(k: Kind | "" = "", a: Action | "" = "") {
  kind.value = k;
  action.value = a;
  load();
}
function show(tab: Mode) {
  if (!dialog.value?.open) dialog.value?.showModal();
  if (tab !== mode.value) {
    mode.value = tab;
    keyword.value = "";
    exclude.value = false;
    kind.value = "";
    action.value = "";
    load();
  } else load(page.value);
}
async function download() {
  const controller = (request = new AbortController());
  busy.value = true;
  error.value = "";
  try {
    const blob = await session.call(
      "export/standard-report?" + applied.value,
      undefined,
      controller.signal,
    );
    const a = document.createElement("a");
    a.href = URL.createObjectURL(blob);
    a.download = "표준_" + tabs[mode.value] + ".xlsx";
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 10000);
  } catch (e) {
    if (!controller.signal.aborted) error.value = (e as Error).message;
  } finally {
    if (request === controller) busy.value = false;
  }
}
function open(row: Item) {
  dialog.value?.close();
  emit("open", row);
}
</script>

<template>
  <button
    v-for="(label, key) in tabs"
    :key="key"
    class="launch"
    @click="show(key)"
  >
    <component :is="icons[key]" />{{ label }}
  </button>
  <Teleport to="body">
    <dialog
      ref="dialog"
      class="reports"
      aria-label="표준 조회 분석"
      @close="stop"
    >
      <div class="bar">
        <h2>표준 조회</h2>
        <div class="tabs">
          <button
            v-for="(label, key) in tabs"
            :key="key"
            :class="{ on: mode === key }"
            @click="show(key)"
          >
            {{ label }}
          </button>
        </div>
        <div class="end">
          <button
            :disabled="
              busy ||
              !result ||
              (!stats && !result.totalElements) ||
              applied !== params()
            "
            @click="download"
            title="현재 조회 조건 전체 · 최대 10,000건"
          >
            <Download />엑셀
          </button>
          <button @click="dialog?.close()" aria-label="닫기"><X /></button>
        </div>
      </div>
      <form class="filters" @submit.prevent="filter()">
        <select
          :value="session.standard"
          aria-label="조회 표준구분"
          @change="
            session.selectDivision(($event.target as HTMLSelectElement).value);
            filter();
          "
        >
          <option value="">전체 표준구분</option>
          <option v-for="(label, key) in session.divisions" :value="key">
            {{ label }}
          </option>
        </select>
        <template v-if="stats">
          <select v-model="period" aria-label="조회 주기" @change="filter()">
            <option value="day">일별</option>
            <option value="week">주별</option>
            <option value="month">월별</option>
            <option value="year">연도별</option>
          </select>
          <label
            >기준일
            <input
              type="date"
              v-model="date"
              required
              min="1900-01-01"
              max="9999-12-31"
              @change="date && filter()"
          /></label>
        </template>
        <template v-else>
          <div class="find">
            <Search /><input
              aria-label="표준 통합검색어"
              v-model="keyword"
              maxlength="200"
              placeholder="항목명, 영문명, 약어, 설명, 그룹, 인포타입"
            />
          </div>
          <label
            ><input type="checkbox" v-model="exclude" @change="filter()" />단어
            제외</label
          >
        </template>
        <button class="dark" :disabled="busy">조회</button>
      </form>
      <p class="note" v-if="mode === 'unused'">
        표준 간 참조와 등록된 용어 사용처, 테이블 연결, 진행 중인 신청을
        기준으로 선별했습니다. 폐기 전 실제 사용 여부와 변경영향을 확인하세요.
      </p>
      <p v-if="error" role="alert">{{ error }}</p>
      <template v-if="result">
        <template v-if="stats">
          <div class="caption">
            <strong>{{ result.start }} ~ {{ result.end }}</strong> 승인일 기준 ·
            한국시간
            <span
              >신규·변경·폐기 건수를 선택하면 아래에서 승인 당시 내용을 확인할
              수 있습니다.</span
            >
          </div>
          <table class="matrix">
            <thead>
              <tr>
                <th>유형</th>
                <th>기초</th>
                <th v-for="label in actions">{{ label }}</th>
                <th>기말</th>
                <th>처리 합계</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="s in result.stats"
                :key="s.kind"
                :class="{ focus: s.kind === kind }"
              >
                <th>{{ kinds[s.kind] }}</th>
                <td>{{ nf(s.before) }}</td>
                <td v-for="[a, m] in metrics">
                  <button
                    :class="{ active: s.kind === kind && action === a }"
                    :disabled="!s[m]"
                    @click="filter(s.kind, a)"
                  >
                    {{ nf(s[m]) }}
                  </button>
                </td>
                <td>{{ nf(s.after) }}</td>
                <td>
                  <button
                    :disabled="!(s.added + s.edited + s.deleted)"
                    :class="{ active: s.kind === kind && !action }"
                    @click="filter(s.kind)"
                  >
                    {{ nf(s.added + s.edited + s.deleted) }}
                  </button>
                </td>
              </tr>
            </tbody>
          </table>
        </template>
        <div class="breakdown" v-else>
          <button :class="{ active: !kind }" @click="filter()">
            전체 <b>{{ nf(total) }}</b>
          </button>
          <button
            v-for="k in types"
            :key="k"
            :class="{ active: k === kind }"
            @click="filter(k)"
          >
            {{ kinds[k] }} <b>{{ nf(counts[k] || 0) }}</b>
            <i
              :style="{
                width: ((counts[k] || 0) / Math.max(total, 1)) * 100 + '%',
              }"
            ></i>
          </button>
        </div>
        <div class="caption">
          <strong
            >{{ kind ? kinds[kind] : "전체 유형" }}
            {{ action ? actions[action] : "" }} ·
            {{ nf(result.totalElements) }}건</strong
          >
          <button v-if="stats && kind" @click="filter()">전체 내역</button>
          <span v-if="applied !== params()"
            >조건이 변경되었습니다. 조회를 눌러 주세요.</span
          >
          <span v-else-if="!stats"
            >항목명을 선택하면 표준 상세로 이동합니다.</span
          >
        </div>
        <div class="results">
          <table>
            <thead>
              <tr>
                <th>표준구분</th>
                <th>유형</th>
                <th>항목명</th>
                <th>영문명</th>
                <th>약어</th>
                <th>{{ stats ? "처리" : "인포타입" }}</th>
                <th>처리자</th>
                <th>승인일시</th>
              </tr>
            </thead>
            <tbody v-for="r in result.content" :key="r.reqId">
              <tr>
                <td>{{ r.division }}</td>
                <td>{{ kinds[r.kind] }}</td>
                <td>
                  <strong v-if="stats">{{ r.name }}</strong><button
                    v-else
                    @click="open(r)"
                  >
                    {{ r.name }}<ArrowUpRight />
                  </button>
                </td>
                <td>{{ r.english || "—" }}</td>
                <td>{{ r.abbr || "—" }}</td>
                <td>{{ stats ? actions[r.action] : r.info || "—" }}</td>
                <td>{{ r.processor || "—" }}</td>
                <td>{{ r.changed }}</td>
              </tr>
              <tr v-if="r.description">
                <td colspan="8" class="desc">{{ r.description }}</td>
              </tr>
              <tr v-if="Object.keys(r.custom).length">
                <td colspan="8" class="desc"><span v-for="(value,head) in r.custom" :key="head" style="margin-right:18px"><b>{{head}}</b>　{{value}}</span></td>
              </tr>
            </tbody>
          </table>
          <p v-if="!result.content.length">조회된 항목이 없습니다.</p>
        </div>
        <div class="pager">
          <button
            aria-label="이전 페이지"
            :disabled="!page || busy || applied !== params()"
            @click="load(page - 1)"
          >
            <ChevronLeft />
          </button>
          {{ page + 1 }} / {{ pages }}
          <button
            aria-label="다음 페이지"
            :disabled="page + 1 >= pages || busy || applied !== params()"
            @click="load(page + 1)"
          >
            <ChevronRight />
          </button>
        </div>
      </template>
      <p v-else-if="busy" role="status">조회 중입니다.</p>
    </dialog>
  </Teleport>
</template>
<style scoped>
.launch {
  color: #31538d;
}
.launch svg {
  color: #406ed0;
}
.reports {
  width: min(1180px, 96vw);
  height: min(870px, 93vh);
  max-height: 93vh;
  padding-bottom: 0;
}
.reports[open] {
  display: flex;
  flex-direction: column;
}
.tabs {
  margin-left: 20px;
}
.filters {
  gap: 14px;
  padding: 12px;
  background: #f4f7fb;
  border-radius: 6px;
  margin: 0 0 10px;
}
.filters label,
.caption {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}
.filters input[type="checkbox"] {
  height: 16px;
  width: 16px;
  accent-color: #3868d2;
}
.filters,
.matrix,
.breakdown,
.caption,
.pager {
  flex-shrink: 0;
}
.breakdown {
  display: flex;
  gap: 7px;
}
.breakdown button {
  position: relative;
  flex: 1;
  height: 43px;
  justify-content: space-between;
  overflow: hidden;
  color: #506078;
}
.breakdown b {
  font-size: 16px;
}
.breakdown i {
  position: absolute;
  height: 3px;
  left: 0;
  bottom: 0;
  background: #75a0f1;
}
.reports button.active,
.breakdown button.active {
  background: #eef4ff;
  color: #2456bd;
  border-color: #729bee;
}
.caption {
  min-height: 39px;
  color: #68758a;
}
.caption strong {
  color: #263d64;
  font-size: 14px;
}
.caption span {
  margin-left: auto;
}
.caption button {
  font-size: 12px;
  height: 27px;
}
.results {
  overflow: auto;
  flex: 1;
  min-height: 125px;
}
table {
  font-size: 13px;
  border-collapse: separate;
  border-spacing: 0;
  width: 100%;
  text-align: left;
  line-height: 1.5;
  word-break: break-all;
}
thead th {
  position: sticky;
  top: 0;
  background: #edf2f9;
  color: #465776;
  white-space: nowrap;
  z-index: 1;
}
th,
td {
  padding: 7px 10px;
}
tbody tr:last-child > * {
  border-bottom: 1px solid #dee5ef;
}
tbody:hover,
.focus {
  background: #f5f9ff;
}
.results td:nth-child(1),
.results td:nth-child(2),
.results td:last-child:not(.desc) {
  white-space: nowrap;
}
.results td:nth-child(3) {
  min-width: 140px;
  width: 21%;
}
.results td:nth-child(4) {
  width: 19%;
}
.results td:nth-child(5) {
  width: 13%;
}
td button {
  border: none;
  color: #285dbd;
  background: transparent;
  height: auto;
  padding: 0;
  white-space: normal;
  word-break: break-all;
  text-align: left;
}
td button svg {
  flex-shrink: 0;
}
.desc {
  color: #64728a;
  padding-top: 0;
  font-size: 12px;
}
.matrix {
  text-align: right;
  table-layout: fixed;
  font-variant-numeric: tabular-nums;
}
.matrix tbody:hover {
  background: none;
}
.matrix tr:hover {
  background: #f4f7fd;
}
.matrix th:first-child {
  text-align: left;
}
.matrix td,
.matrix th {
  padding: 4px 14px;
}
.matrix button {
  margin-left: auto;
  padding: 1px 6px;
  margin-right: -6px;
  min-width: 30px;
  justify-content: flex-end;
}
.matrix button:disabled {
  color: #68778c;
}
.pager {
  height: 56px;
  justify-content: center;
}
p {
  text-align: center;
  color: #6c7889;
}
p.note {
  background: #fff7e8;
  padding: 10px;
  text-align: left;
  color: #805712;
  font-size: 13px;
  margin: 0 0 9px;
}
p[role="alert"] {
  color: #aa3328;
}
</style>
