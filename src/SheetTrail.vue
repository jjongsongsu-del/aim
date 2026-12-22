<script setup lang="ts">
import { computed, ref } from "vue";
import { GitBranch, X } from "lucide-vue-next";
import { useSession } from "./session";
import { kinds } from "./catalog";
import type { Line } from "./sheetSelection";
import SheetFlow from "./SheetFlow.vue";
import SheetHistory from "./SheetHistory.vue";
export type Hop = {
  origin?: string;
  operation?: string;
  applicant?: string;
  created?: string;
  anchor: string;
  id: string;
  sheet?: number;
  title?: string;
  kind: Line["targetTypeCd"];
  name: string;
  status: string;
  reason?: string;
  submitted: string;
  processed?: string;
  processor?: string;
  inspect: boolean;
};
type Report = {
  header: { title: string; applicant: string };
  flow: Hop[];
  items: Hop[][];
};
const diagram = ref(true);
const props = defineProps<{ sheet: number; lines: Line[] }>();
const api = useSession(),
  modal = ref<HTMLDialogElement>(),
  report = ref<Report>(),
  error = ref(""),
  target = ref(0),
  status = ref(""),
  keyword = ref("");
const label: Record<string, string> = {
  APPROVED: "승인",
  EXPIRED: "삭제 승인",
  REJECTED: "반려",
  WITHDRAWN: "철회",
  APPLIED: "결재 대기",
  IN_REVIEW: "결재 중",
};
const state = (h: Hop) =>
  ["APPROVED", "EXPIRED"].includes(h.status)
    ? "approved"
    : h.status === "REJECTED"
      ? "rejected"
      : h.status === "WITHDRAWN"
        ? "withdrawn"
        : "pending";
const groups = [
  ["", "전체"],
  ["approved", "최종 승인"],
  ["pending", "결재 진행"],
  ["rejected", "반려"],
  ["withdrawn", "철회"],
];
const date = (v: string) =>
  new Date(v).toLocaleString("sv-SE", { timeZone: "Asia/Seoul" }).slice(0, 16);
const lineMap = computed(() => new Map(props.lines.map((r) => [r.reqId, r])));
const tracks = computed(() =>
  (report.value?.items || []).map((path) => {
    const first = path[0],
      last = path[path.length - 1];
    return {
      path,
      first,
      last,
      result: state(last),
      line: lineMap.value.get(first.anchor),
    };
  }),
);
const depth = computed(() =>
  Math.max(1, ...tracks.value.map((t) => t.path.length)),
);
const branches = computed(() => {
  const map = new Map<number, { id: number; title?: string; count: number }>();
  for (const { path } of tracks.value)
    for (const h of path.slice(1)) {
      if (!h.sheet) continue;
      const branch = map.get(h.sheet) || {
        id: h.sheet,
        title: h.title,
        count: 0,
      };
      branch.count++;
      map.set(h.sheet, branch);
    }
  return [...map.values()].sort((a, b) => a.id - b.id);
});
const visible = computed(() =>
  tracks.value.filter(
    (t) =>
      (!target.value || t.path.some((h) => h.sheet === target.value)) &&
      (!status.value || t.result === status.value) &&
      t.path.some((h) =>
        [h.name, h.title, h.sheet ? "#" + h.sheet : "단건", kinds[h.kind]]
          .join(" ")
          .toLowerCase()
          .includes(keyword.value.trim().toLowerCase()),
      ),
  ),
);
function reset() {
  target.value = 0;
  status.value = "";
  keyword.value = "";
}
async function open() {
  diagram.value = true;
  reset();
  report.value = undefined;
  error.value = "";
  modal.value?.showModal();
  try {
    report.value = await api.call("sheets/" + props.sheet + "/history");
  } catch (e) {
    error.value = (e as Error).message;
  }
}
</script>
<template>
  <button class="trailOpen" @click="open">
    <GitBranch :size="15" />신청서 전체 이력
  </button>
  <Teleport to="body">
    <dialog
      class="trail"
      ref="modal"
      aria-label="신청서 전체 이력"
      @keydown.stop
    >
      <div class="trailHead">
        <GitBranch :size="18" /><strong>신청서 전체 이력</strong
        ><span v-if="report">#{{ sheet }} · {{ report.header.title }}</span
        ><button aria-label="신청서 이력 닫기" @click="modal?.close()">
          <X :size="17" />
        </button>
      </div>
      <p v-if="!report" role="status">
        {{ error || "이력을 불러오는 중입니다." }}
      </p>
      <div v-else>
        <div class="trailTabs">
          <button :aria-pressed="diagram" @click="diagram = true">
            <GitBranch :size="15" />신청서 흐름도</button
          ><button :aria-pressed="!diagram" @click="diagram = false">
            항목별 신청 경로
          </button>
        </div>
        <SheetFlow
          v-if="diagram"
          :sheet="sheet"
          :flow="report.flow"
          :paths="report.items"
        />
        <div class="trailBody" v-else>
          <div class="trailTotals">
            <button
              v-for="[key, title] in groups"
              :key="key"
              :aria-pressed="key === status"
              @click="status = key"
            >
              {{ title }}
              <b :class="key">{{
                key
                  ? tracks.filter((t) => t.result === key).length
                  : tracks.length
              }}</b>
            </button>
          </div>
          <div class="trailBranches" v-if="branches.length">
            <strong>재신청서 {{ branches.length }}건</strong>
            <button :aria-pressed="target === 0" @click="target = 0">
              전체 경로
            </button>
            <button
              v-for="b in branches"
              :key="b.id"
              :title="b.title"
              :aria-pressed="target === b.id"
              @click="target = b.id"
            >
              #{{ b.id }} · {{ b.count }}건
            </button>
          </div>
          <div class="trailFilters">
            <strong>항목별 신청 경로 · {{ visible.length }}건</strong>
            <input
              type="search"
              aria-label="이력 검색"
              placeholder="항목명, 신청서 번호, 제목"
              v-model="keyword"
            />
            <button @click="reset">초기화</button>
          </div>
          <div class="trailGrid">
            <table
              aria-label="항목별 신청 경로"
              :style="{ minWidth: 360 + depth * 218 + 'px' }"
            >
              <thead>
                <tr>
                  <th style="width: 185px">최초 신청 항목</th>
                  <th v-for="i in depth" :key="i">
                    {{ i }}차 {{ i === 1 ? "최초 신청" : "재신청" }}
                  </th>
                  <th style="width: 175px">최신 처리 결과</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="t in visible" :key="t.first.anchor">
                  <td>
                    <small>{{ kinds[t.first.kind] }}</small><strong>{{
                      t.first.name
                    }}</strong>
                    <SheetHistory
                      v-if="t.line && t.first.inspect"
                      :line="t.line"
                    />
                  </td>
                  <td
                    v-for="(h, i) in t.path"
                    :key="h.id"
                    :class="{ selectedHop: h.sheet === (target || sheet) }"
                  >
                    <div class="hopTitle">
                      <strong>{{ h.sheet ? "#" + h.sheet : "단건" }}</strong><b
                        :class="state(h)"
                        >{{ label[h.status] }}</b
                      >
                    </div>
                    <div>{{ h.title || h.name }}</div>
                    <small>{{ date(h.submitted) }}</small>
                    <div
                      class="renamed"
                      v-if="i && h.name !== t.path[i - 1].name"
                    >
                      변경명 · {{ h.name }}
                    </div>
                    <div class="rejected" v-if="h.reason">
                      반려 사유 · {{ h.reason }}
                    </div>
                  </td>
                  <td
                    v-if="depth > t.path.length"
                    :colspan="depth - t.path.length"
                    class="trailEmpty"
                  >
                    —
                  </td>
                  <td>
                    <b :class="t.result">{{
                      t.result === "approved"
                        ? "최종 승인"
                        : label[t.last.status]
                    }}</b>
                    {{ t.last.sheet ? "#" + t.last.sheet : "단건" }}
                    <small
                      >{{ t.last.processor }}
                      {{
                        t.last.processed ? date(t.last.processed) : ""
                      }}</small
                    >
                  </td>
                </tr>
              </tbody>
            </table>
            <p v-if="!visible.length">조건에 맞는 항목이 없습니다.</p>
          </div>
        </div>
      </div>
    </dialog>
  </Teleport>
</template>
<style scoped>
.trailOpen,
.trailHead,
.trailBranches,
.trailFilters,
.hopTitle {
  display: flex;
  align-items: center;
  gap: 8px;
}
.trailOpen {
  color: #245fce;
}
.trail {
  width: min(1240px, 95vw);
  max-height: 90vh;
  border: 1px solid #d8e0ed;
  border-radius: 10px;
  padding: 0;
  color: #243a55;
  font-size: 13px;
  line-height: 1.55;
}
.trail::backdrop {
  background: #1e314969;
}
.trailHead {
  padding: 14px 20px;
  border-bottom: 1px solid #dde5f2;
}
.trailHead strong {
  font-size: 17px;
  white-space: nowrap;
}
.trailHead span {
  color: #526e94;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.trailHead button,
.trailFilters input {
  margin-left: auto;
}
.trailTabs {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 10px 20px;
  border-bottom: 1px solid #dde5f2;
}
.trailTabs button {
  display: flex;
  align-items: center;
  gap: 6px;
  color: #435d7c;
}
.trailBody {
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  gap: 14px;
  max-height: calc(90vh - 124px);
}
.trailTotals {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 10px;
}
.trailTotals button {
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: auto;
  gap: 6px;
  padding: 9px 14px;
  background: #f8faff;
  border: 1px solid #dfe7f2;
  border-radius: 6px;
}
.trailTotals b {
  font-size: 21px;
}
.trail button[aria-pressed="true"] {
  background: #edf4ff;
  color: #164fb8;
  border-color: #6797f7;
}
.trailBranches {
  max-height: 100px;
  overflow: auto;
  flex-wrap: wrap;
}
.trailBranches strong {
  margin-right: 5px;
}
.trailFilters input {
  width: 235px;
}
.trailGrid {
  overflow: auto;
  border: 1px solid #dee6f0;
  border-radius: 6px;
  min-height: 100px;
}
table {
  width: 100%;
  table-layout: fixed;
  border-spacing: 0;
}
th,
td {
  padding: 11px 14px;
  vertical-align: top;
  text-align: left;
  white-space: normal;
  overflow-wrap: anywhere;
  border-bottom: 1px solid #e4eaf3;
  border-right: 1px solid #e4eaf3;
  background: white;
}
th {
  position: sticky;
  top: 0;
  z-index: 2;
  background: #f0f4fa;
}
td:first-child,
th:first-child {
  position: sticky;
  left: 0;
}
td:last-child,
th:last-child {
  position: sticky;
  right: 0;
}
th:first-child,
th:last-child {
  z-index: 3;
}
td:first-child strong,
small {
  display: block;
}
td:first-child strong {
  margin: 2px 0 8px;
}
small,
.trailEmpty {
  color: #687f9f;
  font-size: 12px;
}
.hopTitle {
  margin-bottom: 4px;
  color: #1a54ab;
}
.selectedHop {
  background: #f4f8ff;
}
.approved {
  color: #087454;
}
.rejected {
  color: #ae372d;
  white-space: pre-wrap;
}
.pending,
.renamed {
  color: #205bb8;
}
.withdrawn {
  color: #63728b;
}
p {
  padding: 20px;
  text-align: center;
}
</style>
