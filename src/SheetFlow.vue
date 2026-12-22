<script setup lang="ts">
import { computed, ref, nextTick, onMounted } from "vue";
import { Minus, Plus, Scan, GitMerge, GitFork } from "lucide-vue-next";
import type { Hop } from "./SheetTrail.vue";
import { kinds } from "./catalog";

import FlowRound from "./FlowRound.vue";
import SheetHistory from "./SheetHistory.vue";

const props = defineProps<{ sheet: number; flow: Hop[]; paths: Hop[][] }>();
const selected = ref(props.sheet),
  zoom = ref(1),
  viewport = ref<HTMLDivElement>();
const labels: Record<string, string> = {
  APPROVED: "승인",
  EXPIRED: "삭제 승인",
  REJECTED: "반려",
  WITHDRAWN: "철회",
  APPLIED: "결재 대기",
  IN_REVIEW: "결재 중",
};
const operation: Record<string, string> = {
  NEW: "신규",
  UPDATE: "변경",
  DELETE: "삭제",
};
const groups = [
  ["approved", "승인"],
  ["rejected", "반려"],
  ["pending", "진행"],
  ["withdrawn", "철회"],
] as const;
const state = (h: Hop) =>
  h.status === "REJECTED"
    ? "rejected"
    : h.status === "WITHDRAWN"
      ? "withdrawn"
      : ["APPROVED", "EXPIRED"].includes(h.status)
        ? "approved"
        : "pending";
const date = (s?: string) =>
  s
    ? new Date(s)
        .toLocaleString("sv-SE", { timeZone: "Asia/Seoul" })
        .slice(0, 16)
    : "—";
type Card = {
  id: number;
  title: string;
  rows: Hop[];
  incoming: Set<number>;
  outgoing: Set<number>;
  rank: number;
  x: number;
  y: number;
  partial: boolean;
};
type Link = { from: Card; to: Card; rows: Hop[] };
const W = 238,
  H = 112,
  dx = 364,
  dy = 144;
const graph = computed(() => {
  const byId = new Map<string, Hop>(),
    nodes = new Map<number, Card>(),
    links = new Map<string, Link>(),
    next = new Map<string, Hop>();
  // Fully authorized sheets override the per-item view of a linked revision.
  for (const path of props.paths) for (const h of path) byId.set(h.id, h);
  for (const h of props.flow) byId.set(h.id, h);
  for (const h of byId.values()) {
    if (!h.sheet) continue;
    let n = nodes.get(h.sheet);
    if (!n) {
      n = {
        id: h.sheet,
        title: h.title || "제목 없음",
        rows: [],
        incoming: new Set(),
        outgoing: new Set(),
        rank: 0,
        x: 0,
        y: 0,
        partial: !h.applicant,
      };
      nodes.set(h.sheet, n);
    }
    n.rows.push(h);
  }
  for (const h of byId.values()) {
    if (!h.origin || !h.sheet) continue;
    const parent = byId.get(h.origin);
    if (!parent) continue;
    next.set(parent.id, h);
    if (!parent.sheet || parent.sheet === h.sheet) continue;
    const from = nodes.get(parent.sheet)!,
      to = nodes.get(h.sheet)!;
    from.outgoing.add(to.id);
    to.incoming.add(from.id);
    const key = from.id + "-" + to.id;
    const link = links.get(key) || { from, to, rows: [] };
    link.rows.push(h);
    links.set(key, link);
  }
  // Place a merge after its longest incoming branch, even when the rounds differ.
  const pending = new Map([...nodes].map(([id, n]) => [id, n.incoming.size]));
  const queue = [...nodes.values()].filter((n) => !n.incoming.size);
  for (const n of queue)
    for (const id of n.outgoing) {
      const child = nodes.get(id)!;
      child.rank = Math.max(child.rank, n.rank + 1);
      const count = pending.get(id)! - 1;
      pending.set(id, count);
      if (!count) queue.push(child);
    }
  const layers: Card[][] = [];
  for (const n of nodes.values()) (layers[n.rank] ??= []).push(n);
  const height = Math.max(1, ...layers.map((col) => col.length)) * dy + 22;
  const center = (n: Card) =>
    [...n.incoming].reduce((sum, id) => sum + nodes.get(id)!.y, 0) /
    Math.max(1, n.incoming.size);
  layers.forEach((col, i) => {
    col.sort((a, b) => center(a) - center(b) || a.id - b.id);
    col.forEach((n, j) => {
      n.x = 26 + i * dx;
      n.y = (height - (col.length - 1) * dy - H) / 2 + j * dy;
    });
  });
  let lanes = 0;
  const occupied: { x: number; y: number }[] = [];
  const edges = [...links.values()].map(({ from, to, rows }) => {
    const x = from.x + W,
      y = from.y + H / 2,
      r = to.x - 5,
      b = to.y + H / 2;
    const long = to.rank > from.rank + 1;
    const lane = long ? height + 10 + lanes++ * 30 : 0;
    const d = long
      ? "M" +
        x +
        "," +
        y +
        " H" +
        (x + 28) +
        " V" +
        lane +
        " H" +
        (r - 28) +
        " V" +
        b +
        " H" +
        r
      : "M" +
        x +
        "," +
        y +
        " C" +
        (x + 58) +
        "," +
        y +
        " " +
        (r - 58) +
        "," +
        b +
        " " +
        r +
        "," +
        b;
    // Crossing branches can share a midpoint. Keep their hit targets distinct.
    let labelX = (x + r) / 2,
      labelY = long ? lane : (y + b) / 2;
    if (!long) {
      for (const t of [0.5, 0.22, 0.78, 0.35, 0.65, 0.12, 0.88]) {
        const u = 1 - t;
        labelX =
          u * u * u * x +
          3 * u * u * t * (x + 58) +
          3 * u * t * t * (r - 58) +
          t * t * t * r;
        labelY = y + (b - y) * t * t * (3 - 2 * t);
        if (
          !occupied.some(
            (p) => Math.abs(p.x - labelX) < 49 && Math.abs(p.y - labelY) < 29,
          )
        )
          break;
      }
    }
    occupied.push({ x: labelX, y: labelY });
    return {
      from: from.id,
      to: to.id,
      rows,
      d,
      x: labelX,
      y: labelY,
    };
  });
  return {
    nodes,
    edges,
    byId,
    next,
    width: 52 + W + (layers.length - 1) * dx,
    height: height + lanes * 30,
  };
});
const active = computed(() => graph.value.nodes.get(selected.value)!);
const origin = (h: Hop) =>
  h.origin ? graph.value.byId.get(h.origin) : undefined;
type Edge = (typeof graph.value.edges)[number];
const edge = ref<Edge>();
const item = ref<Hop>();
const comparing = ref(false);
function backToItems() {
  comparing.value = false;
  if (item.value?.sheet) selected.value = item.value.sheet;
}
function clearTrace() {
  backToItems();
  item.value = undefined;
}
function showSheet(id: number) {
  if (item.value && trace.value.sheets.has(id)) {
    selected.value = id;
    comparing.value = true;
  } else navigate(id);
}
const shown = computed(() => edge.value?.rows ?? active.value.rows);
function selectEdge(e: Edge) {
  clearTrace();
  edge.value =
    edge.value?.from === e.from && edge.value.to === e.to ? undefined : e;
  selected.value = e.to;
}
function toggleItem(h: Hop) {
  item.value = item.value?.id === h.id ? undefined : h;
}
const trace = computed(() => {
  const path: Hop[] = [],
    seen = new Set<string>();
  let h = item.value;
  // Follow revision IDs in both directions so split siblings never enter the trace.
  while (h && !seen.has(h.id)) {
    seen.add(h.id);
    path.push(h);
    h = origin(h);
  }
  path.reverse();
  h = item.value && graph.value.next.get(item.value.id);
  while (h && !seen.has(h.id)) {
    seen.add(h.id);
    path.push(h);
    h = graph.value.next.get(h.id);
  }
  return {
    ids: seen,
    sheets: new Set(path.map((h) => h.sheet)),
    path,
    latest: path[path.length - 1],
  };
});
const edgeSelected = (e: Edge) =>
  e.from === edge.value?.from && e.to === edge.value.to;
const edgeLit = (e: Edge) =>
  item.value ? e.rows.some((h) => trace.value.ids.has(h.id)) : edgeSelected(e);
const nodeLit = (id: number) =>
  item.value
    ? trace.value.sheets.has(id)
    : edge.value && (id === edge.value.from || id === edge.value.to);
const line = (h: Hop) => ({
  reqId: h.anchor || h.id,
  targetTypeCd: h.kind,
  wordNm: h.name,
});
async function navigate(id: number) {
  comparing.value = false;
  edge.value = undefined;
  item.value = undefined;
  selected.value = id;
  await nextTick();
  const box = viewport.value;
  const card = box?.querySelector<HTMLElement>(
    '.sheetNode[aria-pressed="true"]',
  );
  if (box && card) {
    const a = card.getBoundingClientRect(),
      v = box.getBoundingClientRect();
    if (
      a.left < v.left ||
      a.right > v.right ||
      a.top < v.top ||
      a.bottom > v.bottom
    )
      card.scrollIntoView({ block: "nearest", inline: "nearest" });
  }
}
function fit() {
  const el = viewport.value;
  if (el)
    zoom.value = Math.max(
      0.4,
      Math.min(
        1,
        (el.clientWidth - 6) / graph.value.width,
        (el.clientHeight - 6) / graph.value.height,
      ),
    );
}
onMounted(() => navigate(props.sheet));
</script>
<template>
  <div class="flowBody">
    <div class="flowBar">
      <strong>신청서 {{ graph.nodes.size }}건</strong
      ><template v-if="item">
        <b class="pathName">{{ item.name }}</b>
        <span class="pathText" aria-live="polite">{{
          trace.path.map((h) => (h.sheet ? "#" + h.sheet : "단건")).join(" → ")
        }}</span>
        <b :class="state(trace.latest)">{{
          state(trace.latest) === "approved"
            ? "최종 승인"
            : labels[trace.latest.status]
        }}</b>
        <button @click="clearTrace">강조 해제</button
        ><span v-if="!comparing" class="roundHint"
          >강조된 신청서를 눌러 차수별 비교</span
        > </template
      ><span v-else
        >연결선의 건수를 눌러 이동 항목을 확인하고, 항목을 선택해 전체 경로를
        보세요.</span
      >
      <button class="home" @click="navigate(sheet)">
        기준 신청서 #{{ sheet }}
      </button>
      <button
        aria-label="축소"
        :disabled="zoom <= 0.4"
        @click="zoom = Math.max(0.4, zoom - 0.15)"
      >
        <Minus :size="14" />
      </button>
      <button aria-label="기본 배율" @click="zoom = 1">
        {{ Math.round(zoom * 100) }}%
      </button>
      <button
        aria-label="확대"
        :disabled="zoom >= 1.6"
        @click="zoom = Math.min(1.6, zoom + 0.15)"
      >
        <Plus :size="14" />
      </button>
      <button aria-label="전체 맞춤" title="전체 맞춤" @click="fit">
        <Scan :size="15" />
      </button>
    </div>
    <div class="flowView" ref="viewport" aria-label="신청서 흐름도">
      <div
        class="canvasSize"
        :style="{
          width: graph.width * zoom + 'px',
          height: graph.height * zoom + 'px',
        }"
      >
        <div
          class="canvas"
          :style="{
            width: graph.width + 'px',
            height: graph.height + 'px',
            transform: 'scale(' + zoom + ')',
          }"
        >
          <svg
            class="links"
            :width="graph.width"
            :height="graph.height"
            aria-label="신청서 간 이동 건수"
          >
            <defs>
              <marker
                id="flowArrow"
                markerWidth="7"
                markerHeight="8"
                refX="5"
                refY="4"
                orient="auto"
              >
                <path d="M0,0 L6,4 L0,8 Z" fill="#5683cb" />
              </marker>
              <marker
                id="traceArrow"
                markerWidth="6"
                markerHeight="7"
                refX="5"
                refY="3.5"
                orient="auto"
              >
                <path d="M0,0 L6,3.5 L0,7 Z" fill="#1557d8" />
              </marker>
            </defs>
            <path
              v-for="e in graph.edges"
              :key="'path-' + e.from + '-' + e.to"
              :d="e.d"
              :class="{ lit: edgeLit(e) }"
              :stroke-width="edgeLit(e) ? 3.5 : 2"
              :stroke="
                edgeLit(e)
                  ? '#1557d8'
                  : edge || item
                    ? '#bac9dc'
                    : selected === e.from || selected === e.to
                      ? '#3974de'
                      : '#90aacf'
              "
              fill="none"
              :marker-end="edgeLit(e) ? 'url(#traceArrow)' : 'url(#flowArrow)'"
            />
            <g
              v-for="e in graph.edges"
              :key="e.from + '-' + e.to"
              :data-link="e.from + '-' + e.to"
              role="button"
              tabindex="0"
              class="edgeCount"
              :class="{ lit: edgeLit(e) }"
              :aria-label="
                '#' + e.from + ' → #' + e.to + ' 이동 ' + e.rows.length + '건'
              "
              :aria-pressed="edgeSelected(e)"
              @click="selectEdge(e)"
              @keydown.enter.prevent="selectEdge(e)"
              @keydown.space.prevent="selectEdge(e)"
            >
              <title>
                #{{ e.from }} → #{{ e.to }} ·
                {{ e.rows.map((h) => h.name).join(", ") }}
              </title>
              <rect
                :x="e.x - 22"
                :y="e.y - 11"
                width="44"
                height="22"
                rx="11"
                fill="white"
                stroke="#afc7ec"
              />
              <text
                :x="e.x"
                :y="e.y + 4"
                font-size="12"
                text-anchor="middle"
                fill="#2356a9"
              >
                {{ e.rows.length }}건
              </text>
            </g>
          </svg>
          <button
            v-for="n in graph.nodes.values()"
            :key="n.id"
            class="sheetNode"
            :class="{
              lit: nodeLit(n.id),
              inspecting: comparing && selected === n.id,
              muted: (item || edge) && !nodeLit(n.id),
            }"
            :aria-pressed="selected === n.id"
            :aria-label="'신청서 #' + n.id + ' ' + n.title"
            :title="n.title"
            :style="{
              left: n.x + 'px',
              top: n.y + 'px',
              width: W + 'px',
              height: H + 'px',
            }"
            @click="showSheet(n.id)"
          >
            <span class="nodeHead"
              ><b>#{{ n.id }}</b>
              <span v-if="n.incoming.size > 1"
                ><GitMerge :size="13" />통합</span
              >
              <span v-if="n.outgoing.size > 1"><GitFork :size="13" />분할</span>
              <span v-if="n.incoming.size <= 1 && n.outgoing.size <= 1">{{
                n.incoming.size || n.rows.some((h) => h.origin)
                  ? "재신청"
                  : "최초 신청"
              }}</span>
              <small>{{ n.partial ? "관련 " : "" }}{{ n.rows.length }}건</small>
            </span>
            <strong>{{ n.title }}</strong>
            <span class="resultCounts"
              ><template v-for="[key, text] in groups" :key="key"
                ><b v-if="n.rows.some((h) => state(h) === key)" :class="key"
                  >{{ text }}
                  {{ n.rows.filter((h) => state(h) === key).length }}</b
                ></template
              ></span
            >
          </button>
        </div>
      </div>
    </div>
    <FlowRound
      v-if="comparing && item"
      :key="item.id"
      :path="trace.path"
      :sheet="selected"
      :kind="item.kind"
      @back="backToItems"
    />
    <template v-else>
      <div v-if="active" class="flowHeading">
        <template v-if="edge"
          ><strong
            >#{{ edge.from }} → #{{ edge.to }} · 이동 항목
            {{ shown.length }}건</strong
          ><span>도착 신청서 기준</span
          ><button @click="navigate(selected)">필터 해제</button></template
        ><strong v-else>#{{ selected }} · {{ active.title }}</strong
        ><span v-if="!edge"
          >{{ active.partial ? "관련 항목만 표시" : "항목별 처리 내역" }}
          {{ active.rows.length }}건</span
        ><small
          >{{ active.rows[0].applicant }} ·
          {{ date(active.rows[0].created || active.rows[0].submitted) }}</small
        >
      </div>
      <div v-if="active" class="flowDetails" :key="selected + '-' + edge?.from">
        <table aria-label="신청서별 처리 내역">
          <thead>
            <tr>
              <th>대상 · 유형</th>
              <th>항목명</th>
              <th>이전 신청서</th>
              <th>처리 결과</th>
              <th>처리자 · 처리일시</th>
              <th>{{ edge ? "도착 건 반려 사유" : "반려 사유" }}</th>
              <th>재신청서</th>
              <th>상세</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="h in shown"
              :key="h.id"
              :aria-selected="item?.id === h.id"
              tabindex="0"
              @click="toggleItem(h)"
              @keydown.enter.self.prevent="toggleItem(h)"
              @keydown.space.self.prevent="toggleItem(h)"
            >
              <td>{{ kinds[h.kind] }} {{ operation[h.operation || ""] }}</td>
              <td>
                <strong>{{ h.name }}</strong>
              </td>
              <td>
                <button
                  v-if="origin(h)?.sheet"
                  @click.stop="navigate(origin(h)!.sheet!)"
                >
                  #{{ origin(h)?.sheet }}</button
                ><template v-else>{{ origin(h) ? "단건" : "—" }}</template>
              </td>
              <td>
                <b :class="state(h)">{{ labels[h.status] }}</b>
              </td>
              <td>
                {{ h.processor || "—"
                }}<small v-if="h.processed">{{ date(h.processed) }}</small>
              </td>
              <td class="flowReason">{{ h.reason || "—" }}</td>
              <td>
                <button
                  v-if="graph.next.get(h.id)?.sheet"
                  @click.stop="navigate(graph.next.get(h.id)!.sheet!)"
                >
                  #{{ graph.next.get(h.id)?.sheet }}</button
                ><template v-else>—</template>
              </td>
              <td><SheetHistory v-if="h.inspect" :line="line(h)" /></td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>
  </div>
</template>
<style scoped>
.flowView .sheetNode.lit.inspecting {
  background: white;
  box-shadow:
    0 0 0 3px #1557d8,
    0 4px 10px #164fa924;
}
.flowView .inspecting::before {
  content: "비교 중";
  position: absolute;
  top: -13px;
  right: 12px;
  border-radius: 5px;
  background: #1557d8;
  color: white;
  font-size: 11px;
  line-height: 21px;
  padding: 0 7px;
}
.roundHint {
  white-space: nowrap;
  color: #4569a2;
}
@media (max-width: 1100px) {
  .roundHint {
    display: none;
  }
}

.edgeCount {
  cursor: pointer;
  outline: none;
}
.edgeCount rect {
  stroke: #789ddd;
  stroke-width: 1.3;
}
.edgeCount:hover rect,
.edgeCount:focus-visible rect {
  stroke: #184dc9;
  stroke-width: 2.5;
}
.edgeCount.lit rect {
  fill: #1557d8;
  stroke: #1557d8;
}
.edgeCount.lit text {
  fill: white;
  font-weight: 700;
}
.flowView .sheetNode.lit {
  border-color: #1557d8;
  box-shadow: 0 0 0 2px #165de452;
  background: #eff6ff;
}
.flowView .sheetNode.muted {
  opacity: 0.58;
}
.pathName,
.pathText {
  white-space: nowrap;
  overflow: auto;
  max-width: 32%;
  color: #1851b1;
}
.flowBar button,
.flowBar strong {
  flex-shrink: 0;
}
.flowDetails > table > tbody > tr {
  cursor: pointer;
}
.flowDetails > table > tbody > tr:hover {
  background: #f5f9ff;
}
.flowDetails > table > tbody > tr[aria-selected="true"] {
  background: #e9f2ff;
  box-shadow: inset 3px 0 #1557d8;
}

.flowBody {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 14px 20px 20px;
  max-height: calc(90vh - 125px);
  overflow: auto;
}
.flowBar,
.flowHeading,
.nodeHead,
.nodeHead span,
.resultCounts {
  display: flex;
  align-items: center;
  gap: 8px;
}
.flowBar {
  color: #607592;
  font-size: 12px;
}
.flowBar strong,
.flowHeading strong {
  color: #1e3657;
  font-size: 14px;
}
.home,
.nodeHead small,
.flowHeading small {
  margin-left: auto;
}
.flowBar button {
  height: 28px;
  padding: 0 9px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.flowView {
  overflow: auto;
  min-height: 170px;
  max-height: min(41vh, 420px);
  border: 1px solid #d7e2f1;
  background:
    radial-gradient(#d7e3f4 0.8px, transparent 0.9px) 0 0/15px 15px,
    #f6f9fe;
  border-radius: 8px;
  flex-shrink: 1;
}
.canvasSize {
  margin: auto;
  position: relative;
  overflow: hidden;
}
.canvas {
  position: absolute;
  top: 0;
  left: 0;
  transform-origin: 0 0;
}
svg.links {
  width: 100%;
  height: 100%;
  display: block;
  position: absolute;
  inset: 0;
  max-width: none;
}
.sheetNode {
  position: absolute;
  overflow: visible;
  display: block;
  text-align: left;
  padding: 13px 15px;
  border: 1px solid #b5c9e4;
  border-radius: 9px;
  background: white;
  color: #203954;
  box-shadow: 0 3px 7px #2446740c;
  white-space: nowrap;
}
.sheetNode:hover,
.sheetNode[aria-pressed="true"] {
  border-color: #316ae3;
  box-shadow: 0 0 0 2px #447af440;
  background: #fff;
}
.sheetNode strong {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  font-size: 14px;
  margin: 9px 0;
}
.nodeHead b {
  font-size: 14px;
  color: #225bc1;
}
.nodeHead span {
  font-size: 11px;
  gap: 3px;
  background: #edf1fd;
  color: #3457a5;
  padding: 2px 6px;
  border-radius: 4px;
}
.nodeHead small,
.flowHeading small {
  color: #64768c;
  font-size: 12px;
  white-space: nowrap;
}
.resultCounts {
  gap: 12px;
  font-size: 12px;
}
.approved {
  color: #047556;
}
.rejected {
  color: #b63638;
}
.pending {
  color: #245bc1;
}
.withdrawn {
  color: #69788b;
}
.flowHeading {
  flex-wrap: wrap;
  color: #516b91;
  overflow-wrap: anywhere;
}
.flowDetails {
  overflow: auto;
  min-height: 118px;
  border: 1px solid #e0e7f1;
  border-radius: 6px;
}
.flowDetails > table {
  border-spacing: 0;
  width: 100%;
  min-width: 940px;
  text-align: left;
}
.flowDetails > table > thead th,
.flowDetails > table > tbody > tr > td {
  padding: 9px 12px;
  white-space: nowrap;
  border-bottom: 1px solid #e3eaf5;
}
.flowDetails > table > thead th {
  position: sticky;
  top: 0;
  background: #eff4fa;
  color: #3d536f;
  z-index: 1;
}
.flowDetails > table > tbody > tr > td:is(:nth-child(2), :nth-child(6)) {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  max-width: 250px;
}
.flowDetails td > small {
  display: block;
  color: #617797;
  font-size: 12px;
}
.flowDetails td > button {
  color: #245fce;
}
</style>
