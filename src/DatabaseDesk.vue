<script setup lang="ts">
import { computed, ref, onMounted, watch } from "vue";
import {
  Database,
  Server,
  Plus,
  RefreshCw,
  Search,
  Settings2,
} from "lucide-vue-next";
import { useSession } from "./session";
const props = defineProps<{
  embedded?: boolean;
  inventory?: boolean;
  initialSystem?: string;
  initialHistory?: boolean;
}>();
const session = useSession(),
  admin = !!props.embedded && session.canAdmin;
type SystemRow = { id: string; name: string; description: string };
type Environment = { code: string; label: string; enabled: boolean };
const families = {
  "": "데이터베이스",
  TABLE: "테이블",
  COLUMN: "컬럼",
  OTHER: "기타오브젝트",
};
const family = ref<keyof typeof families>("");
type DatabaseRow = {
  can_collect: boolean;
  totals?: Partial<
    Record<"C" | "M", { tables: number; columns: number; others: number }>
  >;
  id: string;
  system_id: string;
  label: string;
  environment: string;
  family: string;
  vendor: string;
  description: string;
  host: string;
  port: number;
  database: string;
  account: string;
  version: string;
  schemas: string[];
  cron: string;
  auto_sync: boolean;
  next_run: string;
  last_error: string;
  collected_at: string;
  published_at: string;
  revision: number;
};
type Summary = {
  db: string;
  system: string;
  label: string;
  environment: string;
  event_at: string;
  added: number;
  modified: number;
  removed: number;
  total: number;
};
type Item = {
  schema_nm: string;
  name: string;
  parent_nm: string;
  kind: string;
  change: string;
  before_value: Record<string, unknown> | null;
  after_value: Record<string, unknown> | null;
  action: string;
  actor: string;
  event_at: string;
};
type Scope = "C" | "M" | "H";
const scopes: Record<Scope, string> = {
  C: "수집스키마",
  M: "관리스키마",
  H: "변경 이력",
};
const actions: Record<string, string> = {
  COLLECT: "수집",
  APPLY: "수동 반영",
  AUTO: "자동 동기화",
};
const labels: Record<string, string> = {
  NEW: "신규",
  UPDATE: "변경",
  DELETE: "폐기",
  SAME: "동일",
  MANAGED: "관리",
};
const ports: Record<string, number> = {
  PostgreSQL: 5432,
  Oracle: 1521,
  Tibero: 8629,
  MySQL: 3306,
  MariaDB: 3306,
  MSSQL: 1433,
  MongoDB: 27017,
};
const modal = ref<HTMLDialogElement>(),
  panel = ref(""),
  dashboard = ref(false),
  busy = ref(false),
  error = ref(""),
  notice = ref("");
const systems = ref<SystemRow[]>([]),
  codes = ref<Environment[]>([]),
  dbs = ref<DatabaseRow[]>([]),
  syncs = ref<Summary[]>([]);
const id = ref(""),
  current = computed(() => dbs.value.find((d) => d.id === id.value));
const scope = ref<Scope>(admin ? "C" : "M"),
  filters = ref<{ schema_nm: string; kind: string }[]>([]),
  rows = ref<Item[]>([]),
  selected = ref<Item>();
const checked = ref<Record<string, Item>>({});
const keyOf = (r: Item) =>
  JSON.stringify([r.schema_nm, r.kind, r.parent_nm, r.name, r.change]);
const eligible = computed(() => rows.value.filter((r) => r.change !== "SAME"));
function toggle(row: Item, active: boolean) {
  if (active) checked.value[keyOf(row)] = row;
  else delete checked.value[keyOf(row)];
}
function changeFamily(next: keyof typeof families) {
  if (panel.value && !confirm("작성 중인 설정을 닫을까요?")) return;
  family.value = next;
  run(() => select(id.value, scope.value === "H" ? "M" : scope.value));
}
const types = computed(() =>
  [...new Set(filters.value.map((f) => f.kind))]
    .filter((k) => {
      const table = ["TABLE", "PARTITIONED TABLE", "FOREIGN TABLE"].includes(k);
      return (
        !family.value ||
        (family.value === "TABLE"
          ? table
          : family.value === "COLUMN"
            ? k === "COLUMN"
            : !table && k !== "COLUMN")
      );
    })
    .sort(),
);
const query = ref(""),
  schema = ref(""),
  kind = ref(""),
  change = ref(""),
  action = ref(""),
  from = ref(""),
  to = ref("");
const page = ref(0),
  more = ref(false),
  counts = ref<Record<string, number>>({});
const total = computed(() =>
  Object.values(counts.value).reduce((a, b) => a + Number(b), 0),
);
const panelTitle = computed<Record<string, string>>(() => ({
  system: "시스템 등록·수정",
  codes: "운영유형 공통코드",
  db: editor.value.id ? "데이터베이스 수정" : "데이터베이스 등록",
  schedule: "수집 스케줄",
}));
const envName = (code: string) =>
  codes.value.find((e) => e.code === code)?.label || code;
const date = (value: string) =>
  value
    ? new Date(value).toLocaleString("sv-SE", { timeZone: "Asia/Seoul" })
    : "—";
const attrs = computed(() => [
  ...new Set([
    ...Object.keys(selected.value?.before_value || {}),
    ...Object.keys(selected.value?.after_value || {}),
  ]),
]);
const api = (path: string, body?: object) =>
  session.call("databases" + path, body);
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
async function refresh() {
  const result = await api(
    "?manage=" + admin + "&inventory=" + !!props.inventory,
  );
  systems.value = result.systems;
  codes.value = result.codes;
  dbs.value = result.databases;
  if (!current.value) id.value = dbs.value[0]?.id || "";
}
async function feed() {
  syncs.value = await api("/dashboard");
}
onMounted(() => {
  if (props.embedded) open(props.initialHistory, props.initialSystem);
});
defineExpose({
  open,
  canLeave: () =>
    !busy.value &&
    (!panel.value || confirm("작성 중인 데이터베이스 설정을 닫을까요?")),
});
function open(home = false, systemId?: string) {
  dashboard.value = home;
  panel.value = "";
  if (!props.embedded) modal.value?.showModal();
  run(async () => {
    await refresh();
    await feed();
    if (!home)
      await select(
        systemId
          ? dbs.value.find((d) => d.system_id === systemId)?.id || ""
          : id.value,
        props.inventory ? "M" : admin ? "C" : "M",
      );
  });
}
function close() {
  if (busy.value) return;
  editor.value.password = "";
  panel.value = "";
  if (!props.embedded) modal.value?.close();
}
async function search(index = 0) {
  rows.value = [];
  selected.value = undefined;
  counts.value = {};
  page.value = index;
  more.value = false;
  if (!current.value) return;
  const params = new URLSearchParams({
    scope: scope.value,
    family: family.value,
    inventory: String(!!props.inventory),
    keyword: query.value.trim(),
    schema: schema.value,
    kind: kind.value,
    change: change.value,
    page: String(index),
  });
  if (scope.value === "H") {
    if (from.value) params.set("from", from.value);
    if (to.value) params.set("to", to.value);
    params.set("action", action.value);
  }
  const result = await api("/" + id.value + "/objects?" + params);
  filters.value = result.filters;
  rows.value = result.rows;
  more.value = result.more;
  selected.value = rows.value[0];
  counts.value = Object.fromEntries(
    result.counts.map((c: { change: string; total: number }) => [
      c.change,
      c.total,
    ]),
  );
}
async function select(key: string, target: Scope = admin ? "C" : "M") {
  dashboard.value = false;
  checked.value = {};
  panel.value = "";
  id.value = key;
  scope.value = target;
  schema.value =
    query.value =
    change.value =
    kind.value =
    action.value =
    from.value =
    to.value =
      "";
  await search();
}
function jump(event: Summary) {
  run(async () => {
    await refresh();
    await select(event.db, admin ? "H" : "M");
    if (admin) {
      from.value = to.value = date(event.event_at).slice(0, 10);
      action.value = "AUTO";
      await search();
    }
  });
}
const sys = ref({ id: "", name: "", description: "" }),
  code = ref({ code: "", label: "", enabled: true });
function showSystem(s?: SystemRow) {
  sys.value = s ? { ...s } : { id: "", name: "", description: "" };
  panel.value = "system";
  error.value = notice.value = "";
}
async function saveSystem() {
  const system = await api("/system", {
    ...sys.value,
    id: sys.value.id || null,
  });
  await refresh();
  panel.value = "";
  if (!sys.value.id) editDb(system);
  else notice.value = "시스템을 저장했습니다.";
}
async function saveCode() {
  await api("/environment", code.value);
  await refresh();
  notice.value = "운영유형을 저장했습니다.";
  code.value = { code: "", label: "", enabled: true };
}
function blank() {
  return {
    id: "",
    revision: 0,
    system: "",
    label: "",
    environment: "DEV",
    family: "RDBMS",
    vendor: "PostgreSQL",
    description: "",
    host: "",
    port: 5432,
    database: "",
    version: "",
    account: "",
    password: "",
    schemas: [] as string[],
  };
}
const editor = ref(blank()),
  available = ref<string[]>([]),
  verified = ref(false),
  schemaQuery = ref("");
const matching = computed(() =>
  available.value.filter((s) =>
    s.toLowerCase().includes(schemaQuery.value.toLowerCase()),
  ),
);
watch(
  () => {
    const e = editor.value;
    return [
      e.host,
      e.port,
      e.database,
      e.account,
      e.password,
      e.vendor,
      e.family,
    ];
  },
  () => {
    available.value = [];
    verified.value = false;
    notice.value = "";
  },
  { flush: "sync" },
);
function editDb(system: string, d?: DatabaseRow) {
  panel.value = "db";
  error.value = notice.value = schemaQuery.value = "";
  editor.value = d
    ? {
        ...blank(),
        id: d.id,
        revision: d.revision,
        system,
        label: d.label,
        environment: d.environment,
        family: d.family,
        vendor: d.vendor,
        description: d.description,
        host: d.host,
        port: d.port,
        database: d.database,
        version: d.version,
        account: d.account,
        schemas: [...d.schemas],
      }
    : {
        ...blank(),
        system,
        environment: codes.value.find((c) => c.enabled)?.code || "",
      };
}
async function test() {
  verified.value = false;
  const result = await api("/test", {
    ...editor.value,
    id: editor.value.id || null,
  });
  available.value = result.schemas;
  editor.value.schemas = editor.value.schemas.filter((s) =>
    available.value.includes(s),
  );
  editor.value.version = result.version;
  verified.value = true;
  notice.value =
    "연결 성공 · " + available.value.length + "개 스키마를 조회했습니다.";
}
async function save() {
  const e = editor.value;
  if (
    e.id &&
    !confirm(
      "호스트, 포트, DB, 종류, 계정 또는 스키마를 변경하면 수집본과 예약이 초기화됩니다. 관리스키마와 이력은 유지됩니다. 저장하시겠습니까?",
    )
  )
    return;
  const key = await api("/save", { ...e, id: e.id || null });
  editor.value = blank();
  await refresh();
  await select(key);
  notice.value = "DB와 대상 스키마를 등록했습니다.";
}
async function retire() {
  const d = current.value!;
  if (
    !confirm(
      d.label +
        " 데이터베이스를 폐기할까요? 수집 예약을 중단하고 현황에서 제외합니다. 기존 이력은 보존됩니다.",
    )
  )
    return;
  await api("/" + d.id + "/retire", { revision: d.revision });
  await refresh();
  await select(id.value, "M");
  notice.value = d.label + " 폐기 완료";
}
async function execute(task: "collect" | "apply", partial = false) {
  const d = current.value!;
  const selected = partial
    ? Object.values(checked.value).map(
        ({ schema_nm, kind, parent_nm, name, change }) => ({
          schema_nm,
          kind,
          parent_nm,
          name,
          change,
        }),
      )
    : undefined;
  if (
    task === "apply" &&
    !confirm(
      selected
        ? "선택한 " +
            selected.length +
            "건만 관리스키마에 적용합니다. 선택하지 않은 연관 객체는 그대로 유지됩니다. 계속할까요?"
        : "필터와 선택에 관계없이 최신 수집본 전체를 반영합니다. 수집본에서 사라진 객체는 관리스키마에서도 폐기됩니다. 진행할까요?",
    )
  )
    return;
  const n = await api("/" + d.id + "/" + task, {
    revision: d.revision,
    selected,
  });
  await refresh();
  await select(d.id, task === "collect" || partial ? "C" : "M");
  notice.value =
    task === "collect"
      ? "수집 완료 · 차이 " + n + "건"
      : "관리스키마에 " + n + "건을 반영했습니다.";
}
const cron = ref("0 0 2 * * *"),
  auto = ref(false);
function schedule() {
  cron.value = current.value?.cron || "0 0 2 * * *";
  auto.value = !!current.value?.auto_sync;
  panel.value = "schedule";
  error.value = notice.value = "";
}
async function saveSchedule(stop = false) {
  if (
    !stop &&
    auto.value &&
    !confirm(
      "예약 수집 후 신규·변경·폐기를 자동 반영합니다. 활성화하시겠습니까?",
    )
  )
    return;
  await api("/" + id.value + "/schedule", {
    cron: stop ? "" : cron.value.trim(),
    auto: auto.value,
    revision: current.value?.revision,
  });
  panel.value = "";
  await refresh();
  notice.value = stop ? "예약을 해제했습니다." : "수집 스케줄을 저장했습니다.";
}
async function reset() {
  if (
    !confirm(
      current.value?.label +
        " · " +
        from.value +
        " ~ " +
        to.value +
        " · " +
        (actions[action.value] || "전체") +
        " 이력을 영구 삭제합니다. 검색어와 객체 필터는 적용하지 않습니다. 계속하시겠습니까?",
    )
  )
    return;
  const count = await api("/" + id.value + "/reset", {
    from: from.value,
    to: to.value,
    action: action.value,
  });
  await search();
  await feed();
  notice.value = count + "건의 이력을 초기화했습니다.";
}
</script>
<template>
  <button v-if="!embedded" @click="open(false)"><Database />관리스키마</button>
  <Teleport to="body" :disabled="embedded">
    <component
      :is="embedded ? 'div' : 'dialog'"
      class="dbDesk"
      ref="modal"
      @cancel.prevent="close"
    >
      <div class="workNav" v-if="inventory">
        <button
          v-for="(name, key) in families"
          :class="{ on: family === key && !dashboard }"
          :disabled="busy"
          @click="changeFamily(key)"
        >
          {{ name }}
        </button>
        <button
          class="push"
          :disabled="busy || !!panel"
          :class="{ on: dashboard }"
          @click="open(!dashboard)"
        >
          {{ dashboard ? "목록으로" : "자동 동기화 이력" }}
        </button>
      </div>
      <div v-if="!embedded" class="dbTop">
        <h2>
          <Database />{{
            dashboard
              ? "자동 동기화 이력"
              : admin
                ? "데이터베이스 관리"
                : "관리스키마"
          }}
        </h2>
        <button class="push" :disabled="busy" @click="open(!dashboard)">
          {{ dashboard ? "관리스키마 보기" : "자동 동기화 이력" }}
        </button>
        <button :disabled="busy" @click="close">닫기</button>
      </div>
      <p class="feedback" :class="{ bad: error }" role="status">
        {{ busy ? "처리 중…" : error || notice }}
      </p>
      <fieldset :disabled="busy">
        <template v-if="dashboard">
          <div class="dbRow">
            <h3>최근 자동 동기화 내역</h3>
            <small>변경이 있는 최근 30회 · 한국 시간</small
            ><button class="push" @click="run(feed)">
              <RefreshCw />새로고침
            </button>
          </div>
          <div class="metrics">
            <div
              v-for="(text, key) in {
                added: '신규',
                modified: '변경',
                removed: '폐기',
              }"
              :key="key"
            >
              {{ text
              }}<b>{{
                syncs.reduce((n, r) => n + r[key], 0).toLocaleString()
              }}</b>
            </div>
          </div>
          <div class="scroll">
            <table>
              <thead>
                <tr>
                  <th>동기화 일시</th>
                  <th>시스템</th>
                  <th>데이터베이스</th>
                  <th>운영유형</th>
                  <th>신규</th>
                  <th>변경</th>
                  <th>폐기</th>
                  <th>합계</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="r in syncs" @click="jump(r)">
                  <td>{{ date(r.event_at) }}</td>
                  <td>{{ r.system }}</td>
                  <td>
                    <button>{{ r.label }}</button>
                  </td>
                  <td>{{ envName(r.environment) }}</td>
                  <td>{{ r.added }}</td>
                  <td>{{ r.modified }}</td>
                  <td>{{ r.removed }}</td>
                  <td>{{ r.total }}</td>
                </tr>
              </tbody>
            </table>
            <p v-if="!syncs.length" class="blank">
              자동 동기화로 반영된 변경 내역이 없습니다.
            </p>
          </div>
        </template>
        <div class="dbLayout" :class="{ inventory }" v-else>
          <aside>
            <div class="dbRow">
              <b>시스템 · DB</b
              ><button v-if="admin" class="push" @click="showSystem()">
                <Plus />시스템 추가
              </button>
            </div>
            <button
              v-if="admin"
              @click="
                panel = 'codes';
                notice = error = '';
              "
            >
              <Settings2 />운영유형 공통코드
            </button>
            <p v-if="!systems.length">등록된 시스템이 없습니다.</p>
            <div class="system" v-for="s in systems" :key="s.id">
              <div class="dbRow">
                <Server /><b>{{ s.name }}</b>
                <template v-if="admin"
                  ><button
                    class="push"
                    title="시스템 수정"
                    @click="showSystem(s)"
                  >
                    <Settings2 /></button
                  ><button @click="editDb(s.id)">DB 추가</button></template
                >
              </div>
              <button
                v-for="d in dbs.filter((d) => d.system_id === s.id)"
                class="node"
                :class="{ chosen: d.id === id && !panel }"
                @click="
                  run(() =>
                    select(
                      d.id,
                      inventory && scope !== 'H' ? scope : admin ? 'C' : 'M',
                    ),
                  )
                "
              >
                <span class="dbName"
                  ><Database />{{ d.label
                  }}<small>{{ envName(d.environment) }}</small></span
                >
                <span class="miniCounts" v-if="inventory">
                  <span v-for="heading in ['구분', '테이블', '컬럼', '기타']">{{
                    heading
                  }}</span>
                  <template v-for="side in ['C', 'M'] as const">
                    <span>{{ side === "C" ? "수집" : "관리" }}</span>
                    <b>{{
                      (d.totals?.[side]?.tables || 0).toLocaleString()
                    }}</b>
                    <b>{{
                      (d.totals?.[side]?.columns || 0).toLocaleString()
                    }}</b>
                    <b>{{
                      (d.totals?.[side]?.others || 0).toLocaleString()
                    }}</b>
                  </template>
                </span>
              </button>
            </div>
          </aside>
          <div class="dbBody">
            <div v-if="panel" class="dbRow">
              <h3>{{ panelTitle[panel] }}</h3>
              <button
                class="push"
                @click="
                  panel = '';
                  editor = blank();
                  error = notice = '';
                "
              >
                취소
              </button>
            </div>
            <template v-if="panel === 'system'">
              <div class="formGrid">
                <label
                  >시스템명<input
                    v-model.trim="sys.name"
                    maxlength="100" /></label
                ><label>설명<input v-model="sys.description" /></label>
              </div>
              <button class="primary" @click="run(saveSystem)">
                시스템 저장
              </button>
            </template>
            <template v-else-if="panel === 'codes'">
              <div class="dbRow">
                <input
                  v-model.trim="code.code"
                  placeholder="코드 (영문 대문자)"
                /><input
                  v-model.trim="code.label"
                  placeholder="운영유형명"
                /><label
                  ><input type="checkbox" v-model="code.enabled" /> 사용</label
                ><button class="primary" @click="run(saveCode)">
                  등록·변경
                </button>
              </div>
              <table>
                <thead>
                  <tr>
                    <th>코드</th>
                    <th>운영유형</th>
                    <th>상태</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="c in codes" @click="code = { ...c }">
                    <td>{{ c.code }}</td>
                    <td>{{ c.label }}</td>
                    <td>{{ c.enabled ? "사용" : "미사용" }}</td>
                  </tr>
                </tbody>
              </table>
            </template>
            <template v-else-if="panel === 'db'">
              <div class="formGrid">
                <label
                  >시스템<select v-model="editor.system">
                    <option v-for="s in systems" :value="s.id">
                      {{ s.name }}
                    </option>
                  </select></label
                >
                <label
                  >데이터베이스명<input
                    v-model.trim="editor.label"
                    maxlength="100"
                /></label>
                <label
                  >운영유형<select v-model="editor.environment">
                    <option
                      v-for="c in codes.filter((c) => c.enabled)"
                      :value="c.code"
                    >
                      {{ c.label }}
                    </option>
                  </select></label
                >
                <label
                  >데이터베이스 유형<select
                    v-model="editor.family"
                    @change="
                      editor.vendor =
                        editor.family === 'NOSQL' ? 'MongoDB' : 'PostgreSQL';
                      editor.port = ports[editor.vendor];
                    "
                  >
                    <option>RDBMS</option>
                    <option value="NOSQL">NoSQL</option>
                  </select></label
                >
                <label
                  >데이터베이스 종류<select
                    v-model="editor.vendor"
                    @change="editor.port = ports[editor.vendor]"
                  >
                    <option
                      v-for="v in Object.keys(ports).filter(
                        (v) =>
                          (v === 'MongoDB') === (editor.family === 'NOSQL'),
                      )"
                    >
                      {{ v }}
                    </option>
                  </select></label
                >
                <label
                  >버전<input
                    v-model.trim="editor.version"
                    placeholder="연결 테스트 시 자동 조회"
                /></label>
                <label
                  >호스트<input
                    v-model.trim="editor.host"
                    placeholder="서버 주소"
                /></label>
                <label
                  >포트<input
                    type="number"
                    v-model.number="editor.port"
                    min="1"
                    max="65535"
                /></label>
                <label
                  >DB / 서비스명<input v-model.trim="editor.database"
                /></label>
                <label
                  >계정<input v-model.trim="editor.account" autocomplete="off"
                /></label>
                <label
                  >비밀번호<input
                    type="password"
                    v-model="editor.password"
                    :placeholder="editor.id ? '공란이면 기존 값 유지' : ''"
                    autocomplete="new-password"
                /></label>
                <label>설명<input v-model="editor.description" /></label>
              </div>
              <div class="dbRow">
                <button @click="run(test)">연결 테스트</button>
                <small>{{
                  editor.vendor === "Tibero"
                    ? "Tibero JDBC 드라이버 설치 필요"
                    : "서버에서 허용한 호스트와 포트만 연결할 수 있습니다."
                }}</small>
                <button
                  class="push primary"
                  :disabled="
                    !verified || !editor.schemas.length || !editor.label
                  "
                  @click="run(save)"
                >
                  데이터베이스 저장
                </button>
              </div>
              <template v-if="verified">
                <div class="dbRow">
                  <h3>대상 스키마 {{ editor.schemas.length }}개 선택</h3>
                  <input
                    v-model="schemaQuery"
                    placeholder="스키마 검색"
                  /><button
                    @click="
                      editor.schemas = [
                        ...new Set([...editor.schemas, ...matching]),
                      ]
                    "
                  >
                    검색 결과 선택</button
                  ><button @click="editor.schemas = []">전체 해제</button>
                </div>
                <div class="checks">
                  <label v-for="s in matching"
                    ><input
                      type="checkbox"
                      :value="s"
                      v-model="editor.schemas"
                    />{{ s }}</label
                  >
                </div>
              </template>
            </template>
            <template v-else-if="panel === 'schedule'">
              <p>{{ current?.label }} · 한국 시간 기준</p>
              <div class="dbRow">
                <button @click="cron = '0 */30 * * * *'">30분마다</button
                ><button @click="cron = '0 0 * * * *'">매시간</button
                ><button @click="cron = '0 0 2 * * *'">매일 02시</button
                ><button @click="cron = '0 0 2 * * MON'">
                  매주 월요일 02시
                </button>
              </div>
              <div class="dbRow">
                <label
                  >실행 주기
                  <input v-model.trim="cron" aria-label="실행 주기" /></label
                ><small>초(0) 분 시 일 월 요일</small>
              </div>
              <label
                ><input type="checkbox" v-model="auto" /> 관리스키마 자동
                동기화</label
              >
              <p>
                자동 동기화를 선택하면 예약 수집 후 신규·변경·폐기가 즉시
                사용자에게 반영됩니다.
              </p>
              <div class="dbRow">
                <button class="primary" @click="run(() => saveSchedule())">
                  스케줄 저장</button
                ><button
                  v-if="current?.cron"
                  @click="run(() => saveSchedule(true))"
                >
                  예약 해제
                </button>
              </div>
            </template>
            <template v-else-if="current">
              <div class="dbRow">
                <h3>{{ current.label }}</h3>
                <small
                  >{{ envName(current.environment) }} · {{ current.vendor }}
                  {{ current.version }}</small
                >
                <button
                  class="push"
                  @click="
                    run(async () => {
                      checked = {};
                      await refresh();
                      await search();
                    })
                  "
                >
                  <RefreshCw />새로고침
                </button>
                <template v-if="admin"
                  ><button @click="editDb(current.system_id, current)">
                    DB 수정</button
                  ><button @click="run(retire)" class="bad">DB 폐기</button>
                  <button @click="schedule">수집 스케줄</button>
                </template>
                <button
                  v-if="current.can_collect"
                  class="primary"
                  @click="run(() => execute('collect'))"
                >
                  메타수집
                </button>
              </div>
              <p v-if="current.description">{{ current.description }}</p>
              <div class="dbRow stamps">
                <span v-if="admin || inventory"
                  >수집 {{ date(current.collected_at) }}</span
                ><span>반영 {{ date(current.published_at) }}</span
                ><span v-if="admin && current.next_run"
                  >다음 실행 {{ date(current.next_run) }} ·
                  {{ current.auto_sync ? "자동 동기화" : "수집만" }}</span
                >
              </div>
              <p class="bad" v-if="admin && current.last_error">
                {{ current.last_error }}
              </p>
              <div v-if="admin || inventory" class="tabs">
                <button
                  v-for="(text, s) in scopes"
                  v-show="admin || s !== 'H'"
                  :class="{ on: scope === s }"
                  @click="run(() => select(id, s))"
                >
                  {{ text }}
                </button>
                <template v-if="admin && scope === 'C'">
                  <button
                    class="push"
                    :disabled="!Object.keys(checked).length"
                    @click="checked = {}"
                  >
                    선택 해제
                  </button>
                  <button
                    class="primary"
                    :disabled="!Object.keys(checked).length"
                    @click="run(() => execute('apply', true))"
                  >
                    선택 적용 {{ Object.keys(checked).length }}건
                  </button>
                  <button
                    v-if="!family"
                    :disabled="!current.collected_at"
                    @click="run(() => execute('apply'))"
                  >
                    {{ inventory ? "전체 적용" : "관리스키마 반영" }}
                  </button>
                </template>
              </div>
              <div v-if="scope === 'H'" class="dbRow">
                <input type="date" aria-label="시작일" v-model="from" />~<input
                  type="date"
                  aria-label="종료일"
                  v-model="to"
                />
                <select v-model="action" aria-label="이력 구분">
                  <option value="">전체 이력</option>
                  <option v-for="(text, value) in actions" :value="value">
                    {{ text }}
                  </option>
                </select>
                <button
                  class="push"
                  :disabled="!from || !to || to < from"
                  @click="run(reset)"
                >
                  기간 이력 초기화
                </button>
              </div>
              <div class="dbRow">
                <select v-model="schema" aria-label="스키마">
                  <option value="">전체 스키마</option>
                  <option
                    v-for="s in [
                      ...new Set(filters.map((f) => f.schema_nm)),
                    ].sort()"
                  >
                    {{ s }}
                  </option>
                </select>
                <select v-model="kind" aria-label="객체 유형">
                  <option value="">전체 객체</option>
                  <option v-for="k in types">
                    {{ k }}
                  </option>
                </select>
                <input
                  v-model="query"
                  placeholder="테이블 · 객체명"
                  @keydown.enter.prevent="run(() => search())"
                /><button @click="run(() => search())"><Search />조회</button>
              </div>
              <div class="dbRow">
                <button
                  @click="
                    change = '';
                    run(() => search());
                  "
                  :class="{ chosen: !change }"
                >
                  전체 {{ total.toLocaleString() }}
                </button>
                <template v-if="scope !== 'M'"
                  ><button
                    v-for="t in scope === 'C'
                      ? ['NEW', 'UPDATE', 'DELETE', 'SAME']
                      : ['NEW', 'UPDATE', 'DELETE']"
                    :class="[t, { chosen: change === t }]"
                    @click="
                      change = t;
                      run(() => search());
                    "
                  >
                    {{ labels[t] }} {{ counts[t] || 0 }}
                  </button></template
                >
                <button
                  class="push"
                  :disabled="page === 0"
                  @click="run(() => search(page - 1))"
                >
                  이전</button
                >{{ page + 1
                }}<button
                  :disabled="!more"
                  @click="run(() => search(page + 1))"
                >
                  다음
                </button>
              </div>
              <div class="scroll">
                <table>
                  <thead>
                    <tr>
                      <th v-if="admin && scope === 'C'">
                        <input
                          type="checkbox"
                          aria-label="현재 페이지 변경 전체 선택"
                          :checked="
                            eligible.length > 0 &&
                            eligible.every((r) => checked[keyOf(r)])
                          "
                          @change="
                            eligible.forEach((r) =>
                              toggle(
                                r,
                                ($event.target as HTMLInputElement).checked,
                              ),
                            )
                          "
                        />
                      </th>
                      <th v-if="scope === 'H'">일시 · 이력</th>
                      <th v-if="scope !== 'M'">상태</th>
                      <th>스키마</th>
                      <th>유형</th>
                      <th>상위 객체</th>
                      <th>객체명</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr
                      v-for="r in rows"
                      :class="{ chosen: r === selected }"
                      @click="selected = r"
                    >
                      <td v-if="admin && scope === 'C'">
                        <input
                          type="checkbox"
                          :aria-label="r.name + ' 적용 선택'"
                          :checked="!!checked[keyOf(r)]"
                          :disabled="r.change === 'SAME'"
                          @change="
                            toggle(
                              r,
                              ($event.target as HTMLInputElement).checked,
                            )
                          "
                        />
                      </td>
                      <td v-if="scope === 'H'">
                        {{ date(r.event_at) }}<br />{{ actions[r.action] }} ·
                        {{ r.actor }}
                      </td>
                      <td v-if="scope !== 'M'" :class="r.change">
                        {{ labels[r.change] }}
                      </td>
                      <td>{{ r.schema_nm }}</td>
                      <td>{{ r.kind }}</td>
                      <td>{{ r.parent_nm || "—" }}</td>
                      <td>{{ r.name }}</td>
                    </tr>
                  </tbody>
                </table>
                <p class="blank" v-if="!rows.length">
                  {{
                    scope === "C" && !current.collected_at
                      ? "메타수집을 실행하면 관리스키마와 비교할 수 있습니다."
                      : "조회된 객체가 없습니다."
                  }}
                </p>
              </div>
              <template v-if="selected">
                <h3>{{ selected.schema_nm }} · {{ selected.name }}</h3>
                <div class="scroll detailRows">
                  <table>
                    <thead>
                      <tr>
                        <th>속성</th>
                        <th v-if="scope !== 'M'">기존 관리값</th>
                        <th>{{ scope === "M" ? "관리값" : "수집값" }}</th>
                      </tr>
                    </thead>
                    <tbody>
                      <tr
                        v-for="k in attrs"
                        :class="{
                          diff:
                            scope !== 'M' &&
                            selected.before_value?.[k] !==
                              selected.after_value?.[k],
                        }"
                      >
                        <td>{{ k }}</td>
                        <td v-if="scope !== 'M'">
                          {{ selected.before_value?.[k] ?? "—" }}
                        </td>
                        <td>{{ selected.after_value?.[k] ?? "—" }}</td>
                      </tr>
                    </tbody>
                  </table>
                </div></template
              >
            </template>
            <p class="blank" v-else>
              {{
                admin
                  ? "시스템을 추가한 뒤 하위 데이터베이스를 등록하세요."
                  : "공개된 관리스키마가 없습니다."
              }}
            </p>
          </div>
        </div>
      </fieldset>
    </component>
  </Teleport>
</template>
<style scoped>
.dbName {
  display: flex;
  gap: 6px;
  align-items: center;
  width: 100%;
}
.dbLayout.inventory {
  grid-template-columns: clamp(305px, 25vw, 390px) minmax(0, 1fr);
  gap: 16px;
}
.inventory .node {
  flex-direction: column;
  align-items: stretch;
  border: 1px solid #e1e8f3;
  margin: 8px 0;
  padding: 12px;
  border-radius: 8px;
}
.inventory .node.chosen {
  border-color: #6a95f1;
  background: #f1f6ff;
}
.miniCounts {
  display: grid;
  grid-template-columns: 0.72fr 1fr 1fr 1fr;
  gap: 5px;
  text-align: right;
  font-size: 12px;
  color: #61748b;
  border-top: 1px solid #dfe6f1;
  padding-top: 7px;
}
.miniCounts b {
  color: #223e65;
  font-variant-numeric: tabular-nums;
}
.miniCounts span:nth-child(4n + 1) {
  text-align: left;
}
.dbDesk .tabs {
  flex-wrap: wrap;
}
.dbDesk .tabs button.primary {
  background: #3366cf;
  color: white;
  border-radius: 5px;
}
.dbDesk input[type="checkbox"] {
  height: 16px;
  vertical-align: middle;
}
main > div.dbDesk {
  background: white;
  padding: 0 20px 15px;
  border-radius: 10px;
  margin-top: 14px;
  border: 1px solid #dce4ee;
}
div.dbDesk {
  display: flex;
  flex-direction: column;
  height: 100%;
  width: 100%;
  max-height: none;
  min-height: 0;
}
div.dbDesk > fieldset {
  margin: 0;
  flex: 1;
  min-height: 0;
  overflow: auto;
}
div.dbDesk .workNav, div.dbDesk .feedback { flex-shrink: 0; }
div.dbDesk .dbLayout {
  height: 100%;
  grid-template-rows: minmax(0, 1fr);
}
div.dbDesk .dbBody, div.dbDesk aside {
  min-height: 0;
  max-height: none;
  overflow: auto;
  overscroll-behavior: contain;
}
.dbDesk {
  width: min(1450px, 96vw);
  max-height: 94vh;
  min-height: 72vh;
  font-size: 13px;
  color: #203854;
}
.dbDesk fieldset {
  border: 0;
  padding: 0;
  min-width: 0;
}
.dbTop,
.dbRow,
.metrics {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.dbTop {
  padding: 14px 0;
  border-bottom: 1px solid #dbe5f3;
}
.dbRow {
  margin: 10px 0;
}
.dbDesk h3 {
  margin: 10px 0;
  font-size: 15px;
}
.dbDesk .push {
  margin-left: auto;
}
.feedback {
  margin: 6px 0;
  color: #006849;
  min-height: 17px;
}
.dbLayout {
  display: grid;
  grid-template-columns: 260px minmax(0, 1fr);
  gap: 22px;
}
.dbDesk aside {
  padding-right: 14px;
  border-right: 1px solid #dbe5f3;
  max-height: 74vh;
  overflow: auto;
}
.system {
  margin: 16px 0;
  border-top: 1px solid #dbe5f3;
  overflow-wrap: anywhere;
}
.dbDesk .node {
  width: 100%;
  justify-content: flex-start;
  border: none;
  padding: 9px;
  height: auto;
  text-align: left;
  white-space: normal;
  overflow-wrap: anywhere;
}
.node small {
  margin-left: auto;
  white-space: nowrap;
}
.dbDesk small,
.stamps {
  color: #61748d;
  font-size: 12px;
}
.dbDesk .chosen,
.dbDesk tbody tr:hover {
  background: #eaf2ff;
  color: #194fae;
}
.formGrid,
.checks {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px;
  padding: 18px;
  background: #f5f8fc;
  border-radius: 7px;
  margin-bottom: 14px;
}
.formGrid label {
  display: grid;
  gap: 6px;
  min-width: 0;
}
.formGrid input,
.formGrid select {
  min-width: 0;
  width: 100%;
}
.checks {
  max-height: 26vh;
  overflow: auto;
  overflow-wrap: anywhere;
}
.dbDesk .scroll {
  overflow: auto;
  max-height: 31vh;
  border: 1px solid #dbe5f3;
  border-radius: 6px;
}
.dbDesk .detailRows {
  max-height: 22vh;
}
.dbDesk table {
  width: 100%;
  border-spacing: 0;
  table-layout: fixed;
}
.dbDesk th,
.dbDesk td {
  padding: 8px 10px;
  text-align: left;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  border-bottom: 1px solid #e3e9f2;
  line-height: 1.5;
}
.dbDesk th {
  position: sticky;
  top: 0;
  background: #eff4fb;
}
.dbDesk tbody tr {
  cursor: pointer;
}
.diff {
  background: #fff7df;
}
.dbDesk .DELETE,
.dbDesk .bad {
  color: #b13227;
}
.dbDesk .NEW {
  color: #047453;
}
.dbDesk .UPDATE {
  color: #935309;
}
.blank {
  text-align: center;
  padding: 40px;
  color: #64748b;
}
.metrics > div {
  background: #eef5ff;
  padding: 18px;
  border-radius: 8px;
  flex: 1;
}
.metrics b {
  display: block;
  margin-top: 6px;
  font-size: 23px;
}
.metrics {
  margin-bottom: 16px;
}
.syncBadge {
  background: #e5efff;
  color: #164eac;
  font-size: 12px;
  border-radius: 8px;
  padding: 3px 6px;
}
@media (max-width: 1280px) {
  .dbLayout {
    grid-template-columns: 220px minmax(0, 1fr);
  }
}
</style>
