<script setup lang="ts">
import RequestRoute from "./RequestRoute.vue";
import CustomSection from "./CustomSection.vue";
import { ref, computed, onMounted } from "vue";
import {
  X,
  Files,
  Send,
  Save,
  Check,
  AlertTriangle,
  ArrowRight,
} from "lucide-vue-next";
import { useSession } from "./session";
import { kinds, requestName, type Row } from "./catalog";
import { type Line, useSheetSelection } from "./sheetSelection";
import ChangeComparison from "./ChangeComparison.vue";
type Head = {
  divisions?: string;
  typeName?:string;lineName?:string;
  id: number;
  title: string;
  note: string;
  applicant: string;
  created: string;
  total: number;
  approved: number;
  withdrawn: number;
  rejected: number;
  waiting: number;
};
const props = defineProps<{ review: boolean; initial?: number | string; itemIds?:string[] }>();
const emit = defineEmits<{
  close: [];
  edit: [row: Row, draft?: string];
  changed: [id: number | string];
}>();
const session = useSession(),
  modal = ref<HTMLDialogElement>(),
  headers = ref<Head[]>([]),
  header = ref<Head>(),
  rows = ref<Line[]>([]),
  selected = ref<string[]>([]),
  filter = ref(""),
  busy = ref(false),
  message = ref(""),
  error = ref(""),
  title = ref(""),
  note = ref(""),
  reason = ref(""),
  focus = ref<Line>();
const compose = computed(() => !props.review && !header.value);
const status: Record<string, string> = {
  TEMP: "작성 중",
  APPLIED: "신청",
  IN_REVIEW: "결재 중",
  APPROVED: "승인",
  EXPIRED: "삭제 승인",
  WITHDRAWN: "철회",
  REJECTED: "반려",
};
const types: Record<string, string> = {
  NEW: "신규",
  UPDATE: "변경",
  DELETE: "삭제",
};
const requestType=ref("STANDARD"),line=ref(""),routeValid=ref(false),allowed=ref<string[]>([]);
const eligible = (r: Line) =>
  props.review ? !!r.myOrderSeq : session.requestDivisions.includes(r.stdDivCd) && (compose.value ? allowed.value.includes(r.targetTypeCd)||selected.value.includes(r.reqId) : r.statusCd==="APPLIED");
const scopedHeaders = computed(() =>
  headers.value.filter(
    (h) =>
      !session.standard || h.divisions?.split(",").includes(session.standard),
  ),
);
const scopedRows = computed(() =>
  rows.value.filter(
    (r) =>
      !compose.value ||
      !session.standard ||
      r.stdDivCd === session.standard ||
      selected.value.includes(r.reqId),
  ),
);
const visible = computed(() =>
  scopedRows.value.filter(
    (r) => !filter.value || filter.value === r.targetTypeCd,
  ),
);
const { picked, map, needed, dependent, include, all, toggle } =
  useSheetSelection(rows, visible, selected, eligible);
async function run(fn: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  message.value = "";
  try {
    await fn();
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function list() {
  headers.value = await session.call("sheets?review=" + props.review);
}
type Saved = {
  draft: string;
  revision: string;
  created: string;
  title: string;
  note: string;
  filter: string;
  requestType?:string;lineId?:string;
  active?: string;
};
const saved = ref<Saved>();
const snapshot = () =>
  JSON.stringify([
    title.value,
    note.value,
    selected.value,requestType.value,line.value,
    focus.value?.reqId,
    filter.value,
  ]);
const baseline = ref(""),
  ready = ref(false);
const dirty = computed(
  () => ready.value && compose.value && snapshot() !== baseline.value,
);
const oldKey = "sheet-draft:" + session.loginId;
let migrated = false;
let fromQueue=props.itemIds;
const reasons=ref<Record<string,string>>({});
const rejectReason=(id:string)=>reasons.value[id]?.trim()||reason.value.trim();
async function persist() {
  if (!ready.value || !compose.value) return;
  const before = snapshot();
  const value: Saved = await session.call("sheets/forms", {
    draft: saved.value?.draft,
    revision: saved.value?.revision,
    title: title.value,
    note: note.value,
    ids: selected.value,
    requestType:requestType.value,lineId:line.value||null,
    active: focus.value?.reqId,
    filter: filter.value,
  });
  saved.value = value;
  baseline.value = before;
  if (migrated) {
    sessionStorage.removeItem(oldKey);
    migrated = false;
  }
  emit("changed", value.draft);
}
async function autoSave() {
  if (
    dirty.value &&
    (saved.value ||
      title.value ||
      note.value ||
      selected.value.length || requestType.value!=="STANDARD" || line.value ||
      migrated)
  )
    await persist();
}
async function show(id?: number | string) {
  if (ready.value) await autoSave();
  const form =
    typeof id === "string"
      ? await session.call("sheets/forms/" + id)
      : undefined;
  const data =
    typeof id === "number"
      ? await session.call("sheets/" + id)
      : props.review
        ? { rows: [] }
        : await session.call("sheets/drafts");
  header.value = data.header;
  rows.value = typeof id==="number" ? data.rows : data.rows.filter((r:Line)=>session.requestDivisions.includes(r.stdDivCd));
  saved.value = form?.header;
  requestType.value=saved.value?.requestType??"STANDARD";
  line.value=saved.value?.lineId??"";
  title.value = saved.value?.title ?? "";
  note.value = saved.value?.note ?? "";
  filter.value = saved.value?.filter || "";
  focus.value =
    rows.value.find((r) => r.reqId === saved.value?.active) || rows.value[0];
  selected.value = form
    ? form.rows.map((r: Line) => r.reqId)
    : data.selected || [];
  if(compose.value)selected.value=selected.value.filter(id=>rows.value.some(r=>r.reqId===id));
  reasons.value={};
  if (!form && compose.value) {
    if(fromQueue){
      const ids=new Set(fromQueue);
      selected.value=selected.value.filter(id=>ids.has(id));
      if(selected.value.length!==ids.size)message.value="신청대기 목록이 변경되어 현재 대기 중인 항목만 선택했습니다.";
    }
    focus.value=picked.value[0]||visible.value[0];
  }
  if (form?.unavailable)
    message.value =
      "이미 제출되었거나 사용할 수 없는 " +
      form.unavailable +
      "건을 제외했습니다.";
  reason.value = "";
  ready.value = true;
  baseline.value = snapshot();
  migrated = false;
  if(fromQueue){fromQueue=undefined;return;}
  if (!id && !props.review) {
    const raw = sessionStorage.getItem(oldKey);
    if (raw) {
      const old = JSON.parse(raw);
      title.value = old.title;
      note.value = old.note;
      selected.value = rows.value
        .filter((r) =>
          old.seen.includes(r.reqId)
            ? old.ids.includes(r.reqId)
            : data.selected.includes(r.reqId),
        )
        .map((r) => r.reqId);
      migrated = true;
      message.value = "기존 탭에 저장한 내용을 불러왔습니다.";
    }
  }
}
function edit(r: Line) {
  run(async () => {
    focus.value = r;
    if (!saved.value || dirty.value) await persist();
    emit("edit", r, saved.value?.draft);
  });
}
function cancel() {
  if (
    !busy.value &&
    (!dirty.value || confirm("저장하지 않은 변경사항을 버리고 닫을까요?"))
  )
    emit("close");
}
onMounted(() => {
  modal.value?.showModal();
  run(async () => {
    await list();
    await show(
      props.initial || (props.review ? scopedHeaders.value[0]?.id : undefined),
    );
  });
});
function submit() {
  if (
    !confirm("선택한 " + picked.value.length + "건을 한 신청서로 제출할까요?")
  )
    return;
  run(async () => {
    const id = await session.call("sheets", {
      title: title.value,
      note: note.value,
      ids: selected.value,
      requestType:requestType.value,lineId:line.value||null,
      draft: saved.value?.draft,
      revision: saved.value?.revision,
    });
    ready.value = false;
    if (migrated) sessionStorage.removeItem(oldKey);
    saved.value = undefined;
    title.value = "";
    note.value = "";
    emit("changed", id);
    await list();
    await show(id);
    message.value = "신청서 #" + id + " 제출 완료";
  });
}
function decide(action: string, label: string) {
  if (
    !confirm("선택한 " + picked.value.length + "건을 " + label + " 처리할까요?")
  )
    return;
  run(async () => {
    const id = header.value!.id;
    await session.call("sheets/" + id + "/process", {
      action,
      reason: reason.value,
      reasons:action==="REJECT"?Object.fromEntries(picked.value.map(r=>[r.reqId,rejectReason(r.reqId)])):undefined,
      ids: selected.value,
      steps: Object.fromEntries(
        picked.value.map((r) => [r.reqId, r.myOrderSeq]),
      ),
    });
    emit("changed", id);
    await list();
    await show(id);
    message.value = label + " 처리 완료";
  });
}
function retry(r: Line) {
  run(async () => {
    const draft = await session.call("sheets/retry/" + r.reqId, {});
    emit("edit", draft);
  });
}
function close() {
  run(async () => {
    await autoSave();
    emit("close");
  });
}
</script>
<template>
  <dialog ref="modal" class="sheet" @cancel.prevent="close">
    <div class="top">
      <Files color="#3264cc" /><b>{{
        review ? "신청서 결재" : "표준 신청서"
      }}</b
      ><button class="end" @click="close" aria-label="신청서 닫기">
        <X />
      </button>
    </div>
    <div class="layout" :inert="busy">
      <aside>
        <button
          v-if="!review"
          class="write"
          :class="{ on: compose }"
          :disabled="compose && ready"
          @click="run(() => show())"
        >
          신청서 작성 <ArrowRight />
        </button>
        <h4>
          {{ review ? "내 결재 대기" : "제출한 신청서" }} ·
          {{ scopedHeaders.length }}
        </h4>
        <button
          v-for="h in scopedHeaders"
          :key="h.id"
          :class="{ on: header?.id === h.id }"
          @click="run(() => show(h.id))"
        >
          <small
            >#{{ h.id }} · {{ h.applicant }} ·
            {{ new Date(h.created).toLocaleDateString("ko-KR") }}</small
          >
          <strong>{{ h.title }}</strong>
          <span
            >전체 {{ h.total }} · 승인 {{ h.approved }} · 진행 {{ h.waiting }} ·
            반려 {{ h.rejected }}</span
          >
        </button>
      </aside>
      <div class="page">
        <div v-if="compose" class="fields">
          <label
            >신청서 제목<input
              v-model="title"
              maxlength="120"
              placeholder="신청 목적을 입력하세요"
          /></label>
          <label
            >신청 내용<input
              v-model="note"
              maxlength="2000"
              placeholder="결재자에게 전달할 내용 (선택)"
          /></label>
        </div>
        <div v-else-if="header" class="intro">
          <b>#{{ header.id }}　{{ header.title }}</b
          >　{{ header.applicant }} ·
          {{ new Date(header.created).toLocaleString("ko-KR") }}
          <p>{{header.typeName}} · {{header.lineName}}</p>
          <p v-if="header.note">{{ header.note }}</p>
        </div>
        <RequestRoute v-if="compose&&ready" v-model:request-type="requestType" v-model:line="line" :items="picked" :fallback="focus" @allowed="allowed=$event" @valid="routeValid=$event"/>
        <div class="filters">
          <select
            v-if="compose"
            aria-label="신청서 작성 표준구분"
            title="이미 포함한 항목은 다른 표준구분도 표시합니다"
            :value="session.standard"
            @change="
              session.selectDivision(
                ($event.target as HTMLSelectElement).value,
              );
              filter = '';
              focus = visible[0];
            "
          >
            <option value="">전체 표준구분</option>
            <option v-for="(label, code) in session.divisions" :value="code">
              {{ label }}
            </option>
          </select>
          <button :class="{ on: !filter }" @click="filter = ''">
            전체 {{ scopedRows.length }}
          </button>
          <template v-for="(name, key) in kinds"
            ><button
              v-if="scopedRows.some((r) => r.targetTypeCd === key)"
              :class="{ on: filter === key }"
              @click="filter = key"
            >
              {{ name }}
              {{ scopedRows.filter((r) => r.targetTypeCd === key).length }}
            </button></template
          >
          <span class="end"
            >{{ compose ? "포함" : "선택" }} {{ picked.length }}건</span
          >
        </div>
        <div class="scroll">
          <table>
            <thead>
              <tr>
                <th>
                  <input
                    aria-label="현재 영역 전체 선택"
                    type="checkbox"
                    :checked="all"
                    @change="toggle"
                  />
                </th>
                <th>대상</th>
                <th>유형</th>
                <th>표준구분</th>
                <th>항목명</th>
                <th>영문약어</th>
                <th>상태</th>
                <th>작업</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="r in visible"
                :key="r.reqId"
                @click="focus = r"
                :class="{ focused: focus === r }"
              >
                <td>
                  <input
                    type="checkbox"
                    :aria-label="
                      requestName(r) + ' ' + kinds[r.targetTypeCd] + ' 선택'
                    "
                    :disabled="!eligible(r)"
                    @click.stop
                    @change="focus = r"
                    v-model="selected"
                    :value="r.reqId"
                  />
                </td>
                <td>{{ kinds[r.targetTypeCd] }}</td>
                <td :class="{ red: r.applyType === 'DELETE' }">
                  {{ types[r.applyType] }}
                </td>
                <td>{{ session.divisions[r.stdDivCd] }}</td>
                <td>
                  <strong>{{ requestName(r) }}</strong>
                </td>
                <td>{{ r.engAbbrNm || "–" }}</td>
                <td :class="{ red: r.statusCd === 'REJECTED' }">
                  {{
                    compose
                      ? selected.includes(r.reqId)
                        ? "포함"
                        : "제외"
                      : status[r.statusCd]
                  }}
                  {{ r.stepName }}
                  <input v-if="review&&selected.includes(r.reqId)" class="perItem" v-model="reasons[r.reqId]" maxlength="500" :aria-label="requestName(r)+' 반려 사유'" :placeholder="reason||'개별 반려 사유'" @click.stop />
                </td>
                <td>
                  <button v-if="compose" @click="edit(r)">수정</button
                  ><button
                    v-else-if="
                      !review &&
                      !r.retried &&
                      ['REJECTED', 'WITHDRAWN'].includes(r.statusCd)
                    "
                    @click="retry(r)"
                  >
                    수정 후 재신청</button
                  ><button v-else @click="focus = r">상세</button>
                </td>
              </tr>
            </tbody>
          </table>
          <p v-if="!visible.length" class="empty">
            {{
              compose
                ? "표준 신청에서 작업 후 신청추가(S)를 누르세요."
                : "처리할 신청 항목이 없습니다."
            }}
          </p>
        </div>
        <div class="summary" v-if="focus">
          <b>{{ kinds[focus.targetTypeCd] }} · {{ focus.wordNm }}</b
          >　{{ focus.engNm }}　{{ focus.wordDesc }}
          <CustomSection v-if="focus.detail?.custom" :schema="session.schemas[focus.targetTypeCd]" :values="focus.detail.custom" :editable="false"/>
          <ChangeComparison
            v-if="focus.applyType === 'UPDATE' && !compose"
            :line="focus"
          />
          <div v-if="focus.rejectReason" class="red">
            반려 사유 · {{ focus.rejectReason }}
          </div>
          <div v-if="focus.needs.length">
            선행 항목 ·
            {{ focus.needs.map((id) => map.get(id)?.wordNm).join(", ") }}
          </div>
          <button
            v-if="review && focus.myOrderSeq"
            @click="emit('edit', focus)"
          >
            상세 속성 보기
          </button>
        </div>
        <div class="warn" v-if="needed.length && (compose || review)">
          <AlertTriangle />{{ compose ? "신청에 필요한 항목" : "승인 전 확인" }}
          ·
          {{
            needed
              .map(
                (r) =>
                  kinds[r.targetTypeCd] +
                  " " +
                  r.wordNm +
                  " (" +
                  status[r.statusCd] +
                  ")",
              )
              .join(", ")
          }}
          <button v-if="needed.some(eligible)" @click="include(needed)">
            선행 항목 포함
          </button>
        </div>
        <div class="warn" v-if="dependent.length && !compose">
          <AlertTriangle />{{ review ? "반려" : "철회" }} 시 영향 ·
          {{
            dependent
              .map(
                (r) =>
                  kinds[r.targetTypeCd] +
                  " " +
                  r.wordNm +
                  (eligible(r) ? "" : " (다른 단계)"),
              )
              .join(", ")
          }}
          <button v-if="dependent.some(eligible)" @click="include(dependent)">
            연관 항목 포함
          </button>
        </div>
        <div class="actions" v-if="compose">
          <span role="status">{{
            saved
              ? "임시저장 완료 · " +
                new Date(saved.created).toLocaleString("ko-KR") +
                (dirty ? " · 변경 있음" : "")
              : "변경 후 닫기(×) 또는 Esc를 누르면 임시저장됩니다."
          }}</span>
          <button class="end" @click="cancel">취소</button>
          <button :disabled="!ready" @click="run(persist)">
            <Save />임시저장
          </button>
          <button
            class="primary"
            :disabled="
              !ready || !routeValid || !title.trim() || !picked.length || !!needed.length
            "
            @click="submit"
          >
            <Send />신청서 제출
          </button>
        </div>
        <div v-else-if="review && header" class="actions">
          <input
            v-model="reason"
            placeholder="일괄 반려 사유" aria-label="일괄 반려 사유"
            maxlength="500"
          /><button
            class="red"
            :disabled="
              !picked.length || picked.some(r=>!rejectReason(r.reqId)) || dependent.some(eligible)
            "
            @click="decide('REJECT', '반려')"
          >
            선택 반려</button
          ><button
            class="primary"
            :disabled="!picked.length || !!needed.length"
            @click="decide('APPROVE', '합의·승인')"
          >
            <Check />선택 승인
          </button>
        </div>
        <div v-else-if="header" class="actions">
          <button
            class="end"
            :disabled="!picked.length || !!dependent.length"
            @click="decide('WITHDRAW', '철회')"
          >
            선택 철회
          </button>
        </div>
        <div role="status" v-if="message || error" :class="{ red: error }">
          {{ error || message }}
        </div>
      </div>
    </div>
  </dialog>
</template>
<style scoped>
.perItem{display:block;width:100%;min-width:95px;height:30px}
.sheet {
  width: min(1220px, 96vw);
  max-width: 96vw;
  height: min(790px, 94vh);
  max-height: 94vh;
  padding: 0;
  border: none;
  border-radius: 12px;
  color: #203350;
  overflow: hidden;
  font-size: 13px;
}
.sheet::backdrop {
  background: #162b4766;
}
.top,
.filters,
.actions,
.warn {
  display: flex;
  gap: 8px;
  align-items: center;
}
.top {
  height: 60px;
  padding: 0 20px;
  border-bottom: 1px solid #d6e1ee;
  font-size: 17px;
}
.layout {
  display: grid;
  grid-template-columns: 222px minmax(0, 1fr);
  height: calc(100% - 60px);
}
aside {
  background: #f5f8fc;
  padding: 14px;
  border-right: 1px solid #d6e1ee;
  overflow: auto;
}
aside button {
  width: 100%;
  height: auto;
  display: grid;
  text-align: left;
  justify-content: stretch;
  padding: 12px;
  gap: 6px;
  margin-bottom: 8px;
  white-space: normal;
  overflow-wrap: anywhere;
}
aside .write {
  display: flex;
  justify-content: space-between;
  font-weight: 700;
}
aside small,
aside span {
  margin: 0;
  color: #5c7290;
  font-size: 12px;
}
.on {
  background: #e7f0ff;
  color: #215ac8;
  border-color: #96b9f7;
}
.page {
  padding: 14px 20px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
  overflow: auto;
}
.fields {
  display: grid;
  gap: 14px;
  grid-template-columns: 2fr 3fr;
}
.fields label {
  font-weight: 600;
  display: grid;
  gap: 6px;
}
.intro,
.summary {
  overflow-wrap: anywhere;
  line-height: 1.7;
  max-height: 130px;
  overflow: auto;
  flex-shrink: 0;
}
.intro b {
  font-size: 16px;
}
.summary {
  background: #f3f7fc;
  padding: 10px 14px;
  border-radius: 6px;
}
.scroll {
  overflow: auto;
  flex: 1;
  min-height: 150px;
  border: 1px solid #d7e1ee;
  border-radius: 6px;
}
table {
  width: 100%;
  border-spacing: 0;
  white-space: nowrap;
  font-size: 13px;
}
td,
th {
  text-align: left;
  padding: 8px;
  border-bottom: 1px solid #e1e8f0;
}
th {
  position: sticky;
  top: 0;
  background: #eef3fa;
  height: 37px;
}
td button,
.warn button,
.summary button {
  height: 27px;
  font-size: 12px;
}
tr {
  cursor: pointer;
}
.focused,
tr:hover {
  background: #eff6ff;
}
.red {
  color: #b72d41;
}
.warn {
  background: #fff6e6;
  color: #8f4b0c;
  padding: 8px 12px;
  border-radius: 5px;
  flex-wrap: wrap;
  max-height: 110px;
  overflow: auto;
  flex-shrink: 0;
}
.empty {
  text-align: center;
  margin-top: 60px;
  color: #75859c;
}
.end {
  margin-left: auto;
}
.actions input {
  flex: 1;
}
.filters {
  flex-wrap: wrap;
}
input[type="checkbox"] {
  width: 15px;
  height: 15px;
}
.actions span {
  color: #5b7293;
}
</style>
