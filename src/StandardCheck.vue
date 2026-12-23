<script setup lang="ts">
import { computed, ref, shallowRef, watch } from "vue";
import {
  ListChecks,
  Play,
  RefreshCw,
  FileUp,
  Download,
  Search,
  ChevronLeft,
  ChevronRight,
  CheckCircle2,
} from "lucide-vue-next";
import { useSession } from "./session";
import {
  labels,
  dictionaries,
  levels,
  wordSummary,
  download,
  type Setup,
  type Dictionary,
  type Report,
  type Finding,
} from "./checkRules";
const props = defineProps<{ active: boolean }>();
const session = useSession(),
  div = ref(session.defaultDivision),
  excel = ref(false);
const kind = ref<Dictionary>("WORD"),
  files = ref<File[]>([]),
  input = ref<HTMLInputElement>();
const setup = shallowRef<Setup>(),
  report = shallowRef<Report>(),
  busy = ref(""),
  error = ref("");
const selected = ref<string[]>([]);
const path = computed(() => "quality/" + encodeURIComponent(div.value));
const enabled = computed(
  () =>
    setup.value?.rules.filter(
      (r) => setup.value!.config.levels[r.id] !== "OFF",
    ) || [],
);
const groups = computed(() =>
  dictionaries.map((key) => {
    const ids = enabled.value.filter((r) => r.kind === key).map((r) => r.id);
    return {
      key,
      ids,
      n: ids.filter((id) => selected.value.includes(id)).length,
    };
  }),
);
const group = computed(() => groups.value.find((g) => g.key === kind.value)!);
const names = computed(() =>
  Object.fromEntries(enabled.value.map((r) => [r.id, r.label])),
);
function toggle(ids: string[], checked: boolean) {
  const set = new Set(selected.value);
  ids.forEach((id) => (checked ? set.add(id) : set.delete(id)));
  selected.value = [...set];
}
const filter = ref(""),
  severity = ref(""),
  query = ref(""),
  page = ref(1);
const errors = computed(
  () => report.value?.issues.filter((r) => r.level === "ERROR").length || 0,
);
const results = computed(() => {
  const q = query.value.trim().toLowerCase();
  return (
    report.value?.issues.filter(
      (r) =>
        (!filter.value || r.kind === filter.value) &&
        (!severity.value || r.level === severity.value) &&
        (!q ||
          [r.name, r.abbr, names.value[r.rule], r.location, r.message]
            .join(" ")
            .toLowerCase()
            .includes(q)),
    ) || []
  );
});
const pages = computed(() => Math.max(1, Math.ceil(results.value.length / 50)));
const grid = ref<HTMLDivElement>();
watch([results, page], () => {
  if (grid.value) grid.value.scrollTop = 0;
});
watch(results, () => (page.value = 1));
function clear() {
  report.value = undefined;
  error.value = "";
  filter.value = severity.value = query.value = "";
}
watch([excel, files, selected], clear, { flush: "sync" });
let seq = 0;
async function task(title: string, fn: (version: number) => Promise<void>) {
  const version = ++seq;
  busy.value = title;
  error.value = "";
  try {
    await fn(version);
  } catch (e) {
    if (seq === version) error.value = (e as Error).message;
  } finally {
    if (seq === version) busy.value = "";
  }
}
function load() {
  clear();
  return task("기준 불러오는 중", async (v) => {
    const data: Setup = await session.call(path.value);
    if (v !== seq) return;
    const old = setup.value;
    setup.value = data;
    selected.value = enabled.value
      .map((r) => r.id)
      .filter(
        (id) =>
          !old ||
          selected.value.includes(id) ||
          old.config.levels[id] === "OFF",
      );
    if (!group.value.ids.length)
      kind.value = groups.value.find((g) => g.ids.length)?.key || "WORD";
  });
}
watch(
  () => props.active,
  (active) => {
    if (active) load();
    else seq++;
  },
  { immediate: true },
);
function changeDivision() {
  session.selectDivision(div.value);
  setup.value = undefined;
  load();
}
function choose(el: HTMLInputElement) {
  if (el.files?.length) files.value = Array.from(el.files);
  el.value = "";
}
function run() {
  clear();
  const form = new FormData();
  form.append("source", excel.value ? "EXCEL" : "CATALOG");
  form.append("selected", selected.value.join(","));
  form.append("revision", String(setup.value!.config.revision));
  if (excel.value) files.value.forEach((f) => form.append("files", f));
  task("점검 중", async (v) => {
    const data = await session.call(path.value + "/run", form);
    if (v === seq) report.value = data;
  });
}
function template() {
  const key = kind.value;
  task("양식 준비 중", async () =>
    download(
      await session.call("bulk-apply/template?targetTypeCd=" + key + "_BATCH"),
      "표준" + labels[key] + "_양식",
    ),
  );
}
const headers = [
  "수준",
  "사전",
  "이름",
  "영문약어명",
  "점검 항목",
  "점검 결과",
  "위치",
];
function cells(r: Finding) {
  return [
    levels[r.level],
    labels[r.kind],
    r.name,
    r.abbr,
    names.value[r.rule],
    r.message,
    r.location,
  ];
}
function exportResults() {
  const rows = results.value.map(cells);
  task("결과 저장 중", async () => {
    for (let i = 0; i < rows.length; i += 10000)
      download(
        await session.call("export/table", {
          headers,
          rows: rows.slice(i, i + 10000),
        }),
        "표준점검_" +
          div.value +
          (rows.length > 10000 ? "_" + (i / 10000 + 1) : ""),
      );
  });
}
</script>
<template>
  <div class="quality">
    <div class="heading">
      <h1>표준 점검</h1>
      <label
        >표준구분
        <select v-model="div" :disabled="!!busy" @change="changeDivision">
          <option v-for="(name, id) in session.divisions" :value="id">
            {{ name }}
          </option>
        </select></label
      >
      <div class="source" role="group" aria-label="점검 대상">
        <button
          :disabled="!!busy"
          :aria-pressed="!excel"
          @click="excel = false"
        >
          등록 표준사전
        </button>
        <button :disabled="!!busy" :aria-pressed="excel" @click="excel = true">
          작업 엑셀
        </button>
      </div>
      <button :disabled="!!busy" @click="load">
        <RefreshCw />기준 새로고침
      </button>
      <button
        class="primary"
        :disabled="
          !!busy || !setup || !selected.length || (excel && !files.length)
        "
        @click="run"
      >
        <Play />{{ busy || "점검 실행" }}
      </button>
    </div>
    <div class="upload" v-if="excel">
      <input
        hidden
        ref="input"
        type="file"
        multiple
        accept=".xls,.xlsx"
        @change="choose($event.target as HTMLInputElement)"
      />
      <button :disabled="!!busy" @click="input?.click()">
        <FileUp />엑셀 불러오기
      </button>
      <span :title="files.map((f) => f.name).join('\n')">{{
        files.length
          ? files.length + "개 · " + files.map((f) => f.name).join(", ")
          : "첫 행은 양식의 열 이름을 사용하고, 수식은 값으로 변환해 주세요."
      }}</span>
      <small>최대 10개 · 합계 10MB / 10,000행</small>
      <button :disabled="!!busy" @click="template">
        <Download />{{ labels[kind] }} 양식
      </button>
    </div>
    <div v-if="error" role="alert">{{ error }}</div>
    <div class="columns">
      <div class="panel rules">
        <div class="title">
          점검 항목
          <strong>{{ selected.length }} / {{ enabled.length }}</strong>
          <button
            class="end"
            :disabled="!!busy"
            @click="
              toggle(
                enabled.map((r) => r.id),
                selected.length !== enabled.length,
              )
            "
          >
            {{ selected.length === enabled.length ? "전체 해제" : "전체 선택" }}
          </button>
        </div>
        <div class="tabs">
          <button
            v-for="g in groups"
            :key="g.key"
            :aria-pressed="kind === g.key"
            :class="{ on: kind === g.key }"
            @click="kind = g.key"
          >
            {{ labels[g.key] }} <small>{{ g.n }}</small>
          </button>
        </div>
        <label class="all"
          ><input
            type="checkbox"
            :disabled="!!busy || !group.ids.length"
            :checked="!!group.n && group.ids.length === group.n"
            :indeterminate="!!group.n && group.n < group.ids.length"
            @change="
              toggle(group.ids, ($event.target as HTMLInputElement).checked)
            "
          />{{ labels[kind] }} 전체 선택</label
        >
        <div class="choices" :key="kind" v-if="setup">
          <p v-if="!group.ids.length">사용 중인 점검 항목이 없습니다.</p>
          <label
            v-for="r in enabled.filter((r) => r.kind === kind)"
            :key="r.id"
          >
            <input
              type="checkbox"
              :disabled="!!busy"
              v-model="selected"
              :value="r.id"
            />
            <div>
              {{ r.label }} <small>{{ r.help }}</small>
            </div>
            <b :class="setup.config.levels[r.id]">{{
              levels[setup.config.levels[r.id]]
            }}</b>
          </label>
        </div>
      </div>
      <div class="panel result">
        <div class="title">
          점검 결과
          <small v-if="report"
            >{{ excel ? "작업 엑셀" : "등록 표준사전" }} ·
            {{ session.divisions[div] }}</small
          >
          <button
            class="end"
            :disabled="!!busy || !results.length"
            @click="exportResults"
          >
            <Download />결과 엑셀
          </button>
        </div>
        <template v-if="report">
          <div class="metrics" role="status">
            <div>
              점검 대상<strong>{{ report.total.toLocaleString() }}건</strong>
            </div>
            <div>
              정상<strong
                >{{
                  (report.total - report.affected).toLocaleString()
                }}건</strong
              >
            </div>
            <div>
              확인 필요<strong>{{ report.affected.toLocaleString() }}건</strong>
            </div>
            <div>
              오류<strong class="red">{{ errors.toLocaleString() }}개</strong>
            </div>
            <div>
              주의<strong class="orange"
                >{{
                  (report.issues.length - errors).toLocaleString()
                }}개</strong
              >
            </div>
          </div>
          <div class="summary">
            {{
              dictionaries
                .map(
                  (k) =>
                    labels[k] +
                    " " +
                    (report!.counts[k] || 0).toLocaleString() +
                    "건",
                )
                .join("　")
            }}
            <small>한 건에 여러 문제가 있을 수 있습니다.</small>
          </div>
          <div class="tools" v-if="report.issues.length">
            <select aria-label="사전 필터" v-model="filter">
              <option value="">전체 사전</option>
              <option v-for="(name, key) in labels" :value="key">
                {{ name }}
              </option>
            </select>
            <select aria-label="수준 필터" v-model="severity">
              <option value="">전체 수준</option>
              <option value="ERROR">오류</option>
              <option value="WARN">주의</option>
            </select>
            <label class="find"
              ><Search /><input
                v-model="query"
                placeholder="이름, 약어, 점검 항목, 결과, 위치 검색"
            /></label>
            <strong>{{ results.length.toLocaleString() }}개</strong>
          </div>
          <div v-if="!results.length" class="blank">
            <CheckCircle2 v-if="report.total && !report.issues.length" />{{
              !report.total
                ? "점검 대상이 없습니다."
                : report.issues.length
                  ? "검색 조건에 맞는 결과가 없습니다."
                  : "선택한 항목을 모두 통과했습니다."
            }}
          </div>
          <template v-else>
            <div class="data" ref="grid">
              <table>
                <thead>
                  <tr>
                    <th>수준</th>
                    <th>사전</th>
                    <th>이름 / 영문약어명</th>
                    <th>점검 항목</th>
                    <th>점검 결과 · 위치</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="r in results.slice((page - 1) * 50, page * 50)">
                    <td>
                      <b :class="r.level">{{ levels[r.level] }}</b>
                    </td>
                    <td>{{ labels[r.kind] }}</td>
                    <td>
                      {{ r.name || "이름 누락" }}<small>{{ r.abbr }}</small>
                    </td>
                    <td>{{ names[r.rule] }}</td>
                    <td>
                      {{ r.message }}<small>{{ r.location }}</small>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
            <div class="pager">
              <button
                aria-label="이전 페이지"
                :disabled="page <= 1"
                @click="page--"
              >
                <ChevronLeft /></button
              >{{ page }} / {{ pages
              }}<button
                aria-label="다음 페이지"
                :disabled="page >= pages"
                @click="page++"
              >
                <ChevronRight />
              </button>
            </div>
          </template>
        </template>
        <div class="blank" v-else>
          <ListChecks />
          <strong>{{
            busy ||
            (!selected.length
              ? "점검 항목을 선택하세요."
              : excel && !files.length
                ? "작업 엑셀을 불러오세요."
                : selected.length + "개 항목으로 점검할 수 있습니다.")
          }}</strong>
          <span v-if="excel"
            >파일의 입력값을 그대로 점검합니다. 사전이나 신청서에 저장되지
            않습니다.<br />단어와 도메인은 파일에서 먼저 찾고, 없으면 등록
            사전을 참조합니다.<br />
            도메인·코드에는 분류어목록, 최소값, 최대값 열을 추가할 수
            있습니다.</span
          >
          <span v-else
            >선택한 표준구분에 등록된 단어, 용어, 도메인, 코드를
            점검합니다.</span
          >
          <small v-if="setup && kind === 'WORD'"
            >단어사전 기준 · {{ wordSummary(setup.word) }}</small
          >
        </div>
      </div>
    </div>
  </div>
</template>
<style scoped lang="scss">
.quality,
.panel {
  display: flex;
  flex-direction: column;
  min-height: 0;
  min-width: 0;
  flex: 1;
}
.heading,
.upload,
.title,
.tools,
.summary,
.tabs,
.pager,
.all {
  flex-shrink: 0;
}
.heading {
  gap: 12px;
  h1 {
    margin-right: auto;
    color: #212936;
  }
  button svg {
    color: inherit;
  }
}
.source {
  display: flex;
  button:first-child {
    border-radius: 5px 0 0 5px;
  }
  button:last-child {
    border-radius: 0 5px 5px 0;
    margin-left: -1px;
  }
  button[aria-pressed="true"] {
    background: #e6efff;
    color: #2251b0;
    border-color: #7ea3ef;
    z-index: 1;
  }
}
.upload,
.panel {
  background: white;
  border: 1px solid #dce2eb;
  border-radius: 9px;
}
.upload,
.title,
.tools,
.summary,
.rules label {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 16px;
}
.upload {
  margin-bottom: 12px;
  span {
    flex: 1;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
    font-size: 13px;
  }
}
[role="alert"] {
  max-height: 70px;
  overflow: auto;
  color: #ae2637;
  background: #fff0f0;
  padding: 9px;
  margin-bottom: 10px;
  overflow-wrap: anywhere;
}
.columns {
  display: grid;
  grid-template-columns: clamp(315px, 25%, 380px) minmax(0, 1fr);
  grid-template-rows: minmax(0, 1fr);
  gap: 14px;
  flex: 1;
  min-height: 0;
}
.title {
  font-weight: 700;
  font-size: 16px;
  border-bottom: 1px solid #e3e9f1;
  strong {
    font-size: 14px;
    color: #325fc1;
  }
  button {
    height: 30px;
    font-size: 12px;
  }
  small {
    font-weight: 400;
  }
}
.tabs button {
  flex: 1;
  padding: 0;
  gap: 4px;
  small {
    color: inherit;
    border-radius: 10px;
    background: #eff3fa;
    padding: 0 4px;
    min-width: 21px;
  }
  &.on small {
    background: #deebff;
  }
}
small {
  margin-left: 0;
  color: #66758b;
  font-size: 12px;
}
.rules label {
  font-size: 13px;
  cursor: pointer;
  border-bottom: 1px solid #edf0f6;
  input {
    flex-shrink: 0;
    margin: 0;
    width: 15px;
    height: 15px;
    accent-color: #3868cc;
  }
}
.all {
  background: #f6f8fc;
  font-weight: 600;
}
.choices,
.data {
  overflow: auto;
  min-height: 0;
  flex: 1;
}
.choices {
  label {
    align-items: flex-start;
    line-height: 18px;
    font-weight: 600;
    input {
      margin-top: 2px;
    }
    b {
      margin-left: auto;
    }
    small {
      display: block;
      font-weight: 400;
      margin-top: 3px;
    }
  }
  label:hover {
    background: #f7faff;
  }
  p {
    text-align: center;
  }
}
b {
  white-space: nowrap;
  font-size: 12px;
  border-radius: 4px;
  padding: 2px 6px;
}
.ERROR,
.red {
  color: #b1283b;
}
.ERROR {
  background: #ffeef0;
}
.WARN,
.orange {
  color: #985005;
}
.WARN {
  background: #fff2d8;
}
.blank {
  display: flex;
  flex: 1;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  text-align: center;
  gap: 12px;
  color: #64748b;
  line-height: 1.75;
  overflow: auto;
  strong {
    color: #334564;
    font-size: 17px;
  }
  svg {
    width: 48px;
    height: 48px;
    color: #4a74d0;
    background: #edf4ff;
    padding: 10px;
    border-radius: 15px;
  }
}
.metrics {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  margin: 14px 16px 0;
  background: #f3f7fd;
  padding: 14px 0;
  border-radius: 8px;
  div {
    font-size: 13px;
    color: #5e708c;
    text-align: center;
  }
  div + div {
    border-left: 1px solid #dce5f1;
  }
  strong {
    display: block;
    font-size: 20px;
    margin-top: 3px;
  }
  strong:not([class]) {
    color: #244980;
  }
}
.summary {
  justify-content: space-between;
  color: #485b74;
  font-size: 13px;
}
.tools {
  border-top: 1px solid #e4e9f1;
  font-size: 13px;
}
table {
  width: 100%;
  font-size: 13px;
  border-spacing: 0;
  text-align: left;
  line-height: 1.5;
  table-layout: fixed;
}
th,
td {
  padding: 10px 8px;
  border-bottom: 1px solid #e4e9f1;
  overflow-wrap: anywhere;
  small {
    display: block;
    margin-top: 3px;
  }
}
th {
  background: #f3f6fb;
  position: sticky;
  top: 0;
  color: #445670;
  &:nth-child(-n + 2) {
    width: 58px;
  }
  &:nth-child(3) {
    width: 21%;
  }
  &:nth-child(4) {
    width: 20%;
  }
}
th:first-child,
td:first-child {
  text-align: center;
}
tr:hover td {
  background: #f8fbff;
}
.pager {
  height: 42px;
  border-top: 1px solid #e4e9f1;
}
@media (max-height: 720px) {
  .heading {
    height: 52px;
  }
  .metrics {
    padding: 6px 0;
    margin-top: 6px;
    strong {
      font-size: 17px;
    }
  }
  .title,
  .tools,
  .upload,
  .summary {
    padding-block: 6px;
  }
  .pager {
    height: 35px;
  }
}
</style>
