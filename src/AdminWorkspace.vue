<script setup lang="ts">
import { ref, computed, onMounted, nextTick } from "vue";
import {
  ListChecks,
  Settings,
  Network,
  UserRoundCog,
  Tags,
  Server,
  ShieldCheck,
  Send,
  BookOpen,
  Library,
  Columns3,
  Layers,
  Database,
  ChevronRight,
  ArrowLeft,
} from "lucide-vue-next";
import RequestTypes from "./RequestTypes.vue";
const requestTypes=ref<InstanceType<typeof RequestTypes>>();
import CheckSettings from "./CheckSettings.vue";
const checks=ref<InstanceType<typeof CheckSettings>>();
import AccessManager from "./AccessManager.vue";
const access=ref<InstanceType<typeof AccessManager>>();
import Metadata from "./Metadata.vue";
import DatabaseDesk from "./DatabaseDesk.vue";
import FieldManager from "./FieldManager.vue";
const manager = ref<InstanceType<typeof FieldManager>>();
import { useSession } from "./session";
import DeliveryPanel from "./DeliveryPanel.vue";
import WordPolicies from "./WordPolicies.vue";
import References from "./References.vue";
import FlowDesigner from "./FlowDesigner.vue";
import { kinds } from "./catalog";
const session = useSession();
const emit = defineEmits<{ back: [] }>();
const message = ref(""),
  failed = ref(false),
  ready = ref(false);
const panel = ref<HTMLDivElement>();
const database = ref<InstanceType<typeof DatabaseDesk>>();
const metadata = ref<InstanceType<typeof Metadata>>();
const env = ref<any>({ people: [], turns: [], routes: [], templates: [] });
const tabs = [
  "결재선",
  "담당자 변경",
  "표준구분",
  "코드 원본",
  "계정·권한 관리",
  "발송 관리",
  "단어사전 기준",
  "참조사전",
  "사용자정의속성관리",
  "메타데이터",
  "데이터베이스",
  "역할 관리","사용자별 역할","권한 관리","권한 변경 이력","표준 점검 기준","신청유형 관리",
];
const tab = ref(tabs[0]);
const route = ref({
  div: session.defaultDivision,
  kind: "WORD",
  template: "",
  majority: false,
});
const levels = ref<string[][]>([]),
  last = ref("");
const division = ref({ code: "", label: "" }),
  source = ref({ system: "", db: "", table: "" });
const person = ref({
  login: "",
  name: "",
  department: "",
  role: "writer",
  password: "",
});
const people = (role:string,division=route.value.div) =>
 env.value.people.filter((p:any)=>p[role==="reviewer"?"approvals":"reviews"]?.split(",").includes(division));
function restore(r: any) {
  route.value = {
    div: r.div || route.value.div,
    kind: r.kind || route.value.kind,
    majority: r.majority,
    template: r.template || r.name || "",
  };
  const steps = r.stages.split(">");
  last.value = steps.pop();
  levels.value = steps.map((step: string) => step.split(","));
}
function changeRoute() {
  const r = env.value.routes.find(
    (r: any) => r.kind === route.value.kind && r.div === route.value.div,
  );
  restore(r || { stages: session.local ? "reviewer" : "", majority: false });
}

const groups = [
  { label: "표준 관리", items: [2, 6, 15, 7, 8, 3] },
  { label: "신청 및 결재", items: [16, 0, 1, 5] },
  { label: "데이터 관리", items: [9, 10] },
  { label: "사용자 관리", items: [4,11,12,13,14] },
];
const icons = [
  Network,
  UserRoundCog,
  Tags,
  Server,
  ShieldCheck,
  Send,
  BookOpen,
  Library,
  Columns3,
  Layers,
  Database, Network,UserRoundCog,ShieldCheck,BookOpen,ListChecks,Tags,
];
const group = computed(
  () => groups.find((g) => g.items.includes(tabs.indexOf(tab.value)))?.label,
);
function leave() {
  if (pending.value) return false;
  return (
    (requestTypes.value?.leave() ?? true) &&
    (checks.value?.leave() ?? true) &&
    (access.value?.leave() ?? true) &&
    (manager.value?.leave() ?? true) &&
    (metadata.value?.canLeave() ?? true) &&
    (database.value?.canLeave() ?? true)
  );
}
defineExpose({ leave });
function selectTab(t: string) {
  if (t === tab.value || !leave()) return;
  person.value.password = "";
  nextTick(() => panel.value?.scrollTo(0, 0));
  if (t === tabs[0] && route.value.div !== session.defaultDivision) {
    route.value.div = session.defaultDivision;
    changeRoute();
  }
  tab.value = t;
  message.value = "";
}

onMounted(config);
async function config() {
  if (!session.canAdmin) return;
  pending.value = true;
  try {
    const [data, schemas] = await Promise.all([
      session.call("settings"),
      session.call("custom-fields/STANDARD"),
    ]);
    env.value = data;
    session.schemas = schemas;
    changeRoute();
    ready.value = true;
    message.value = "";
  } catch (e) {
    message.value = (e as Error).message;
    await session.refreshAccess().catch(() => {});
  } finally {
    pending.value = false;
  }
}
function setAccess(p: {
  login: string;
  can_admin: boolean;
  display_nm: string;
}) {
  const enabled = !p.can_admin;
  if (
    confirm(
      p.display_nm +
        " (" +
        p.login +
        ") 계정의 관리자 권한을 " +
        (enabled ? "부여" : "회수") +
        "하시겠습니까?",
    )
  )
    save("users/admin", { login: p.login, enabled });
}
const pending = ref(false);
async function save(action: string, data: any) {
  if (pending.value) return;
  pending.value = true;
  try {
    await session.call("settings/" + action, data);
    if (action === "division") session.divisions[data.code] = data.label;
    if (action === "users") person.value.password = "";
    env.value = await session.call("settings");
    message.value = "저장했습니다.";
    failed.value = false;
  } catch (e) {
    message.value = (e as Error).message;
    failed.value = true;
  } finally {
    pending.value = false;
  }
}
const roles = {
  writer: "신청자",
  inspector: "검토자",
  reviewer: "승인자",
  admin: "관리자",
};
</script>
<template>
  <div class="adminPage">
    <aside aria-label="관리자 하위 메뉴">
      <h1><Settings />관리자</h1>
      <div v-for="g in groups" :key="g.label" class="group">
        <h3>{{ g.label }}</h3>
        <button
          v-for="i in g.items"
          :key="i"
          :disabled="!ready || pending"
          :aria-current="tab === tabs[i] ? 'page' : undefined"
          @click="selectTab(tabs[i])"
        >
          <component :is="icons[i]" />{{ tabs[i]
          }}<ChevronRight v-if="tab === tabs[i]" class="arrow" />
        </button>
      </div>
    </aside>
    <div class="adminBody">
      <div class="adminHead">
        <h2>{{ tab }}</h2>
        <span>{{ group }}</span>
        <button class="end" @click="leave() && emit('back')">
          <ArrowLeft />업무 화면으로
        </button>
      </div>
      <div class="content" ref="panel">
        <div v-if="!ready" role="status">
          {{ pending ? "관리자 설정을 불러오는 중입니다." : message }}
          <button v-if="!pending" @click="config">다시 시도</button>
        </div>
        <RequestTypes v-else-if="tab===tabs[16]" ref="requestTypes" :flows="env.flows" />
        <CheckSettings v-else-if="tab===tabs[15]" ref="checks" />
        <AccessManager v-else-if="tabs.indexOf(tab)>=11" :key="tab" :mode="tabs.indexOf(tab)-11" :people="env.people" ref="access" @saved="config"/>
        <Metadata v-else-if="tab === tabs[9]" embedded ref="metadata" />
        <DatabaseDesk v-else-if="tab === tabs[10]" embedded ref="database" />
        <fieldset v-else class="settings" :disabled="pending">
          <p v-if="message" role="status" :class="{ reason: failed }">
            {{ message }}
          </p>
          <template v-if="tab === tabs[0]">
            <div class="bar">
              <b>기본 결재선</b
              ><FlowDesigner
                :env="env"
                :div="route.div"
                :kind="route.kind"
                @refresh="env = $event"
                @division="
                  route.div = $event;
                  session.selectDivision($event);
                  changeRoute();
                "
              />
            </div>
            <p
              v-if="
                env.flows?.some(
                  (f: any) =>
                    f.div === route.div && f.kind === route.kind && f.published,
                )
              "
              class="reason"
            >
              이 대상에는 게시된 워크플로우가 적용됩니다.
            </p>
            <div class="attrs">
              <label
                >표준구분<select
                  v-model="route.div"
                  @change="
                    session.selectDivision(route.div);
                    changeRoute();
                  "
                >
                  <option v-for="(v, k) in session.divisions" :value="k">
                    {{ v }}
                  </option>
                </select></label
              >
              <label
                >표준대상<select v-model="route.kind" @change="changeRoute">
                  <option
                    v-for="k in ['WORD', 'DOMAIN', 'CODE', 'TERM'] as const"
                    :value="k"
                  >
                    {{ kinds[k] }}
                  </option>
                </select></label
              >
            </div>
            <p>
              새 신청부터 적용됩니다. 금칙어와 이음동의어는 단어 결재선을
              사용합니다.
            </p>
            <div class="chips">
              <button v-for="r in env.templates" @click="restore(r)">
                {{ r.name }} 불러오기
              </button>
            </div>
            <div class="flags" v-for="(step, i) in levels">
              <b>{{ i + 1 }}차 검토</b>
              <label v-for="p in people('inspector')"
                ><input
                  type="checkbox"
                  v-model="levels[i]"
                  :value="p.login"
                />{{ p.display_nm }} ({{ p.login }})</label
              >
              <button @click="levels.splice(i, 1)">단계 삭제</button>
            </div>
            <div class="filters">
              <button @click="levels.push([])">검토 단계 추가</button>
              <select v-model="route.majority">
                <option :value="false">전원 승인</option>
                <option :value="true">과반 승인</option>
              </select>
            </div>
            <div class="attrs">
              <label
                >최종 승인자<select v-model="last">
                  <option v-for="p in people('reviewer')" :value="p.login">
                    {{ p.display_nm }} ({{ p.login }})
                  </option>
                </select></label
              >
              <label
                >템플릿 이름 (선택)<input
                  v-model.trim="route.template"
                  placeholder="같은 이름으로 저장 시 갱신"
              /></label>
            </div>
            <button
              class="primary"
              @click="
                save('route', {
                  ...route,
                  stages: [...levels.map((g) => g.join(',')), last].join('>'),
                })
              "
            >
              결재선 저장
            </button>
          </template>
          <template v-else-if="tab === tabs[1]">
            <p v-if="!env.turns.length">진행 중인 신청이 없습니다.</p>
            <div class="notice" v-for="t in env.turns">
              {{ t.word_nm }} · {{ t.step_no }}단계 {{ t.step_nm }} ·
              {{ t.owner_id }}
              <select v-model="t.to">
                <option
                  v-for="p in people(t.final_step?'reviewer':'inspector',t.std_div_cd).filter((p:any)=>p.login!==t.applicant&&p.login!==t.owner_id)"
                  :value="p.login"
                >
                  {{ p.display_nm }} ({{ p.login }})
                </option>
              </select>
              <button
                :disabled="!t.to"
                @click="
                  save('transfer', {
                    reqId: t.req_id,
                    stepNo: t.step_no,
                    from: t.owner_id,
                    to: t.to,
                  })
                "
              >
                담당자 변경
              </button>
            </div>
          </template>
          <template v-else-if="tab === tabs[2]">
            <div class="chips">
              <button
                v-for="(v, k) in session.divisions"
                @click="division = { code: String(k), label: v }"
              >
                {{ k }} · {{ v }}
              </button>
            </div>
            <div class="filters">
              <input
                placeholder="코드 (영문 대문자)"
                maxlength="8"
                v-model.trim="division.code"
              /><input
                placeholder="표준구분명"
                v-model.trim="division.label"
              /><button @click="save('division', division)">등록·변경</button>
            </div>
          </template>
          <template v-else-if="tab === tabs[3]">
            <p>개별코드 신청에서 검색할 물리 테이블을 등록합니다.</p>
            <div class="attrs">
              <input placeholder="시스템" v-model.trim="source.system" /><input
                placeholder="DB"
                v-model.trim="source.db"
              /><input placeholder="테이블" v-model.trim="source.table" />
            </div>
            <button @click="save('source', source)">원본 등록</button>
          </template>
          <FieldManager
            v-else-if="tab === tabs[8]"
            ref="manager"
            module="STANDARD"
            :targets="{
              WORD: '단어',
              TERM: '용어',
              DOMAIN: '도메인',
              CODE: '코드',
            }"
            :schemas="session.schemas"
            @saved="(k, schema) => (session.schemas[k] = schema)"
          />
          <WordPolicies v-else-if="tab === tabs[6]" />
          <References v-else-if="tab === tabs[7]" />
          <DeliveryPanel v-else-if="tab === tabs[5]" />
          <template v-else>
            <h3>신규 계정</h3>
            <div class="attrs">
              <input
                placeholder="로그인 ID"
                v-model.trim="person.login"
              /><input
                v-model="person.password"
                type="password"
                autocomplete="new-password"
                placeholder="비밀번호 12자 이상"
              /><input placeholder="성명" v-model="person.name" /><input
                placeholder="부서"
                v-model="person.department"
              />
              <select v-model="person.role">
                <option v-for="(label, k) in roles" :value="k">
                  {{ label }}
                </option>
              </select>
            </div>
            <button class="primary" @click="save('users', person)">
              계정 등록
            </button>

            <div class="accountIntro">
              <h3>관리자 권한</h3>
              <p>
                관리자 권한은 모든 업무에 적용됩니다. 복수 역할과 범위는 사용자별 역할에서 설정합니다.
                본인과 기본 관리자의 권한은 변경할 수 없습니다.
              </p>
            </div>
            <table class="accounts">
              <thead>
                <tr>
                  <th>로그인 ID</th>
                  <th>성명</th>
                  <th>부서</th>
                  <th>부여된 역할</th>
                  <th>관리자 권한</th>
                  <th>권한 변경</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="p in env.people" :key="p.login">
                  <td>{{ p.login }}</td>
                  <td>{{ p.display_nm }}</td>
                  <td>{{ p.dept }}</td>
                  <td>{{ env.roles.filter((r:any)=>p.roles?.split(',').includes(r.code)).map((r:any)=>r.name).join(', ') || '조회 전용' }}</td>
                  <td>
                    <b v-if="p.can_admin">보유</b><span v-else>없음</span>
                  </td>
                  <td>
                    <span v-if="p.role_cd === 'admin'">기본 관리자</span>
                    <span v-else-if="p.login === session.loginId">본인</span>
                    <button v-else @click="setAccess(p)">
                      {{ p.can_admin ? "권한 회수" : "권한 부여" }}
                    </button>
                  </td>
                </tr>
              </tbody>
            </table>
          </template>
        </fieldset>
      </div>
    </div>
  </div>
</template>
<style scoped>
.adminPage {
  display: grid;
  grid-template-columns: 222px minmax(0, 1fr);
  gap: 16px;
  padding: 18px 24px;
  flex: 1;
  min-height: 0;
  grid-template-rows: minmax(0, 1fr);
}
.adminPage aside,
.adminBody {
  background: white;
  border: 1px solid #dce2eb;
  border-radius: 9px;
  min-height: 0;
}
.adminPage aside {
  padding: 0 12px 14px;
  overflow: auto;
}
h1,
.adminHead {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 62px;
  border-bottom: 1px solid #e3e9f1;
  margin: 0;
  color: #213859;
}
h1 {
  padding: 0 10px;
  font-size: 18px;
}
h1 svg {
  color: #3367ca;
}
.group {
  margin-top: 17px;
}
.group h3 {
  margin: 0 10px 6px;
  color: #6e7d93;
  font-size: 12px;
}
.group button {
  width: 100%;
  height: 37px;
  justify-content: flex-start;
  gap: 10px;
  border: 0;
  font-weight: 500;
  color: #37475d;
}
.group svg {
  color: #7e8fa7;
}
.group [aria-current],
.group button:hover {
  background: #eaf1ff;
  color: #2555b2;
  font-weight: bold;
}
.group [aria-current] svg {
  color: #376cdb;
}
.arrow {
  margin-left: auto;
}
.adminBody {
  display: grid;
  grid-template-rows: 62px minmax(0, 1fr);
  min-width: 0;
}
.adminHead {
  padding: 0 22px;
}
.adminHead h2 {
  font-size: 18px;
}
.adminHead span {
  color: #7988a1;
  font-size: 12px;
  border-left: 1px solid #d9e3f0;
  padding-left: 10px;
}
.content {
  padding: 8px 22px 22px;
  overflow: auto;
  min-width: 0;
}
.settings {
  border: 0;
  margin: 0;
  padding: 0;
  min-width: 0;
}
.settings > .filters {
  flex-wrap: wrap;
  height: auto;
  gap: 8px;
  padding: 10px;
}
.accountIntro {
  margin-top: 24px;
  border-top: 1px solid #e2e8f1;
}
.accountIntro p {
  font-size: 13px;
  color: #54677c;
}
.accounts {
  border-collapse: collapse;
  width: 100%;
  font-size: 13px;
  text-align: left;
}
.accounts th,
.accounts td {
  padding: 10px 12px;
  border-bottom: 1px solid #e1e8f2;
}
.accounts th {
  background: #f1f5fb;
  color: #53647b;
}
.accounts td {
  overflow-wrap: anywhere;
}
.accounts b {
  color: #225bc4;
}
.accounts button {
  height: 29px;
}
@media (max-height: 910px) {
  .adminPage {
    padding: 12px 18px;
  }
  .group {
    margin-top: 11px;
  }
  .group button {
    height: 33px;
  }
}
@media (max-width: 1280px) {
  .adminPage {
    grid-template-columns: 196px minmax(0, 1fr);
    gap: 12px;
    padding-inline: 12px;
  }
  .content {
    padding-inline: 14px;
  }
}
</style>
