<script setup lang="ts">
import { computed, ref, watch, nextTick } from "vue";
import {
  Workflow,
  Maximize2,
  X,
  ChevronRight,
  ChevronDown,
  Stamp,
  Play,
  Handshake,
  Diamond,
  Bell,
  Mail,
  MessageCircle,
  CheckCircle2,
  XCircle,
} from "lucide-vue-next";
import { kinds, type Kind } from "./catalog";
import { useSession } from "./session";
type Item = { stdDivCd: string; targetTypeCd: Kind };
type T = { code: string; name: string; targets: Kind[] };
type Stage = {
  id: string;
  label: string;
  type: string;
  x: number;
  y: number;
  next: string;
  alt: string;
  rule: string;
  actors: string[];
  candidates: string[];
  condition: string;
};
type Preview = {
  active?:string;alternate?:string[];status?:string;
  id?: string;
  div: string;
  kind?: Kind;
  requestType?: string;
  name: string;
  stages: Stage[];
};
const type = defineModel<string>("requestType", { default:"" });
const line = defineModel<string>("line", { default:"" });
const props = defineProps<{ items: Item[]; fallback?: Item; submitted?:boolean; lineName?:string }>();
const emit = defineEmits<{
  allowed: [keys: Kind[]];
  valid: [value: boolean];
}>();
const session = useSession(),
  all = ref<Preview[]>([]),
  types = ref<T[]>([]),
  busy = ref(false),
  error = ref("");
const icons: Record<string, any> = {
  START: Play,
  APPROVE: Stamp,
  AGREE: Handshake,
  BRANCH: Diamond,
  MAIL: Mail,
  NOTICE: Bell,
  CHAT: MessageCircle,
  DONE: CheckCircle2,
  REJECT: XCircle,
};
const voting: Record<string, string> = {
  ANY: "1인 처리",
  MAJORITY: "과반수",
  ALL: "전원 처리",
};
const fields: Record<string, string> = {
  applyType: "신청 구분",
  target: "표준 대상",
  name: "항목명",
  applicant: "신청자",
  dept: "부서",
  group: "도메인그룹",
  classYn: "분류어",
  personal: "개인정보",
  encrypt: "암호화",
  length: "데이터길이",
  category: "코드구분",
  EQ: "=",
  NE: "≠",
  HAS: "포함",
  GE: "≥",
  LT: "<",
};
function condition(n: Stage) {
  return n.condition
    ?.split(" ")
    .map((s, i) => (i < 2 ? fields[s] || s : s))
    .join(" ");
}
const mapped = computed(
  () => types.value.find((t) => t.code === type.value)?.targets || [],
);
watch(mapped, (v) => emit("allowed", v), { immediate: true });
const scopes = computed(() => {
  const items = props.items.length
    ? props.items
    : props.fallback
      ? [props.fallback]
      : [{ stdDivCd: session.requestDivision, targetTypeCd: "WORD" as Kind }];
  return [
    ...new Map(
      items.map((r) => [
        r.stdDivCd + ":" + r.targetTypeCd,
        { div: r.stdDivCd, kind: r.targetTypeCd },
      ]),
    ).values(),
  ];
});
let seq = 0;
async function refresh() {
  const v = ++seq;
  busy.value = true;
  error.value = "";
  try {
    if(props.submitted){
      all.value=[];
      const p=await session.call("sheets/progress/"+(props.items[0] as Item & {reqId:string}).reqId);
      if(v===seq)all.value=[p];
      return;
    }
    const data = await session.call("request-options", scopes.value);
    if (v !== seq) return;
    types.value = data.types;
    all.value = data.lines;
  } catch (e) {
    if (v === seq) error.value = (e as Error).message;
  } finally {
    if (v === seq) busy.value = false;
  }
}
watch(() => props.submitted?props.items[0]:JSON.stringify(scopes.value), refresh, { immediate: true });
const choices = computed(() =>
  all.value.filter(
    (l) =>
      l.id &&
      l.requestType === type.value &&
      scopes.value.every((s) => s.div === l.div),
  ),
);
const plans = computed(() =>
  line.value
    ? choices.value.filter((l) => l.id === line.value)
    : all.value.filter((l) => !l.id),
);
const index = ref(0),
  current = computed(() => plans.value[index.value] || plans.value[0]);
const invalid = computed(() => {
  if(props.submitted)return error.value;
  if (error.value) return error.value;
  if (busy.value) return "";
  if (!types.value.some((t) => t.code === type.value))
    return "중지된 신청유형입니다. 다시 선택하세요.";
  if (!mapped.value.some((k) => k in kinds))
    return "현재 신청 가능한 항목이 없습니다. 관리자에서 신청 항목을 매핑하세요.";
  const excluded = [
    ...new Set(
      props.items
        .filter((i) => !mapped.value.includes(i.targetTypeCd))
        .map((i) => kinds[i.targetTypeCd]),
    ),
  ];
  if (excluded.length)
    return (
      "이 유형에 포함할 수 없습니다. " +
      excluded.join(", ") +
      " 항목을 제외하거나 유형을 변경하세요."
    );
  if (line.value && !current.value)
    return "선택한 결재라인을 사용할 수 없습니다. 다시 선택하세요.";
  if (
    !line.value &&
    props.items.length &&
    scopes.value.some(
      (s) =>
        !plans.value.some(
          (p) =>
            p.div === s.div &&
            p.kind ===
              (["FORBIDDEN", "SYNONYM"].includes(s.kind) ? "WORD" : s.kind),
        ),
    )
  )
    return "기본 결재선이 없는 항목이 있습니다. 다른 결재라인을 선택하세요.";
  if (
    plans.value.some(
      (p) =>
        !p.stages.some((n) => n.type === "BRANCH") &&
        p.stages.some(
          (n) => ["AGREE", "APPROVE"].includes(n.type) && !n.candidates.length,
        ),
    )
  )
    return "결재 후보가 없는 단계가 있습니다. 다른 결재라인을 선택하세요.";
  return "";
});
watch(
  () => !busy.value && !invalid.value && !!current.value,
  (v) => emit("valid", v),
  { immediate: true },
);
const dialog = ref<HTMLDialogElement>(),
  active = ref<Stage>(),
  open = ref(true),
  strip = ref<HTMLDivElement>();
const mainPath = computed(() => {
  const result: Stage[] = [];
  let n = current.value?.stages.find((s) => s.type === "START");
  while (n && !result.includes(n)) {
    result.push(n);
    const target=current.value?.alternate?.includes(n.id)?n.alt:n.next;
    n = current.value?.stages.find((s) => s.id === target);
  }
  return result;
});
const ordered = computed(() => [
  ...mainPath.value,
  ...(current.value?.stages || []).filter((n) => !mainPath.value.includes(n)),
]);
const running=(n:Stage)=>props.submitted?n.id===current.value?.active:n.type==="START";
function title(n:Stage){
 if(n.type==="START")return props.submitted?"신청 완료":"신청 중";
 return running(n)?"진행 중 · "+n.label:n.label;
}
const statusText=computed(()=>({APPROVED:"최종 승인",EXPIRED:"폐기 승인",REJECTED:"반려",WITHDRAWN:"철회"} as Record<string,string>)[current.value?.status||""]||"결재 진행");
const isHuman = (n: Stage) => n.type === "AGREE" || n.type === "APPROVE";
watch(plans, () => {
  index.value = 0;
});
watch(current, () => {
  active.value = (props.submitted&&ordered.value.find(running)) || ordered.value.find(isHuman) || ordered.value[0];
  if (strip.value) strip.value.scrollLeft = 0;
  if(props.submitted)nextTick(()=>strip.value?.querySelector(".running")?.scrollIntoView({block:"nearest",inline:"nearest"}));
});
const width = computed(() =>
  Math.max(650, ...ordered.value.map((n) => n.x + 224)),
);
const height = computed(() =>
  Math.max(285, ...ordered.value.map((n) => n.y + 150)),
);
const connectors = computed(() =>
  ordered.value.flatMap((from) =>
    (["next", "alt"] as const).flatMap((port) => {
      const to = ordered.value.find((n) => n.id === from[port]);
      if (!to) return [];
      const down = port === "alt",
        x = from.x + (down ? 100 : 200),
        y = from.y + (down ? 108 : 54);
      const top = down && to.y >= from.y + 120;
      const tx = to.x + (top ? 100 : -5),
        ty = to.y + (top ? -5 : 54);
      const mid = top ? (y + ty) / 2 : y + 20;
      const path = down
        ? "M" +
          x +
          " " +
          y +
          " V" +
          mid +
          " H" +
          (top ? tx : tx - 16) +
          " V" +
          ty +
          (top ? "" : " H" + tx)
        : tx > x + 20
          ? "M" + x + " " + y + " H" + (tx + x) / 2 + " V" + ty + " H" + tx
          : "M" +
            x +
            " " +
            y +
            " h12 V" +
            (y + 78) +
            " H" +
            (tx - 14) +
            " V" +
            ty +
            " H" +
            tx;
      return [
        {
          from,
          to,
          port,
          path,
          label:
            from.type === "BRANCH"
              ? down
                ? "거짓"
                : "참"
              : isHuman(from)
                ? down
                  ? "반려"
                  : from.type === "AGREE"
                    ? "합의"
                    : "승인"
                : "",
        },
      ];
    }),
  ),
);
const scale = ref(1);
function fit() {
  const el = dialog.value?.querySelector(".canvas");
  if (el)
    scale.value = Math.max(
      0.72,
      Math.min(
        1,
        (el.clientWidth - 48) / width.value,
        (el.clientHeight - 48) / height.value,
      ),
    );
}
async function expand(n?: Stage) {
  active.value = n || (props.submitted&&ordered.value.find(running)) || ordered.value.find(isHuman) || ordered.value[0];
  if (!dialog.value?.open) dialog.value?.showModal();
  fit();
  await nextTick();
  dialog.value
    ?.querySelector(".selected")
    ?.scrollIntoView({ block: "nearest", inline: "nearest" });
}
function label(p: Preview) {
  return (
    session.divisions[p.div] +
    " · " +
    (p.kind ? kinds[p.kind] + " · " : "") +
    p.name
  );
}
</script>
<template>
  <div class="routing">
    <div class="controls">
      <template v-if="submitted">
        <b class="progressLabel"><Workflow/>결재 진행 현황</b>
        <span>{{lineName}}</span>
        <strong v-if="current">{{kinds[current.kind!]}} · {{current.name}} · {{statusText}}</strong>
        <span v-else-if="busy">조회 중…</span>
      </template>
      <template v-else>
      <label
        >신청유형<select
          aria-label="신청유형"
          v-model="type"
          :disabled="busy"
          @change="line = ''"
        >
          <option v-if="!types.some((t) => t.code === type)" :value="type">
            {{ busy ? "조회 중" : "유형 선택" }}
          </option>
          <option v-for="t in types" :value="t.code">
            {{ t.name
            }}{{ !t.targets.some((k) => k in kinds) ? " (준비 중)" : "" }}
          </option>
        </select></label
      >
      <label
        ><Workflow />결재라인<select
          v-model="line"
          aria-label="결재라인"
          :disabled="busy"
          @change="open = true"
        >
          <option value="">항목별 기본 결재선</option>
          <option v-if="line && !current" :value="line">
            사용 중지 또는 범위 변경
          </option>
          <option v-for="p in choices" :value="p.id">{{ p.name }}</option>
        </select></label
      >
      <select v-if="plans.length > 1" v-model="index" aria-label="미리볼 항목">
        <option v-for="(p, i) in plans" :value="i">{{ label(p) }}</option>
      </select>
      </template>
      <button type="button" class="end" :disabled="!current" @click="expand()">
        <Maximize2 />전체 흐름
      </button>
      <button
        type="button"
        aria-label="결재라인 펼치기 접기"
        :aria-expanded="open"
        @click="open = !open"
      >
        <ChevronDown :style="{ transform: open ? '' : 'rotate(180deg)' }" />
      </button>
    </div>
    <div v-if="invalid" class="warning" role="alert">
      {{ invalid }} <button v-if="error" @click="refresh">다시 조회</button>
    </div>
    <div class="strip" ref="strip" v-if="current && open">
      <template v-for="(s, i) in ordered" :key="s.id">
        <ChevronRight class="arrow" v-if="i && i < mainPath.length" /><span
          v-else-if="i"
          class="divider"
        />
        <button
          type="button"
          :class="['node', s.type,{ running: running(s), alternative:submitted&&i>=mainPath.length }]"
          @click="expand(s)"
          :title="[s.label, ...s.actors, ...s.candidates].join(' · ')"
        >
          <component :is="icons[s.type]" /><span
            >{{ title(s) }}
            <small v-if="isHuman(s)"
              >{{ submitted?s.candidates.join(", "):s.actors.join(" 또는 ") }} · {{ voting[s.rule] }}</small
            >
            <small v-if="s.type === 'BRANCH'">{{ condition(s) }}</small></span
          >
        </button>
      </template>
    </div>
    <dialog
      ref="dialog"
      class="fullFlow"
      @cancel.stop
      aria-label="결재라인 전체 흐름"
    >
      <div class="controls">
        <b>{{ current && label(current) }}</b><button
          type="button"
          class="end"
          @click="scale < 1 ? (scale = 1) : fit()"
        >
          {{ scale < 1 ? "원본 크기" : "화면 맞춤" }}
        </button>
        <button
          type="button"
          aria-label="결재라인 닫기"
          @click="dialog?.close()"
        >
          <X />
        </button>
      </div>
      <div class="mapBody">
        <div class="canvas">
          <div
            class="surface"
            :style="{ width: width + 'px', height: height + 'px', zoom: scale }"
          >
            <svg class="links" :width="width" :height="height">
              <defs>
                <marker
                  id="routeTip"
                  markerWidth="6"
                  markerHeight="6"
                  refX="5"
                  refY="3"
                  orient="auto"
                >
                  <path d="M0 0L6 3L0 6Z" fill="#738bb7" />
                </marker>
              </defs>
              <path
                v-for="c in connectors"
                :d="c.path"
                fill="none"
                :stroke="c.port === 'alt' ? '#d58796' : '#738bb7'"
                stroke-width="2"
                marker-end="url(#routeTip)"
              />
            </svg>
            <button
              v-for="s in ordered"
              type="button"
              :key="s.id"
              :class="['node', s.type, { selected: active?.id === s.id,running:running(s) }]"
              :style="{ left: s.x + 'px', top: s.y + 'px' }"
              @click="active = s"
            >
              <strong
                ><component :is="icons[s.type]" />
                {{ title(s) }}</strong
              >
              <small v-if="isHuman(s)">{{ s.actors.join(" 또는 ") }}</small>
              <small v-if="isHuman(s)"
                >{{ voting[s.rule] }} · 후보 {{ s.candidates.length }}명</small
              >
              <small v-if="s.type === 'BRANCH'">{{ condition(s) }}</small>
              <span v-if="s.alt" class="ports"
                >{{ s.type === "BRANCH" ? "거짓" : "반려" }} ↓　{{
                  s.type === "BRANCH"
                    ? "참"
                    : s.type === "AGREE"
                      ? "합의"
                      : "승인"
                }}
                →</span
              >
            </button>
          </div>
        </div>
        <div class="who" v-if="active">
          <h3>{{ active.label }}</h3>
          <template v-if="isHuman(active)"
            ><b
              >{{ active.type === "APPROVE" ? "승인" : "합의" }} ·
              {{ voting[active.rule] }}</b
            >
            <h4>지정 대상</h4>
            <p v-for="a in active.actors">{{ a }}</p>
            <h4>결재 후보 {{ active.candidates.length }}명</h4>
            <p v-for="a in active.candidates">{{ a }}</p>
            <p v-if="!active.candidates.length" class="warning">
              유효한 후보가 없습니다.
            </p>
            <small
              >{{submitted?"제출 시 확정된 후보와 이후 담당자 변경 내역을 반영합니다.":"신청자 본인을 제외한 현재 권한 기준입니다. 제출 시 다시 확인합니다."}}</small
            ></template
          >
          <p v-if="active.type === 'BRANCH'">{{ condition(active) }}</p>
          <h4>다음 단계</h4>
          <button
            type="button"
            v-for="c in connectors.filter((c) => c.from.id === active?.id)"
            @click="expand(c.to)"
          >
            {{ c.label }} → {{ c.to.label }}
          </button>
          <p v-if="!active.next">종료</p>
        </div>
      </div>
    </dialog>
  </div>
</template>
<style scoped lang="scss">
.routing {
  font-size: 13px;
  min-width: 0;
  flex-shrink: 0;
  color: #243d61;
}
.controls,
.strip,
.controls label,
.node strong {
  display: flex;
  align-items: center;
  gap: 8px;
}
.controls {
  flex-wrap: wrap;
}
.controls label {
  font-weight: 600;
}
.controls select {
  max-width: 195px;
  font-weight: 400;
  min-width: 90px;
}
.controls button {
  height: 32px;
}
.strip {
  padding: 10px 12px;
  margin-top: 7px;
  background: #f4f7fd;
  border: 1px solid #dfe7f4;
  border-radius: 8px;
  overflow: auto;
}
.arrow {
  flex-shrink: 0;
  color: #8497b4;
}
.divider {
  border-left: 1px dashed #a0afc6;
  height: 35px;
  margin-inline: 5px;
}
.node {
  min-height: 42px;
  height: auto;
  flex: none;
  padding: 6px 12px;
  color: #3057ac;
  border-color: #c0d1f1;
  text-align: left;
  span {
    min-width: 0;
  }
  small {
    display: block;
    margin: 3px 0 0;
    font-size: 12px;
    color: #526580;
    max-width: 205px;
    overflow: hidden;
    text-overflow: ellipsis;
  }
}
.progressLabel{display:flex;align-items:center;gap:7px;font-size:15px}
.node.alternative{border-style:dashed;background:#fafbff}
.node.running small{color:#ebf3ff}
.node.running {
  background: #255ecc;
  color: white;
  border-color: #255ecc;
  animation: pulse 1.9s ease-out infinite;
}
@keyframes pulse {
  0%,
  100% {
    box-shadow: 0 0 0 2px #5496ff44;
  }
  55% {
    box-shadow: 0 0 0 7px #5496ff17;
  }
}
@media (prefers-reduced-motion: reduce) {
  .node.running {
    animation: none;
    box-shadow: 0 0 0 3px #5496ff44;
  }
}
.DONE,
.AGREE {
  color: #117560;
  border-color: #b1dcd0;
}
.REJECT {
  color: #aa3848;
  border-color: #efc2c9;
}
.BRANCH {
  color: #93500b;
  border-color: #f2d29a;
}
.warning {
  color: #b1283e;
  margin-top: 6px;
}
.fullFlow {
  width: min(1180px, 95vw);
  height: min(700px, 90vh);
  padding: 0;
  border: 0;
  border-radius: 12px;
  color: #203859;
  overflow: hidden;
}
.fullFlow::backdrop {
  background: #132b4e66;
}
.fullFlow > .controls {
  height: 56px;
  padding: 0 18px;
  border-bottom: 1px solid #dde4f0;
}
.mapBody {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 255px;
  height: calc(100% - 56px);
}
.canvas,
.who {
  overflow: auto;
  min-height: 0;
}
.canvas {
  background: radial-gradient(#dce4f3 1px, transparent 1px) 0 0/16px 16px
    #f5f8fd;
  padding: 22px;
}
.surface {
  position: relative;
}
.links {
  position: absolute;
  inset: 0;
  width: 100% !important;
  height: 100% !important;
}
.surface .node {
  position: absolute;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 3px;
  width: 200px;
  height: 108px;
  overflow: hidden;
  strong,
  small {
    max-width: 100%;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .ports {
    align-self: flex-end;
    font-size: 11px;
    color: #71819c;
  }
}
.selected {
  outline: 2px solid #5187ed;
  outline-offset: 2px;
}
.who {
  border-left: 1px solid #d9e2f0;
  padding: 16px;
  overflow-wrap: anywhere;
  line-height: 1.6;
  h3 {
    margin-top: 0;
  }
  h4 {
    border-top: 1px solid #e3e9f2;
    padding-top: 12px;
    margin-bottom: 10px;
  }
  p {
    margin: 6px 0;
  }
  button {
    height: auto;
    padding: 7px;
    margin-bottom: 5px;
    white-space: normal;
  }
}
</style>
