<script setup lang="ts">
import { ref, watch, onBeforeUnmount } from "vue";
import { useSession } from "./session";
import type { Row } from "./catalog";
const props = defineProps<{ row: Row }>(),
  emit = defineEmits<{
    error: [message: string];
    generated: [value: string];
    choices: [values: string[]];
  }>(),
  session = useSession(),
  busy = ref(false);
let revision = 0;
function clear() {
  revision++;
  emit("choices", []);
}
watch(() => [props.row, props.row.engNm, props.row.wordNm, props.row.stdDivCd, props.row.wordId], clear, { flush: "sync" });
onBeforeUnmount(clear);
async function generate() {
  clear();
  const request = revision;
  const row = props.row,
    { engNm, wordNm, stdDivCd, engAbbrNm } = row;
  busy.value = true;
  emit("error", "");
  try {
    const values: string[] = await session.call("standard/words/abbreviation-options", {
      engNm,
      wordNm,
      stdDivCd,
      excludeWordId: row.wordId || "",
    });
    if (
      request === revision &&
      props.row === row &&
      engNm === row.engNm &&
      wordNm === row.wordNm &&
      stdDivCd === row.stdDivCd &&
      engAbbrNm === row.engAbbrNm
    ) {
      row.engNm = engNm
        .trim()
        .replace(/\s+/g, " ")
        .replace(/\b[a-z]/g, (c) => c.toUpperCase());
      emit("generated", values[0]);
      emit("choices", values);
    }
  } catch (e) {
    if (request === revision) emit("error", (e as Error).message);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <button type="button" :disabled="busy || !row.engNm.trim()" @click="generate">
    {{ busy ? "생성 중" : "약어생성" }}
  </button>
</template>
