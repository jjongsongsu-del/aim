<script setup lang="ts">
import { computed, ref } from "vue";
import { History, X } from "lucide-vue-next";
import { useSession } from "./session";
import type { Line } from "./sheetSelection";
import ChangeComparison from "./ChangeComparison.vue";
import { type Round, compareRounds } from "./sheetRounds";
const props = defineProps<{
  line: Pick<Line, "reqId" | "targetTypeCd" | "wordNm">;
}>();
const api = useSession(),
  modal = ref<HTMLDialogElement>(),
  rounds = ref<Round[]>([]),
  index = ref(0),
  base = ref(0),
  error = ref("");
const current = computed(() => rounds.value[index.value]),
  prior = computed(() => rounds.value[base.value]);
const labels: Record<string, string> = {
  APPROVED: "승인",
  EXPIRED: "삭제 승인",
  WITHDRAWN: "철회",
  REJECTED: "반려",
  APPLIED: "결재 대기",
  IN_REVIEW: "결재 중",
};
const date = (value?: string) =>
  value
    ? new Date(value)
        .toLocaleString("sv-SE", { timeZone: "Asia/Seoul" })
        .slice(0, 16)
    : "";
const sheet = (r: Round) => (r.sheet ? "#" + r.sheet : "단건");
function select(i: number) {
  index.value = i;
  base.value = Math.max(0, i - 1);
}
async function open() {
  error.value = "";
  rounds.value = [];
  modal.value?.showModal();
  try {
    const result: Round[] = await api.call(
      "sheets/history/" + props.line.reqId,
    );
    if (!result.length) throw Error("조회할 신청 이력이 없습니다.");
    rounds.value = result;
    select(result.length - 1);
  } catch (e) {
    error.value = (e as Error).message;
  }
}
const comparison = computed(() =>
  compareRounds(props.line.targetTypeCd, prior.value, current.value),
);
</script>
<template>
  <button class="open" @click.stop="open">
    <History :size="15" />전체 이력
  </button>
  <dialog ref="modal" aria-label="전체 신청 이력" @click.stop @keydown.stop>
    <div class="history-header">
      <History :size="18" />전체 신청 이력
      <small v-if="rounds.length"
        >총 {{ rounds.length }}차 · 반려
        {{ rounds.filter((r) => r.status === "REJECTED").length }}회</small
      ><button aria-label="이력 닫기" @click="modal?.close()">
        <X :size="16" />
      </button>
    </div>
    <p v-if="!rounds.length" role="status">
      {{ error || "신청 이력을 불러오는 중입니다." }}
    </p>
    <div class="history-layout" v-else>
      <div class="history-nav" aria-label="신청 차수">
        <button
          v-for="(r, i) in rounds"
          :key="r.id"
          :aria-pressed="i === index"
          @click="select(i)"
        >
          <div>
            <strong>{{ i + 1 }}차 {{ i ? "재신청" : "최초 신청" }}</strong
            ><b :class="r.status">{{ labels[r.status] }}</b>
          </div>
          <small>{{ sheet(r) }} · {{ date(r.submitted) }}</small>
          <span>{{ r.title || r.name }}</span>
          <span class="history-reason" v-if="r.reason"
            >반려 사유 · {{ r.reason }}</span
          >
        </button>
      </div>
      <div class="history-section" :key="current.id">
        <h3>
          {{ index + 1 }}차 · {{ sheet(current) }}
          {{ current.title || current.name }}
          <b :class="current.status">{{ labels[current.status] }}</b>
        </h3>
        <div class="history-meta">
          신청 {{ current.applicant }} · {{ date(current.submitted) }}
          <span v-if="current.processed"
            >　처리 {{ current.processor }} ·
            {{ date(current.processed) }}</span
          >
        </div>
        <div class="history-steps" v-if="current.steps.length">
          <span v-for="t in current.steps" :key="t.step_no + t.owner_id"
            >{{ t.step_no }}단계 {{ t.step_nm || "결재" }} ·
            {{ t.display_nm || t.owner_id }} ·
            {{
              t.active
                ? "대기"
                : t.decision === "APPROVE"
                  ? t.step_type === "AGREE"
                    ? "합의"
                    : "승인"
                  : t.decision === "REJECT"
                    ? "반려"
                    : t.decision === "SKIP"
                      ? "생략"
                      : current.processed
                        ? "종료"
                        : "예정"
            }}
            {{ date(t.decided_at) }}</span
          >
        </div>
        <div class="history-reason" v-if="current.reason">
          {{ index + 1 }}차 반려 사유 · {{ current.reason }}
        </div>
        <div v-if="index" class="history-baseline">
          <label
            >비교 기준
            <select v-model.number="base" aria-label="비교 기준 차수">
              <option
                v-for="(r, i) in rounds.slice(0, index)"
                :value="i"
                :key="r.id"
              >
                {{ i + 1 }}차 {{ sheet(r) }}
              </option>
            </select></label
          >
          → {{ index + 1 }}차 제출본
          <div v-if="prior.reason">
            {{ base + 1 }}차 반려 사유 · {{ prior.reason }}
          </div>
        </div>
        <ChangeComparison
          :key="base"
          :line="comparison"
          retry
          :rounds="{ from: base + 1, to: index + 1 }"
        />
      </div>
    </div>
  </dialog>
</template>
<style scoped>
.open {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: #245fce;
  flex-shrink: 0;
}
dialog {
  padding: 0;
  line-height: 1.5;
  border: 1px solid #d4dfee;
  border-radius: 10px;
  color: #203955;
  width: min(1090px, 94vw);
  font-size: 14px;
  text-align: left;
  white-space: normal;
}
dialog::backdrop {
  background: #1e314969;
}
.history-header,
.history-nav button div {
  display: flex;
  gap: 10px;
  align-items: center;
}
.history-header {
  justify-content: flex-start;
  font-size: 17px;
  font-weight: 700;
  padding: 14px 20px;
  border-bottom: 1px solid #dae4f2;
}
.history-header button,
.history-nav b {
  margin-left: auto;
}
.history-layout {
  display: grid;
  grid-template-columns: min(30%, 295px) 1fr;
  height: min(665px, 75vh);
  grid-template-rows: minmax(0, 1fr);
}
.history-nav,
.history-section {
  display: block;
  min-height: 0;
  overflow: auto;
  overflow-wrap: anywhere;
  min-width: 0;
}
.history-nav {
  display: block;
  background: #f4f7fc;
  padding: 14px;
  border-right: 1px solid #dee6f1;
}
.history-nav button {
  display: block;
  width: 100%;
  height: auto;
  white-space: normal;
  text-align: left;
  padding: 13px;
  margin-bottom: 10px;
  border: 1px solid #d7e1ef;
  background: white;
  border-radius: 7px;
  line-height: 1.6;
  overflow-wrap: anywhere;
}
.history-nav button[aria-pressed="true"] {
  border-color: #386cee;
  background: #edf4ff;
  box-shadow: inset 3px 0 #386cee;
}
small,
.history-meta,
.history-steps {
  font-size: 12px;
  color: #57708b;
  font-weight: 400;
}
.history-nav small,
.history-nav span,
.history-steps span {
  display: block;
  margin-top: 5px;
}
b {
  font-size: 12px;
  color: #285ed0;
  white-space: nowrap;
}
.APPROVED,
.EXPIRED {
  color: #08725d;
}
.REJECTED,
.history-reason {
  color: #ab3e2b;
}
.history-reason,
.history-baseline {
  white-space: pre-wrap;
}
.history-section,
p {
  padding: 20px 22px;
  line-height: 1.6;
}
h3 {
  margin: 0 0 6px;
  font-size: 16px;
}
.history-section > .history-reason,
.history-baseline {
  margin-top: 14px;
  padding: 10px 13px;
  border-radius: 5px;
  background: #fff3ef;
}
.history-baseline {
  background: #f0f5fd;
}
.history-baseline div {
  margin-top: 6px;
  color: #813d32;
}
select {
  background: white;
  border: 1px solid #c6d5ea;
  border-radius: 5px;
  padding: 5px 10px;
  color: #234476;
}
</style>
