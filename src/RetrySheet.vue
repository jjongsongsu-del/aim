<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import {
  FilePenLine,
  Save,
  Send,
  X,
  ChevronLeft,
  ChevronRight,
} from "lucide-vue-next";
import RequestRoute from "./RequestRoute.vue";
import WordHint from "./WordHint.vue";
import GenerateAbbr from "./GenerateAbbr.vue";
import TermSplit from "./TermSplit.vue";
import { useSession } from "./session";
import { kinds, type Entry } from "./catalog";
import type { Line, RetrySave, RetryItem } from "./sheetSelection";
import AttributesForm from "./AttributesForm.vue";
import TermDomain from "./TermDomain.vue";
const attributes=ref<InstanceType<typeof AttributesForm>>();
const props = defineProps<{
  draft?: RetrySave;
  prior?:{requestType?:string;lineId?:string};
  source: Line[];
  sheet?: number;
  title: string;
}>();
const emit = defineEmits<{
  saved: [save: RetrySave];
  close: [];
  submitted: [id: number];
}>();
const restored = props.draft?.data;
const requestType=ref(restored?.requestType??props.prior?.requestType??"STANDARD"),line=ref((restored?restored.lineId:props.prior?.lineId)||""),routeValid=ref(false);
const savedItems = new Map(restored?.items.map((i) => [i.origin, i]));
const savedAt = ref(props.draft?.savedAt);
const revision = ref(restored?.revision);
const api = useSession(),
  dialog = ref<HTMLDialogElement>(),
  index = ref(
    Math.max(
      0,
      props.source.findIndex((r) => r.reqId === restored?.active),
    ),
  );
const initialTitle = (
  "재신청 · " + props.title.replace(/^재신청 · /, "")
).slice(0, 120);
const title = ref(restored?.title ?? initialTitle),
  note = ref(restored?.note ?? ""),
  error = ref(""),
  busy = ref(false);
const rows = ref<Entry[]>(
  props.source.map((r) => ({
    ...JSON.parse(JSON.stringify(r.retryDraft || r)),
    ...JSON.parse(JSON.stringify(savedItems.get(r.reqId) || {})),
    statusCd: "TEMP",
  })),
);
for(const row of rows.value){
  row.detail.custom??={};
  row.detail.autoTermCustom??={};
}
function item(i: number): RetryItem {
  const r = rows.value[i],
    source = props.source[i],
    saved = savedItems.get(source.reqId);
  return {
    origin: source.reqId,
    draftId: saved ? saved.draftId : source.retryDraft?.reqId,
    draftTime: saved ? saved.draftTime : source.retryDraft?.applyDtm,
    wordNm: r.wordNm,
    engNm: r.engNm,
    engAbbrNm: r.engAbbrNm,
    classYn: r.classYn,
    wordDesc: r.wordDesc,
    detail: r.detail,
  };
}
function snapshot() {
  return rows.value.map((_, i) => JSON.stringify(item(i)));
}
const original = ref(snapshot());
const changed = (i: number) => original.value[i] !== JSON.stringify(item(i));
const baseline = ref({
  title: title.value,
  note: note.value,
  requestType: requestType.value,line:line.value,
  active: restored?.active ?? props.source[index.value].reqId,
});
const selectionChanged = ref(
  !!restored &&
    (savedItems.size !== props.source.length ||
      props.source.some((r) => !savedItems.has(r.reqId))),
);
const dirty = computed(
  () =>
    selectionChanged.value ||
    baseline.value.requestType!==requestType.value || baseline.value.line!==line.value ||
    baseline.value.title !== title.value ||
    baseline.value.note !== note.value ||
    baseline.value.active !== props.source[index.value].reqId ||
    rows.value.some((_, i) => changed(i)),
);
const saving = ref(false);
async function save() {
  if (busy.value) return false;
  if (
    selectionChanged.value &&
    restored?.items.some(
      (i) => !props.source.some((r) => r.reqId === i.origin),
    ) &&
    !confirm(
      "선택에서 제외한 항목의 임시 수정 내용은 저장본에서 빠집니다. 현재 선택으로 저장할까요?",
    )
  )
    return false;
  busy.value = true;
  saving.value = true;
  error.value = "";
  try {
    const active = props.source[index.value].reqId;
    const result: RetrySave = await api.call("sheets/retry-draft", {
      sheet: props.sheet,
      requestType:requestType.value,lineId:line.value||null,
      title: title.value,
      note: note.value,
      active,
      items: rows.value.map((_, i) => item(i)),
      revision: revision.value,
    });
    revision.value = result.data.revision;
    savedAt.value = result.savedAt;
    baseline.value = { requestType:requestType.value,line:line.value,title: title.value, note: note.value, active };
    original.value = snapshot();
    selectionChanged.value = false;
    emit("saved", result);
    return true;
  } catch (e) {
    error.value = (e as Error).message;
    return false;
  } finally {
    busy.value = false;
    saving.value = false;
  }
}
const active = computed(() => rows.value[index.value]);
const abbrOptions = ref<string[]>([]);
const editable = computed(() => active.value.applyType !== "DELETE");
const types: Record<string, string> = {
  NEW: "신규",
  UPDATE: "변경",
  DELETE: "삭제",
};
const catalogs = ref<Record<string, Entry[]>>({});
const items = computed(() => {
  const div = active.value.stdDivCd;
  const all = new Map((catalogs.value[div] || []).map((r) => [r.wordId, r]));
  for (const r of rows.value)
    if (r.stdDivCd === div) {
      if (r.applyType === "DELETE") all.delete(r.wordId);
      else all.set(r.wordId, r);
    }
  return [...all.values()];
});
const loading = ref(false);
let version = 0;
async function load(div: string) {
  const turn = ++version;
  error.value = "";
  loading.value = !catalogs.value[div];
  if (!loading.value) return;
  try {
    catalogs.value[div] = (
      await api.call("standard/search?stdDivCd=" + encodeURIComponent(div))
    ).content;
  } catch (e) {
    if (turn === version) error.value = (e as Error).message;
  } finally {
    if (turn === version) loading.value = false;
  }
}
watch(() => active.value.stdDivCd, load, { immediate: true });
onMounted(() => dialog.value?.showModal());
async function close() {
  if (busy.value) return;
  if ((dirty.value || !revision.value) && !(await save())) return;
  emit("close");
}
function cancel() {
  if (
    !busy.value &&
    (!dirty.value || confirm("마지막 임시저장 이후의 변경을 버리고 닫을까요?"))
  )
    emit("close");
}
async function submit() {
  if (busy.value || !title.value.trim()) return;
  const bad = rows.value.findIndex(
    (r) =>
      r.applyType !== "DELETE" &&
      (!r.wordNm.trim() ||
        (!r.wordDesc.trim() && r.targetTypeCd !== "SYNONYM") ||
        (r.targetTypeCd === "WORD" &&
          (!r.engNm.trim() || !r.engAbbrNm.trim()))),
  );
  if (bad >= 0) {
    index.value = bad;
    error.value = "항목명, 설명과 단어의 영문명·약어를 확인하세요.";
    return;
  }
  if (
    !confirm(
      (selectionChanged.value &&
      restored?.items.some(
        (i) => !props.source.some((r) => r.reqId === i.origin),
      )
        ? "선택에서 제외한 항목의 임시 수정 내용은 제출 후 삭제됩니다.\n"
        : "") +
        title.value +
        "\n선택한 " +
        rows.value.length +
        "건을 하나의 새 신청서로 제출할까요?",
    )
  )
    return;
  busy.value = true;
  error.value = "";
  try {
    const items = rows.value.map((_, i) => item(i));
    const id = await api.call("sheets/resubmit", {
      revision: revision.value,
      sheet: props.sheet,
      requestType:requestType.value,lineId:line.value||null,
      title: title.value.trim(),
      note: note.value.trim(),
      items,
    });
    emit("submitted", id);
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <dialog
    ref="dialog"
    class="retrySheet"
    aria-label="반려 항목 수정 및 재신청"
    @cancel.prevent="close"
  >
    <div class="head">
      <FilePenLine />
      <h2>반려 항목 수정 및 재신청</h2>
      <span>{{ sheet ? "원 신청서 #" + sheet : "단건 신청" }}</span><button
        class="end"
        aria-label="재신청 닫기"
        @click="close"
      >
        <X />
      </button>
    </div>
    <div class="retryBody" :inert="busy">
      <div class="fields">
        <label>새 신청서 제목<input v-model="title" maxlength="120" /></label
        ><label
          >신청 내용<input
            v-model="note"
            maxlength="2000"
            placeholder="반려 사유에 대한 조치 내용을 입력하세요"
        /></label>
      </div>
      <RequestRoute v-model:request-type="requestType" v-model:line="line" :items="source" @valid="routeValid=$event"/>
      <div class="workspace">
        <div class="side">
          <strong>재신청 대상 · {{ rows.length }}건</strong>
          <button
            v-for="(row, i) in rows"
            :key="source[i].reqId"
            :aria-pressed="i === index"
            @click="index = i"
          >
            <span
              ><template v-if="source[i].outcome?.sheet"
                >#{{ source[i].outcome?.sheet }} · </template
              >{{ kinds[row.targetTypeCd] }} · {{ types[row.applyType] }}
              <b>{{
                changed(i)
                  ? "수정됨"
                  : savedAt && !selectionChanged
                    ? "임시저장됨"
                    : source[i].retryDraft
                      ? "초안 불러옴"
                      : ""
              }}</b></span
            >
            <strong>{{ row.wordNm || source[i].wordNm }}</strong>
          </button>
        </div>
        <div class="editor" :key="index">
          <div class="subhead">
            <h2>
              {{ kinds[active.targetTypeCd] }} · {{ source[index].wordNm }}
            </h2>
            <span
              >{{ api.divisions[active.stdDivCd] }} ·
              {{ types[active.applyType] }}</span
            >
            <button class="end" :disabled="!index" @click="index--">
              <ChevronLeft />이전</button
            ><button :disabled="index === rows.length - 1" @click="index++">
              다음<ChevronRight />
            </button>
          </div>
          <div class="reason">
            <strong
              ><template v-if="source[index].outcome?.sheet"
                >신청서 #{{ source[index].outcome?.sheet }} · </template
              >반려 사유</strong
            >
            {{ source[index].rejectReason }}
          </div>
          <p v-if="!editable">
            삭제 대상의 속성은 원본을 유지합니다. 삭제 사유는 신청 내용에
            작성하세요.
          </p>
          <div class="baseFields" :class="{code:['CODE','TERM'].includes(active.targetTypeCd),term:active.targetTypeCd==='TERM'}">
            <label
              >{{active.targetTypeCd==='CODE'?'도메인명':active.targetTypeCd==='TERM'?'용어명':'항목명'}}<WordHint
                :enabled="
                  editable &&
                  !['SYNONYM', 'FORBIDDEN'].includes(active.targetTypeCd)
                "
                :row="active"
                field="wordNm"
                ><input
                  v-model="active.wordNm"
                  maxlength="100"
                  :readonly="active.applyType !== 'NEW'" /></WordHint
            ></label>
            <TermDomain v-if="active.targetTypeCd==='TERM'" :items="items" :domain-id="active.detail.domainId"
              :editable="editable&&!loading" @pick="attributes?.pickDomain()"/>
            <div v-if="active.targetTypeCd!=='CODE'" class="englishField">
              <label
                >영문명<input
                  v-model="active.engNm"
                  :readonly="!editable || active.targetTypeCd==='TERM'"
                  maxlength="160"
              /></label>
              <GenerateAbbr
                v-if="editable && active.targetTypeCd === 'WORD'"
                :row="active"
                @error="error = $event"
                @generated="active.engAbbrNm = $event"
                @choices="abbrOptions = $event"
              />
            </div>
            <label
              >영문약어명<WordHint
                :options="editable && active.targetTypeCd === 'WORD' ? abbrOptions : undefined"
                @select-abbr="active.engAbbrNm = $event"
                :enabled="
                  editable &&
                  !['SYNONYM', 'FORBIDDEN'].includes(active.targetTypeCd)
                "
                :row="active"
                field="engAbbrNm"
                ><input
                  v-model="active.engAbbrNm"
                  maxlength="30"
                  :readonly="
                    !editable || ['TERM','CODE'].includes(active.targetTypeCd) ||
                    (active.applyType === 'UPDATE' &&
                      ['DOMAIN', 'CODE'].includes(active.targetTypeCd))
                  " /></WordHint
            ></label>
            <label v-if="active.targetTypeCd === 'WORD'"
              >분류어 여부<select
                v-model="active.classYn"
                :disabled="!editable"
              >
                <option value="Y">예</option>
                <option value="N">아니요</option>
              </select></label
            >
          </div>
          <TermSplit v-if="editable && active.targetTypeCd==='TERM' && !loading" :items="items" :form="active" retry/>
          <label class="description"
            >설명<textarea
              v-model="active.wordDesc"
              :readonly="!editable"
              maxlength="2000"
            />
          </label>
          <p v-if="loading">표준사전 조회 중…</p>
          <AttributesForm ref="attributes"
            v-else-if="catalogs[active.stdDivCd]"
            :form="active"
            :items="items"
            :editable="editable"
            :errors="{}"
            @error="error = $event"
          />
          <button v-else @click="load(active.stdDivCd)">사전 다시 조회</button>
        </div>
      </div>
      <div class="foot">
        <span v-if="error" class="failure" role="alert">{{ error }}</span><span
          v-else
          role="status"
          >{{
            saving
              ? "저장 중…"
              : savedAt
                ? "임시저장 완료 · " +
                  new Date(savedAt).toLocaleString("ko-KR") +
                  (dirty ? " · 저장할 변경 있음" : "")
                : "닫기(×) 또는 Esc로 나가면 자동으로 임시저장됩니다."
          }}</span
        >
        <button class="end" @click="cancel">취소</button
        ><button @click="save" :disabled="busy"><Save />임시저장</button
        ><button
          class="primary"
          :disabled="
            busy || loading || !routeValid || !title.trim() || !catalogs[active.stdDivCd]
          "
          @click="submit"
        >
          <Send />{{ rows.length }}건 재신청
        </button>
      </div>
    </div>
  </dialog>
</template>
<style scoped>
.retrySheet {
  width: min(1160px, 96vw);
  height: min(795px, 94vh);
  max-height: 94vh;
  padding: 0;
  overflow: hidden;
  font-size: 13px;
  color: #263c57;
}
.head,
.subhead,
.foot {
  display: flex;
  align-items: center;
  gap: 10px;
}
.head {
  height: 58px;
  padding: 0 20px;
  border-bottom: 1px solid #dae3ed;
}
.head > svg {
  color: #305ec5;
}
.head span,
.subhead span,
.foot span {
  color: #637895;
}
.retryBody {
  height: calc(100% - 58px);
  display: grid;
  grid-template-rows: auto auto minmax(0, 1fr) auto;
}
.routing { margin: 0 17px 10px; }
.workspace {
  display: grid;
  grid-template-columns: 245px minmax(0, 1fr);
  border-block: 1px solid #dae3ed;
}
.side,
.editor {
  overflow: auto;
  padding: 17px;
}
.side {
  background: #f5f8fd;
  border-right: 1px solid #dae3ed;
}
.side button {
  display: grid;
  text-align: left;
  justify-content: stretch;
  width: 100%;
  height: auto;
  padding: 12px;
  margin-top: 10px;
  white-space: normal;
  overflow-wrap: anywhere;
}
.side button[aria-pressed="true"] {
  color: #2559bd;
  background: #eaf2ff;
  border-color: #7ca7ef;
}
.side span {
  font-size: 12px;
  font-weight: 400;
}
.side b {
  float: right;
  color: #17755d;
}
.fields,
.baseFields {
  display: grid;
  grid-template-columns: 2fr 3fr;
  gap: 12px;
}
.fields {
  padding: 14px 20px;
}
.englishField {
  display: flex;
  align-items: end;
  gap: 6px;
}
.englishField label {
  flex: 1;
}
.englishField button {
  white-space: nowrap;
}
.baseFields.term>label:first-child {grid-column:1/-1}
.baseFields.code{grid-template-columns:1fr 1fr}
.baseFields {
  grid-template-columns: 1fr 1.5fr 1fr auto;
  gap: 10px;
}
.fields label,
.baseFields label,
.description {
  display: grid;
  font-weight: 600;
  gap: 6px;
  min-width: 0;
}
.fields input,
.baseFields input,
.baseFields select,
textarea {
  width: 100%;
  min-width: 0;
  font-weight: 400;
}
input:read-only,
textarea:read-only {
  background: #f1f5fa;
}
.description {
  margin: 14px 0;
}
textarea {
  height: 76px;
  padding: 9px;
  resize: vertical;
}
.reason,
.foot .failure {
  color: #a72e3e;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.reason {
  background: #fff3f1;
  padding: 12px;
  margin: 12px 0 16px;
  border-radius: 6px;
}
.reason strong {
  margin-right: 9px;
}
.foot {
  padding: 14px 20px;
}
.foot span {
  max-height: 70px;
  overflow: auto;
}
</style>
