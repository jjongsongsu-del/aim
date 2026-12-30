<script setup lang="ts">
import ReviewItem from "./ReviewItem.vue";
import RequestRoute from "./RequestRoute.vue";
import CustomSection from "./CustomSection.vue";
import { computed, ref, watch } from "vue";
import {
  Layers, Inbox, CircleX, FilePenLine, Trash2, X, ArrowRight,
  ListChecks,
  RefreshCw,
  ChevronRight,
  ChevronLeft,
  FileText,
  Plus,
  Clock3,
  CheckCircle2,
  Search,
} from "lucide-vue-next";
import { useSession } from "./session";
import { kinds, requestName, type Row } from "./catalog";
import SheetTrail from "./SheetTrail.vue";
import SheetHistory from "./SheetHistory.vue";
import RetrySheet from "./RetrySheet.vue";
import ChangeComparison from "./ChangeComparison.vue";
import { type Line, useSheetSelection } from "./sheetSelection";
const metrics = [
  {
    key: "resubmitted",
    title: "재신청",
    hint: "이 신청서에서 한 번 이상 다시 제출된 항목입니다. 여러 번 제출해도 한 건으로 집계합니다.",
  },
  {
    key: "final_approved",
    title: "최종 승인",
    hint: "최초 승인과 재신청 후 승인된 항목을 포함합니다.",
  },
  {
    key: "unretried",
    title: "반려 후 미재신청",
    hint: "마지막 반려 이후 다시 제출하지 않은 항목입니다. 작성 중인 초안도 포함합니다.",
  },
  {
    key: "progressing",
    title: "결재 진행",
    hint: "최신 제출 건이 결재 대기 또는 결재 중인 항목입니다.",
  },
  {
    key: "final_withdrawn",
    title: "철회",
    hint: "최신 제출 건이 철회된 항목입니다.",
  },
] as const;
type Metric = (typeof metrics)[number]["key"];
const metric = ref<Metric>();
const metricTitle = computed(
  () => metrics.find((x) => x.key === metric.value)?.title,
);
function matches(r: Line, key: Metric) {
  switch (key) {
    case "resubmitted":
      return r.outcome?.anchor !== r.reqId;
    case "final_approved":
      return ["APPROVED", "EXPIRED"].includes(r.statusCd);
    case "unretried":
      return r.statusCd === "REJECTED";
    case "progressing":
      return pending(r);
    case "final_withdrawn":
      return r.statusCd === "WITHDRAWN";
  }
}
type Sheet = {
  divisions?: string;
  typeName?:string; lineName?:string;
  outcomes?: Record<Metric, number>;
  id?: number;
  legacy?: string;
  draft?: string;
  resubmission?: boolean;
  revision?: string;
  title: string;
  applicant: string;
  created: string;
  total: number;
  approved: number;
  rejected: number;
  waiting: number;
  withdrawn: number;
};
type Step = {
  req_id: string;
  step_no: number;
  step_nm: string;
  step_type: string;
  owner_id: string;
  display_nm: string;
  decision: string;
  decided_at: string;
  active: boolean;
};
import type { RetrySave } from "./sheetSelection";
type Detail = {
  unavailable?: number;
  retry?: RetrySave;
  header?: { note: string;requestType?:string;lineId?:string;typeName?:string;lineName?:string };
  rows: Line[];
  steps: Step[];
};
const props = defineProps<{
  review: boolean;
  revision: number;
  initial?: number | string;
  initialStatus?: string;
}>();
const emit = defineEmits<{
  open: [id?: number | string,itemIds?:string[]];
  edit: [r: Row];
  work: [];
  create: [];
}>();
const api = useSession(),
  sheets = ref<Sheet[]>([]),
  current = ref<Sheet>(),
  detail = ref<Detail>(),
  focus = ref<Line>();
const query = ref(""),
  filter = ref(""),
  status = ref(props.initialStatus || (props.review?"":"active")),
  page = ref(0),
  err = ref(""),
  loading = ref(false);
const key = (s: Sheet) => s.draft || s.legacy || String(s.id);
const kind = (s: Sheet) => (s.resubmission ? "재신청" : "일반 신청");
const date = (v?: string) =>
  v
    ? new Date(v)
        .toLocaleString("sv-SE", { timeZone: "Asia/Seoul" })
        .slice(0, 16)
    : "–";
type QueueItem=Pick<Line,"reqId"|"wordNm"|"stdDivCd"|"engAbbrNm"|"targetTypeCd"|"applyType"|"applyDtm">&{infoType?:string};
const modal=ref<HTMLDialogElement>(),queue=ref<QueueItem[]>([]),checked=ref<string[]>([]);
const groupFilter=ref("");
const keyword=computed(()=>query.value.trim().toLowerCase());
const queued=computed(()=>queue.value.filter(r=>(!api.standard||api.standard===r.stdDivCd)&&
  [requestName(r),r.engAbbrNm,kinds[r.targetTypeCd],types[r.applyType]].join(" ").toLowerCase().includes(keyword.value)));
const waitingItems=computed(()=>queued.value.filter(r=>!groupFilter.value||r.targetTypeCd===groupFilter.value));
const allChecked=computed(()=>!!waitingItems.value.length&&waitingItems.value.every(r=>checked.value.includes(r.reqId)));
function toggleQueue(){
 const ids=new Set(checked.value);
 for(const r of waitingItems.value)if(allChecked.value)ids.delete(r.reqId);else ids.add(r.reqId);
 checked.value=[...ids];
}
async function removeQueue(){
 const items=queue.value.filter(r=>checked.value.includes(r.reqId));
 if(!items.length||acting.value||!confirm("선택한 신청대기 "+items.length+"건을 삭제할까요? 임시저장 신청서에서도 해당 항목이 제외됩니다."))return;
 acting.value=true;feedback.value=failure.value="";
 try{
   await api.call("sheets/queue/delete",Object.fromEntries(items.map(r=>[r.reqId,r.applyDtm])));
   checked.value=[];await refresh();feedback.value="신청대기 "+items.length+"건을 삭제했습니다.";
 }catch(e){failure.value=(e as Error).message}finally{acting.value=false}
}
async function editQueue(r:QueueItem){
 try{
   const data=await api.call("sheets/drafts");
   const item=data.rows.find((x:Line)=>x.reqId===r.reqId);
   if(!item||!data.selected.includes(r.reqId))throw Error("신청대기 목록이 변경되었습니다. 새로고침하세요.");
   emit("edit",{...item,staged:true});
 }catch(e){failure.value=(e as Error).message}
}
const requestStates=[
 {code:"queue",icon:Inbox},
 {code:"draft",icon:FilePenLine},
 {code:"rejected",icon:CircleX},
 {code:"waiting",icon:Clock3},
] as const;
const sheetStatus=(s:Sheet)=>s.draft?"draft":s.waiting?"waiting":s.rejected?"rejected":s.withdrawn===s.total?"withdrawn":"done";
const scoped=computed(()=>sheets.value.filter(s=>
 (props.review||requestStates.some(item=>item.code===sheetStatus(s)))&&
 (!api.standard||!s.divisions||s.divisions.split(",").includes(api.standard))&&
 [s.title,s.applicant,s.typeName,s.lineName,kind(s),s.draft?"임시저장":s.id?"#"+s.id:"단건"].join(" ").toLowerCase().includes(keyword.value)
));
const labels={draft:"임시저장",waiting:props.review?"결재 진행":"검토중",rejected:"반려",done:"처리완료",withdrawn:"철회",queue:"신청대기"};
const counters=computed(()=>requestStates.map(({code,icon})=>({
 code,icon,label:labels[code],
 value:code==="queue"?queued.value.length:scoped.value.filter(s=>sheetStatus(s)===code).length
})));
const filtered=computed(()=>scoped.value.filter(s=>{
 switch(status.value){
  case "":
  case "active":return true;
  case "unretried":return !!s.outcomes?.unretried;
  case "included":return !!s.rejected;
  default:return sheetStatus(s)===status.value;
 }
}));
const size=25;
const showQueue=computed(()=>!props.review&&status.value==="queue");
const pageCount=computed(()=>Math.max(1,Math.ceil((showQueue.value?waitingItems.value.length:filtered.value.length)/size)));
const queuePage=computed(()=>waitingItems.value.slice(page.value*size,(page.value+1)*size));
const summaryQueue=computed(()=>!props.review&&["active",""].includes(status.value)&&page.value===0&&!!queued.value.length);
const reasons=ref<Record<string,string>>({});
const reasonFor=(id:string)=>reasons.value[id]?.trim()||reason.value.trim();
function applyReason(){
 if(!reason.value.trim())return;
 if(picked.value.some(r=>reasons.value[r.reqId]?.trim())&&!confirm("선택한 항목의 개별 반려 사유를 일괄 사유로 바꿀까요?"))return;
 for(const r of picked.value)reasons.value[r.reqId]=reason.value.trim();
}
function closeDetail(){
 if(acting.value)return;
 modal.value?.close();
 selection++;reason.value="";reasons.value={};selected.value=[];filter.value="";
 current.value=undefined;detail.value=undefined;focus.value=undefined;
}
async function openDetail(s:Sheet,count?:Metric){
 if(s.draft&&!s.resubmission){emit("open",s.draft);return;}
 if(s.draft){
   await select(s);
   if(current.value===s&&picked.value.length&&!err.value){retrying.value=true;return;}
 }
 if(!modal.value?.open)modal.value?.showModal();
 if(!s.draft)await select(s,count ?? (status.value==="unretried" ? "unretried" : undefined));
}

const visible = computed(() =>
  filtered.value.slice(page.value * size, (page.value + 1) * size),
);
const trailLines = computed(() =>
  rows.value.map((r) => (r.outcome ? { ...r, reqId: r.outcome.anchor } : r)),
);
const lines = computed(
  () =>
    rows.value.filter(
      (r) => !filter.value || r.targetTypeCd === filter.value,
    ) || [],
);
const steps = computed(() => {
  const result = new Map<string, Step[]>();
  for (const t of detail.value?.steps || []) {
    if (!result.has(t.req_id)) result.set(t.req_id, []);
    result.get(t.req_id)!.push(t);
  }
  return result;
});
const route = (r: Row) => steps.value.get(r.reqId!) || [];
const owner = (t: Step) => t.display_nm || t.owner_id;
const stepName = (t: Step) =>
  t.step_nm || (t.step_type === "AGREE" ? "합의" : "승인");
const action = (t: Step) =>
  t.active
    ? "결재 대기"
    : t.decision === "APPROVE"
      ? t.step_type === "AGREE"
        ? "합의"
        : "승인"
      : t.decision === "REJECT"
        ? "반려"
        : t.decision === "SKIP"
          ? "생략"
          : focus.value && pending(focus.value)
            ? "예정"
            : "종료";
const pending = (r: Row) => ["APPLIED", "IN_REVIEW"].includes(r.statusCd);
const state: Record<string, string> = {
  TEMP: "임시저장",
  APPLIED: "결재 대기",
  IN_REVIEW: "결재 중",
  APPROVED: "승인",
  EXPIRED: "삭제 승인",
  REJECTED: "반려",
  WITHDRAWN: "철회",
};
const types: Record<string, string> = {
  NEW: "신규",
  UPDATE: "변경",
  DELETE: "삭제",
};
function stage(r: Row) {
  if (r.statusCd === "TEMP") return "작성 중";
  const turns = route(r).filter((t) => t.active);
  return turns.length
    ? turns[0].step_no +
        "단계 " +
        stepName(turns[0]) +
        " · " +
        turns.map(owner).join(", ")
    : r.processor || "–";
}
const selected = ref<string[]>([]),
  reason = ref(""),
  acting = ref(false),
  feedback = ref(""),
  failure = ref("");
const rows = computed(() =>
  (detail.value?.rows || []).filter(
    (r) => !metric.value || (matches(r, metric.value) &&
       (status.value!=="unretried"||metric.value!=="unretried"||
         (api.requestDivisions.includes(r.stdDivCd)&&(!api.standard||api.standard===r.stdDivCd)))),
  ),
);
const retrying = ref(false);
const combinedDraft = computed(
  () =>
    !metric.value &&
    !current.value?.draft &&
    !!detail.value?.retry?.data?.items.some(
      (item) => !rows.value.some((r) => r.reqId === item.origin),
    ),
);
const selectable = computed(
  () =>
    props.review ||
    ((!metric.value || metric.value === "unretried") &&
      !combinedDraft.value &&
      !current.value?.draft &&
      rows.value.some((r) => r.statusCd === "REJECTED" && !r.retried)),
);
const eligible = (r: Line) =>
  props.review
    ? pending(r) && !!r.myOrderSeq
    : api.requestDivisions.includes(r.stdDivCd) && r.statusCd === "REJECTED" && !r.retried;
async function submitted(id: number) {
  retrying.value = false;
  retrySaved = false;
  await refresh(id);
  feedback.value = "신청서 #" + id + " 재신청 완료";
}
const { group, picked, needed, dependent, include, all, toggle } =
  useSheetSelection(rows, lines, selected, eligible);
const approvalLabel = computed(() =>
  picked.value.length && picked.value.every((r) => r.stepType === "AGREE")
    ? "합의"
    : picked.value.some((r) => r.stepType === "AGREE")
      ? "합의·승인"
      : "승인",
);
const brief = (list: Line[]) =>
  list
    .map(
      (r) =>
        kinds[r.targetTypeCd] +
        " " +
        r.wordNm +
        (!eligible(r)
          ? " (" + (pending(r) ? "다른 결재자" : state[r.statusCd]) + ")"
          : ""),
    )
    .join(", ");
async function decide(reject: boolean) {
  const sheet = current.value,
    list = picked.value;
  if (
    acting.value ||
    loading.value ||
    !sheet ||
    !list.length ||
    list.some((r) => !eligible(r))
  )
    return;
  const label = reject ? "반려" : approvalLabel.value;
  const action = reject ? "REJECT" : "APPROVE",
    comment = reject ? reasonFor(list[0].reqId) : "";
  if (
    reject
      ? list.some(r=>!reasonFor(r.reqId)) || dependent.value.some(eligible)
      : needed.value.length > 0
  )
    return;
  const summary = list
    .slice(0, 8)
    .map(
      (r) =>
        kinds[r.targetTypeCd] +
        " · " +
        r.wordNm +
        " (" +
        types[r.applyType] +
        ")",
    )
    .join("\n");
  if (
    !confirm(
      sheet.title +
        " · " +
        list.length +
        "건을 " +
        label +
        " 처리할까요?\n\n" +
        summary +
        (list.length > 8 ? "\n외 " + (list.length - 8) + "건" : "") +
        (reject ? "\n\n"+list.slice(0,8).map(r=>requestName(r)+" · "+reasonFor(r.reqId)).join("\n") : ""),
    )
  )
    return;
  acting.value = true;
  failure.value = "";
  feedback.value = "";
  try {
    if (sheet.legacy)
      await api.call("approval/requests/" + sheet.legacy + "/process", {
        action,
        rejectReason: comment,
        stepNo: list[0].myOrderSeq,
      });
    else
      await api.call("sheets/" + sheet.id + "/process", {
        action,
        reason: reason.value.trim(),
        reasons:reject?Object.fromEntries(list.map(r=>[r.reqId,reasonFor(r.reqId)])):undefined,
        ids: list.map((r) => r.reqId),
        steps: Object.fromEntries(list.map((r) => [r.reqId, r.myOrderSeq])),
      });
    selected.value = [];
    reason.value = "";
    await refresh();
    feedback.value =
      sheet.title + " · " + list.length + "건 " + label + " 처리 완료";
  } catch (e) {
    failure.value = (e as Error).message;
  } finally {
    acting.value = false;
  }
}
let selection = 0;
async function select(s?: Sheet, count?: Metric) {
  metric.value = count;
  const id = ++selection;
  reasons.value={};
  selected.value = [];
  reason.value = "";
  failure.value = "";
  feedback.value = "";
  current.value = s;
  detail.value = undefined;
  focus.value = undefined;
  filter.value = "";
  err.value = "";
  if (!s) return;
  try {
    const data: Detail =
      count || (s.draft && s.resubmission && s.id)
        ? await api.call(
            "sheets/outcomes?" +
              (s.legacy ? "legacy=" + s.legacy : "sheet=" + s.id),
          )
        : await api.call(
            "sheets/" +
              (s.draft && !s.resubmission
                ? "forms/" + s.draft
                : s.legacy
                  ? "legacy/" + s.legacy
                  : s.id),
          );
    if (id !== selection) return;
    if (s.draft && s.resubmission) {
      const saved = data.retry?.data;
      if (!saved || saved.revision !== s.revision)
        throw Error(
          "재신청 초안이 변경되었습니다. 신청 현황을 새로고침하세요.",
        );
      const items = new Set(saved.items.map((i) => i.origin));
      data.rows = data.rows.filter((r) => items.has(r.reqId) && eligible(r));
      data.unavailable = items.size - data.rows.length;
      data.header = { note: saved.note,requestType:saved.requestType,lineId:saved.lineId };
    }
    detail.value = data;
    if (data.unavailable)
      feedback.value =
        "이미 제출되었거나 사용할 수 없는 " +
        data.unavailable +
        "건을 제외했습니다.";
    const draft =
      !props.review && (!count || count === "unretried") && !combinedDraft.value
        ? data.retry?.data
        : undefined;
    if (draft) {
      const ids = new Set(draft.items.map((i) => i.origin));
      selected.value = data.rows
        .filter((r) => eligible(r) && ids.has(r.reqId))
        .map((r) => r.reqId);
      if (!s.draft && selected.value.length)
        feedback.value =
          "재신청 임시저장 · " + selected.value.length + "건을 불러왔습니다.";
    }
    focus.value =
      rows.value.find((r) => r.reqId === draft?.active) ||
      rows.value.find((r) => r.myOrderSeq) ||
      rows.value[0];
  } catch (e) {
    if (id === selection) err.value = (e as Error).message;
  }
}
let retrySaved = false;
async function closeRetry() {
  retrying.value = false;
  if (retrySaved) {
    retrySaved = false;
    await refresh();
  }
}
const savedNames = computed(
  () =>
    new Map(detail.value?.retry?.data?.items.map((i) => [i.origin, i.wordNm])),
);
function displayName(row: Line) {
  return current.value?.draft && current.value.resubmission
    ? savedNames.value.get(row.reqId) || row.wordNm
    : requestName(row);
}
async function removeDraft() {
  const s = current.value;
  if (
    !s?.draft ||
    acting.value ||
    !confirm(
      s.resubmission
        ? "재신청 초안과 그 안의 수정 내용을 삭제할까요? 원 신청서와 반려 이력은 유지됩니다."
        : "이 임시저장 신청서를 삭제할까요? 단어·도메인·코드·용어 작업은 유지됩니다.",
    )
  )
    return;
  acting.value = true;
  try {
    await api.call(
      (s.resubmission ? "sheets/retry-draft/" : "sheets/forms/") +
        s.draft +
        "/delete",
      {
        revision: s.revision,
      },
    );
    await refresh();
    feedback.value = s.resubmission
      ? "재신청 초안을 삭제했습니다. 원 신청서와 반려 이력은 유지됩니다."
      : "임시저장 신청서를 삭제했습니다. 신청대기 항목은 유지됩니다.";
  } catch (e) {
    failure.value = (e as Error).message;
  } finally {
    acting.value = false;
  }
}
async function refresh(initial?: number | string) {
  const previous = initial
    ? String(initial)
    : current.value && key(current.value);
  loading.value = true;
  err.value = "";
  try {
    const [data,waiting]:[Sheet[],QueueItem[]]=await Promise.all([
      api.call("sheets?overview=true&review="+props.review),
      props.review?Promise.resolve([]):api.call("sheets/queue")
    ]);
    queue.value=waiting;
    checked.value=checked.value.filter(id=>waiting.some(r=>r.reqId===id));
    sheets.value = data.sort(
      (a, b) => Date.parse(b.created) - Date.parse(a.created),
    );
    if (initial) {
      query.value = "";
      status.value = typeof initial==="string"?"draft":props.review?"":"active";
    }
    const index = filtered.value.findIndex((s) => key(s) === previous);
    page.value = index < 0 ? Math.min(page.value,pageCount.value-1) : Math.floor(index / size);
    if(modal.value?.open){
      if(index>=0)await select(filtered.value[index],initial?undefined:metric.value);
      else {modal.value.close();await select();}
    }else if(!retrying.value) await select();
  } catch (e) {
    err.value = (e as Error).message;
  } finally {
    loading.value = false;
  }
}
function move(n: number) {
  page.value = n;
  if(!modal.value?.open)current.value=undefined;
}
watch([query,status,()=>api.standard],()=>{checked.value=[];groupFilter.value="";move(0);feedback.value=failure.value="";},{flush:"sync"});
watch(groupFilter,()=>move(0));
function filterStatus(value:string){
  query.value="";
  groupFilter.value="";
  status.value=value || (props.review?"":"active");
  move(0);
}
defineExpose({filterStatus});
watch(
  () => props.revision,
  () => refresh(props.initial),
  { immediate: true },
);
async function corrected(){
  await refresh();
  feedback.value="직권정정 후 승인했습니다.";
}
function byKind(k: string) {
  filter.value = k;
  focus.value = lines.value[0];
}
</script>
<template>
  <RetrySheet
    v-if="retrying && current && picked.length"
    :source="picked"
    :prior="detail?.header"
    :sheet="current.id ?? picked[0]?.outcome?.sheet"
    :title="current.title"
    :draft="detail?.retry?.data ? detail.retry : undefined"
    @saved="
      (save) => {
        retrySaved = true;
        if (detail) detail.retry = save;
        feedback = '재신청 초안을 임시저장했습니다.';
      }
    "
    @close="closeRetry"
    @submitted="submitted"
  />
  <div class="board" :inert="acting">
    <div class="heading">
      <h1>{{ review ? "결재 대기 목록" : "신청 현황" }}</h1>
      <div class="headingActions">
        <button v-if="review" @click="emit('work')"><Layers/>항목별 조회</button>
        <template v-else>
          <button @click="emit('create')"><Plus/>신청항목추가</button>
          <button class="primary" @click="emit('open',undefined,showQueue && checked.length ? [...checked] : undefined)"><FileText/>신청서 작성</button>
        </template>
      </div>
    </div>
    <div v-if="!review" class="statusCards requestCards" aria-label="신청 현황 요약">
      <button v-for="c in counters" :key="c.code" :class="c.code" :aria-pressed="status===c.code" @click="status=status===c.code?'active':c.code">
        <span class="glyph"><component :is="c.icon"/></span>
        <span>{{c.label}}<small>{{c.code==='queue'?'항목':'신청서'}}</small></span>
        <strong>{{c.value.toLocaleString()}}<small>건</small></strong>
      </button>
    </div>
    <div class="statusCards" v-else aria-label="결재 대기 요약">
      <div class="queue"><span class="glyph"><Inbox/></span>대기 신청서<strong>{{scoped.length}}<small>건</small></strong></div>
      <div v-for="code in (['total','waiting','approved','rejected'] as const)" :class="code==='approved'?'done':code">
        <span>{{({total:"전체",waiting:"결재 진행",approved:"승인",rejected:"반려"})[code]}}<small>대기 신청서 내 항목</small></span>
        <strong>{{scoped.reduce((sum,s)=>sum+s[code],0)}}<small>건</small></strong>
      </div>
    </div>
    <div v-if="!modal?.open&&(err||failure||feedback)" role="status" class="notice" :class="{red:failure||err}">{{err||failure||feedback}}</div>
    <div class="stack" :class="{reviewing:review}">
      <article class="listing">
        <div class="tools">
          <h2><FileText/>{{showQueue?"신청대기 목록":"신청서 목록"}}</h2>
          <b>{{showQueue?waitingItems.length:filtered.length}}건</b>
          <select
            :value="api.standard"
            aria-label="신청서 표준구분"
            class="push"
            @change="
              api.selectDivision(($event.target as HTMLSelectElement).value)
            "
          >
            <option value="">전체 표준구분</option>
            <option v-for="(label, code) in api.divisions" :value="code">
              {{ label }}
            </option>
          </select>
          <select v-model="status" aria-label="신청서 상태">
            <template v-if="!review">
              <option value="active">전체 상태</option>
              <option v-for="c in counters" :key="c.code" :value="c.code">{{c.label}}</option>
              <option v-if="status==='unretried'" value="unretried">반려 후 미재신청</option>
            </template>
            <template v-else>
              <option value="">전체 상태</option>
              <option value="waiting">결재 진행</option>
              <option value="done">처리 완료</option>
              <option value="rejected">반려</option>
              <option value="included">반려 포함</option>
            </template>
          </select>
          <label
            ><Search /><input
              v-model="query"
              type="search"
              :placeholder="showQueue?'항목명, 영문약어명, 대상':'신청서 번호, 제목, 신청자'"
              aria-label="신청서 검색"
          /></label>
          <button @click="refresh()" :disabled="loading" title="새로고침">
            <RefreshCw />
          </button>
          <button
            :disabled="page === 0"
            @click="move(page - 1)"
            aria-label="이전 신청서 페이지"
          >
            <ChevronLeft />
          </button>
          <span
            >{{ page + 1 }} /
            {{ pageCount }}</span
          >
          <button
            :disabled="page + 1 >= pageCount"
            @click="move(page + 1)"
            aria-label="다음 신청서 페이지"
          >
            <ChevronRight />
          </button>
        </div>
        <template v-if="showQueue">
        <div class="queueTools">
         <select v-model="groupFilter" aria-label="신청대기 대상"><option value="">전체 대상</option><option v-for="(name,k) in kinds" :value="k">{{name}}</option></select>
         <b class="blue">선택 {{checked.length}}건</b>
         <button class="push reject" :disabled="!checked.length||loading" @click="removeQueue"><Trash2/>신청대기 삭제</button>
         <button class="primary" :disabled="!checked.length||loading" @click="emit('open',undefined,[...checked])">선택 항목으로 신청서 작성<ArrowRight/></button>
        </div>
        <div class="scroll">
        <table aria-label="신청대기 목록">
         <thead><tr><th style="width:45px"><input type="checkbox" aria-label="신청대기 전체 선택" :checked="allChecked" :indeterminate="!allChecked&&waitingItems.some(r=>checked.includes(r.reqId))" :disabled="!waitingItems.length" @change="toggleQueue"/></th><th>표준구분</th><th>대상</th><th>유형</th><th style="width:22%">항목명</th><th>영문약어명</th><th style="width:17%">신청추가 일시</th><th>상태</th></tr></thead>
         <tbody><tr v-for="r in queuePage" :key="r.reqId" :aria-selected="checked.includes(r.reqId)" @click="checked=checked.includes(r.reqId)?checked.filter(id=>id!==r.reqId):[...checked,r.reqId]">
           <td><input type="checkbox" :aria-label="requestName(r)+' 선택'" v-model="checked" :value="r.reqId" @click.stop/></td>
           <td>{{api.divisions[r.stdDivCd]}}</td><td>{{kinds[r.targetTypeCd]}}</td><td>{{types[r.applyType]}}</td>
           <td><button class="subjectLink" :title="requestName(r)+' 수정'" @click.stop="editQueue(r)">{{requestName(r)}}</button></td>
           <td>{{r.engAbbrNm}}</td><td>{{date(r.applyDtm)}}</td><td><span class="badge queue">신청대기</span></td>
         </tr></tbody>
        </table>
        <p v-if="!waitingItems.length">{{loading?"조회 중…":"신청대기 항목이 없습니다. 신청항목추가에서 작업 후 신청추가(S)를 누르세요."}}</p>
        </div></template>
        <div class="scroll" v-else>
          <table aria-label="신청서 목록" :class="{ writerList: !review }">
            <thead>
              <tr>
                <th style="width: 8%">신청서 번호</th>
                <th style="width: 9%">현재 상태</th>
                <th :style="{ width: review ? '22%' : '18%' }">신청서 제목</th>
                <th>신청자</th>
                <th style="width: 13%">
                  {{ review ? "신청일시" : "신청·저장일시" }}
                </th>
                <th>전체 건수</th>
                <template v-if="!review"
                  ><th
                    v-for="m in metrics"
                    :key="m.key"
                    :style="{
                      width:
                        m.key === 'unretried'
                          ? '11%'
                          : m.key === 'final_withdrawn'
                            ? '5%'
                            : '7%',
                    }"
                    :title="m.hint"
                  >
                    {{ m.title }}
                  </th></template
                >
                <template v-else
                  ><th>승인 건수</th>
                  <th>반려 건수</th>
                  <th>결재 진행 건수</th>
                  <th style="width: 6%">철회</th></template
                >
              </tr>
            </thead>
            <tbody>
              <tr v-if="summaryQueue" class="queueSummary" @click="status='queue'">
                <td>–</td><td><span class="badge queue">신청대기</span></td>
                <td colspan="9"><button class="subjectLink" @click.stop="status='queue'">신청대기 항목 {{queued.length}}건 보기 <ArrowRight/></button></td>
              </tr>
              <tr
                v-for="s in visible"
                :key="key(s)"
                :aria-selected="current === s"
                tabindex="0"
                @keydown.enter.self="openDetail(s)"
                @click="openDetail(s)"
              >
                <td class="number">{{s.draft?"–":s.id??"단건"}}</td>
                <td><span class="badge" :class="sheetStatus(s)">{{labels[sheetStatus(s)]}}</span></td>
                <td :title="s.title">
                  <button class="subjectLink" @click.stop="openDetail(s)">{{s.title||"제목 없음"}}</button>
                  <span class="sub">{{kind(s)}}{{s.typeName?" · "+s.typeName:""}}</span>
                </td>
                <td :title="s.applicant">{{ s.applicant }}</td>
                <td>{{ date(s.created) }}</td>
                <td>
                  <button
                    v-if="s.outcomes"
                    class="metric"
                    :aria-label="'전체 ' + s.total + '건'"
                    @click.stop="openDetail(s)"
                  >
                    {{ s.total }}</button><strong v-else>{{ s.total }}</strong>
                </td>
                <td v-if="s.draft" :colspan="review ? 4 : 5">
                  <div class="draftActions">
                    <button @click.stop="openDetail(s)">이어서 작성</button>
                    <button @click.stop="current=s;removeDraft()">초안 삭제</button>
                  </div></td>
                <template v-else-if="s.outcomes"
                  ><td v-for="m in metrics" :key="m.key">
                    <button
                      class="metric"
                      :class="m.key"
                      :aria-label="m.title + ' ' + s.outcomes[m.key] + '건'"
                      :title="m.hint"
                      :aria-pressed="current === s && metric === m.key"
                      @click.stop="openDetail(s, m.key)"
                    >
                      {{ s.outcomes[m.key] }}
                    </button>
                  </td></template
                >
                <template v-else
                  ><td :class="{ green: s.approved }">{{ s.approved }}</td>
                  <td :class="{ red: s.rejected }">{{ s.rejected }}</td>
                  <td :class="{ blue: s.waiting }">{{ s.waiting }}</td>
                  <td>{{ s.withdrawn }}</td></template
                >
              </tr>
            </tbody>
          </table>
          <p v-if="!visible.length&&!summaryQueue">
            {{
              loading
                ? "조회 중…"
                : query || status
                  ? "검색 결과가 없습니다."
                  : review
                    ? "현재 결재할 신청서가 없습니다."
                    : "제출한 신청서가 없습니다. 신청항목추가 버튼으로 항목을 추가해 주세요."
            }}
          </p>
        </div>
      </article>
      <dialog ref="modal" class="sheetDetail" aria-label="신청서 상세" @cancel.prevent="closeDetail">
       <article class="lower" :inert="acting">
        <div class="detailHeading">
         <b>{{current?.draft?"임시저장":current?.id?"신청서 #"+current.id:"단건 신청"}}</b>
         <h2 :title="current?.title">{{current?.title||"제목 없음"}}</h2>
         <span v-if="current">{{current.applicant}} · {{date(current.created)}}</span>
         <SheetTrail v-if="current?.id&&!current.draft" :key="current.id" :sheet="current.id" :lines="trailLines"/>
         <button class="push" aria-label="신청서 상세 닫기" @click="closeDetail"><X/></button>
        </div>
        <RequestRoute v-if="focus&&!current?.draft" submitted :items="[focus]" :line-name="detail?.header?.lineName"/>
        <div class="tools">
          <h2><ListChecks />대상별 상세 내역</h2>
          <template v-if="metric"
            ><button
              class="clearMetric"
              @click="select(current)"
              aria-label="건수 필터 해제"
            >
              {{ metricTitle }} {{ rows.length }}건 ×
            </button>
            <button
              v-if="
                !selectable &&
                focus?.outcome?.sheet &&
                focus.outcome.sheet !== current?.id
              "
              @click="refresh(focus?.outcome?.sheet)"
            >
              최신 신청서 #{{ focus.outcome.sheet }} 이동
            </button></template
          >
          <template v-if="current?.draft && !review">
            <button
              class="push primary"
              :disabled="
                loading || acting || !!(current.resubmission && !picked.length)
              "
              @click="
                current.resubmission
                  ? (retrying = true)
                  : emit('open', current.draft)
              "
            >
              이어서 작성
            </button>
            <button :disabled="loading || acting" @click="removeDraft">
              초안 삭제
            </button>
          </template>
          <div v-if="review && detail" class="decisions">
            <span class="blue">선택 {{ picked.length }}건</span>
            <button
              v-if="picked.length"
              @click="
                selected = [];
                reason = ''; reasons={};
              "
              title="선택 해제"
            >
              해제
            </button>
            <input
              aria-label="일괄 반려 사유"
              v-model="reason"
              placeholder="일괄 반려 사유"
              maxlength="500"
            />
            <button :disabled="!picked.length||!reason.trim()" @click="applyReason">일괄 적용</button>
            <button
              class="reject"
              :disabled="
                !picked.length ||
                picked.some(r=>!reasonFor(r.reqId)) ||
                dependent.some(eligible) ||
                loading
              "
              @click="decide(true)"
            >
              선택 반려
            </button>
            <button
              class="primary"
              :disabled="!picked.length || !!needed.length || loading"
              @click="decide(false)"
            >
              선택 {{ approvalLabel }}
            </button>
          </div>

          <button v-if="combinedDraft" @click="select(current, 'unretried')">
            미재신청 초안 불러오기
          </button>
          <div class="decisions" v-if="!review && selectable">
            <span class="blue">반려 선택 {{ picked.length }}건</span
            ><button v-if="picked.length" @click="selected = []">
              선택 해제
            </button>
            <button
              class="primary"
              :disabled="!picked.length || loading"
              @click="retrying = true"
            >
              {{
                detail?.retry?.data
                  ? "재신청 이어서 작성"
                  : "선택 수정 후 재신청"
              }}
            </button>
          </div>
          <button
            :class="{ push: !selectable }"
            v-if="current?.id && !current.draft && !review"
            @click="emit('open', current.id)"
          >
            신청서 보기
          </button>
        </div>
        <div
          v-if="modal?.open && (failure || feedback)"
          role="status"
          class="notice"
          :class="failure ? 'red' : 'green'"
        >
          {{ failure || feedback }}
        </div>
        <div class="problem" v-if="err" role="alert">{{ err }}</div>
        <template v-else-if="detail">
          <div
            v-if="detail.header?.typeName||detail.header?.note"
            class="note"
            :title="detail.header.note"
          >
            <b v-if="detail.header.typeName">{{detail.header.typeName}} · {{detail.header.lineName}}　</b>{{ detail.header.note }}
          </div>
          <div
            v-if="
              review &&
              picked.length &&
              (needed.length || dependent.length || filter)
            "
            class="warning"
          >
            <div v-if="filter">선택 내역 · {{ brief(picked) }}</div>
            <div v-if="needed.length">
              선행 승인 필요 · {{ brief(needed) }}
              <button v-if="needed.some(eligible)" @click="include(needed)">
                선행 항목 포함
              </button>
            </div>
            <div v-if="dependent.length">
              반려 시 영향 · {{ brief(dependent) }}
              <button
                v-if="dependent.some(eligible)"
                @click="include(dependent)"
              >
                연관 항목 포함
              </button>
            </div>
          </div>
          <div
            v-if="
              !review &&
              !current?.draft &&
              picked.length &&
              (filter || needed.some(eligible))
            "
            class="warning"
          >
            <div v-if="filter">선택 내역 · {{ brief(picked) }}</div>
            <div v-if="needed.some(eligible)">
              함께 반려된 선행 항목 · {{ brief(needed.filter(eligible)) }}
              <button @click="include(needed)">선행 항목 포함</button>
            </div>
          </div>
          <div class="split">
            <div class="items">
              <div class="kinds">
                <button :class="{ on: !filter }" @click="byKind('')">
                  전체 {{ rows.length }}
                </button>
                <template v-for="(name, k) in kinds"
                  ><button
                    v-if="rows.some((r) => r.targetTypeCd === k)"
                    :class="{ on: filter === k }"
                    @click="byKind(k)"
                  >
                    {{ name }}
                    {{ rows.filter((r) => r.targetTypeCd === k).length }}
                  </button></template
                >
              </div>
              <div class="scroll">
                <table
                  aria-label="대상별 상세 내역"
                  :class="{ resultTable: metric }"
                >
                  <thead>
                    <tr>
                      <th v-if="selectable" style="width: 39px">
                        <input
                          type="checkbox"
                          aria-label="현재 영역 전체 선택"
                          :disabled="!group.length"
                          :checked="all"
                          :indeterminate="
                            !all &&
                            group.some((r) => selected.includes(r.reqId))
                          "
                          @change="toggle"
                        />
                      </th>
                      <th :style="{ width: metric ? '72px' : '68px' }">대상</th>
                      <th style="width:60px">유형</th>
                      <th>항목명</th>
                      <th v-if="metric" style="width: 100px">최신 신청서</th>
                      <th :style="{ width: metric ? '110px' : '104px' }">
                        표준구분
                      </th>
                      <th :style="{ width: metric ? '94px' : '96px' }">상태</th>
                      <th v-if="review" style="width: 22%">개별 반려 사유</th>
                      <th v-if="!review" style="width:28%">
                        {{
                          metric === "unretried"
                            ? "반려 사유"
                            : "현재 단계 · 담당자"
                        }}
                      </th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-if="metric && !lines.length">
                      <td colspan="7">해당 조건에 맞는 항목이 없습니다.</td>
                    </tr>
                    <tr
                      v-for="r in lines"
                      :key="r.reqId"
                      tabindex="0"
                      :aria-selected="focus === r"
                      @click="focus = r"
                      @keydown.enter="focus = r"
                    >
                      <td v-if="selectable">
                        <input
                          type="checkbox"
                          :aria-label="
                            requestName(r) + ' ' + kinds[r.targetTypeCd] + ' 선택'
                          "
                          v-model="selected"
                          :disabled="!eligible(r)"
                          :value="r.reqId"
                          @click.stop
                          @change="focus = r"
                        />
                      </td>
                      <td>{{ kinds[r.targetTypeCd] }}</td>
                      <td>{{ types[r.applyType] }}</td>
                      <td :title="displayName(r)">
                        <strong>{{ displayName(r) }}</strong>
                      </td>
                      <td v-if="metric">
                        {{ r.outcome?.sheet ? "#" + r.outcome.sheet : "단건" }}
                      </td>
                      <td>{{ api.divisions[r.stdDivCd] }}</td>
                      <td
                        :class="{
                          red: !current?.draft && r.statusCd === 'REJECTED',
                          green: ['APPROVED', 'EXPIRED'].includes(r.statusCd),
                          blue: pending(r),
                        }"
                      >
                        {{
                          current?.draft
                            ? "임시저장"
                            : r.retried
                              ? "재신청 완료"
                              : r.retryDraft
                                ? "수정 중"
                                : state[r.statusCd]
                        }}
                      </td>
                      <td v-if="review">
                        <input v-if="eligible(r)" v-model="reasons[r.reqId]" :aria-label="requestName(r)+' 반려 사유'" class="rowReason" maxlength="500"
                          :placeholder="selected.includes(r.reqId)&&reason?reason:'개별 사유 입력'" @focus="focus=r" @click.stop @keydown.stop
                          @input="!selected.includes(r.reqId)&&include([r])"/>
                        <span v-else :title="r.rejectReason">{{r.rejectReason||"–"}}</span>
                      </td>
                      <td v-if="current?.draft">작성 중</td>
                      <td
                        v-else-if="metric === 'unretried'"
                        :title="r.rejectReason || ''"
                        class="red"
                      >
                        {{ r.rejectReason || "기록 없음" }}
                      </td>
                      <td v-else-if="!review" :title="stage(r)">{{ stage(r) }}</td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </div>
            <div v-if="current?.draft" class="route">
              <div class="tools">
                <h2>{{ kind(current) }} 임시저장 내역</h2>
                <span v-if="current.resubmission"
                  >원 신청서 {{ current.id ? "#" + current.id : "단건" }}</span
                >
              </div>
              <div
                class="scroll"
                style="padding: 14px; line-height: 1.8; overflow-wrap: anywhere"
              >
                <strong>{{ current.title || "제목 없음" }}</strong>
                <p>{{ current.applicant }} · {{ date(current.created) }}</p>
                <p style="white-space: pre-wrap">{{ detail.header?.note }}</p>
                {{
                  detail.rows.length
                    ? "선택한 작업 " + detail.rows.length + "건"
                    : "선택한 작업이 없습니다."
                }}
                · 제출 전
              </div>
            </div>
            <div v-else-if="focus" class="route" :key="focus.reqId">
              <div class="tools">
                <h2 v-if="review"><FileText/>선택 항목 상세</h2>
                <h2 v-else><Clock3 />결재 진행 현황</h2>
                <ChangeComparison
                  v-if="focus.applyType === 'UPDATE'"
                  :line="focus"
                />
                <button v-if="!review" class="push" @click="emit('edit', focus)">
                  항목 상세
                </button>
              </div>
              <div class="scroll">
                <button
                  v-if="
                    selectable &&
                    focus.outcome?.sheet &&
                    focus.outcome.sheet !== current?.id
                  "
                  @click="refresh(focus?.outcome?.sheet)"
                >
                  최신 신청서 #{{ focus.outcome.sheet }} 이동
                </button>
                <div class="historyTitle">
                  <strong
                    >{{ kinds[focus.targetTypeCd] }} ·
                    {{ focus.wordNm }}</strong
                  ><SheetHistory :line="focus" />
                </div>
                <div class="retryInfo" v-if="focus.retryComparison">
                  <div>
                    <strong
                      >원 신청서
                      {{
                        focus.retryComparison.sheet
                          ? "#" + focus.retryComparison.sheet
                          : "단건"
                      }}</strong
                    >
                    <ChangeComparison :line="focus" retry />
                  </div>
                  반려 사유 · {{ focus.retryComparison.reason || "기록 없음" }}
                </div>
                <ReviewItem :line="focus" :review="review" @approved="corrected"/>
                <CustomSection v-if="focus.detail?.custom" :schema="api.schemas[focus.targetTypeCd]" :values="focus.detail.custom" :editable="false"/>
                <div v-if="focus.applyType === 'UPDATE'" class="changeInfo">
                  변경 항목 {{ focus.changes?.length ?? 0 }}개 · 변경 비교에서
                  전후 값을 확인하세요.
                </div>
                <template v-if="!review">
                <div class="step">
                  <CheckCircle2 class="green" />
                  <div>
                    신청 · {{ focus.applicantNm || current?.applicant
                    }}<small>{{ date(focus.applyDtm) }}</small>
                  </div>
                </div>
                <div
                  v-for="t in route(focus)"
                  :key="t.step_no + '-' + t.owner_id"
                  class="step"
                >
                  <Clock3
                    v-if="!t.decision"
                    :class="{ blue: t.active }"
                  /><CheckCircle2
                    v-else
                    :class="t.decision === 'REJECT' ? 'red' : 'green'"
                  />
                  <div>
                    {{ t.step_no }}단계 {{ stepName(t) }} · {{ owner(t)
                    }}<small v-if="t.decided_at">{{
                      date(t.decided_at)
                    }}</small>
                  </div>
                  <b
                    class="push"
                    :class="{ blue: t.active, red: t.decision === 'REJECT' }"
                    >{{ action(t) }}</b
                  >
                </div>
                </template>
                <div v-if="!pending(focus)" class="outcome">
                  {{ state[focus.statusCd] }} · {{ focus.processor }} ·
                  {{ date(focus.processedDtm) }}
                  <div v-if="focus.rejectReason" class="red">
                    반려 사유 · {{ focus.rejectReason }}
                  </div>
                </div>
                <p v-else-if="!review&&!route(focus).length">결재 대기</p>
              </div>
            </div>
          </div>
        </template>
        <p v-else>
          {{ current ? "상세 내역 조회 중…" : "목록에서 신청서를 선택하세요." }}
        </p>
       </article>
      </dialog>
    </div>
  </div>
</template>
<style scoped>
.resultTable {
  min-width: 850px;
}
.resultTable td:has(strong) {
  overflow-wrap: anywhere;
  white-space: normal;
}

.writerList :is(th, td) {
  padding: 0 6px;
}
.metric {
  height: 26px;
  min-width: 34px;
  justify-content: center;
  border: 1px solid transparent;
  background: transparent;
  color: #225ab9;
  font-weight: 650;
  text-decoration: underline;
  text-underline-offset: 3px;
}
.metric.final_approved {
  color: #087959;
}
.metric.unretried {
  color: #b73743;
}
.metric:hover,
.metric[aria-pressed="true"],
.clearMetric {
  border-color: #91b5fd;
  background: #e6efff;
  color: #124ca8;
}

.historyTitle {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.retryInfo {
  background: #fff5f1;
  border-left: 3px solid #d57260;
  margin: 12px 0;
  padding: 10px 12px;
  color: #913a2c;
  white-space: pre-line;
  overflow-wrap: anywhere;
}
.retryInfo > div {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
}
.kindBadge {
  display: inline-block;
  font-size: 11px;
  font-weight: 600;
  padding: 2px 6px;
  border-radius: 4px;
  color: #2857a8;
  background: #e3edff;
  margin-right: 7px;
}
.kindBadge.retry {
  color: #7942a0;
  background: #f2e8ff;
}
.board {
  display: flex;
  flex-direction: column;
  min-height: 0;
  flex: 1;
}
.board > .heading {
  flex-shrink: 0;
}
.stack {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-rows: minmax(0, 1fr);
  grid-template-columns:minmax(0,1fr);
  gap: 14px;
  font-size: 13px;
}
.board article {
  padding: 0 18px 14px;
}
.heading .primary svg {
  color: white;
}
.tools,
.kinds,
.step,
.tools label {
  display: flex;
  align-items: center;
  gap: 9px;
}
.tools {
  min-height: 56px;
  flex-shrink: 0;
}
.tools > b,
.blue {
  color: #245fce;
  font-weight: 700;
}
.green {
  color: #087959;
  font-weight: 700;
}
.red,
.problem {
  color: #c13248;
  font-weight: 700;
}
.push {
  margin-left: auto;
}
.tools label {
  position: relative;
}
.tools label svg {
  position: absolute;
  left: 10px;
  color: #6c7e97;
}
.tools input {
  width: 245px;
  padding-left: 34px;
}
.tools button,
.tools select,
.tools input,
.kinds button {
  height: 31px;
}
.tools button {
  padding: 0 9px;
}
.scroll {
  overflow: auto;
  flex: 1;
  min-height: 0;
}
table {
  border-spacing: 0;
  width: 100%;
  table-layout: fixed;
  color: #34445c;
}
th,
td {
  white-space: nowrap;
  text-overflow: ellipsis;
  overflow: hidden;
  text-align: left;
  padding: 0 10px;
  height: 36px;
  border-bottom: 1px solid #e3e9f1;
  font-variant-numeric: tabular-nums;
}
th {
  background: #f1f5fa;
  color: #465a74;
  position: sticky;
  top: 0;
  font-size: 12px;
  z-index: 1;
}
table[aria-label="신청서 목록"] :is(td, th):nth-child(n + 5) {
  text-align: center;
}
tbody tr {
  cursor: pointer;
}
tbody tr:hover {
  background: #f4f8ff;
}
tr[aria-selected="true"] {
  background: #eaf2ff;
  color: #1c427f;
}
tr[aria-selected="true"] td:first-child {
  box-shadow: inset 3px 0 #3c72d9;
}
.subject,
.note {
  color: #4b6486;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 65%;
}
.note {
  margin: -4px 0 9px;
  flex-shrink: 0;
  max-width: 100%;
}
.split {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(305px, 29%);
  gap: 18px;
  flex: 1;
  min-height: 0;
}
.items,
.route {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
}
.kinds {
  padding: 2px 0 10px;
  flex-wrap: wrap;
  gap: 5px;
}
.kinds button {
  padding: 0 10px;
}
.kinds .on {
  color: #245fce;
  background: #eaf2ff;
  border-color: #a8c3f7;
}
.route {
  padding-left: 17px;
  border-left: 1px solid #dbe3ef;
}
.route .tools {
  min-height: 43px;
  padding-bottom: 10px;
}
.route h2 {
  font-size: 15px;
}
.route .scroll {
  padding: 12px;
  background: #f6f9fd;
  overflow-wrap: anywhere;
  border-radius: 7px;
}
.step {
  padding: 11px 0 5px;
  align-items: flex-start;
  line-height: 1.5;
}
.step svg,
.step b {
  flex-shrink: 0;
}
.step small {
  display: block;
  color: #657793;
  margin: 2px 0 0;
  font-size: 12px;
}
.outcome {
  border-top: 1px solid #d7e3f1;
  padding-top: 9px;
  margin-top: 8px;
  line-height: 1.65;
}
p {
  text-align: center;
  color: #73849c;
  margin: 24px 0;
}
@media (max-width: 1200px) {
  th,
  td {
    padding: 0 5px;
    font-size: 12px;
  }
  .kinds button {
    padding: 0 6px;
  }
}

.decisions {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 8px;
}
.decisions input {
  width: clamp(180px, 19vw, 300px);
}
.reject {
  color: #b82b42;
  border-color: #e8a8b4;
}
.warning,
.notice {
  flex-shrink: 0;
  margin-bottom: 8px;
  overflow: auto;
  max-height: 75px;
  line-height: 1.65;
  overflow-wrap: anywhere;
}
.warning {
  background: #fff6e6;
  color: #834309;
  padding: 5px 10px;
  border-radius: 5px;
}
.warning button {
  display: inline-flex;
  font-size: 12px;
  height: 25px;
  margin-left: 5px;
}
input[type="checkbox"] {
  height: 15px;
  width: 15px;
  vertical-align: middle;
  cursor: pointer;
}
input:disabled {
  cursor: default;
}
.changeInfo {
  font-size: 12px;
  color: #215dba;
  margin: 7px 0;
}
.route .tools {
  gap: 6px;
}
.route .tools h2 {
  white-space: nowrap;
}
.split {
  grid-template-columns: minmax(0, 1fr) minmax(340px, 29%);
}

.lower {
  overflow: auto;
}
.split {
  min-height: 138px;
}
.reviewTitle {
  max-width: 24%;
  text-overflow: ellipsis;
  overflow: hidden;
  white-space: nowrap;
  color: #4b6486;
}
.lower > .tools h2,
.decisions {
  flex-shrink: 0;
}
.items input[type="checkbox"] {
  display: block;
  margin: 0 auto;
}
.reviewing .items tr :first-child:is(th, td) {
  padding: 0 6px;
  text-overflow: clip;
}
.lower .subject {
  max-width: 32%;
  min-width: 0;
}
.lower .decisions {
  white-space: nowrap;
}
.headingActions,.queueTools,.detailHeading,.draftActions{display:flex;align-items:center;gap:8px}
.headingActions{margin-left:auto}
.headingActions button:not(.primary) svg{color:#3861ad}
.statusCards{display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:12px;margin-bottom:14px;flex-shrink:0}
.requestCards{grid-template-columns:repeat(4,minmax(0,1fr))}
.statusCards>button,.statusCards>div{background:white;display:flex;justify-content:flex-start;align-items:center;gap:12px;padding:12px 16px;border:1px solid #dce3ef;border-radius:9px;height:80px;color:#324564;font-size:14px;font-weight:600;text-align:left}
.queue{--tone:#097780;--tint:#e5f8f8}
.waiting{--tone:#245bc4;--tint:#e9f1ff}
.rejected{--tone:#c1374a;--tint:#ffedf1}
.done{--tone:#087a56;--tint:#e4f7ee}
.draft,.withdrawn{--tone:#67579a;--tint:#f2efff}
.statusCards button[aria-pressed=true]{border-color:var(--tone);box-shadow:inset 0 0 0 1px var(--tone);background:var(--tint)}
.glyph{display:grid;place-items:center;background:var(--tint);color:var(--tone);border-radius:11px;height:40px;width:40px}
.glyph svg{width:22px;height:22px}
.statusCards small,.sub{display:block;color:#62748b;font-weight:400;font-size:12px;margin-top:3px}
.statusCards strong{margin-left:auto;font-size:25px;color:var(--tone,#234679);font-variant-numeric:tabular-nums}
.statusCards strong small{display:inline;margin-left:4px}
.badge{display:inline-block;font-size:12px;font-weight:600;border-radius:5px;padding:4px 8px;color:var(--tone);background:var(--tint)}
.listing .tools{flex-wrap:wrap;padding-block:10px}
.listing .tools input{width:200px}
.queueTools{padding:0 0 12px}
.queueSummary{background:#f6fcfc}
.listing td{height:55px}
.number{font-weight:600}
.subjectLink{display:block;text-overflow:ellipsis;overflow:hidden;max-width:100%;height:auto;padding:0;background:transparent;color:#204f9d;border:none;font-size:14px;text-align:left}
.subjectLink:hover{text-decoration:underline}
.subjectLink svg{vertical-align:middle}
.draftActions{justify-content:center}
.sheetDetail{width:97vw;max-width:97vw;height:95dvh;max-height:95dvh;padding:0;overflow:hidden}
.sheetDetail .lower{height:100%;border:0;padding:0 20px 16px}
.detailHeading{min-height:56px;flex-shrink:0;border-bottom:1px solid #e2e9f3;margin-bottom:12px;gap:14px}
.detailHeading>b{color:#275dc5}
.detailHeading>span{color:#63768f}
.detailHeading h2{display:block;max-width:50%;overflow:hidden;white-space:nowrap;text-overflow:ellipsis;font-size:17px}
.lower>.tools{flex-wrap:wrap;padding:8px 0}
.lower .tools input{padding-left:9px;width:200px}
.rowReason{width:100%;height:29px;padding:0 6px;font-size:12px}
.items td:has(.rowReason){padding:4px}
.reviewing .sheetDetail .split{grid-template-columns:repeat(2,minmax(0,1fr))}
.reviewing .items table{min-width:570px}
.reviewing .items :is(td,th){padding-inline:6px}
.reviewing .items th:nth-child(5),.reviewing .items th:nth-child(6){width:84px!important}
.items td:has(>strong){white-space:normal;overflow-wrap:anywhere}
.listing .metric{display:inline-flex}
.listing table[aria-label="신청서 목록"]{min-width:1120px}
.items td:has(.rowReason),.items td:has(.rowReason)+td{height:40px}
@media(max-width:1280px){
.statusCards{gap:7px}
.statusCards>button,.statusCards>div{gap:7px;padding:10px}
.statusCards strong{font-size:21px}
.sheetDetail .split{grid-template-columns:minmax(0,1fr) 290px}
.listing .tools input{width:172px}
}
@media(max-height:720px){.statusCards>button,.statusCards>div{height:64px;padding-block:7px}.statusCards{margin-bottom:9px}.detailHeading{min-height:43px;margin-bottom:7px}.lower>.tools{min-height:42px}}
</style>
