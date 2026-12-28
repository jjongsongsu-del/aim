<script setup lang="ts">
import { computed, watch, ref, onActivated, onDeactivated, onUnmounted } from "vue";
import {
  ClipboardList,
  Bell,
  FilePenLine,
  Undo2,
  ListChecks,
  RefreshCw,
  ChevronRight,
  BookOpen,
  Database,
  Network,
  ShieldCheck,
  Server,
  ArrowUpRight,
} from "lucide-vue-next";
import Community from "./Community.vue";
import { useSession } from "./session";
import type { Kind } from "./catalog";
const emit = defineEmits<{
  standard: [kind: Kind];
  requests: [status: string];
  pending: [];
  batch: [];
  inbox: [];
  schemas: [system?: string];
  sync: [];
}>();
const session = useSession();
const categories = [
  ["WORD", "단어", "#396ae8"],
  ["TERM", "용어", "#13ad9e"],
  ["DOMAIN", "도메인", "#9067df"],
  ["CODE", "코드", "#f1a442"],
] as const;
const measures = [
  ["databases", "DB"],
  ["schemas", "스키마"],
  ["tables", "테이블"],
  ["columns", "컬럼"],
  ["others", "기타 오브젝트"],
] as const;
type System = { id: string; name: string } & Record<
  (typeof measures)[number][0],
  number
>;
type Overview = {
  standards: { kind: string; total: number }[];
  systems: System[];
  tasks: { drafts: number; rejected: number; pending: number; unread: number };
  sync: { label: string; event_at: string; total: number }[];
  updated: string;
};
const data = ref<Overview>(),
  error = ref(""),
  busy = ref(false),
  community = ref<InstanceType<typeof Community>>();
const number = (n: number) => n.toLocaleString("ko-KR");
const date = (v: string) =>
  new Date(v).toLocaleString("sv-SE", { timeZone: "Asia/Seoul" }).slice(0, 16);
let seq = 0;
async function load() {
  const id = ++seq;
  busy.value = true;
  try {
    const result = await session.call(
      "dashboard?stdDivCd=" + encodeURIComponent(session.standard),
    );
    if (id === seq) {
      data.value = result;
      error.value = "";
    }
  } catch (e) {
    if (id === seq) error.value = (e as Error).message;
  } finally {
    if (id === seq) busy.value = false;
  }
}
function refresh() {
  load();
  community.value?.refresh();
}
defineExpose({ refresh });
watch(
  () => session.standard,
  () => {
    data.value = undefined;
    load();
  },
  { immediate: true },
);
let active=true;
onActivated(()=>{active=true;});
onDeactivated(()=>{active=false;});
const timer = window.setInterval(() => {
  if (active && !document.hidden && !busy.value) refresh();
}, 60000);
onUnmounted(() => clearInterval(timer));
const tasks = computed(() => [
  ...(session.canReview
    ? [
        {
          icon: ListChecks,
          label: "결재 대기",
          count: data.value?.tasks.pending,
          go: () => emit("pending"),
        },
      ]
    : []),
  ...(session.canRequest
    ? [
        {
          icon: FilePenLine,
          label: "임시저장 신청서",
          count: data.value?.tasks.drafts,
          go: () => emit("requests", "draft"),
        },
        {
          icon: Undo2,
          label: "반려 후 미재신청",
          count: data.value?.tasks.rejected,
          go: () => emit("requests", "unretried"),
        },
      ]
    : []),
  {
    icon: Bell,
    label: "읽지 않은 알림",
    count: data.value?.tasks.unread,
    go: () => emit("inbox"),
  },
]);
const total = computed(
  () => data.value?.standards.reduce((n, s) => n + s.total, 0) || 0,
);
const segments = computed(() => {
  let offset = 0;
  return categories.map(([kind, name, color]) => {
    const n = data.value?.standards.find((d) => d.kind === kind)?.total || 0;
    const pct = total.value ? (100 * n) / total.value : 0;
    const start = offset;
    offset += pct;
    return { kind, name, n, pct, start, color };
  });
});
const systems = computed(() => data.value?.systems || []);
const totals = computed(() =>
  measures.map(([key, label]) => ({
    key,
    label,
    count: systems.value.reduce((n, s) => n + s[key], 0),
  })),
);
const latest = computed(() => data.value?.sync[0]);
</script>
<template>
  <div class="dashboard">
    <div class="topline">
      <h1>대시보드</h1>
      <span v-if="error" role="alert">{{ error }}</span>
      <span v-else-if="data">{{ date(data.updated) }} 기준</span>
      <button title="대시보드 새로고침" :disabled="busy" @click="refresh">
        <RefreshCw />
      </button>
      <label
        >표준 구분
        <select
          :value="session.standard"
          @change="
            session.selectDivision(($event.target as HTMLSelectElement).value)
          "
        >
          <option value="">전체 표준</option>
          <option v-for="(label, key) in session.divisions" :value="key">
            {{ label }}
          </option>
        </select></label
      >
    </div>
    <div class="panels">
      <div class="panel todo">
        <svg
          viewBox="0 0 310 225"
          aria-hidden="true"
          class="mesh"
          fill="none"
          stroke="white"
        >
          <g
            v-for="i in 9"
            :transform="'translate(' + i * 10 + ' ' + i * 4 + ')'"
          >
            <path d="M0 240C30 0 230 230 230 -55" opacity=".15" />
          </g>
          <circle cx="199" cy="86" r="4" fill="white" />
          <circle cx="242" cy="45" r="3" fill="white" />
        </svg>
        <div class="panelHead">
          <h2><ClipboardList /> 나의 할 일</h2>
          <span>{{ session.name }} 님</span>
        </div>
        <div class="taskList" :class="{ dual: tasks.length === 4 }">
          <button v-for="t in tasks" :key="t.label" :aria-label="t.label" @click="t.go">
            <span><component :is="t.icon" />{{ t.label }}</span>
            <strong
              >{{ t.count === undefined ? "–" : number(t.count)
              }}<small>건</small><ChevronRight
            /></strong>
          </button>
        </div>
        <div class="shortcuts">
          <button
            v-if="session.canRequest"
            @click="emit('requests', '')"
          >
            표준 신청 <ArrowUpRight />
          </button>
          <button @click="emit('standard', 'WORD')">
            표준 조회 <ArrowUpRight />
          </button>
          <button v-if="session.canRequest" @click="emit('batch')">표준 일괄작업 <ArrowUpRight /></button>
          <button @click="emit('schemas')">관리스키마 <ArrowUpRight /></button>
        </div>
      </div>
      <Community ref="community" />
      <div class="panel standards">
        <div class="panelHead">
          <h2><BookOpen />표준 현황</h2>
          <span
            >{{ session.divisions[session.standard] || "전체 표준" }} · 승인
            기준</span
          >
        </div>
        <div class="chartBody">
          <div class="ring">
            <svg
              viewBox="0 0 120 120"
              fill="none"
              stroke-width="14"
              aria-hidden="true"
            >
              <circle cx="60" cy="60" r="52" stroke="#edf2fa" />
              <circle
                v-for="s in segments"
                :key="s.kind"
                cx="60"
                cy="60"
                r="52"
                transform="rotate(-90 60 60)"
                pathLength="100"
                :stroke="s.color"
                :stroke-dashoffset="-s.start"
                :stroke-dasharray="s.pct + ' 100'"
                @click="emit('standard', s.kind)"
              >
                <title>{{ s.name }} {{ number(s.n) }}건</title>
              </circle>
            </svg>
            <div>
              전체 표준<strong>{{ data ? number(total) : "–" }}</strong>
            </div>
          </div>
          <div class="legend">
            <button
              v-for="s in segments"
              :key="s.kind"
              :style="{ '--tone': s.color }"
              @click="emit('standard', s.kind)"
            >
              <i /> {{ s.name }} <b>{{ data ? number(s.n) : "–" }}</b><span>{{
                data
                  ? (s.pct > 0 && s.pct < 0.1 ? "<0.1" : s.pct.toFixed(1)) + "%"
                  : "–"
              }}</span
              ><ChevronRight />
            </button>
          </div>
        </div>
      </div>
      <div class="panel managed">
        <div class="panelHead">
          <h2><Database />관리 스키마</h2>
          <button @click="emit('schemas')">
            시스템 {{ number(systems.length) }}개 <ChevronRight />
          </button>
        </div>
        <div class="stats">
          <div v-for="m in totals">
            {{ m.label }}<b>{{ data ? number(m.count) : "–" }}</b>
          </div>
        </div>
        <div class="systems" v-if="systems.length">
          <div class="sysRow captions">
            <span>시스템</span><span v-for="m in totals">{{ m.label }}</span>
          </div>
          <button
            class="sysRow"
            v-for="s in systems"
            :key="s.id"
            @click="emit('schemas', s.id)"
          >
            <span :title="s.name">{{ s.name }}</span><span
              v-for="m in totals"
              :style="{
                '--share': (m.count ? (s[m.key] * 100) / m.count : 0) + '%',
              }"
              >{{ number(s[m.key]) }}</span
            >
          </button>
        </div>
        <div v-else class="blank">
          <Server />{{
            data
              ? "관리스키마에 반영된 데이터베이스가 없습니다."
              : error || "조회 중…"
          }}
        </div>
        <button class="syncLink" @click="emit('sync')">
          <RefreshCw />자동 동기화
          <span>{{
            latest
              ? latest.label +
                " · " +
                number(latest.total) +
                "건 반영 · " +
                date(latest.event_at)
              : "이력 보기"
          }}</span><ChevronRight />
        </button>
      </div>
      <div
        v-for="(label, i) in ['모델 정보', '메타데이터 품질']"
        class="panel future"
        :class="{ quality: i }"
      >
        <h2>
          <component :is="i ? ShieldCheck : Network" />{{ label }}
          <span>준비 중</span>
        </h2>
        <p>
          {{
            i
              ? "품질 진단 결과와 오류 추이를 제공할 예정입니다."
              : "시스템별 모델과 엔터티 현황을 제공할 예정입니다."
          }}
        </p>
        <svg
          viewBox="0 0 165 84"
          fill="none"
          stroke="currentColor"
          stroke-width="2"
          aria-hidden="true"
        >
          <template v-if="!i">
            <path d="M60 42H84V20H105M84 42V65H113" stroke-dasharray="4 3" />
            <g
              v-for="(xy, j) in ['10 24', '105 3', '113 49']"
              :transform="'translate(' + xy + ')'"
            >
              <rect width="46" height="32" rx="4" />
              <path d="M0 9H46M7 17H23M7 24H34" />
              <rect width="46" height="9" fill="currentColor" opacity=".25" />
            </g>
          </template>
          <template v-else>
            <path
              d="M25 68A55 55 0 0 1 135 68"
              stroke-width="10"
              stroke-dasharray="31 5"
            />
            <path d="M80 67L109 33" stroke-width="4" stroke-linecap="round" />
            <circle cx="80" cy="67" r="7" fill="white" />
          </template>
        </svg>
      </div>
    </div>
  </div>
</template>
<style scoped lang="scss">
.dashboard {
  height: calc(100vh - 86px - var(--tab-height, 0px));
  min-height: 640px;
  display: flex;
  flex-direction: column;
  color: #192d4e;
  --pad: clamp(18px, 1.6vw, 32px);
  --gap: clamp(12px, 1.8vh, 22px);
}
.topline,
.panelHead,
.shortcuts,
.topline label,
.taskList span,
.taskList strong,
.blank {
  display: flex;
  align-items: center;
  gap: 10px;
}
.topline {
  height: clamp(55px, 7.5vh, 78px);
  font-size: 13px;
  color: #5d7089;
}
h1 {
  color: #162945;
  margin-block: 0;
  font-size: 23px;
}
.topline button {
  padding: 0;
  width: 34px;
}
.topline label {
  margin-left: 10px;
  font-weight: 600;
}
.topline select {
  min-width: 142px;
  color: #243854;
}
[role="alert"] {
  color: #b12438;
}
.panels {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: minmax(0, 45fr) minmax(0, 55fr);
  grid-template-rows: minmax(205px, 1fr) minmax(260px, 1.38fr) minmax(
      90px,
      0.47fr
    );
  gap: var(--gap);
}
.panel,
.panels :deep(.community) {
  border: 1px solid #dce4f0;
  background: white;
  border-radius: 15px;
  box-shadow: 0 3px 10px #183d7406;
  min-height: 0;
  min-width: 0;
  display: flex;
  flex-direction: column;
  padding: 0 var(--pad);
  overflow: hidden;
}
.panelHead {
  justify-content: space-between;
  height: clamp(48px, 6.6vh, 72px);
  flex-shrink: 0;
  font-size: 13px;
  color: #65748d;
}
.panel button {
  border: none;
  background: transparent;
  padding: 0;
}
h2 {
  color: #1b2f4e;
  margin: 0;
  font-size: 17px;
  gap: 9px;
  letter-spacing: -0.5px;
}
h2 svg {
  color: #416dd2;
}
.todo {
  background: linear-gradient(112deg, #2044a4, #3066de 70%, #3879ed);
  color: white;
  position: relative;
  border: none;
  box-shadow: 0 5px 14px #2957c51a;
}
.todo .panelHead,
.todo h2,
.todo svg {
  color: white;
}
.mesh {
  position: absolute;
  pointer-events: none;
  right: 0;
  top: 0;
  height: 100% !important;
  width: auto !important;
  opacity: 0.46;
}
.taskList {
  flex: 1;
  display: flex;
  gap: 10px;
  position: relative;
}
.taskList button {
  min-width: 0;
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: clamp(6px, 1.55vh, 22px);
  background: #ffffff18;
  border: 1px solid #ffffff30;
  color: white;
  height: 100%;
  border-radius: 10px;
  padding: 0 clamp(10px, 1.15vw, 22px);
}
.taskList span {
  font-size: 14px;
  gap: 6px;
}
.taskList strong {
  font: bold clamp(26px, 3.7vh, 44px) Arial;
  gap: 5px;
}
.taskList small {
  margin-left: 0;
  color: #edf4ff;
  font: 14px "Malgun Gothic";
}
.taskList strong svg {
  margin-left: auto;
}
.shortcuts {
  height: clamp(41px, 6vh, 66px);
  gap: 19px;
  position: relative;
}
.shortcuts button {
  color: #f7faff;
  gap: 3px;
  font-weight: 500;
}
.todo button:hover:not(:disabled) {
  background: #ffffff32;
  color: white;
}
.chartBody {
  display: flex;
  align-items: center;
  justify-content: space-evenly;
  flex: 1;
  min-height: 0;
  padding-bottom: var(--pad);
  gap: 6%;
}
.ring {
  width: min(43%, 26vh);
  aspect-ratio: 1;
  position: relative;
  display: grid;
  place-items: center;
}
.ring svg {
  width: 100% !important;
  height: 100% !important;
  position: absolute;
  cursor: pointer;
}
.ring circle:hover {
  stroke-width: 16;
}
.ring div {
  text-align: center;
  color: #647692;
  pointer-events: none;
  z-index: 1;
}
.ring strong {
  display: block;
  font: bold clamp(22px, 2vw, 38px) Arial;
  color: #192e50;
  margin-top: 5px;
}
.legend {
  width: 51%;
  display: grid;
  gap: 4px;
}
.legend button {
  height: clamp(40px, 5.6vh, 68px);
  border-bottom: 1px solid #ebeff6;
  padding: 0 8px;
  font-size: 15px;
}
.legend i {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: var(--tone);
}
.legend b {
  margin-left: auto;
  font: bold 18px Arial;
}
.legend span {
  width: 53px;
  text-align: right;
  font: 14px Arial;
  color: #596d8e;
}
.legend svg {
  color: #8b99ac;
}
.stats {
  display: flex;
  padding: clamp(8px, 1.4vh, 17px) 0;
  border-radius: 9px;
  background: #f3f7fd;
}
.stats div {
  flex: 1;
  text-align: center;
  color: #536883;
  font-size: 13px;
}
.stats div + div {
  border-left: 1px solid #dae5f5;
}
.stats b {
  display: block;
  color: #1f3a68;
  margin-top: 4px;
  font: bold clamp(18px, 2.5vh, 27px) Arial;
}
.systems,
.blank {
  min-height: 0;
  overflow: auto;
  flex: 1;
  margin-top: 6px;
}
.blank {
  justify-content: center;
  color: #687994;
}
.managed .sysRow {
  display: grid;
  grid-template-columns: minmax(0, 2fr) 0.7fr 0.85fr 1fr 1fr 1.4fr;
  text-align: right;
  width: 100%;
  height: clamp(32px, 4vh, 43px);
  gap: 8px;
  padding: 0 8px;
  align-items: center;
  border-bottom: 1px solid #edf1f7;
  font-variant-numeric: tabular-nums;
}
.sysRow span:first-child,
.syncLink span {
  overflow: hidden;
  text-overflow: ellipsis;
  text-align: left;
}
.sysRow:not(.captions) span:not(:first-child) {
  background: linear-gradient(
      to left,
      #dae8ff var(--share),
      transparent var(--share)
    )
    bottom/100% 3px no-repeat;
  padding-bottom: 3px;
}
.captions {
  position: sticky;
  top: 0;
  background: white;
  color: #667791;
  font-size: 12px;
}
.managed .syncLink {
  height: clamp(39px, 5.1vh, 54px);
  color: #37578c;
  border-top: 1px solid #e6edf6;
  border-radius: 0;
  flex-shrink: 0;
}
.syncLink span {
  font-weight: 400;
  color: #60728f;
  margin-left: auto;
}
.future {
  justify-content: center;
  position: relative;
  background: linear-gradient(105deg, #fff 60%, #edf4ff);
  color: #739ee8;
}
.quality {
  background: linear-gradient(105deg, #fff 60%, #e9f9f6);
  color: #49b1a7;
}
.future h2 span {
  font-size: 12px;
  background: #eff3f9;
  color: #63748b;
  padding: 3px 9px;
  border-radius: 20px;
  letter-spacing: 0;
}
.quality h2 svg {
  color: #19a493;
}
.future p {
  margin: 9px 0 0;
  color: #60718d;
  font-size: 13px;
}
.future > svg {
  position: absolute;
  right: 4%;
  height: 73% !important;
  width: 24% !important;
  opacity: 0.64;
}
.dual button {
  padding-inline: clamp(7px, 0.8vw, 14px);
  white-space: normal;
  word-break: keep-all;
}
.dual strong {
  font-size: clamp(22px, 2.1vw, 36px);
}
@media (max-width: 1630px) {
  .dual {
    gap: 7px;
  }
  .dual span {
    font-size: 13px;
  }
  .dual span svg {
    display: none;
  }
}
@media (max-width: 1220px) {
  .dual span {
    font-size: 12px;
    letter-spacing: -0.4px;
  }
  .dual button {
    padding-inline: 6px;
  }
  .dual strong svg {
    display: none;
  }
}
@media (max-height: 910px) {
  .dashboard {
    height: calc(100vh - 75px - var(--tab-height, 0px));
  }
}
@media (max-width: 1300px) {
  .taskList span {
    font-size: 13px;
  }
  .taskList span svg {
    display: none;
  }
  .taskList {
    gap: 6px;
  }
  .legend button {
    padding: 0 3px;
  }
  .future > svg {
    width: 20% !important;
  }
}
</style>
