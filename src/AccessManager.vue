<script setup lang="ts">
import AdminSave from "./AdminSave.vue";
import { ref, computed, onMounted } from "vue";
import { Plus, Copy, Save, Trash2, Search, ShieldCheck } from "lucide-vue-next";
import { useSession } from "./session";
type Person = { login: string; display_nm: string; dept: string };
type Rule = { code: string; scope: string; target: string };
type Role = { code: string; name: string; builtin: boolean };
type Permission = {
  code: string;
  name: string;
  area: string;
  available: boolean;
};
type Settings = {
  revision: number;
  roles: Role[];
  permissions: Permission[];
  targets: { scope: string; target: string; label: string }[];
  grants: (Rule & { role_id: string })[];
  assignments: (Rule & { login: string })[];
  history: {
    id: number;
    actor: string;
    subject: string;
    changed_at: string;
    before: string;
    after: string;
  }[];
  conflicts: {
    owner_id: string;
    word_nm: string;
    step_no: number;
    std_div_cd: string;
  }[];
};
const props = defineProps<{ mode: number; people: Person[] }>();
const emit = defineEmits<{ saved: [] }>();
const session = useSession(),
  data = ref<Settings>(),
  busy = ref(false),
  error = ref(""),
  msg = ref(""),
  q = ref(""),
  id = ref(""),
  name = ref(""),
  rules = ref<Rule[]>([]),
  original = ref("");
const users = props.mode === 1,
  lookup = props.mode === 2;
const labels: Record<string, string> = {
  ALL: "전체",
  DIV: "표준사전",
  SYSTEM: "시스템",
  DB: "데이터베이스",
  ENV: "운영유형",
};
const choices = computed(() =>
  users
    ? props.people.map((p) => ({
        code: p.login,
        name: p.display_nm,
        desc: p.login + " · " + p.dept,
      }))
    : lookup
      ? data.value?.permissions.map((p) => ({
          code: p.code,
          name: p.name,
          desc: p.available ? p.code : "준비 중",
        })) || []
      : data.value?.roles.map((r) => ({
          code: r.code,
          name: r.name,
          desc: (r.builtin ? "기본 · " : "") + members(r.code).length + "명",
        })) || [],
);
const filtered = computed(() =>
  choices.value.filter((c) =>
    (c.name + " " + c.desc)
      .toLowerCase()
      .includes(q.value.trim().toLowerCase()),
  ),
);
const role = (code: string) => data.value?.roles.find((r) => r.code === code);
const permission = (code: string) =>
  data.value?.permissions.find((p) => p.code === code);
const locked = computed(() =>
  users ? id.value === session.loginId : !!role(id.value)?.builtin,
);
function members(code: string) {
  return [
    ...new Set(
      data.value?.assignments
        .filter((a) => a.code === code)
        .map((a) => a.login) || [],
    ),
  ];
}
const effective = computed(() => {
  if (!data.value) return [];
  const assignments = users ? rules.value : data.value.assignments;
  return assignments.flatMap((a) =>
    data
      .value!.grants.filter(
        (g) =>
          g.role_id === a.code &&
          (!lookup || g.code === id.value || g.code === "ADMIN"),
      )
      .filter((g) => {
        if (a.scope === "ALL" || g.code === "ADMIN") return true;
        if ((a.scope === "DIV") !== (permission(g.code)?.area === "STANDARD"))
          return false;
        return a.scope !== g.scope || a.target === g.target;
      })
      .map((g) => ({
        person: "login" in a ? String(a.login) : id.value,
        role: role(a.code)?.name,
        permission: permission(g.code)?.name,
        scope: scopeLabel(g) + (a.scope === "ALL" ? "" : " ∩ " + scopeLabel(a)),
      })),
  );
});
function scopeLabel(r: Rule) {
  if (r.scope === "ALL") return "전체";
  return (
    labels[r.scope] +
    " · " +
    (data.value?.targets.find(
      (t) => t.scope === r.scope && t.target === r.target,
    )?.label || r.target)
  );
}
function scopes(r: Rule) {
  if (users && r.code === "admin") return ["ALL"];
  const areas = users
    ? data.value?.grants
        .filter((g) => g.role_id === r.code)
        .map((g) => permission(g.code)?.area) || []
    : [permission(r.code)?.area];
  return [
    "ALL",
    ...(areas.includes("STANDARD") ? ["DIV"] : []),
    ...(areas.some((a) => a === "DATABASE" || a === "MODEL")
      ? ["SYSTEM", "DB", "ENV"]
      : []),
  ];
}
function reset(r: Rule) {
  r.scope = "ALL";
  r.target = "*";
}
function scopeChanged(r: Rule) {
  r.target =
    r.scope === "ALL"
      ? "*"
      : data.value!.targets.find((t) => t.scope === r.scope)?.target || "";
}
const snapshot = () => JSON.stringify([id.value, name.value, rules.value]);
const dirty = computed(() => !!original.value && snapshot() !== original.value);
function leave() {
  return (
    !busy.value &&
    (!dirty.value || confirm("저장하지 않은 권한 설정을 버릴까요?"))
  );
}
defineExpose({ leave });
function choose(code: string, force = false) {
  if (!force && !leave()) return;
  id.value = code;
  error.value = msg.value = "";
  name.value = choices.value.find((x) => x.code === code)?.name || "";
  rules.value = (
    users
      ? data.value!.assignments.filter((a) => a.login === code)
      : data.value!.grants.filter((g) => g.role_id === code)
  ).map(({ code, scope, target }) => ({ code, scope, target }));
  original.value = snapshot();
}
function create(copy: boolean) {
  if (!leave()) return;
  const old = rules.value,
    source = name.value;
  choose("", true);
  if (copy) {
    name.value = source + " 복사";
    rules.value = old.filter((r) => r.code !== "ADMIN");
  }
}
function add() {
  const options = users
    ? data.value!.roles
    : data.value!.permissions.filter((p) => p.code !== "ADMIN");
  const c =
    options.find(
      (o) => !rules.value.some((r) => r.code === o.code) && o.code !== "admin",
    ) || options[0];
  rules.value.push({ code: c.code, scope: "ALL", target: "*" });
}
const path = "settings/access";
async function load() {
  busy.value = true;
  try {
    data.value = await session.call(path);
    choose(id.value || choices.value[0]?.code || "", true);
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
onMounted(load);
async function save() {
  if (busy.value || !data.value) return;
  busy.value = true;
  msg.value = error.value = "";
  const edit = {
    type: users ? "USER" : "ROLE",
    id: id.value,
    name: name.value,
    rules: rules.value,
    revision: data.value.revision,
  };
  try {
    const preview = await session.call(path, { ...edit, preview: true });
    const warn = preview.conflicts.length
      ? "\n변경 후 권한이 없는 대기 담당자가 " +
        preview.conflicts.length +
        "건 있습니다. 담당자 변경을 확인하세요."
      : "";
    if (
      !confirm(
        name.value +
          " · 적용 사용자 " +
          preview.affected +
          "명\n" +
          (rules.value
            .map(
              (r) =>
                (users ? role(r.code) : permission(r.code))?.name +
                " / " +
                scopeLabel(r),
            )
            .join("\n") || "부여된 권한 없음") +
          warn +
          "\n저장할까요?",
      )
    )
      return;
    const result = await session.call(path, edit);
    id.value = result.id;
    await load();
    msg.value = "저장했습니다.";
    emit("saved");
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
function describe(value: string) {
  const rows = JSON.parse(value);
  if (!Array.isArray(rows)) return rows.admin ? "관리자 부여" : "관리자 해제";
  return (
    rows
      .map(
        (r: any) =>
          (r.permission
            ? permission(r.permission)?.name
            : role(r.role_id)?.name || r.name) +
          " / " +
          scopeLabel(r),
      )
      .join(", ") || "없음"
  );
}
</script>
<template>
  <div class="access">
    <p v-if="error" role="alert">
      {{ error }} <button @click="leave() && load()">다시 조회</button>
    </p>
    <p v-if="msg" role="status">{{ msg }}</p>
    <template v-if="data">
      <details class="warning" v-if="data.conflicts.length">
        <summary>
          결재 권한이 없는 대기 담당자 {{ data.conflicts.length }}건 · 담당자
          변경에서 재배정하세요.
        </summary>
        <div v-for="c in data.conflicts">
          {{ c.std_div_cd }} · {{ c.word_nm }} · {{ c.step_no }}단계 ·
          {{ c.owner_id }}
        </div>
      </details>
      <template v-if="mode === 3">
        <h3>최근 변경 이력 · 최대 200건</h3>
        <table>
          <thead>
            <tr>
              <th>일시</th>
              <th>변경자</th>
              <th>대상</th>
              <th>변경 전</th>
              <th>변경 후</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="h in data.history" :key="h.id">
              <td>
                {{
                  new Date(h.changed_at).toLocaleString("sv-SE", {
                    timeZone: "Asia/Seoul",
                  })
                }}
              </td>
              <td>{{ h.actor }}</td>
              <td>{{ h.subject }}</td>
              <td>{{ describe(h.before) }}</td>
              <td>{{ describe(h.after) }}</td>
            </tr>
          </tbody>
        </table>
        <p v-if="!data.history.length">아직 변경 이력이 없습니다.</p>
      </template>
      <div v-else class="matrix">
        <div class="directory">
          <div class="row">
            <Search /><input
              v-model="q"
              placeholder="이름 또는 코드 검색"
              type="search"
            />
          </div>
          <button v-if="mode === 0" class="primary" @click="create(false)">
            <Plus />역할 추가
          </button>
          <button
            v-for="c in filtered"
            :key="c.code"
            :class="{ chosen: c.code === id }"
            @click="choose(c.code)"
          >
            {{ c.name }}<small>{{ c.desc }}</small>
          </button>
        </div>
        <div class="editor">
          <div class="row">
            <ShieldCheck />
            <h3>{{ name || "새 역할" }}</h3>
            <button
              v-if="mode === 0 && id && id !== 'admin'"
              @click="create(true)"
            >
              <Copy />역할 복제
            </button>
            <AdminSave label="설정 저장"
              v-if="!lookup && !locked"
              class="primary"
              :disabled="busy || !dirty"
              @click="save"><Save /></AdminSave>
          </div>
          <p v-if="locked && !lookup">
            {{
              users
                ? "자신의 역할은 다른 관리자가 변경할 수 있습니다."
                : "기본 역할은 보호됩니다. 새 역할을 만들거나 복제해 사용하세요."
            }}
          </p>
          <fieldset v-if="!lookup" :disabled="busy || locked">
            <label v-if="!users"
              >역할명
              <input aria-label="역할명" v-model.trim="name" maxlength="80"
            /></label>
            <p>
              {{
                users
                  ? "전체를 선택해도 역할에 설정된 범위 내에서만 적용됩니다."
                  : "같은 권한을 여러 줄로 추가해 서로 다른 범위를 허용할 수 있습니다."
              }}
            </p>
            <table>
              <thead>
                <tr>
                  <th>{{ users ? "역할" : "업무 권한" }}</th>
                  <th>적용 범위</th>
                  <th>대상</th>
                  <th>삭제</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="(r, i) in rules" :key="i">
                  <td>
                    <select
                      :aria-label="users ? '배정 역할' : '업무 권한'"
                      v-model="r.code"
                      @change="reset(r)"
                    >
                      <template v-if="users"
                        ><option v-for="a in data.roles" :value="a.code">
                          {{ a.name }}
                        </option></template
                      >
                      <template v-else
                        ><option
                          v-for="p in data.permissions.filter(
                            (p) => p.code !== 'ADMIN' || locked,
                          )"
                          :value="p.code"
                        >
                          {{ p.name }}{{ p.available ? "" : " (준비 중)" }}
                        </option></template
                      >
                    </select>
                  </td>
                  <td>
                    <select
                      aria-label="적용 범위"
                      v-model="r.scope"
                      @change="scopeChanged(r)"
                    >
                      <option v-for="s in scopes(r)" :value="s">
                        {{ labels[s] }}
                      </option>
                    </select>
                  </td>
                  <td>
                    <select
                      v-if="r.scope !== 'ALL'"
                      v-model="r.target"
                      aria-label="적용 대상"
                    >
                      <option
                        v-for="t in data.targets.filter(
                          (t) => t.scope === r.scope,
                        )"
                        :value="t.target"
                      >
                        {{ t.label }}
                      </option></select
                    ><span v-else>전체</span>
                  </td>
                  <td>
                    <button aria-label="행 삭제" @click="rules.splice(i, 1)">
                      <Trash2 />
                    </button>
                  </td>
                </tr>
              </tbody>
            </table>
            <button v-if="!locked" class="add" @click="add">
              <Plus />{{ users ? "역할 배정" : "권한 추가" }}
            </button>
          </fieldset>
          <template v-if="mode === 0 && id"
            ><h3>배정 사용자 {{ members(id).length }}명</h3>
            {{
              members(id).join(", ") || "배정된 사용자가 없습니다."
            }}</template
          >
          <template v-if="users || lookup">
            <h3>
              {{
                users
                  ? "역할별 권한과 적용 범위"
                  : "권한 보유 사용자와 부여 경로"
              }}
            </h3>
            <p v-if="lookup">
              {{
                permission(id)?.available
                  ? "역할 관리에서 권한을 추가하거나 해제할 수 있습니다."
                  : "준비 중인 업무로, 역할에 설정해도 실행 권한은 활성화되지 않습니다."
              }}
            </p>
            <table>
              <thead>
                <tr>
                  <th>사용자</th>
                  <th>역할</th>
                  <th>권한</th>
                  <th>적용 범위</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="e in effective">
                  <td>{{ e.person }}</td>
                  <td>{{ e.role }}</td>
                  <td>
                    {{
                      e.permission === "관리자"
                        ? "관리자 · 모든 권한"
                        : e.permission
                    }}
                  </td>
                  <td>{{ e.scope }}</td>
                </tr>
              </tbody>
            </table>
            <p v-if="!effective.length">해당하는 권한이 없습니다.</p>
          </template>
        </div>
      </div>
    </template>
  </div>
</template>
<style scoped>
.access {
  color: #233956;
  font-size: 14px;
}
.matrix {
  display: grid;
  grid-template-columns: 235px minmax(0, 1fr);
  gap: 24px;
  padding-top: 14px;
}
.directory {
  padding-right: 15px;
  border-right: 1px solid #dce5f1;
  max-height: 70vh;
  overflow: auto;
}
.directory button {
  width: 100%;
  align-items: flex-start;
  flex-direction: column;
  margin: 5px 0;
  height: auto;
  padding: 11px;
  white-space: normal;
  overflow-wrap: anywhere;
  border-color: transparent;
}
.directory .primary {
  align-items: center;
  flex-direction: row;
}
.directory small {
  font-size: 12px;
  margin: 0;
  color: #647793;
}
.directory .chosen {
  color: #245acd;
  background: #edf4ff;
  border-color: #d1e1ff;
}
.row {
  display: flex;
  align-items: center;
  gap: 9px;
  min-height: 46px;
}
.row h3 {
  margin: 0 auto 0 0;
}
.row input {
  min-width: 0;
  width: 100%;
}
fieldset {
  min-width: 0;
  padding: 14px 0;
  border: 0;
}
table {
  width: 100%;
  border-collapse: collapse;
  text-align: left;
}
td,
th {
  padding: 10px 8px;
  border-bottom: 1px solid #e0e7ef;
  overflow-wrap: anywhere;
}
th {
  background: #f1f5fc;
  color: #4b607c;
}
select {
  width: 100%;
  max-width: 230px;
  min-width: 88px;
}
.add {
  margin-top: 10px;
  color: #275ac1;
}
p {
  color: #63748b;
  line-height: 1.6;
}
[role="alert"],
.warning {
  color: #ab421b;
  background: #fff6ed;
  padding: 12px;
}
[role="status"] {
  color: #08715b;
}
</style>
