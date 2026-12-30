<script setup lang="ts">
import AdminSave from "./AdminSave.vue";
import { computed, ref, nextTick } from "vue";
import {
  Workflow,
  Users,
  Diamond,
  Mail,
  MessageCircle,
  Bell,
  Handshake,
  Stamp,
  CheckCircle2,
  XCircle,
  Play,
  X,
  Undo2,
  Redo2,
  Trash2,
  ZoomIn,
  ZoomOut,
  MousePointer2,
  Save,
  Send,
} from "lucide-vue-next";
import { useSession } from "./session";
import { kinds } from "./catalog";
type Party = { id?: string; name: string; kind: string; members: string[] };
type Person = {
  login: string;
  display_nm: string;
  dept: string;
  role_cd: string;
  roles?:string;requests?:string;role_scopes?:string;approvals?:string;reviews?:string;
};
type Saved = {
  div: string;
  kind: string;
  rev: number;
  design: string;
  published: string;
  version: number;
};
type Env = { roles:{code:string;name:string}[];people: Person[]; parties: Party[]; flows: Saved[] };
const props = defineProps<{ env: Env; div: string; kind: string }>();
const emit = defineEmits<{
  refresh: [value: Env];
  division: [value: string];
}>();
const session = useSession();
const labels = {
  START: "신청 시작",
  AGREE: "합의",
  APPROVE: "승인",
  BRANCH: "조건 분기",
  DONE: "승인 완료",
  REJECT: "반려 종료",
  MAIL: "메일 발송",
  CHAT: "메신저",
  NOTICE: "앱 알림",
};
const icons = {
  START: Play,
  AGREE: Handshake,
  APPROVE: Stamp,
  BRANCH: Diamond,
  MAIL: Mail,
  CHAT: MessageCircle,
  NOTICE: Bell,
  DONE: CheckCircle2,
  REJECT: XCircle,
};
const colors = {
  START: "#567089",
  AGREE: "#057d7d",
  APPROVE: "#345ed1",
  BRANCH: "#ae640a",
  MAIL: "#7550c7",
  CHAT: "#117ea1",
  NOTICE: "#a24685",
  DONE: "#14815b",
  REJECT: "#c5485a",
};
type Type = keyof typeof labels;
type Port = "next" | "alt";
type Step = {
  id: string;
  label: string;
  type: Type;
  x: number;
  y: number;
  actors: string[];
  subject?: string;
  body?: string;
  rule: string;
  field: string;
  op: string;
  value: string;
  next: string;
  alt: string;
};
const fields: Record<string, string> = {
  applyType: "신청 유형",
  target: "표준 대상",
  name: "항목명",
  applicant: "신청자 ID",
  dept: "신청 부서",
  group: "도메인 그룹",
  classYn: "분류어 여부",
  personal: "개인정보 여부",
  encrypt: "암호화 여부",
  length: "데이터 길이",
  category: "코드 구분",
};
const rules: Record<string, string> = {
  ANY: "후보 중 1인",
  ALL: "전원 동의",
  MAJORITY: "과반 동의",
};
const yn = { Y: "예", N: "아니요" };
const choices: Record<string, Record<string, string>> = {
  applyType: { NEW: "신규", UPDATE: "수정", DELETE: "삭제" },
  target: kinds,
  classYn: yn,
  personal: yn,
  encrypt: yn,
  category: { COMMON: "공통코드", INDIVIDUAL: "개별코드" },
};
const ops: Record<string, string> = {
  EQ: "같음",
  NE: "다름",
  HAS: "포함",
  GE: "이상",
  LT: "미만",
};
const dialog = ref<HTMLDialogElement>(),
  board = ref<HTMLDivElement>(),
  panel = ref<HTMLDivElement>();
const steps = ref<Step[]>([]),
  selected = ref(""),
  div = ref(""),
  kind = ref(""),
  busy = ref(false),
  message = ref(""),
  error = ref(false),
  zoom = ref(1);
const active = computed(() => steps.value.find((n) => n.id === selected.value));
const saved = computed(() =>
  props.env.flows?.find((f) => f.div === div.value && f.kind === kind.value),
);
const history = ref<string[]>([]),
  future = ref<string[]>([]),
  baseline = ref(""),
  revision = ref(0);
const serialize = () => JSON.stringify(steps.value);
const dirty = computed(() => serialize() !== baseline.value);
const preview = ref(false);
const facts = ref<Record<string, string>>({}),
  decisions = ref<Record<string, string>>({});
const testFields = computed(() => [
  ...new Set([
    "applicant",
    ...steps.value.filter((s) => s.type === "BRANCH").map((s) => s.field),
  ]),
]);
const trail = ref<
  {
    id: string;
    label: string;
    action: string;
    port: string;
    owners: string[];
  }[]
>([]);
function togglePreview() {
  preview.value = !preview.value;
  trail.value = [];
  message.value = "";
  wire.value = null;
  facts.value = {
    applyType: "NEW",
    target: kind.value,
    group: "",
    classYn: "N",
    personal: "N",
    encrypt: "N",
    length: "10",
    category: "COMMON",
    name: "",
    applicant:
      props.env.people.find((p) => p.requests?.split(",").includes(div.value))?.login || "",
    dept: props.env.people.find((p) => p.requests?.split(",").includes(div.value))?.dept || "",
  };
  decisions.value = Object.fromEntries(
    steps.value.filter(human).map((s) => [s.id, "APPROVE"]),
  );
}
async function simulate() {
  if (busy.value) return;
  busy.value = true;
  message.value = "";
  trail.value = [];
  try {
    trail.value = await session.call("settings/flow/simulate", {
      plan: { nodes: steps.value },
      facts: {...facts.value,div:div.value},
      decisions: decisions.value,
    });
  } catch (e) {
    message.value = (e as Error).message;
    error.value = true;
  } finally {
    busy.value = false;
  }
}
const peopleMode = ref(false),
  search = ref(""),
  actorType = ref("USER");
const emptyParty = (kind = "GROUP"): Party => ({ kind, name: "", members: [] });
const party = ref<Party>(emptyParty());
const options = computed(() => [
  ...props.env.people.map((p) => ({
    type: "USER",
    id: "USER:" + p.login,
    name: p.display_nm + " (" + p.login + ")",
    info: p.dept + " · " + (props.env.roles.filter(r=>p.roles?.split(',').includes(r.code)).map(r=>r.name).join(', ')||'조회 전용'),
  })),
  ...(props.env.parties || []).map((p) => ({
    type: p.kind,
    id: p.kind + ":" + p.id,
    name: p.name,
    info: p.members.length + "개 배정",
  })),
  ...Object.entries({STANDARD_REQUEST:"표준신청",STANDARD_REVIEW:"표준합의",STANDARD_APPROVE:"표준승인"}).map(([id,name])=>({type:"PERMISSION",id:"RIGHT:"+id,name,info:"공통 업무 권한"})),
  ...props.env.roles.map(({code:id,name}) => ({
    type: "ROLE",
    id: "ROLE:" + id,
    name,
    info: "업무 역할",
  })),
]);
const tabs: Record<string, string> = {
  USER: "사용자",
  GROUP: "그룹",
  PERMISSION: "권한",
  ROLE: "역할",
};
const display = (id: string) =>
  id === "APPLICANT"
    ? "신청자 본인"
    : options.value.find((o) => o.id === id)?.name || id;
const visibleOptions = computed(() =>
  options.value.filter(
    (o) =>
      o.type === actorType.value &&
      (o.name + " " + o.info)
        .toLowerCase()
        .includes(search.value.toLowerCase()),
  ),
);
function candidates(step:Step){
 const users=members(step.actors)
 return props.env.people.filter(p=>users.includes(p.login)&&(step.type==="APPROVE"?p.approvals:p.reviews)?.split(',').includes(div.value))
}
function members(ids: string[]) {
  const result = new Set<string>();
  function collect(id: string) {
    if (id.startsWith("USER:")) result.add(id.slice(5));
    else if(id.startsWith("RIGHT:"))props.env.people.filter(p=>id==="RIGHT:STANDARD_REQUEST"?p.requests?.split(",").includes(div.value): (id==="RIGHT:STANDARD_APPROVE"?p.approvals:p.reviews)?.split(",").includes(div.value)).forEach(p=>result.add(p.login));
    else if (id.startsWith("ROLE:"))
      props.env.people
        .filter((p) => p.role_scopes?.split(",").some(s=>s===id.slice(5)+":*"||s===id.slice(5)+":"+div.value))
        .forEach((p) => result.add(p.login));
    else
      props.env.parties
        .find((p) => p.kind + ":" + p.id === id)
        ?.members.forEach(collect);
  }
  ids.forEach(collect);
  return [...result];
}
function create(
  type: Type,
  x: number,
  y: number,
  id = "n" +
    Array.from(crypto.getRandomValues(new Uint8Array(8)), (b) =>
      b.toString(16).padStart(2, "0"),
    ).join(""),
): Step {
  return {
    type,
    x,
    y,
    id,
    label: labels[type],
    actors: isMessage(type) ? ["APPLICANT"] : [],
    subject: "",
    body: "",
    rule: "ANY",
    field: "applyType",
    op: "EQ",
    value: "DELETE",
    next: "",
    alt: "",
  };
}
function isMessage(t: Type) {
  return ["NOTICE", "MAIL", "CHAT"].includes(t);
}
function terminal(t: Type) {
  return t === "DONE" || t === "REJECT";
}
function deliveryExample() {
  if (dirty.value && !confirm("변경사항을 통보 예제로 바꿀까요?")) return;
  remember();
  const [start, approve, end, reject] = initial();
  start.x = 30;
  start.y = 65;
  approve.x = 265;
  approve.y = 65;
  end.x = 500;
  end.y = 65;
  reject.x = 265;
  reject.y = 245;
  const mail = create("MAIL", 500, 245, "mail"),
    chat = create("CHAT", 265, 430, "chat"),
    notice = create("NOTICE", 500, 430, "notice");
  end.next = mail.id;
  reject.next = chat.id;
  mail.next = notice.id;
  chat.next = notice.id;
  mail.label = "승인 메일";
  chat.label = "반려 메시지";
  notice.label = "결과 알림";
  chat.body = "{항목명} · {결과} 사유 · {사유}";
  steps.value = [start, approve, end, reject, mail, chat, notice];
  selected.value = mail.id;
}
function initial() {
  const start = create("START", 40, 100, "start"),
    approve = create("APPROVE", 300, 100, "approve"),
    end = create("DONE", 560, 100, "done"),
    reject = create("REJECT", 300, 320, "reject");
  start.next = approve.id;
  approve.actors = ["ROLE:reviewer"];
  approve.next = end.id;
  approve.alt = reject.id;
  return [start, approve, end, reject];
}
function example() {
  if (dirty.value && !confirm("저장하지 않은 변경을 예제로 바꿀까요?")) return;
  remember();
  const [start, approve, end, reject] = initial();
  const branch = create("BRANCH", 260, 60, "condition"),
    agree = create("AGREE", 500, 60, "agree");
  start.y = 60;
  start.next = branch.id;
  branch.label = "삭제 신청인가요?";
  branch.next = agree.id;
  branch.alt = approve.id;
  agree.label = "삭제 사전 합의";
  agree.actors = ["ROLE:inspector"];
  agree.next = approve.id;
  agree.alt = reject.id;
  approve.x = 260;
  approve.y = 260;
  end.x = 500;
  end.y = 260;
  reject.x = 500;
  reject.y = 450;
  steps.value = [start, branch, agree, approve, end, reject];
  selected.value = branch.id;
}
function reset() {
  preview.value = false;
  trail.value = [];
  steps.value = saved.value ? JSON.parse(saved.value.design).nodes : initial();
  revision.value = saved.value?.rev || 0;
  baseline.value = serialize();
  history.value = [];
  future.value = [];
  selected.value = steps.value.find((s) => s.type === "APPROVE")?.id || "";
  message.value = "";
  wire.value = null;
  search.value = "";
  actorType.value = "USER";
}
function open() {
  div.value = props.div;
  kind.value = props.kind;
  peopleMode.value = false;
  party.value = emptyParty();
  reset();
  dialog.value?.showModal();
  nextTick(() => {
    zoom.value = Math.max(
      0.55,
      Math.min(1, ((panel.value?.clientWidth || 780) - 16) / 760),
    );
  });
}
function leave() {
  return (
    !busy.value &&
    (!dirty.value || confirm("저장하지 않은 워크플로우 변경을 버릴까요?"))
  );
}
function close() {
  if (leave()) dialog.value?.close();
}
function change(e: Event, which: "div" | "kind") {
  const select = e.target as HTMLSelectElement;
  if (!leave()) {
    select.value = which === "div" ? div.value : kind.value;
    return;
  }
  if (which === "div") {
    div.value = select.value;
    emit("division", div.value);
  } else kind.value = select.value;
  reset();
}
function toggleActor(id: string) {
  const a = active.value;
  if (!a) return;
  remember();
  a.actors = a.actors.includes(id)
    ? a.actors.filter((x) => x !== id)
    : [...a.actors, id];
}
function remember() {
  preview.value = false;
  trail.value = [];
  const s = serialize();
  if (history.value.at(-1) !== s) history.value.push(s);
  if (history.value.length > 60) history.value.shift();
  future.value = [];
  message.value = "";
}
function undo(reverse = false) {
  preview.value = false;
  trail.value = [];
  const a = reverse ? future.value : history.value,
    b = reverse ? history.value : future.value;
  const item = a.pop();
  if (!item) return;
  b.push(serialize());
  steps.value = JSON.parse(item);
  wire.value = null;
  message.value = "";
}
function remove() {
  if (!active.value) return;
  remember();
  steps.value = steps.value.filter((n) => n.id !== selected.value);
  for (const n of steps.value)
    for (const key of ports(n)) if (n[key] === selected.value) n[key] = "";
  selected.value = "";
  wire.value = null;
}
function ports(n: Step): Port[] {
  return human(n) || n.type === "BRANCH" ? ["next", "alt"] : ["next"];
}
function portName(n: Step, p: Port) {
  if (terminal(n.type)) return "통보";
  if (isMessage(n.type)) return "다음";
  return n.type === "BRANCH"
    ? p === "next"
      ? "참"
      : "거짓"
    : p === "alt"
      ? "반려"
      : n.type === "START"
        ? "다음"
        : labels[n.type];
}
const byId = (id: string) => steps.value.find((n) => n.id === id);
const human = (n: Step) => ["AGREE", "APPROVE"].includes(n.type);
const w = 164,
  h = 76;
const width = computed(() =>
  Math.max(1280, ...steps.value.map((n) => n.x + 360)),
);
const height = computed(() =>
  Math.max(840, ...steps.value.map((n) => n.y + 260)),
);
const wire = ref<{ id: string; key: Port } | null>(null),
  cursor = ref({ x: 0, y: 0 });
function point(e: MouseEvent) {
  const rect = board.value!.getBoundingClientRect();
  return {
    x: (e.clientX - rect.left) / zoom.value,
    y: (e.clientY - rect.top) / zoom.value,
  };
}
function position(n: Step, x: number, y: number) {
  const snap = (v: number) =>
    Math.min(5000, Math.max(20, Math.round(v / 10) * 10));
  n.x = snap(x);
  n.y = snap(y);
}
function add(type: Type, e?: DragEvent) {
  remember();
  const node = create(type, 0, 0),
    p = panel.value!;
  const center = e
    ? point(e)
    : {
        x: (p.scrollLeft + p.clientWidth * 0.45) / zoom.value,
        y: (p.scrollTop + p.clientHeight * 0.6) / zoom.value,
      };
  position(node, center.x - w / 2, center.y - h / 2);
  if (!e)
    while (
      steps.value.some(
        (s) => Math.abs(node.x - s.x) < w && Math.abs(node.y - s.y) < h,
      ) &&
      node.y < 4900
    )
      node.y += 100;
  steps.value.push(node);
  selected.value = node.id;
  if (wire.value) connect(node.id);
}
function drop(e: DragEvent) {
  const t = e.dataTransfer?.getData("text/plain") as Type;
  if (Object.hasOwn(labels, t)) add(t, e);
}
function connect(target: string) {
  const link = wire.value;
  if (!link) return;
  const n = byId(link.id);
  if (n && target !== n.id && byId(target)?.type !== "START") {
    remember();
    n[link.key] = target;
  }
  wire.value = null;
}
function startWire(n: Step, key: Port, e: PointerEvent) {
  if (wire.value?.id === n.id && wire.value.key === key) {
    wire.value = null;
    return;
  }
  selected.value = n.id;
  wire.value = { id: n.id, key };
  cursor.value = point(e);
}
let drag: { n: Step; dx: number; dy: number; moved: boolean } | null = null;
function down(n: Step, e: PointerEvent) {
  if (preview.value) return;
  if (wire.value) {
    connect(n.id);
    return;
  }
  selected.value = n.id;
  actorType.value = "USER";
  search.value = "";
  const p = point(e);
  drag = { n, dx: p.x - n.x, dy: p.y - n.y, moved: false };
  (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
}
function move(e: PointerEvent) {
  if (!drag && !wire.value) return;
  const p = point(e);
  cursor.value = p;
  if (drag && e.buttons === 1) {
    if (!drag.moved) {
      remember();
      drag.moved = true;
    }
    position(drag.n, p.x - drag.dx, p.y - drag.dy);
  }
}
function up(e: PointerEvent) {
  drag = null;
  const target = document
    .elementFromPoint(e.clientX, e.clientY)
    ?.closest<HTMLElement>("[data-node]")?.dataset.node;
  if (wire.value && target && target !== wire.value.id) connect(target);
}
function path(
  n: Step,
  key: Port,
  to: { x: number; y: number },
  preview = false,
) {
  const a = key === "next" ? n.x + w : n.x + w / 2,
    b = key === "next" ? n.y + h / 2 : n.y + h + (n.type === "BRANCH" ? 22 : 0);
  let x = to.x,
    y = to.y;
  if (!preview && key === "alt" && to.y > b + 12) {
    x += w / 2;
    const blockers = steps.value.filter(
      (r) =>
        r.y > b &&
        r.y + h < y &&
        r.x <= Math.max(a, x) &&
        r.x + w >= Math.min(a, x),
    );
    if (blockers.length) {
      const lane = Math.max(...blockers.map((r) => r.x + w)) + 52;
      return (
        "M" +
        a +
        " " +
        b +
        " v35 H" +
        lane +
        " V" +
        (y - 40) +
        " H" +
        x +
        " V" +
        (y - 5)
      );
    }
    return (
      "M" + a + " " + b + " V" + (b + (y - b) / 2) + " H" + x + " V" + (y - 5)
    );
  }
  if (!preview) y += h / 2;
  if (key === "alt")
    return "M" + a + " " + b + " v30 H" + (x - 22) + " V" + y + " H" + (x - 4);
  if (x > a + 42)
    return "M" + a + " " + b + " H" + (a + x) / 2 + " V" + y + " H" + (x - 4);
  if (!preview && Math.abs(to.x - n.x) < w && to.y > n.y + h)
    return (
      "M" +
      a +
      " " +
      b +
      " h32 V" +
      (to.y - 24) +
      " H" +
      (to.x + w / 2) +
      " V" +
      (to.y - 5)
    );
  const mid = b + (y > b ? 1 : -1) * Math.max(65, Math.abs(b - y) / 2);
  return (
    "M" +
    a +
    " " +
    b +
    " h28 V" +
    mid +
    " H" +
    (x - 24) +
    " V" +
    y +
    " H" +
    (x - 4)
  );
}
const edges = computed(() =>
  steps.value.flatMap((n) =>
    ports(n)
      .filter((k) => byId(n[k]))
      .map((k) => ({ n, k, d: path(n, k, byId(n[k])!) })),
  ),
);
function clearEdge(n: Step, k: Port) {
  remember();
  n[k] = "";
  selected.value = n.id;
}
async function save(action: string) {
  if (busy.value) return;
  if (
    action === "disable" &&
    (dirty.value || !confirm("새 신청부터 기본 결재선을 적용할까요?"))
  )
    return;
  if (
    action === "publish" &&
    !confirm(
      "게시하면 새 신청부터 이 설계로 결재합니다. 진행 중인 건은 유지됩니다.",
    )
  )
    return;
  busy.value = true;
  error.value = false;
  try {
    const data =
      action === "party"
        ? party.value
        : {
            div: div.value,
            kind: kind.value,
            rev: revision.value,
            plan: { nodes: steps.value },
          };
    await session.call(
      action === "party" ? "settings/party" : "settings/flow/" + action,
      data,
    );
    const env = await session.call("settings");
    emit("refresh", env);
    await nextTick();
    if (action === "party") party.value = emptyParty(party.value.kind);
    else reset();
    message.value =
      action === "publish"
        ? "게시했습니다. 새 신청부터 적용됩니다."
        : action === "disable"
          ? "기본 결재선으로 전환했습니다."
          : "저장했습니다.";
  } catch (e) {
    message.value = (e as Error).message;
    error.value = true;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <button class="primary end" @click="open"><Workflow />워크플로우 설계</button>
  <Teleport to="body">
    <dialog
      ref="dialog"
      class="designer"
      @cancel.prevent="wire ? (wire = null) : close()"
      @keydown.ctrl.z.prevent="undo()"
      @keydown.ctrl.y.prevent="undo(true)"
    >
      <div class="wfTop">
        <h2><Workflow />표준 신청 워크플로우</h2>
        <button
          :class="{ picked: !peopleMode }"
          @click="
            peopleMode = false;
            message = '';
          "
        >
          프로세스 설계
        </button>
        <button
          :class="{ picked: peopleMode }"
          @click="
            peopleMode = true;
            message = '';
          "
        >
          <Users />그룹·권한 관리
        </button>
        <span class="stretch"></span>
        <template v-if="!peopleMode">
          <button :class="{ picked: preview }" @click="togglePreview">
            <Play />{{ preview ? "설계로 돌아가기" : "경로 미리보기" }}
          </button>
          <AdminSave label="초안 저장" :disabled="busy" @click="save('draft')"><Save /></AdminSave>
          <button class="primary" :disabled="busy" @click="save('publish')">
            <Send />게시
          </button>
        </template>
        <button aria-label="설계 닫기" @click="close"><X /></button>
      </div>
      <div
        v-if="message"
        class="wfMessage"
        role="status"
        :class="{ failed: error }"
      >
        {{ message }}
      </div>
      <div v-if="peopleMode" class="partyPage" :inert="busy">
        <section>
          <h3>사용자 그룹 및 결재 권한</h3>
          <div class="tools">
            <button @click="party = emptyParty()">+ 그룹</button
            ><button @click="party = emptyParty('PERMISSION')">+ 권한</button>
          </div>
          <button
            class="entry"
            v-for="p in env.parties"
            :class="{ picked: party.id === p.id }"
            @click="
              party = JSON.parse(JSON.stringify(p));
              message = '';
            "
          >
            {{ tabs[p.kind] }} · {{ p.name }}
            <small>{{ members([p.kind + ":" + p.id]).length }}명</small>
          </button>
          <p v-if="!env.parties.length">
            그룹이나 권한을 추가해 결재 후보를 관리하세요.
          </p>
        </section>
        <section>
          <h3>{{ tabs[party.kind] }} {{ party.id ? "수정" : "등록" }}</h3>
          <label class="field"
            >{{ tabs[party.kind] }} 이름<input
              v-model.trim="party.name"
              maxlength="60"
              placeholder="이름 입력"
          /></label>
          <p>
            결재 대상 지정에 사용합니다. 계정의 기본 역할이나 관리 권한은
            변경하지 않습니다.
          </p>
          <template v-for="type in ['USER', 'GROUP']"
            ><template v-if="type === 'USER' || party.kind === 'PERMISSION'">
              <h4>{{ type === "USER" ? "사용자 지정" : "그룹 단위 부여" }}</h4>
              <div class="memberGrid">
                <label v-for="o in options.filter((o) => o.type === type)"
                  ><input
                    type="checkbox"
                    :value="o.id"
                    v-model="party.members"
                  /><span
                    >{{ o.name }}<small>{{ o.info }}</small></span
                  ></label
                >
              </div></template
            ></template
          >
          <div class="tools">
            <strong>대상 {{ members(party.members).length }}명</strong
            ><AdminSave :label="tabs[party.kind]+' 저장'" class="primary" @click="save('party')" />
          </div>
          <p>
            변경한 구성원은 새 신청부터 적용됩니다. 진행 중인 건은 담당자
            변경에서 이관하세요.
          </p>
        </section>
      </div>
      <template v-else>
        <div class="wfBar" :inert="busy">
          <select
            aria-label="설계 표준사전"
            :value="div"
            @change="change($event, 'div')"
          >
            <option v-for="(v, k) in session.divisions" :value="k">
              {{ v }}
            </option>
          </select>
          <select
            aria-label="설계 표준대상"
            :value="kind"
            @change="change($event, 'kind')"
          >
            <option
              v-for="k in ['WORD', 'DOMAIN', 'CODE', 'TERM'] as const"
              :value="k"
            >
              표준{{ kinds[k] }}
            </option>
          </select>
          <b
            >{{ saved?.published ? "게시 v" + saved.version : "기본 결재선"
            }}{{
              dirty
                ? " · 편집 중"
                : saved && saved.version !== saved.rev
                  ? " · 초안 있음"
                  : ""
            }}</b
          >
          <button
            v-if="saved?.published"
            :disabled="dirty"
            @click="save('disable')"
          >
            기본 결재선 전환
          </button>
          <button
            v-if="saved?.published"
            @click="
              remember();
              steps = JSON.parse(saved.published).nodes;
              selected = '';
            "
          >
            게시본 불러오기
          </button>
          <span class="stretch"></span>
          <button title="실행 취소" :disabled="!history.length" @click="undo()">
            <Undo2 />
          </button>
          <button
            title="다시 실행"
            :disabled="!future.length"
            @click="undo(true)"
          >
            <Redo2 />
          </button>
          <button title="축소" @click="zoom = Math.max(0.4, zoom - 0.1)">
            <ZoomOut /></button
          >{{ Math.round(zoom * 100) }}%
          <button title="확대" @click="zoom = Math.min(1.6, zoom + 0.1)">
            <ZoomIn />
          </button>
        </div>
        <div class="wfBody" :inert="busy">
          <section class="palette" :inert="preview">
            <h3>단계 추가</h3>
            <p>끌어 놓거나 클릭하세요.</p>
            <button
              v-for="(label, t) in labels"
              draggable="true"
              :style="{ '--tone': colors[t] }"
              @dragstart="$event.dataTransfer?.setData('text/plain', t)"
              @click="add(t)"
            >
              <component :is="icons[t]" />{{ label }}
            </button>
            <hr />
            <h4>설계 예제</h4>
            <button @click="deliveryExample">승인·반려 통보</button
            ><button @click="example">삭제 시 추가 합의</button>
            <p>금칙어·이음동의어는 단어 결재선을 따릅니다.</p>
          </section>
          <div class="workspace">
            <div ref="panel" class="scroller">
              <div
                :style="{
                  width: width * zoom + 'px',
                  height: height * zoom + 'px',
                  overflow: 'hidden',
                }"
              >
                <div
                  ref="board"
                  class="board"
                  :inert="preview"
                  :style="{
                    width: width + 'px',
                    height: height + 'px',
                    transform: 'scale(' + zoom + ')',
                  }"
                  @pointermove="move"
                  @pointerup="up"
                  @pointercancel="
                    drag = null;
                    wire = null;
                  "
                  @pointerdown.self="
                    selected = '';
                    wire = null;
                  "
                  @dragover.prevent
                  @drop.prevent="drop"
                >
                  <svg :width="width" :height="height" class="lines">
                    <defs>
                      <marker
                        id="wfArrow"
                        orient="auto"
                        markerWidth="8"
                        markerHeight="8"
                        refX="5"
                        refY="3"
                      >
                        <path d="M0 0L6 3L0 6Z" fill="#637999" />
                      </marker>
                    </defs>
                    <g v-for="e in edges" :key="e.n.id + e.k">
                      <path
                        :d="e.d"
                        fill="none"
                        :stroke="
                          trail.some((t) => t.id === e.n.id && t.port === e.k)
                            ? '#157662'
                            : e.k === 'alt'
                              ? '#c67480'
                              : e.n.id === selected
                                ? '#346de0'
                                : '#8195b0'
                        "
                        :stroke-width="
                          trail.some((t) => t.id === e.n.id && t.port === e.k)
                            ? 4
                            : 2
                        "
                        marker-end="url(#wfArrow)"
                      />
                      <path
                        :d="e.d"
                        fill="none"
                        stroke="transparent"
                        stroke-width="12"
                        class="hit"
                        @dblclick="clearEdge(e.n, e.k)"
                      >
                        <title>더블클릭으로 연결 해제</title>
                      </path>
                    </g>
                    <path
                      v-if="wire && byId(wire.id)"
                      :d="path(byId(wire.id)!, wire.key, cursor, true)"
                      stroke="#336ad3"
                      stroke-dasharray="5 4"
                      stroke-width="2"
                      fill="none"
                    />
                  </svg>
                  <div
                    v-for="n in steps"
                    :key="n.id"
                    :data-node="n.id"
                    class="wfNode"
                    :class="{
                      diamond: n.type === 'BRANCH',
                      chosen: !preview && selected === n.id,
                      muted: trail.length && !trail.some((t) => t.id === n.id),
                      lit: trail.some((t) => t.id === n.id),
                      linkable: wire && wire.id !== n.id && n.type !== 'START',
                    }"
                    :style="{
                      left: n.x + 'px',
                      top: n.y + 'px',
                      '--tone': colors[n.type],
                    }"
                    @pointerdown.stop="down(n, $event)"
                  >
                    <div :title="n.label">
                      <component
                        v-if="n.type !== 'BRANCH'"
                        :is="icons[n.type]"
                      /><strong>{{ n.label || labels[n.type] }}</strong>
                    </div>
                    <small v-if="human(n)"
                      >{{ labels[n.type] }} · {{ rules[n.rule] }} ·
                      {{ candidates(n).length }}명</small
                    >
                    <small
                      v-else-if="n.type === 'BRANCH'"
                      :title="
                        [
                          fields[n.field],
                          ops[n.op],
                          choices[n.field]?.[n.value] || n.value,
                        ].join(' ')
                      "
                      >{{ fields[n.field] }} {{ ops[n.op] }}
                      {{ choices[n.field]?.[n.value] || n.value }}</small
                    >
                    <small v-else-if="isMessage(n.type)"
                      >{{ labels[n.type] }} ·
                      {{
                        n.actors.map(display).join(", ") || "수신자 선택"
                      }}</small
                    ><small v-else>{{
                      n.type === "START"
                        ? "신청서 접수"
                        : n.type === "DONE"
                          ? "표준사전 반영"
                          : "사유와 함께 반환"
                    }}</small>
                    <button
                      v-for="k in ports(n)"
                      class="port"
                      :class="[k, { unwired: !n[k] }]"
                      :title="portName(n, k) + ' 경로 연결'"
                      @pointerdown.stop.prevent="startWire(n, k, $event)"
                    >
                      <span>{{ portName(n, k) }}</span>
                    </button>
                  </div>
                </div>
              </div>
            </div>
            <div class="tip">
              <MousePointer2 />{{
                preview
                  ? "시험값을 입력하고 경로 확인을 누르세요. 실제 신청은 생성되지 않습니다."
                  : wire
                    ? "연결할 단계를 선택하세요. Esc로 취소합니다."
                    : "색상 점을 다음 단계로 드래그하세요. 연결선을 더블클릭하면 해제됩니다."
              }}
            </div>
          </div>
          <section class="inspect">
            <div v-if="preview" @change="trail = []" @input="trail = []">
              <h3>경로 미리보기</h3>
              <label class="field" v-for="f in testFields"
                >{{ fields[f] }}
                <select
                  v-if="f === 'applicant'"
                  v-model="facts.applicant"
                  @change="
                    facts.dept =
                      env.people.find((p) => p.login === facts.applicant)
                        ?.dept || ''
                  "
                >
                  <option value="">선택 안 함</option>
                  <option
                    v-for="p in env.people.filter(
                      (p) => p.requests?.split(',').includes(div),
                    )"
                    :value="p.login"
                  >
                    {{ p.display_nm }} ({{ p.login }})
                  </option>
                </select>
                <select v-else-if="choices[f]" v-model="facts[f]">
                  <option v-for="(label, key) in choices[f]" :value="key">
                    {{ label }}
                  </option>
                </select>
                <input
                  v-else
                  v-model="facts[f]"
                  :type="f === 'length' ? 'number' : 'text'"
              /></label>
              <h4>단계별 가정</h4>
              <label class="field" v-for="s in steps.filter(human)"
                >{{ s.label
                }}<select v-model="decisions[s.id]">
                  <option value="APPROVE">{{ labels[s.type] }}</option>
                  <option value="REJECT">반려</option>
                </select></label
              >
              <button class="primary" @click="simulate">경로 확인</button>
              <div v-for="(t, i) in trail" class="routeRow">
                <b>{{ i + 1 }}. {{ t.label }} · {{ t.action }}</b
                ><small v-if="t.owners.length">{{
                  t.owners.map((u) => display("USER:" + u)).join(", ")
                }}</small>
              </div>
            </div>
            <template v-else-if="active"
              ><div class="tools">
                <h3>{{ labels[active.type] }} 설정</h3>
                <button class="stretchRight" title="단계 삭제" @click="remove">
                  <Trash2 />
                </button>
              </div>
              <div
                @beforeinput.capture="remember"
                @pointerdown.capture="
                  ($event.target as HTMLElement).closest('select') && remember()
                "
              >
                <label class="field"
                  >단계명<input v-model="active.label" maxlength="60"
                /></label>
                <template v-if="human(active) || isMessage(active.type)"
                  ><template v-if="human(active)">
                    <label class="field"
                      >처리 기준<select v-model="active.rule">
                        <option v-for="(v, k) in rules" :value="k">
                          {{ v }}
                        </option>
                      </select></label
                    >
                    <p>한 명이라도 반려하면 반려 경로를 따릅니다.</p>
                    <h4>
                      결재 후보 · OR {{ candidates(active).length }}명
                    </h4>
                  </template>
                  <template v-else>
                    <label class="field"
                      >제목<input
                        v-model="active.subject"
                        maxlength="150"
                        placeholder="[표준관리] {항목명} · {결과}"
                    /></label>
                    <label class="field"
                      >내용<textarea
                        v-model="active.body"
                        maxlength="2000"
                        placeholder="비우면 항목명과 결과를 자동으로 넣습니다."
                      />
                    </label>
                    <p>사용 가능한 값</p>
                    <div class="tags">
                      <button
                        v-for="t in [
                          '항목명',
                          '결과',
                          '신청자',
                          '처리자',
                          '사유',
                          '신청번호',
                          '단계명',
                        ]"
                        @click="
                          remember();
                          active.body = (active.body || '') + '{' + t + '}';
                        "
                      >
                        {{ "{" + t + "}" }}
                      </button>
                    </div>
                    <h4>수신자</h4>
                    <label class="recipient"
                      ><input
                        type="checkbox"
                        :checked="active.actors.includes('APPLICANT')"
                        @change="toggleActor('APPLICANT')"
                      />신청자 본인</label
                    >
                  </template>
                  <div class="tags">
                    <button
                      v-for="a in active.actors"
                      @click="
                        remember();
                        active.actors = active.actors.filter((x) => x !== a);
                      "
                    >
                      {{ display(a) }} ×
                    </button>
                  </div>
                  <div class="tools pickTabs">
                    <button
                      v-for="(v, k) in tabs"
                      :class="{ picked: actorType === k }"
                      @click="
                        actorType = k;
                        search = '';
                      "
                    >
                      {{ v }}
                    </button>
                  </div>
                  <input
                    class="filter"
                    placeholder="이름 또는 부서 검색"
                    v-model="search"
                    @beforeinput.stop
                  />
                  <div class="options">
                    <label v-for="o in visibleOptions" :key="o.id"
                      ><input
                        type="checkbox"
                        :checked="active.actors.includes(o.id)"
                        @change="toggleActor(o.id)"
                      /><span
                        >{{ o.name }}<small>{{ o.info }}</small></span
                      ></label
                    >
                    <p v-if="!visibleOptions.length">등록된 대상이 없습니다.</p>
                  </div>
                  <p v-if="human(active)">중복과 신청자 본인은 제외합니다.</p>
                  <p v-else>
                    선택한 수신자에게 한 번씩 통보합니다. 메일과 메신저는
                    환경설정의 발송 관리에서 연락처와 서버 상태를 확인하세요.
                  </p>
                </template>
                <template v-if="active.type === 'BRANCH'">
                  <label class="field"
                    >분기 항목<select
                      v-model="active.field"
                      @change="
                        active.op = 'EQ';
                        active.value =
                          Object.keys(choices[active.field] || {})[0] || '';
                      "
                    >
                      <option v-for="(v, k) in fields" :value="k">
                        {{ v }}
                      </option>
                    </select></label
                  >
                  <label class="field"
                    >연산자<select v-model="active.op">
                      <option
                        v-for="k in [
                          'EQ',
                          'NE',
                          ...(active.field === 'length'
                            ? ['GE', 'LT']
                            : choices[active.field]
                              ? []
                              : ['HAS']),
                        ]"
                        :value="k"
                      >
                        {{ ops[k] }}
                      </option>
                    </select></label
                  >
                  <label class="field"
                    >비교값<select
                      v-if="choices[active.field]"
                      v-model="active.value"
                    >
                      <option
                        v-for="(v, k) in choices[active.field]"
                        :value="k"
                      >
                        {{ v }}
                      </option></select
                    ><input v-else v-model="active.value" maxlength="100"
                  /></label>
                  <p>
                    신청 시점의 값으로 판단합니다. 다음 분기 단계를 연결해
                    조건을 조합할 수 있습니다.
                  </p>
                </template>
                <p v-if="terminal(active.type)">
                  종료 후 메일·메신저·앱 알림을 순서대로 연결할 수 있습니다.
                </p>
                <label class="field" v-for="k in ports(active)"
                  >{{ portName(active, k) }} 경로<select v-model="active[k]">
                    <option value="">
                      {{
                        terminal(active.type)
                          ? "추가 통보 없음"
                          : isMessage(active.type)
                            ? "종료 뒤라면 여기서 끝내기"
                            : "연결할 단계 선택"
                      }}
                    </option>
                    <option
                      v-for="s in steps.filter(
                        (s) =>
                          s.id !== selected &&
                          s.type !== 'START' &&
                          (!active ||
                            !terminal(active.type) ||
                            isMessage(s.type)),
                      )"
                      :value="s.id"
                    >
                      {{ s.label }} · {{ labels[s.type] }}
                    </option>
                  </select></label
                >
              </div> </template
            ><template v-else
              ><h3>단계 속성</h3>
              <p>
                캔버스의 단계를 선택하면 결재 후보, 조건과 다음 경로를 편집할 수
                있습니다.
              </p></template
            >
          </section>
        </div>
      </template>
    </dialog></Teleport
  >
</template>
<style scoped lang="scss">
dialog.designer[open] {
  width: 97vw;
  height: 94vh;
  max-width: 1680px;
  max-height: 96vh;
  margin: auto;
  display: flex;
  flex-direction: column;
  padding: 0;
  overflow: hidden;
  color: #22334c;
  border: none;
  border-radius: 12px;
  background: white;
  box-shadow: 0 24px 96px #10243a4d;
}
.designer::backdrop {
  background: #142c4f55;
}
.wfTop,
.wfBar,
.tools,
.tip {
  display: flex;
  align-items: center;
  gap: 8px;
}
.wfTop,
.wfBar {
  border-bottom: 1px solid #dce4ee;
  padding: 12px 18px;
  flex-wrap: wrap;
}
.wfBar {
  padding: 9px 18px;
  background: #f9fbfe;
  font-size: 12px;
}
.wfTop h2 {
  margin: 0 20px 0 0;
  font-size: 17px;
}
.wfTop h2 svg {
  color: #325ccd;
}
.stretch {
  flex: 1;
}
.stretchRight {
  margin-left: auto;
}
button.picked {
  color: #2958ba;
  border-color: #adc5f4;
  background: #ecf3ff;
}
.wfMessage {
  padding: 8px 18px;
  color: #096848;
  background: #ebfbf3;
}
.wfMessage.failed {
  color: #af2940;
  background: #fff1f0;
}
.wfBody,
.partyPage {
  min-height: 0;
  display: grid;
  flex: 1;
  grid-template-columns: 170px minmax(0, 1fr) 296px;
}
section {
  overflow: auto;
  padding: 15px;
  min-width: 0;
  display: block;
}
.palette {
  border-right: 1px solid #dce4ee;
}
.inspect {
  border-left: 1px solid #dce4ee;
}
h3,
h4 {
  margin: 5px 0 12px;
  font-size: 14px;
}
h4 {
  font-size: 13px;
  margin: 16px 0 8px;
}
p,
small {
  font-size: 12px;
  color: #63748e;
  line-height: 1.55;
}
hr {
  border: none;
  border-top: 1px solid #dce4ee;
  margin: 20px 0;
}
.palette button {
  margin-bottom: 9px;
  width: 100%;
  justify-content: flex-start;
  height: 38px;
  gap: 11px;
}
.palette button[draggable] {
  cursor: grab;
}
.palette svg {
  color: var(--tone);
}
.workspace {
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.scroller {
  flex: 1;
  overflow: auto;
  background: #f7f9fd;
}
.board {
  position: relative;
  transform-origin: 0 0;
  background: radial-gradient(#d3ddec 1px, transparent 1px) 0 0 / 20px 20px;
  user-select: none;
  touch-action: none;
}
svg.lines {
  position: absolute;
  inset: 0;
  pointer-events: none;
  width: 100%;
  height: 100%;
}
.hit {
  pointer-events: stroke;
  cursor: pointer;
}
.hit:hover {
  stroke: #547fe43d;
}
.tip {
  background: #eef3fa;
  border-top: 1px solid #dce4ee;
  padding: 10px 14px;
  font-size: 12px;
  color: #466080;
}
.wfNode {
  cursor: grab;
  position: absolute;
  width: 164px;
  height: 76px;
  padding: 13px 11px;
  border: 1px solid #ccd7e6;
  border-left: 4px solid var(--tone);
  background: white;
  box-shadow: 0 3px 8px #253b5c10;
  border-radius: 9px;
}
.wfNode.muted {
  opacity: 0.35;
}
.wfNode.lit {
  outline: 2px solid #16836c;
  outline-offset: 2px;
}
.routeRow {
  padding: 10px 5px;
  border-bottom: 1px solid #dde5ee;
  font-size: 13px;
  color: #176858;
}
.routeRow small {
  display: block;
}
.wfNode.chosen {
  outline: 2px solid var(--tone);
  outline-offset: 2px;
}
.wfNode.linkable {
  outline: 2px dashed #9eb9e9;
  cursor: crosshair;
}
.wfNode > div {
  display: flex;
  align-items: center;
  color: var(--tone);
  gap: 7px;
  margin-bottom: 7px;
}
.wfNode svg {
  flex-shrink: 0;
}
.wfNode strong,
.wfNode small {
  display: block;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
button.port {
  position: absolute;
  width: 15px;
  height: 15px;
  padding: 0;
  border-radius: 50%;
  background: var(--tone);
  border: 2px solid white;
  box-shadow: 0 0 0 1px var(--tone);
  cursor: crosshair;
}
button.port.alt {
  --tone: #bb4253;
  left: calc(50% - 9px);
  bottom: -8px;
}
button.port.next {
  right: -8px;
  top: calc(50% - 7px);
}
button.port.unwired {
  background: white;
  border-color: var(--tone);
}
button.port:hover {
  box-shadow: 0 0 0 4px #93aff8;
}
.port span {
  position: absolute;
  background: #f7f9fd;
  color: var(--tone);
  font-size: 11px;
  pointer-events: none;
}
.next span {
  left: 9px;
  bottom: 9px;
}
.alt span {
  left: 16px;
  top: 9px;
}
.field {
  display: grid;
  gap: 5px;
  font-weight: 600;
  font-size: 12px;
  margin: 11px 0;
}
.field input,
.field select,
.filter {
  width: 100%;
  min-width: 0;
  font-weight: 400;
}
.pickTabs {
  gap: 3px;
  margin: 7px 0;
}
.pickTabs button {
  flex: 1;
  padding: 0 4px;
  font-size: 12px;
  height: 29px;
}
.tags {
  display: flex;
  gap: 4px;
  flex-wrap: wrap;
}
.tags button {
  padding: 4px 7px;
  font-size: 12px;
  color: #305fba;
  height: auto;
  white-space: normal;
  background: #eff5ff;
}
.options {
  max-height: 170px;
  border-bottom: 1px solid #dce4ee;
  overflow: auto;
}
.options label,
.memberGrid label {
  display: flex;
  align-items: center;
  gap: 9px;
  font-size: 13px;
  padding: 6px;
  cursor: pointer;
}
.options label:hover,
.memberGrid label:hover {
  background: #f2f6ff;
}
label small {
  display: block;
}
input[type="checkbox"] {
  width: 15px;
  height: 15px;
}
.partyPage {
  grid-template-columns: 310px 1fr;
}
.partyPage section {
  padding: 24px;
}
.partyPage section:first-child {
  background: #f5f8fc;
}
.memberGrid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(195px, 1fr));
  border: 1px solid #dce4ee;
  padding: 8px;
  margin-bottom: 18px;
}
.entry {
  width: 100%;
  justify-content: space-between;
  margin-top: 8px;
}
.field textarea {
  height: 86px;
  resize: vertical;
  padding: 7px;
  font-weight: 400;
}
.recipient {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 13px;
  margin-bottom: 9px;
}
.wfNode.diamond {
  border: 0;
  box-shadow: none;
  background: transparent;
  outline: none;
  isolation: isolate;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 0;
  --rim: var(--tone);
  &::before,
  &::after {
    content: "";
    position: absolute;
    inset: -22px 0;
    clip-path: polygon(50% 0, 100% 50%, 50% 100%, 0 50%);
    z-index: -1;
    background: var(--rim);
  }
  &::after {
    inset: -19px 4px;
    background: #fffaf0;
  }
  &.lit {
    --rim: #16836c;
  }
  &.chosen::after,
  &.lit::after,
  &.linkable::after {
    inset: -16px 8px;
  }
  &.linkable {
    --rim: #547fe4;
  }
  > div {
    margin: 0 0 3px;
    max-width: 112px;
    font-size: 13px;
  }
  small {
    margin: 0;
    max-width: 104px;
    font-size: 11px;
    text-align: center;
  }
  button.port.alt {
    bottom: -29px;
    left: calc(50% - 7px);
  }
}
</style>
