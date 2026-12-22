<script setup lang="ts">
import StageButton from "./StageButton.vue";
import EntryFields from "./EntryFields.vue";
import { entryErrors } from "./entryValidation";
import { warnings } from "./catalog";
import { computed, ref, watch } from "vue";
import { ChevronDown, Plus, Star } from "lucide-vue-next";
import { attributes, type Entry, type Row } from "./catalog";
import { useSession } from "./session";
import { dictionary, splitTerm, type Part } from "./termSplit";

const props = defineProps<{ form: Row; items: Entry[]; retry?: boolean }>();
const emit = defineEmits<{ added: [word: Entry]; changed: [] }>();
const session = useSession();
const paths = ref<Part[][]>([]),
  selected = ref(0),
  open = ref(false),
  busy = ref(false),
  error = ref(""),
  notice = ref("");
const words = computed(() => dictionary(props.items, props.form.stdDivCd));
const active = computed(() => paths.value[selected.value] ?? []);
const missing = computed(() =>
  Array.from(
    new Map(
      active.value.filter((p) => !p.wordId).map((w) => [w.wordNm, w]),
    ).values(),
  ),
);
const homonyms = computed(() =>
  [...new Set(active.value.map((p) => p.wordNm))].filter(
    (n) => (words.value.get(n)?.length ?? 0) > 1,
  ),
);
const editor = ref<HTMLDialogElement>(),
  draft = ref<Row>(),
  saving = ref(false),
  problem = ref(""),
  fields = ref<InstanceType<typeof EntryFields>>(),
  original = ref(""),
  errors = ref<Record<string, string>>({});
let revision = 0;
watch(
  () => [props.form, props.form.wordNm, props.form.stdDivCd],
  (_, prev) => {
    revision++;
    paths.value = [];
    open.value = busy.value = false;
    error.value = notice.value = "";
    if (prev?.[0] === props.form) {
      props.form.detail.parts = [];
      props.form.engNm = props.form.engAbbrNm = "";
    }
  },
  { flush: "sync" },
);
// Reopen an existing application with its saved meaning, even if the ranking has changed.
watch(
  () => [props.form, props.items, props.form.detail.parts],
  () => {
    const ids = props.form.detail.parts;
    const name = props.form.wordNm.trim();
    if (paths.value.length || !ids.length || !name || name.length > 100) return;
    const saved = ids.map((id) =>
      props.items.find(
        (w) =>
          w.wordId === id &&
          w.stdDivCd === props.form.stdDivCd &&
          w.targetTypeCd === "WORD",
      ),
    );
    if (saved.some((w) => !w) || saved.map((w) => w?.wordNm).join("") !== name)
      return;
    const list = splitTerm(name, words.value);
    let i = list.findIndex(
      (p) => p.length === ids.length && p.every((w, j) => w.wordId === ids[j]),
    );
    if (i < 0) {
      if (list.length === 5) list.pop();
      i = list.push(saved as Entry[]) - 1;
    }
    paths.value = list;
    selected.value = i;
  },
  { immediate: true },
);
function choose(i: number) {
  selected.value = i;
  open.value = false;
  const list = active.value;
  const ready = list.every((w) => w.wordId);
  props.form.detail.parts = ready ? list.map((w) => w.wordId!) : [];
  props.form.engNm = ready ? list.map((w) => w.engNm).join(" ") : "";
  props.form.engAbbrNm = ready ? list.map((w) => w.engAbbrNm).join("_") : "";
  emit("changed");
}
async function split() {
  const name = props.form.wordNm.trim(),
    seq = ++revision;
  error.value = notice.value = "";
  open.value = false;
  if (!name || name.length > 100) {
    error.value = "용어명을 1~100자로 입력하세요.";
    return;
  }
  busy.value = true;
  try {
    let list = splitTerm(name, words.value);
    if (!list.length) {
      const refs = await session.call("references/term-words", { name });
      if (seq !== revision) return;
      list = splitTerm(name, words.value, refs);
    }
    paths.value = list;
    choose(0);
  } catch (e) {
    if (seq === revision) error.value = (e as Error).message;
  } finally {
    if (seq === revision) busy.value = false;
  }
}
defineExpose({ split, busy });
function pickMeaning(index: number, id: string) {
  const part = active.value[index];
  const word = words.value.get(part.wordNm)?.find((w) => w.wordId === id);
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
  if (paths.value.length === 5) paths.value.pop();
  paths.value.push(updated);
  choose(paths.value.length - 1);
}
function edit(w: Part) {
  problem.value = "";
  original.value = w.wordNm;
  errors.value = {};
  draft.value = {
    wordNm: w.wordNm,
    engNm: w.engNm
      .split(/[;,]/)[0]
      .trim()
      .replace(/\b[a-z]/g, (c) => c.toUpperCase()),
    engAbbrNm: w.engAbbrNm,
    wordDesc: w.wordDesc,
    classYn:
      active.value[active.value.length - 1].wordNm === w.wordNm ? "Y" : "N",
    targetTypeCd: "WORD",
    applyType: "NEW",
    statusCd: "TEMP",
    stdDivCd: props.form.stdDivCd,
    detail: attributes("WORD"),
  };
  editor.value?.showModal();
}
async function add(stage: boolean) {
  if (!draft.value || saving.value || (stage && !fields.value?.available))
    return;
  errors.value = entryErrors(draft.value, stage, props.items);
  if (draft.value.wordNm.trim() !== original.value)
    errors.value.wordNm =
      "분할한 단어명 ‘" + original.value + "’과 일치해야 합니다.";
  problem.value = Object.values(errors.value).join(" ");
  if (problem.value) return;
  const notes = warnings(draft.value, props.items);
  if (
    stage &&
    notes.length &&
    !confirm(notes.join("\n") + "\n신청서에 추가하시겠습니까?")
  )
    return;
  saving.value = true;
  problem.value = "";
  try {
    const saved: Entry = await session.call(
      stage ? "sheets/add/words" : "standard/words/apply",
      {
        ...draft.value,
        statusCd: stage ? "APPLIED" : "TEMP",
      },
    );
    emit("added", saved);
    paths.value = paths.value.map((path) =>
      path.map((p) => (p.wordNm === saved.wordNm && !p.wordId ? saved : p)),
    );
    choose(selected.value);
    notice.value =
      saved.wordNm +
      (stage
        ? " 단어를 신청서에 담았습니다. 용어와 함께 제출하세요."
        : " 단어를 임시저장했습니다. 제출 전에 단어도 신청서에 추가하세요.");
    editor.value?.close();
  } catch (e) {
    problem.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
}
</script>
<template>
  <div class="termSplit" @keydown.esc="open = false">
    <button
      v-if="retry"
      type="button"
      :disabled="busy || !form.wordNm"
      @click="split"
    >
      분할
    </button>
    <p v-if="busy">단어사전과 참조사전을 조회하고 있습니다.</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <template v-if="paths.length">
      <div class="summary">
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
        ><ChevronDown />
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
      <div v-for="w in missing" :key="w.wordNm" class="missing">
        <span
          ><strong>{{ w.wordNm }} · 미등록</strong>
          {{ w.source || "참조사전 일치 없음"
          }}<small>{{ w.engNm }} {{ w.wordDesc }}</small></span
        >
        <button v-if="!retry" @click="edit(w)"><Plus />신규 단어 신청</button>
        <small v-else>표준신청에서 신규 단어를 먼저 등록하세요.</small>
      </div>
      <p v-if="notice" role="status">{{ notice }}</p>
    </template>
    <dialog
      ref="editor"
      class="newWord"
      @input.stop
      @change.stop
      @close="draft = undefined"
      @cancel="saving && $event.preventDefault()"
    >
      <template v-if="draft">
        <div class="bar">
          <h2>미등록 단어 신규 신청</h2>
          <button class="end" :disabled="saving" @click="editor?.close()">
            닫기
          </button>
        </div>
        <fieldset
          :disabled="saving"
          @input="
            errors = {};
            problem = '';
          "
        >
          <div class="meta">
            <label
              >표준구분<input
                disabled
                :value="session.divisions[draft.stdDivCd]"
            /></label>
            <label>표준대상<input disabled value="단어" /></label>
            <label>신청유형<input disabled value="신규" /></label>
          </div>
          <EntryFields
            ref="fields"
            prefix="missing-"
            :form="draft"
            :items="items"
            :errors="errors"
            editable
            @error="problem = $event"
          />
          <p v-if="problem" role="alert">{{ problem }}</p>
          <div class="review">
            <button class="end" @click="editor?.close()">취소</button>
            <button @click="add(false)">임시저장</button>
            <StageButton
              :disabled="saving || !fields?.available"
              @click="add(true)"
            />
          </div>
        </fieldset>
      </template>
    </dialog>
  </div>
</template>
<style scoped>
.termSplit {
  font-size: 13px;
  line-height: 1.5;
  color: #203751;
}
.summary,
.missing,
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
.meanings,
.missing {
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
.termSplit .missing button {
  flex-shrink: 0;
}
.termSplit [role="alert"] {
  color: #b22a21;
  margin: 6px 0;
}
.newWord {
  width: min(720px, 94vw);
  max-height: 90vh;
  padding-bottom: 0;
}
.newWord fieldset {
  border: 0;
  padding: 0;
  min-width: 0;
  margin: 0;
}
.newWord .review {
  display: flex;
  gap: 8px;
  z-index: 2;
}
</style>
