<script setup lang="ts">
import { ref } from "vue";
import { useSession } from "./session";
import type { Row } from "./catalog";
const props = defineProps<{ row: Row }>(),
  emit = defineEmits<{
    error: [message: string];
    generated: [value: string];
  }>(),
  session = useSession(),
  busy = ref(false);
async function generate() {
  const row = props.row,
    { engNm, wordNm, stdDivCd, engAbbrNm } = row;
  busy.value = true;
  emit("error", "");
  try {
    const value = await session.call("standard/words/generate-abbreviation", {
      engNm,
      wordNm,
      stdDivCd,
      excludeWordId: row.wordId || "",
    });
    if (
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
      emit("generated", value);
    }
  } catch (e) {
    emit("error", (e as Error).message);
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
