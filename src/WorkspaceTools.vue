<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted } from "vue";
import { Bell, LogOut } from "lucide-vue-next";
import FieldManager from "./FieldManager.vue";
const manager=ref<InstanceType<typeof FieldManager>>();
import { useSession } from "./session";
import DeliveryPanel from "./DeliveryPanel.vue";
import WordPolicies from "./WordPolicies.vue";
import References from "./References.vue";
import FlowDesigner from "./FlowDesigner.vue";
import { kinds } from "./catalog";
const session = useSession();
const emit = defineEmits<{ switch: [login: string]; logout: []; database: []; metadata: [] }>();
const settings = ref<HTMLDialogElement>(),
  inbox = ref<HTMLDialogElement>(),
  message = ref(""),
  failed = ref(false);
const env = ref<any>({ people: [], turns: [], routes: [], templates: [] });
const notices = ref<any[]>([]);
const count = computed(() => notices.value.filter((n) => !n.read_at).length);
const tabs = [
  "결재선",
  "담당자 변경",
  "표준구분",
  "코드 원본",
  "계정 등록",
  "발송 관리",
  "단어사전 기준",
  "참조사전",
  "사용자정의속성관리",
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
const people = (role: string) =>
  env.value.people.filter((p: any) => p.role_cd === role);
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
async function refresh() {
  try {
    notices.value = await session.call("notices");
    if (!session.canReview)
      session.canReview = await session.call("approval/available");
  } catch {
    notices.value = [];
  }
}
let timer: number;
onMounted(() => {
  refresh();
  timer = window.setInterval(refresh, 20000);
});
onUnmounted(() => clearInterval(timer));
async function showInbox() {
  await refresh();
  inbox.value?.showModal();
}
async function read() {
  await session.call("notices/read", {});
  await refresh();
}
defineExpose({config});
function leaveManager(){return manager.value?.leave()??true}
function selectTab(t:string){
  if(t!==tab.value&&!leaveManager())return;
  if(t===tabs[0]&&route.value.div!==session.defaultDivision){
    route.value.div=session.defaultDivision;
    changeRoute();
  }
  tab.value=t;
  message.value="";
}
function closeSettings(){
  if(!leaveManager())return false;
  settings.value?.close();
  return true;
}
async function config() {
  if(session.role!=="admin")return;
  tab.value = tabs[0];
  message.value = "";
  const [envData,schemas]=await Promise.all([session.call("settings"),session.call("custom-fields/STANDARD")]);
  env.value = envData;
  session.schemas=schemas;
  route.value.div = session.defaultDivision;
  changeRoute();
  settings.value?.showModal();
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
  <button title="알림" @click="showInbox">
    <Bell />알림 {{ count || "" }}
  </button>
  <select
    v-if="session.local"
    aria-label="개발 계정 전환"
    :value="session.loginId"
    @change="emit('switch', ($event.target as HTMLSelectElement).value)"
  >
    <option
      v-for="(label, login) in { ...roles, alternate: '대체 승인자' }"
      :value="login"
    >
      {{ label }}
    </option>
  </select>
  <span v-else>{{ session.dept }} · {{ session.name }}</span>
  <button title="로그아웃" @click="emit('logout')"><LogOut /></button>
  <dialog ref="inbox" class="toolsDialog">
    <div class="bar">
      <h2>내 알림 · 최근 100건</h2>
      <button class="end" @click="read">모두 읽음</button
      ><button @click="inbox?.close()">닫기</button>
    </div>
    <p v-if="!notices.length">새 알림이 없습니다.</p>
    <div
      class="notice"
      style="white-space: pre-wrap; overflow-wrap: anywhere"
      v-for="n in notices"
      :class="{ unread: !n.read_at }"
    >
      {{ n.message
      }}<small>{{ new Date(n.created_at).toLocaleString("ko-KR") }}</small>
    </div>
  </dialog>
  <dialog
    ref="settings"
    @cancel.prevent="closeSettings"
    class="toolsDialog"
    style="width:min(1250px, 96vw)"
  >
    <div class="bar">
      <h2>관리자</h2>
      <button class="end" @click="closeSettings">닫기</button>
    </div>
    <div class="tabs adminTabs">
      <button
        v-for="t in tabs"
        :class="{ on: tab === t }"
        @click="selectTab(t)"
      >
        {{ t }}
      </button>
      <button @click="closeSettings()&&emit('metadata')">메타데이터</button>
      <button @click="closeSettings()&&emit('database')">데이터베이스</button>
    </div>
    <fieldset :disabled="pending">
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
            ><input type="checkbox" v-model="levels[i]" :value="p.login" />{{
              p.display_nm
            }}
            ({{ p.login }})</label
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
              v-for="p in t.step_nm
                ? env.people.filter((a: any) => a.login !== t.applicant)
                : people(t.final_step ? 'reviewer' : 'inspector')"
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
      <FieldManager v-else-if="tab === tabs[8]" ref="manager" module="STANDARD"
        :targets="{WORD:'단어',TERM:'용어',DOMAIN:'도메인',CODE:'코드'}" :schemas="session.schemas"
        @saved="(k,schema)=>session.schemas[k]=schema"/>
      <WordPolicies v-else-if="tab === tabs[6]" />
      <References v-else-if="tab === tabs[7]" />
      <DeliveryPanel v-else-if="tab === tabs[5]" />
      <template v-else>
        <div class="attrs">
          <input placeholder="로그인 ID" v-model.trim="person.login" /><input
            v-model="person.password"
            type="password"
            autocomplete="new-password"
            placeholder="비밀번호 12자 이상"
          /><input placeholder="성명" v-model="person.name" /><input
            placeholder="부서"
            v-model="person.department"
          />
          <select v-model="person.role">
            <option v-for="(label, k) in roles" :value="k">{{ label }}</option>
          </select>
        </div>
        <button class="primary" @click="save('users', person)">
          계정 등록
        </button>
        <div class="notice" v-for="p in env.people">
          {{ p.login }} · {{ p.display_nm }} · {{ p.dept }} · {{ p.role_cd }}
        </div>
      </template>
      <p :class="{ reason: failed }">{{ message }}</p>
    </fieldset>
  </dialog>
</template>
<style scoped>
.adminTabs{height:auto;flex-wrap:wrap;gap:2px}
.adminTabs button{padding:0 10px}
</style>
