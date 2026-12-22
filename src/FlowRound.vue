<script setup lang="ts">
import { ref, computed, onMounted } from "vue";
import { List, RefreshCw } from "lucide-vue-next";
import { useSession } from "./session";
import type { Hop } from "./SheetTrail.vue";
import { type Round, compareRounds } from "./sheetRounds";
import ChangeComparison from "./ChangeComparison.vue";

const props = defineProps<{ path: Hop[]; sheet: number; kind: Hop["kind"] }>();
defineEmits<{ back: [] }>();
const session = useSession(),
  rounds = ref<Round[]>([]),
  error = ref(""),
  loading = ref(false);
const states: Record<string, string> = {
  APPLIED: "결재 대기",
  IN_REVIEW: "결재 중",
  APPROVED: "승인",
  EXPIRED: "삭제 승인",
  REJECTED: "반려",
  WITHDRAWN: "철회",
};
const date = (value: string) =>
  new Date(value)
    .toLocaleString("sv-SE", { timeZone: "Asia/Seoul" })
    .slice(0, 16);
const revision = computed(() =>
  props.path.find((h) => h.sheet === props.sheet),
);
const index = computed(() =>
  rounds.value.findIndex((r) => r.id === revision.value?.id),
);
const current = computed(() => rounds.value[index.value]);
const prior = computed(() => rounds.value[index.value - 1]);
const comparison = computed(() =>
  compareRounds(props.kind, prior.value || current.value, current.value),
);
const source = props.path.find((h) => h.inspect);
async function load() {
  if (!source) {
    error.value = "이 항목의 차수별 상세 내역을 조회할 권한이 없습니다.";
    return;
  }
  loading.value = true;
  error.value = "";
  try {
    rounds.value = await session.call(
      "sheets/history/" + (source.anchor || source.id),
    );
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    loading.value = false;
  }
}
onMounted(load);
</script>
<template>
  <div class="roundPanel" role="region" aria-label="선택 항목 차수별 비교">
    <div class="roundTop">
      <strong v-if="current"
        >{{ index + 1 }}차 · #{{ sheet }} {{ current.title }}</strong
      >
      <b v-if="current" :class="current.status">{{ states[current.status] }}</b>
      <span v-if="current"
        >{{ current.applicant }} · {{ date(current.submitted) }}</span
      >
      <button @click="$emit('back')"><List :size="14" />항목 목록</button>
    </div>
    <div v-if="loading" role="status">신청 내용을 불러오는 중입니다.</div>
    <div v-else-if="error || !current" role="alert">
      {{ error || "선택한 차수의 신청 내용을 찾을 수 없습니다." }}
      <button v-if="source" @click="load">
        <RefreshCw :size="14" />다시 조회
      </button>
    </div>
    <div v-else class="roundContent" :key="current.id">
      <div class="roundInfo">
        <strong>신청 내용</strong>
        <div class="roundNote">
          {{ current.note || "작성한 신청 내용이 없습니다." }}
        </div>
        <div v-if="current.processed" class="result">
          {{ current.processor }} · {{ date(current.processed) }}
          {{ states[current.status] }}
        </div>
        <div v-if="current.reason" class="reasonBox">
          <b>{{ index + 1 }}차 반려 사유</b>{{ current.reason }}
        </div>
        <div v-if="prior?.reason" class="reasonBox prior">
          <b
            >{{ index }}차 반려 사유 ·
            {{ prior.sheet ? "#" + prior.sheet : "단건" }}</b
          >{{ prior.reason }}
        </div>
      </div>
      <div class="roundDiff">
        <ChangeComparison
          :line="comparison"
          retry
          :rounds="{ from: Math.max(1, index), to: index + 1 }"
        />
      </div>
    </div>
  </div>
</template>
<style scoped>
.roundPanel {
  display: flex;
  flex-direction: column;
  gap: 9px;
  min-height: 215px;
  overflow: auto;
  color: #203955;
}
.roundTop {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}
.roundTop strong {
  font-size: 14px;
  overflow-wrap: anywhere;
}
.roundTop span,
.result {
  color: #62748d;
  font-size: 12px;
}
.roundTop button {
  margin-left: auto;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 6px;
}
.roundTop b {
  color: #225bc1;
  white-space: nowrap;
}
.roundTop .REJECTED {
  color: #b63638;
}
.roundTop .APPROVED,
.roundTop .EXPIRED {
  color: #08795a;
}
.roundContent {
  display: grid;
  grid-template-columns: minmax(225px, 32%) 1fr;
  gap: 18px;
  min-height: 150px;
  overflow: hidden;
}
.roundInfo,
.roundDiff {
  overflow: auto;
  min-width: 0;
  overflow-wrap: anywhere;
}
.roundInfo {
  padding: 12px 14px;
  background: #f5f8fd;
  border-radius: 7px;
  border: 1px solid #e2e9f4;
}
.roundNote,
.reasonBox {
  white-space: pre-wrap;
}
.roundNote {
  margin: 4px 0 8px;
}
.reasonBox {
  margin-top: 10px;
  padding: 8px 10px;
  border-left: 3px solid #d35645;
  background: #fff1ed;
  color: #923825;
}
.reasonBox b {
  display: block;
  margin-bottom: 3px;
}
.prior {
  background: white;
  border-color: #d59c43;
  color: #775127;
}
.roundDiff :deep(.caption) {
  padding: 3px 0 8px;
}
.roundDiff :deep(.caption label) {
  display: flex;
  align-items: center;
  gap: 5px;
}
.roundDiff :deep(td),
.roundDiff :deep(th) {
  padding: 7px 11px;
}
</style>
