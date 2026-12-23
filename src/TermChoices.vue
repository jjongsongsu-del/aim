<script setup lang="ts">
import {computed,ref,watch} from "vue";
import {ChevronDown,Star} from "lucide-vue-next";
import type {Part, Index} from "./termSplit";
const props=defineProps<{selected:number;words:Index;compact?:boolean}>();
const paths=defineModel<Part[][]>("paths",{required:true});
const emit=defineEmits<{choose:[index:number]}>();
const active=computed(()=>paths.value[props.selected]??[]);
const open=ref(false);
watch(()=>paths.value,()=>open.value=false);
function choose(index:number){
  open.value=false;
  emit("choose",index);
}
const homonyms = computed(() =>
  [...new Set(active.value.map((p) => p.wordNm))].filter(
    (n) => (props.words.get(n)?.length ?? 0) > 1,
  ),
);
function pickMeaning(index: number, id: string) {
  const part = active.value[index];
  const word = props.words.get(part.wordNm)?.find((w) => w.wordId === id);
  if (!word) return;
  const updated = active.value.map((w, j) => (j === index ? word : w));
  const existing = paths.value.findIndex(
    (p) =>
      p.length === updated.length &&
      p.every(
        (w, j) =>
          w.wordId === updated[j].wordId && w.wordNm === updated[j].wordNm,
      ),
  );
  if (existing >= 0) return choose(existing);
  paths.value=[...paths.value.slice(0,4),updated];
  choose(paths.value.length - 1);
}
</script>
<template>
  <div class="termSplit" :class="{compact}" @keydown.esc="open=false">
      <div class="summary" v-if="!compact">
        <b>분할 후보 {{ paths.length }}개</b
        ><small>★ 최우선 · <em>도메인어</em> · <strong>미등록</strong></small>
      </div>
      <button
        class="choice trigger"
        type="button"
        aria-haspopup="listbox"
        :aria-expanded="open"
        aria-label="분할 후보 선택"
        @click="open = !open"
        @keydown.down.prevent="open = true"
      >
        <span class="rank"
          ><Star
            v-if="!selected"
            fill="currentColor"
            aria-label="최우선 추천"
          />{{ selected + 1 }}</span
        >
        <span class="pieces">
          <template v-for="(w, j) in active" :key="j">
            <span v-if="j">+</span>
            <span
              class="piece"
              :class="{
                unknown: !w.wordId,
                domain: j === active.length - 1 && w.classYn === 'Y',
              }"
              :title="[w.engNm, w.wordDesc].filter(Boolean).join(' · ')"
              >{{ w.wordNm }}<b>({{ w.engAbbrNm || "미등록" }})</b></span
            >
          </template> </span
        ><small v-if="compact">{{paths.length}}개</small><ChevronDown />
      </button>
      <div v-if="open" role="listbox" aria-label="용어 분할 조합">
        <button
          v-for="(path, i) in paths"
          :key="i"
          role="option"
          :aria-selected="selected === i"
          class="choice"
          @click="choose(i)"
        >
          <span class="rank"
            ><Star v-if="!i" fill="currentColor" />{{ i + 1 }}</span
          >
          <span class="pieces">
            <template v-for="(w, j) in path" :key="j">
              <span v-if="j">+</span>
              <span
                class="piece"
                :class="{
                  unknown: !w.wordId,
                  domain: j === path.length - 1 && w.classYn === 'Y',
                }"
                :title="[w.engNm, w.wordDesc].filter(Boolean).join(' · ')"
                >{{ w.wordNm }}<b>({{ w.engAbbrNm || "미등록" }})</b></span
              >
            </template>
          </span>
        </button>
      </div>
      <p v-if="active[active.length - 1]?.classYn !== 'Y'" role="alert">
        도메인어로 끝나지 않습니다. 마지막 단어는 분류어여야 합니다.
      </p>
      <div v-for="name in homonyms" class="meanings">
        <b>동음이의어 · {{ name }}</b>
        <div v-for="w in words.get(name)" :key="w.wordId">
          {{ name }} / {{ w.engAbbrNm }} · {{ w.engNm }} — {{ w.wordDesc }}
        </div>
      </div>
      <template v-for="(part, j) in active">
        <label v-if="homonyms.includes(part.wordNm)"
          >{{ j + 1 }}번째 단어 선택
          <select
            :value="part.wordId"
            @change="pickMeaning(j, ($event.target as HTMLSelectElement).value)"
          >
            <option v-for="w in words.get(part.wordNm)" :value="w.wordId">
              {{ w.wordNm }} / {{ w.engAbbrNm }} · {{ w.engNm }}
            </option>
          </select>
        </label>
      </template>
      <p v-if="active.some((w) => w.statusCd === 'TEMP')">
        작성 중인 신규 단어가 포함되어 있습니다.
      </p>
  </div>
</template>
<style scoped>
.termSplit {
  font-size: 13px;
  line-height: 1.5;
  color: #203751;
}
.summary,

.choice,
.pieces,
.rank {
  display: flex;
  align-items: center;
  gap: 6px;
}
.summary,
.missing {
  justify-content: space-between;
  margin: 8px 0;
}
.summary em {
  color: white;
  background: #007260;
  border-radius: 4px;
  padding: 2px 5px;
  font-style: normal;
}
.termSplit strong,
.meanings b {
  color: #9a5105;
}
.termSplit .choice {
  width: 100%;
  height: auto;
  min-height: 44px;
  text-align: left;
  justify-content: flex-start;
  padding: 7px;
  white-space: normal;
}
.pieces {
  flex: 1;
  flex-wrap: wrap;
  min-width: 0;
  overflow-wrap: anywhere;
}
.piece {
  display: inline-flex;
  gap: 4px;
  align-items: center;
  padding: 3px 9px;
  background: #edf3fe;
  color: #24519c;
  border-radius: 5px;
  max-width: 100%;
}
.piece.domain {
  background: #007260;
  color: #fff;
}
.piece.unknown {
  background: #ffedcd;
  color: #994907;
}
.rank {
  color: #976200;
  min-width: 30px;
}
[role="listbox"] {
  max-height: 320px;
  overflow: auto;
  padding: 3px;
  border: 1px solid #baccea;
  border-radius: 6px;
}
.choice[aria-selected="true"] {
  border-color: #3465cc;
  background: #f5f9ff;
}
.meanings {
  background: #fff8ec;
  padding: 8px 10px;
  border-radius: 5px;
  overflow-wrap: anywhere;
}
.termSplit small {
  display: block;
  font-size: 12px;
  color: #5c7086;
}
.piece b {
  font-size: 12px;
}
.summary b {
  white-space: nowrap;
}

.termSplit [role="alert"] {
  color: #b22a21;
  margin: 6px 0;
}
.compact{font-size:12px;text-align:left}
.compact .choice{padding:4px;min-height:34px;gap:3px;font-size:12px}
.compact .rank{min-width:16px;gap:2px}
.compact .piece{padding:2px 4px;gap:2px;flex-wrap:wrap}
.compact .pieces{gap:4px}
.compact svg{width:14px;height:14px}
.compact .meanings{margin-top:4px}
.compact select{max-width:100%;font-size:12px;height:28px}
</style>
