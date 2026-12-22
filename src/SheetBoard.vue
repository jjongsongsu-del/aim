<script setup lang="ts">
import CustomSection from "./CustomSection.vue";
import { computed, ref, watch } from "vue";
import {
  Layers,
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
import { kinds, type Row } from "./catalog";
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
  header?: { note: string };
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
  open: [id?: number | string];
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
  status = ref(props.initialStatus || ""),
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
const filtered = computed(() =>
  sheets.value.filter(
    (s) =>
      (!api.standard ||
        !s.divisions ||
        s.divisions.split(",").includes(api.standard)) &&
      [
        s.title,
        s.applicant,
        kind(s),
        s.draft ? "임시저장" : s.id ? "#" + s.id : "단건",
      ]
        .join(" ")
        .toLowerCase()
        .includes(query.value.trim().toLowerCase()) &&
      (!status.value ||
        (status.value === "draft"
          ? !!s.draft
          : !s.draft &&
            (status.value === "unretried" ? s.outcomes?.unretried : status.value === "waiting"
              ? (s.outcomes?.progressing ?? s.waiting)
              : status.value === "done"
                ? !(s.outcomes?.progressing ?? s.waiting)
                : s.rejected))),
  ),
);
const size = 8;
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
    comment = reject ? reason.value.trim() : "";
  if (
    reject
      ? !comment || dependent.value.some(eligible)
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
        (reject ? "\n\n반려 사유 · " + comment : ""),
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
        reason: comment,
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
async function select(s?: Sheet, count: Metric | undefined = status.value==="unretried" ? "unretried" : undefined) {
  metric.value = count;
  const id = ++selection;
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
      data.header = { note: saved.note };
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
    : row.wordNm;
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
      : "임시저장 신청서를 삭제했습니다. 항목 작업은 유지됩니다.";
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
    const data: Sheet[] = await api.call(
      "sheets?overview=true&review=" + props.review,
    );
    sheets.value = data.sort(
      (a, b) => Date.parse(b.created) - Date.parse(a.created),
    );
    if (initial) {
      query.value = "";
      status.value = "";
    }
    const index = filtered.value.findIndex((s) => key(s) === previous);
    page.value = index < 0 ? 0 : Math.floor(index / size);
    await select(
      index < 0 ? visible.value[0] : filtered.value[index],
      !initial && index >= 0 ? metric.value : undefined,
    );
  } catch (e) {
    err.value = (e as Error).message;
  } finally {
    loading.value = false;
  }
}
function move(n: number) {
  page.value = n;
  select(visible.value[0]);
}
watch([query, status, () => api.standard], () => move(0), { flush: "sync" });
watch(
  () => props.revision,
  () => refresh(props.initial),
  { immediate: true },
);
function byKind(k: string) {
  filter.value = k;
  focus.value = lines.value[0];
}
</script>
<template>
  <RetrySheet
    v-if="retrying && current && picked.length"
    :source="picked"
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
      <button @click="emit('work')">
        <Layers />{{ review ? "항목별 조회" : "항목 작업" }}
      </button>
      <button v-if="!review" @click="emit('create')"><Plus />신규</button>
      <button v-if="!review" class="primary" @click="emit('open')">
        <FileText />신청서 작성
      </button>
      <button
        v-else
        class="primary"
        :disabled="!current"
        @click="
          current?.legacy
            ? focus && emit('edit', focus)
            : emit('open', current?.id)
        "
      >
        <ListChecks />{{ current?.legacy ? "단건 결재" : "신청서 결재" }}
      </button>
    </div>
    <div class="stack" :class="{ reviewing: review }">
      <article>
        <div class="tools">
          <h2><FileText />신청서 목록</h2>
          <b>{{ filtered.length }}건</b
          ><SheetTrail
            v-if="current?.id && !current.draft"
            :key="current.id"
            :sheet="current.id"
            :lines="trailLines"
          />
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
            <option value="">전체 상태</option>
            <option v-if="!review" value="draft">임시저장</option>
            <option v-if="!review" value="unretried">반려 후 미재신청</option>
            <option value="waiting">결재 진행</option>
            <option value="done">처리 완료</option>
            <option value="rejected">반려 포함</option>
          </select>
          <label
            ><Search /><input
              v-model="query"
              type="search"
              placeholder="신청서 번호, 제목, 신청자"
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
            {{ Math.max(1, Math.ceil(filtered.length / size)) }}</span
          >
          <button
            :disabled="(page + 1) * size >= filtered.length"
            @click="move(page + 1)"
            aria-label="다음 신청서 페이지"
          >
            <ChevronRight />
          </button>
        </div>
        <div class="scroll">
          <table aria-label="신청서 목록" :class="{ writerList: !review }">
            <thead>
              <tr>
                <th style="width: 9%">신청서 번호</th>
                <th :style="{ width: review ? '24%' : '21%' }">신청서 제목</th>
                <th>신청자</th>
                <th style="width: 15%">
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
                          ? '12%'
                          : m.key === 'final_withdrawn'
                            ? '6%'
                            : '8%',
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
              <tr
                v-for="s in visible"
                :key="key(s)"
                :aria-selected="current === s"
                tabindex="0"
                @keydown.enter.self="select(s)"
                @click="select(s)"
              >
                <td v-if="s.draft" class="blue"><strong>임시저장</strong></td>
                <td v-else>{{ s.legacy ? "단건" : "#" + s.id }}</td>
                <td :title="s.title">
                  <span class="kindBadge" :class="{ retry: s.resubmission }">{{
                    kind(s)
                  }}</span><strong>{{ s.title || "제목 없음" }}</strong>
                </td>
                <td>{{ s.applicant }}</td>
                <td>{{ date(s.created) }}</td>
                <td>
                  <button
                    v-if="s.outcomes"
                    class="metric"
                    :aria-label="'전체 ' + s.total + '건'"
                    @click.stop="select(s)"
                  >
                    {{ s.total }}</button><strong v-else>{{ s.total }}</strong>
                </td>
                <td v-if="s.draft" :colspan="review ? 4 : 5">결재 전</td>
                <template v-else-if="s.outcomes"
                  ><td v-for="m in metrics" :key="m.key">
                    <button
                      class="metric"
                      :class="m.key"
                      :aria-label="m.title + ' ' + s.outcomes[m.key] + '건'"
                      :title="m.hint"
                      :aria-pressed="current === s && metric === m.key"
                      @click.stop="select(s, m.key)"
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
          <p v-if="!visible.length">
            {{
              loading
                ? "조회 중…"
                : query || status
                  ? "검색 결과가 없습니다."
                  : review
                    ? "현재 결재할 신청서가 없습니다."
                    : "제출한 신청서가 없습니다. 항목 작업 후 신청서를 작성하세요."
            }}
          </p>
        </div>
      </article>
      <article class="lower">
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
          <strong v-if="review && current" class="reviewTitle"
            >{{ current.id ? "#" + current.id + " · " : ""
            }}{{ current.title }}</strong
          >
          <div v-if="review && detail" class="decisions">
            <span class="blue">선택 {{ picked.length }}건</span>
            <button
              v-if="picked.length"
              @click="
                selected = [];
                reason = '';
              "
              title="선택 해제"
            >
              해제
            </button>
            <input
              aria-label="반려 사유"
              v-model="reason"
              placeholder="반려 사유 (반려 시 필수)"
              maxlength="500"
            />
            <button
              class="reject"
              :disabled="
                !picked.length ||
                !reason.trim() ||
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
          <strong class="subject" v-if="current && !review">{{
            current.title
          }}</strong>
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
          v-if="failure || feedback"
          role="status"
          class="notice"
          :class="failure ? 'red' : 'green'"
        >
          {{ failure || feedback }}
        </div>
        <div class="problem" v-if="err" role="alert">{{ err }}</div>
        <template v-else-if="detail">
          <div
            v-if="detail.header?.note"
            class="note"
            :title="detail.header.note"
          >
            {{ detail.header.note }}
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
                      <th :style="{ width: metric ? '72px' : '11%' }">대상</th>
                      <th :style="{ width: metric ? '60px' : '10%' }">유형</th>
                      <th>항목명</th>
                      <th v-if="metric" style="width: 100px">최신 신청서</th>
                      <th :style="{ width: metric ? '110px' : '15%' }">
                        표준구분
                      </th>
                      <th :style="{ width: metric ? '94px' : '13%' }">상태</th>
                      <th style="width: 28%">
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
                            r.wordNm + ' ' + kinds[r.targetTypeCd] + ' 선택'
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
                      <td v-if="current?.draft">작성 중</td>
                      <td
                        v-else-if="metric === 'unretried'"
                        :title="r.rejectReason || ''"
                        class="red"
                      >
                        {{ r.rejectReason || "기록 없음" }}
                      </td>
                      <td v-else :title="stage(r)">{{ stage(r) }}</td>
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
                <h2><Clock3 />결재 진행 현황</h2>
                <ChangeComparison
                  v-if="focus.applyType === 'UPDATE'"
                  :line="focus"
                />
                <button class="push" @click="emit('edit', focus)">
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
                <CustomSection v-if="focus.detail?.custom" :schema="api.schemas[focus.targetTypeCd]" :values="focus.detail.custom" :editable="false"/>
                <div v-if="focus.applyType === 'UPDATE'" class="changeInfo">
                  변경 항목 {{ focus.changes?.length ?? 0 }}개 · 변경 비교에서
                  전후 값을 확인하세요.
                </div>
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
                <div v-if="!pending(focus)" class="outcome">
                  {{ state[focus.statusCd] }} · {{ focus.processor }} ·
                  {{ date(focus.processedDtm) }}
                  <div v-if="focus.rejectReason" class="red">
                    반려 사유 · {{ focus.rejectReason }}
                  </div>
                </div>
                <p v-else-if="!route(focus).length">결재 대기</p>
              </div>
            </div>
          </div>
        </template>
        <p v-else>
          {{ current ? "상세 내역 조회 중…" : "목록에서 신청서를 선택하세요." }}
        </p>
      </article>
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

.writerList {
  min-width: 1120px;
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
.stack {
  height: calc(100vh - 154px);
  min-height: 610px;
  display: grid;
  grid-template-rows: minmax(220px, 42%) minmax(0, 1fr);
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
.reviewing {
  grid-template-rows: minmax(182px, 36%) minmax(0, 1fr);
}
.lower {
  overflow: auto;
}
.split {
  min-height: 182px;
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
</style>
