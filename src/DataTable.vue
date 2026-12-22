<script setup lang="ts">
import { ref, computed, watch } from "vue";
import { Download, ArrowUpDown } from "lucide-vue-next";
import { useSession } from "./session";
const props = defineProps<{
  title: string;
  columns: string[];
  rows: (string | number | undefined | null)[][];
  selectable?: boolean;
}>();
const emit = defineEmits<{ pick: [index: number] }>();
const session = useSession();
const sort = ref(-1),
  dir = ref(1),
  index = ref(-1),
  msg = ref("");
const data = computed(() => {
  const items = props.rows.map((cells, id) => ({ cells, id }));
  if (sort.value >= 0)
    items.sort(
      (a, b) =>
        dir.value *
        String(a.cells[sort.value] ?? "").localeCompare(
          String(b.cells[sort.value] ?? ""),
          "ko",
          { numeric: true },
        ),
    );
  return items;
});
let first: number[] = [];
function copy(i: number, j: number, e: MouseEvent) {
  if (!e.shiftKey || !first.length) {
    first = [i, j];
    index.value = data.value[i].id;
    msg.value = "";
    return;
  }
  const block = data.value
    .slice(Math.min(i, first[0]), Math.max(i, first[0]) + 1)
    .map((row) =>
      row.cells
        .slice(Math.min(j, first[1]), Math.max(j, first[1]) + 1)
        .join("\t"),
    )
    .join("\n");
  navigator.clipboard
    .writeText(block)
    .then(() => (msg.value = "선택 영역 복사 완료"))
    .catch(() => (msg.value = "클립보드 권한을 확인하세요."));
}
watch(
  () => props.rows,
  () => {
    index.value = -1;
    first = [];
  },
);
async function download() {
  try {
    const blob = await session.call("export/table", {
      headers: props.columns,
      rows: data.value.map((x) => x.cells.map((v) => String(v ?? ""))),
    });
    const a = document.createElement("a");
    a.href = URL.createObjectURL(blob);
    a.download = props.title + ".xlsx";
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 10000);
  } catch (e) {
    msg.value = (e as Error).message;
  }
}
</script>
<template>
  <div class="related">
    <div class="relTitle">
      <strong>{{ title }}</strong> <b>{{ rows.length }}건</b>
      <small>{{ msg }}</small>
      <button
        v-if="selectable"
        :disabled="index < 0"
        class="primary"
        @click="emit('pick', index)"
      >
        선택
      </button>
      <button
        @click="download"
        :disabled="!rows.length"
        :title="title + ' 엑셀 다운로드'"
      >
        <Download />엑셀
      </button>
    </div>
    <div class="tableScroll">
      <table>
        <thead>
          <tr>
            <th
              v-for="(col, i) in columns"
              @click="
                dir = sort === i ? -dir : 1;
                sort = i;
                first = [];
              "
            >
              {{ col }} <ArrowUpDown v-if="sort !== i" /><span v-else>{{
                dir === 1 ? "↑" : "↓"
              }}</span>
            </th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="(row, i) in data"
            :class="{ highlight: row.id === index }"
            @dblclick="selectable && emit('pick', row.id)"
          >
            <td v-for="(v, j) in row.cells" @click="copy(i, j, $event)">
              {{ v ?? "–" }}
            </td>
          </tr>
        </tbody>
      </table>
      <p v-if="!rows.length">조회된 데이터가 없습니다.</p>
    </div>
  </div>
</template>
