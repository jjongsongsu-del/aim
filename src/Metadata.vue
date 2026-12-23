<script setup lang="ts">
import { ref, computed, onMounted } from "vue";
import { Database } from "lucide-vue-next";
import { useSession } from "./session";
import { defaults, engine, key, headers } from "./refine";
import DataTable from "./DataTable.vue";
const emit = defineEmits<{ saved: [] }>();
const props=defineProps<{embedded?:boolean}>();
const session = useSession(),
  admin = computed(() => !!props.embedded && session.canAdmin);
const dialog = ref<HTMLDialogElement>(),
  busy = ref(false),
  message = ref(""),
  failed = ref(false),
  dirty = ref(false);
const tabs = [
  "DB 관리",
  "수집 결과 비교",
  "정련 기준",
  "용어정련",
  "표준사전 생성",
];
const tab = ref(0),
  schema = ref(""),
  progress = ref(0),
  logs = ref<string[]>([]);
const blank = () => ({
  id: "",
  label: "",
  vendor: "Excel",
  host: "",
  port: 5432,
  database: "",
  account: "",
  password: "",
});
const source = ref(blank()),
  sources = ref<ReturnType<typeof blank>[]>([]),
  id = ref(""),
  revision = ref(0),
  rules = ref({ ...defaults });
const columns = ref<string[][]>([]),
  pending = ref<string[][]>([]),
  scope = ref(""),
  full = ref(false),
  preview = ref<string[][]>([]),
  picked = ref(new Set<string>());
const keyword = ref(""),
  condition = ref(""),
  table = ref(""),
  division = ref(session.requestDivision),
  page = ref(0);
const logic = computed(() => engine(rules.value));
const labels = {
  exclude: "제외 테이블 · 한 줄에 하나, * 사용 가능",
  classes: "분류단어 · 쉼표 구분",
  mapping: "컬럼명 또는 구성 요소 = 한글명",
  words: "단어 = 영문명,약어",
  types: "타입 그룹 = DB 자료형 목록",
};
const active = computed(() =>
  columns.value.filter((r) => !logic.value.excluded(r)),
);
const seeds = computed(() =>
  logic.value.generate(active.value.filter((r) => r[8])),
);
const diff = computed(() => {
  const old = new Map(columns.value.map((r) => [key(r), r])),
    next = new Map(pending.value.map((r) => [key(r), r]));
  const keys = new Set([
    ...next.keys(),
    ...(full.value
      ? columns.value
          .filter((r) => !scope.value || r[0] === scope.value)
          .map(key)
      : []),
  ]);
  return [...keys].map((k) => {
    const a = old.get(k),
      b = next.get(k),
      r = (b || a)!;
    const status = !a
      ? "신규"
      : !b
        ? "삭제"
        : JSON.stringify(a.slice(0, b.length)) === JSON.stringify(b)
          ? "변경없음"
          : "변경";
    return { k, a, b, r, status };
  });
});
const matches = (r: string[]) =>
  keyword.value
    .toLowerCase()
    .trim()
    .split(/\s+/)
    .every((w) => r.join(" ").toLowerCase().includes(w));
const changes = computed(() =>
  diff.value.filter(
    (x) => matches(x.r) && (!condition.value || x.status === condition.value),
  ),
);
const tables = computed(() => [
  ...new Set(changes.value.map((x) => x.r.slice(0, 2).join("."))),
]);
const display = computed(() =>
  changes.value.filter(
    (x) => !table.value || table.value === x.r.slice(0, 2).join("."),
  ),
);
const filtered = computed(() =>
  active.value.filter(
    (r) =>
      matches(r) &&
      (!condition.value || logic.value.status(r) === condition.value),
  ),
);
function switchTab(i: number) {
  tab.value = i;
  condition.value = "";
  keyword.value = "";
  table.value = "";
  page.value = 0;
  picked.value.clear();
}
async function run(fn: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  failed.value = false;
  message.value = "";
  try {
    await fn();
  } catch (e) {
    failed.value = true;
    message.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function choose(value: string) {
  const s = sources.value.find((x) => x.id === value);
  const result = value
    ? await session.call("meta/" + value)
    : { revision: 0, workspace: {} };
  source.value = { ...blank(), ...s, password: "" };
  id.value = value;
  revision.value = result.revision;
  rules.value = { ...defaults, ...result.workspace.rules };
  columns.value = result.workspace.rows || [];
  preview.value = [];
  pending.value = [];
  full.value = false;
  dirty.value = false;
  logs.value = [];
  progress.value = 0;
  switchTab(0);
}
function leave() {
  return !dirty.value || confirm("저장하지 않은 작업을 닫을까요?");
}
defineExpose({canLeave:()=>!busy.value&&leave()})
onMounted(()=>{if(props.embedded)open()})
function open() {
  if(!props.embedded)dialog.value?.showModal();
  run(async () => {
    sources.value = await session.call("meta");
    await choose(sources.value[0]?.id || "");
    division.value = session.requestDivision;
  });
}
async function register(action: string) {
  if (action !== "test" && !leave()) return;
  const result = await session.call("meta/source/" + action, {
    ...source.value,
    id: source.value.id || null,
  });
  source.value.password = "";
  if (action === "test") {
    message.value = "접속 성공 · " + result;
    return;
  }
  sources.value = await session.call("meta");
  await choose(result);
  message.value = "DB 정보를 저장했습니다.";
}
async function remove() {
  if (!confirm(source.value.label + "의 등록 정보와 정련 결과를 삭제할까요?"))
    return;
  await session.call("meta/" + id.value + "/delete", {
    revision: revision.value,
  });
  sources.value = await session.call("meta");
  await choose("");
}
async function save(rows = columns.value) {
  revision.value = await session.call("meta/" + id.value, {
    revision: revision.value,
    workspace: { rules: rules.value, rows },
  });
  columns.value = rows;
  dirty.value = false;
  message.value = "저장했습니다. " + rows.length + "건";
}
function stage(rows: string[][], replace: boolean) {
  if (!rows.length) throw Error("반영 가능한 데이터가 없습니다.");
  pending.value = rows;
  full.value = replace;
  switchTab(1);
}
async function collect() {
  progress.value = 0;
  logs.value = [];
  const job = await session.call(
    "meta/" + id.value + "/collect?schema=" + encodeURIComponent(schema.value),
    {},
  );
  for (let i = 0; i < 600; i++) {
    const data = await session.call("meta/jobs/" + job);
    progress.value = data.progress;
    if (logs.value.at(-1) !== data.message) logs.value.push(data.message);
    if (data.progress < 0) throw Error(data.message);
    if (data.progress === 100) {
      scope.value = schema.value;
      stage(data.rows, true);
      return;
    }
    await new Promise((resolve) => setTimeout(resolve, 1000));
  }
  throw Error("수집 대기 시간이 초과됐습니다.");
}
async function download(rows: string[][]) {
  const data = await session.call("export/table", {
    headers,
    rows: rows.map((r) => headers.map((_, i) => r[i] || "")),
  });
  const a = document.createElement("a");
  a.download = "메타데이터.xlsx";
  a.href = URL.createObjectURL(data);
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 5000);
}
async function upload(event: Event) {
  const input = event.target as HTMLInputElement,
    file = input.files?.[0];
  if (!file) return;
  input.value = "";
  preview.value = [];
  const body = new FormData();
  body.append("file", file);
  const res = await fetch("/api/v1/meta/preview", {
    method: "POST",
    body,
    headers: { Authorization: "Bearer " + session.token },
  });
  const result = await res.json();
  if (!res.ok) throw Error(result.message);
  const [head, ...rows]: string[][] = result.data;
  if (!head || headers.some((h, i) => i < 8 && head[i] !== h))
    throw Error("메타데이터 양식의 헤더를 확인하세요.");
  const seen = new Set<string>();
  preview.value = rows.map((r) => {
    const duplicate = seen.has(key(r));
    seen.add(key(r));
    const wrong = (i: number) =>
      !/^\d+$/.test(r[i] || "0") ||
      !/^\d+$/.test(r[i + 1] || "0") ||
      +r[i + 1] > +r[i];
    return [
      ...r,
      duplicate ||
      !r[1] ||
      !r[3] ||
      !r[5] ||
      wrong(6) ||
      (r[8] && (!r[9] || wrong(10)))
        ? "오류"
        : !r[4]
          ? "경고"
          : "정상",
    ];
  });
  message.value =
    "오류는 필수값·중복·길이 형식을, 경고는 컬럼 코멘트를 확인하세요.";
}
async function applyChanges() {
  const next = new Map(columns.value.map((r) => [key(r), r]));
  const selected = diff.value.filter(
    (x) => picked.value.has(x.k) && x.status !== "변경없음",
  );
  if (!selected.length) throw Error("변경할 행을 선택하세요.");
  if (
    !confirm(
      selected.length +
        "건 반영 · 삭제 " +
        selected.filter((x) => !x.b).length +
        "건을 포함합니다. 계속할까요?",
    )
  )
    return;
  for (const x of selected)
    if (x.b)
      next.set(
        x.k,
        headers.map((_, i) => x.b?.[i] || ""),
      );
    else next.delete(x.k);
  await save([...next.values()]);
  picked.value.clear();
  preview.value = [];
}
function refine() {
  if (!confirm("제외 기준을 적용한 전체 대상의 수동 편집값을 다시 계산할까요?"))
    return;
  const results = new Map(
    logic.value.refine(active.value).map((r) => [key(r), r]),
  );
  columns.value = columns.value.map((r) => results.get(key(r)) || r);
  dirty.value = true;
  message.value = "정련 결과를 확인하고 결과 저장을 눌러 주세요.";
}
async function generate() {
  if (!confirm("선택한 표준구분에 중복을 제외한 신청서를 임시저장할까요?"))
    return;

  const byTerm = new Map<string, string[][]>();
  for (const r of active.value) {
    if (!r[8]) continue;
    if (!byTerm.has(r[8])) byTerm.set(r[8], []);
    byTerm.get(r[8])!.push(r);
  }
  const registered = sources.value.find((s) => s.id === id.value)!;
  const rows = seeds.value.rows.map((seed) => {
    const row = { classifier: false, ...seed };
    if (seed.kind === "TERM")
      row.detail = {
        usages:
          byTerm.get(seed.name)?.map((r) => ({
            system: registered.label,
            db: registered.database || registered.label,
            table_name: [r[0], r[1]].filter(Boolean).join("."),
            column_name: r[3],
            dataType: r[5] + "(" + r[6] + ")",
            model: "",
            entity: "",
            attribute: "",
            subject: "",
            physicalModel: "",
          })) || [],
      };
    return row;
  });
  const result = await session.call("meta/generate", {
    div: division.value,
    rows,
  });
  message.value =
    "임시저장 " +
    result.created.length +
    "건 · 중복 제외 " +
    result.skipped.length +
    "건";
  emit("saved");
}
</script>
<template>
  <button v-if="!embedded" @click="open"><Database />기존 정련 작업</button>
  <Teleport to="body" :disabled="embedded"
    ><component :is="embedded?'div':'dialog'"
      class="metaDialog"
      ref="dialog"
      @cancel.prevent="!busy && leave() && dialog?.close()"
    >
      <div class="bar">
        <h2 v-if="!embedded">메타데이터 관리</h2>
        <select
          :value="id"
          :disabled="busy"
          @change="
            (e) => {
              const el = e.target as HTMLSelectElement;
              const v = el.value;
              el.value = id;
              if (leave()) run(() => choose(v));
            }
          "
        >
          <option value="">DB 선택</option>
          <option v-for="s in sources" :value="s.id">
            {{ s.label }} · {{ s.vendor }}
          </option>
        </select>
        <span>{{ columns.length }}개 컬럼 {{ dirty ? "· 미저장" : "" }}</span
        ><button
          class="end"
          :disabled="busy"
          v-if="!embedded" @click="leave() && dialog?.close()"
        >
          닫기
        </button>
      </div>
      <p role="status" :class="{ reason: failed }">
        {{ busy ? "처리 중…" : message }}
      </p>
      <fieldset :disabled="busy">
        <div class="tabs">
          <button
            v-for="(t, i) in tabs"
            :class="{ on: tab === i }"
            :disabled="!id && i > 0"
            @click="switchTab(i)"
          >
            {{ t }}
          </button>
        </div>
        <template v-if="tab === 0">
          <template v-if="admin">
            <div class="actions">
              <button @click="leave() && choose('')">신규 DB</button>
              <label>등록명<input v-model="source.label" /></label
              ><select v-model="source.vendor">
                <option
                  v-for="v in [
                    'Excel',
                    'PostgreSQL',
                    'Oracle',
                    'MSSQL',
                    'MySQL',
                    'MariaDB',
                  ]"
                >
                  {{ v }}
                </option>
              </select>
              <template v-if="source.vendor !== 'Excel'">
                <input placeholder="호스트" v-model="source.host" /><input
                  type="number"
                  v-model.number="source.port"
                  placeholder="포트"
                /><input
                  v-model="source.database"
                  placeholder="DB / 서비스명"
                /><input
                  v-model="source.account"
                  placeholder="사용자 ID"
                /><input
                  type="password"
                  autocomplete="new-password"
                  v-model="source.password"
                  placeholder="DB 비밀번호"
                /><button @click="run(() => register('test'))">
                  접속 테스트
                </button></template
              >
              <button class="primary" @click="run(() => register('save'))">
                DB 저장</button
              ><button v-if="id" @click="run(remove)">등록 삭제</button>
            </div>
            <div
              class="actions"
              v-if="id && sources.find((s) => s.id === id)?.vendor !== 'Excel'"
            >
              <input
                v-model.trim="schema"
                placeholder="스키마 · 기본 전체"
              /><button @click="run(collect)">수집 실행</button
              ><progress :value="progress" max="100" />{{ progress }}%
              {{ logs.at(-1) }}
            </div>
            <details v-if="logs.length">
              <summary>수집 로그</summary>
              <p v-for="l in logs">{{ l }}</p>
            </details>
          </template>
          <div class="actions" v-if="id">
            <button @click="run(() => download([]))">양식 다운로드</button
            ><input
              type="file"
              accept=".xls,.xlsx"
              @change="(e) => run(() => upload(e))"
            />최대 10MB · 1만 행
          </div>
          <p v-else>
            {{
              admin
                ? "신규 DB 정보를 입력한 후 저장하세요."
                : "관리자가 등록한 DB를 선택하세요."
            }}
          </p>
          <template v-if="preview.length">
            <div class="actions">
              <b v-for="k in ['정상', '경고', '오류']"
                >{{ k }} {{ preview.filter((r) => r[12] === k).length }}건</b
              >
              <button
                @click="
                  run(async () =>
                    stage(
                      preview
                        .filter((r) => r[12] !== '오류')
                        .map((r) => r.slice(0, r[8] ? 12 : 8)),
                      false,
                    ),
                  )
                "
              >
                정상·경고 비교
              </button>
            </div>
            <DataTable
              title="미리보기 · 최대 5행"
              :columns="[...headers, '상태']"
              :rows="preview.slice(0, 5)"
            />
          </template>
          <DataTable
            title="등록 DB"
            :columns="['등록명', '유형', '호스트', '포트', 'DB']"
            :rows="
              sources.map((s) => [
                s.label,
                s.vendor,
                s.host,
                s.port,
                s.database,
              ])
            "
            selectable
            @pick="(i) => leave() && run(() => choose(sources[i].id))"
          />
        </template>
        <div v-if="tab === 1 || tab === 3" class="actions">
          <input
            v-model="keyword"
            @input="
              page = 0;
              table = '';
            "
            placeholder="공백으로 조건 결합"
          /><select
            v-model="condition"
            @change="
              page = 0;
              table = '';
            "
          >
            <option value="">전체 상태</option>
            <option
              v-for="v in tab === 1
                ? ['신규', '변경', '삭제', '변경없음']
                : ['정상', '표준위배', '미정련']"
            >
              {{ v }}
            </option>
          </select>
          <button
            @click="
              (tab === 1 ? display.map((x) => x.r) : filtered).forEach((r) =>
                picked.add(key(r)),
              )
            "
          >
            검색 결과 선택
          </button>
          <button @click="picked.clear()">선택 해제</button>{{ picked.size }}건
          선택 <button :disabled="!page" @click="page--">이전</button
          >{{ page + 1 }}쪽<button
            :disabled="
              (page + 1) * 100 >= (tab === 1 ? display : filtered).length
            "
            @click="page++"
          >
            다음
          </button>
        </div>
        <template v-if="tab === 1">
          <div class="actions">
            <span
              >비교 {{ display.length }}건 ·
              {{ full ? "DB 수집" : "Excel 업로드" }}</span
            ><button class="primary" @click="run(applyChanges)">
              선택 반영
            </button>
          </div>
          <div class="split">
            <select v-model="table" size="12" @change="page = 0">
              <option value="">전체 테이블</option>
              <option v-for="t in tables">{{ t }}</option>
            </select>
            <div class="tableScroll">
              <table>
                <thead>
                  <tr>
                    <th>선택</th>
                    <th>구분</th>
                    <th>테이블</th>
                    <th>컬럼</th>
                    <th>기존</th>
                    <th>수집</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="x in display.slice(page * 100, page * 100 + 100)">
                    <td>
                      <input type="checkbox" v-model="picked" :value="x.k" />
                    </td>
                    <td>{{ x.status }}</td>
                    <td>{{ x.r[1] }}</td>
                    <td>{{ x.r[3] }}</td>
                    <td v-for="r in [x.a, x.b]">
                      {{ r?.slice(2).join(" · ") || "–" }}
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
        </template>
        <template v-if="tab === 2"
          ><div class="ruleGrid">
            <label v-for="(title, k) in labels"
              >{{ title }}<textarea v-model="rules[k]" @input="dirty = true" />
            </label>
          </div>
          <div class="actions">
            정련 대상 {{ active.length }}건 · 제외
            {{ columns.length - active.length }}건<button
              class="primary"
              @click="run(() => save())"
            >
              기준 저장
            </button>
          </div></template
        >
        <template v-if="tab === 3">
          <div class="actions">
            {{ filtered.length }}건<button @click="refine">정련 실행</button
            ><button class="primary" @click="run(() => save())">
              결과 저장
            </button>
            <button
              @click="
                run(() =>
                  download(
                    picked.size
                      ? active.filter((r) => picked.has(key(r)))
                      : filtered,
                  ),
                )
              "
            >
              결과 엑셀</button
            >수정 파일은 DB 관리에서 업로드하세요.
          </div>
          <div class="tableScroll">
            <table>
              <thead>
                <tr>
                  <th>선택</th>
                  <th>작업결과</th>
                  <th v-for="h in headers">{{ h }}</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="r in filtered.slice(page * 100, page * 100 + 100)"
                  :class="{ violation: logic.status(r) === '표준위배' }"
                >
                  <td>
                    <input type="checkbox" v-model="picked" :value="key(r)" />
                  </td>
                  <td>{{ logic.status(r) }}</td>
                  <td v-for="(_, i) in headers">
                    <span v-if="i < 8">{{ r[i] }}</span><input
                      v-else
                      v-model.trim="r[i]"
                      @input="dirty = true"
                    />
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </template>
        <template v-if="tab === 4">
          <div class="actions">
            정련완료 {{ active.filter((r) => r[8]).length }}건<select
              v-model="division"
              aria-label="정련 표준구분"
              @change="session.selectDivision(division)"
            >
              <option v-for="(v, k) in session.writableDivisions" :value="k">
                {{ v }}
              </option>
            </select>
            <button
              v-if="!admin"
              :disabled="dirty || !seeds.rows.length"
              class="primary"
              @click="run(generate)"
            >
              신청서 생성</button
            >정련 결과 저장 후 신청자 계정으로 생성하세요.
          </div>
          <p>단어와 도메인 승인 후 용어의 연결 정보를 확인하고 신청하세요.</p>
          <p class="reason" v-if="seeds.issues.length">
            {{ seeds.issues.join(" · ") }}
          </p>
          <DataTable
            title="생성 후보"
            :columns="['구분', '이름', '영문명', '약어', '도메인', '설명']"
            :rows="
              seeds.rows.map((r) => [
                r.kind,
                r.name,
                r.eng,
                r.abbr,
                r.domain,
                r.description,
              ])
            "
          />
        </template>
      </fieldset></component
  ></Teleport>
</template>
<style scoped lang="scss">
div.metaDialog{width:100%;height:auto;max-height:none;padding:0;overflow:visible}
.metaDialog {
  width: min(1320px, 95vw);
  height: min(800px, 90vh);
  max-height: 90vh;
  overflow: auto;
  padding: 20px;
  color: #243651;
}
fieldset {
  border: none;
  margin: 0;
  padding: 0;
  min-width: 0;
}
.actions,
.bar {
  display: flex;
  flex-wrap: wrap;
  gap: 9px;
  align-items: center;
  margin: 14px 0;
}
.actions input:not([type="file"]) {
  width: 145px;
}
select {
  max-width: 230px;
}
.ruleGrid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 14px;
  padding-top: 18px;
}
.ruleGrid textarea {
  display: block;
  width: 100%;
  height: 145px;
  margin-top: 8px;
}
.split {
  display: grid;
  grid-template-columns: 190px minmax(0, 1fr);
  gap: 10px;
}
.split select {
  height: 100%;
  padding: 6px;
}
.split option {
  padding: 6px;
}
.tableScroll {
  max-height: 46vh;
}
.violation {
  background: #fff1ed;
  color: #af3526;
}
td input:not([type="checkbox"]) {
  width: 105px;
}
p {
  overflow-wrap: anywhere;
}
</style>
