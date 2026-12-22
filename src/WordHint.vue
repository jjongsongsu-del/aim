<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useSession } from "./session";
import { kinds, resources, type Kind, type Row } from "./catalog";
const props = defineProps<{
  row: Row;
  field: "wordNm" | "engNm" | "engAbbrNm";
  enabled: boolean;
  checked?: Match[];
  options?: string[];
}>();
const emit = defineEmits<{ selectAbbr: [value: string] }>();
const session = useSession();
import type { Match } from "./wordCheck";
const fallback = ref<Match[]>([]);
const matches = computed(() =>
    text.value && text.value === props.row[props.field].trim()
      ? (props.checked ?? fallback.value)
      : [],
  ),
  text = ref("");
function typed(e: Event) {
  const el = e.target as HTMLInputElement;
  if (!(el instanceof HTMLInputElement)) return;
  text.value = el.readOnly ? "" : el.value.trim();
}
watch(
  () => [
    text.value,
    props.field,
    props.enabled,
    props.row.stdDivCd,
    props.row.wordId,
    props.row.targetTypeCd,
    props.row.reqId,
    session.token,
  ],
  (_, __, cleanup) => {
    fallback.value = [];
    const value = text.value;
    if (
      props.checked !== undefined ||
      !props.enabled ||
      !value ||
      props.field === "engNm" ||
      value.length > 160
    )
      return;
    let active = true;
    const timer = setTimeout(async () => {
      try {
        const list = await session.call(
          `standard/${resources[props.row.targetTypeCd]}/availability`,
          {
            stdDivCd: props.row.stdDivCd,
            field: props.field,
            value,
            excludeWordId:
              props.row.applyType === "NEW" ? "" : props.row.wordId,
          },
        );
        if (active) fallback.value = list.matches;
      } catch {
        /* The mandatory duplicate check runs separately. */
      }
    }, 250);
    cleanup(() => {
      active = false;
      clearTimeout(timer);
    });
  },
  { flush: "sync" },
);
watch(
  () => props.row,
  () => (text.value = ""),
);
</script>
<template>
  <span
    class="wordInput"
    :class="{ withOptions: options?.length }"
    @focusin="typed"
    @input="typed"
    @focusout="text = ''"
    @keydown.esc="text = ''"
  >
    <slot />
    <span v-if="options?.length" class="suggestions" role="group" aria-label="추천 영문약어">
      <button v-for="(option, i) in options" type="button" :key="option"
        :aria-pressed="option === row.engAbbrNm"
        @click.prevent="emit('selectAbbr', option)"
        :title="i === 0 ? '최우선 추천' : undefined"
      ><span v-if="i === 0" aria-label="최우선 추천">★</span>{{ option }}</button>
    </span>
    <span class="bubble" v-if="matches.length" role="status" aria-live="polite">
      <span v-for="m in matches" class="match"
        ><strong>{{ m.name }}</strong
        ><template v-if="m.kind !== 'WORD'">
          · {{ kinds[m.kind as Kind] }}</template
        ><template v-if="m.english"> · {{ m.english }}</template
        ><template v-if="m.abbr"> ({{ m.abbr }})</template
        ><small v-if="m.person"
          >{{ m.status === "APPLIED" ? "신청" : "결재 진행" }} · {{ m.person
          }}{{ m.department ? " / " + m.department : "" }}</small
        ><small v-else>등록됨</small></span
      >
    </span></span
  >
</template>
<style scoped>
.wordInput {
  position: relative;
  display: flex;
  min-width: 0;
  flex: 1;
}
.wordInput :slotted(input) {
  width: 100%;
  min-width: 0;
}
.withOptions {
  flex-direction: column;
  align-self: start;
}
.withOptions :slotted(input) {
  min-height: 34px;
}
.suggestions {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-top: 5px;
}
.wordInput .suggestions button {
  min-width: 0;
  width: auto;
  flex: 1 0 auto;
  padding: 3px 7px;
  height: auto;
  font-size: 12px;
  border: 1px solid #c2d1e6;
  background: #f5f8fc;
  color: #254369;
  white-space: normal;
  overflow-wrap: anywhere;
}
.suggestions button[aria-pressed="true"] {
  background: #1857aa;
  border-color: #1857aa;
  color: white;
}
.withOptions .bubble { top: 38px; }
.bubble {
  position: absolute;
  top: calc(100% + 7px);
  left: 0;
  width: 100%;
  z-index: 12;
  background: #f5f9ff;
  color: #203851;
  border: 1px solid #99b9ef;
  box-shadow: 0 4px 14px #16376722;
  border-radius: 6px;
  padding: 4px 11px;
  pointer-events: none;
  white-space: normal;
  overflow-wrap: anywhere;
  font-size: 13px;
  line-height: 1.5;
  text-align: left;
  font-weight: 400;
}
.bubble:before {
  content: "";
  position: absolute;
  top: -6px;
  left: 17px;
  width: 10px;
  height: 10px;
  background: #f5f9ff;
  border: solid #99b9ef;
  border-width: 1px 0 0 1px;
  transform: rotate(45deg);
}
.match {
  display: block;
  padding: 5px 0;
}
.match + .match {
  border-top: 1px solid #dbe7f8;
}
.match small {
  display: block;
  color: #2a5599;
  font-size: 12px;
}
</style>
