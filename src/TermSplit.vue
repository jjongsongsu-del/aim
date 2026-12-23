<script setup lang="ts">
import StageButton from "./StageButton.vue";
import EntryFields from "./EntryFields.vue";
import { entryErrors } from "./entryValidation";
import { warnings } from "./catalog";
import { computed, ref, watch } from "vue";
import { Plus } from "lucide-vue-next";
import TermChoices from "./TermChoices.vue";
import { attributes, type Entry, type Row } from "./catalog";
import { useSession } from "./session";
import { dictionary, splitTerm, type Part } from "./termSplit";

const props = defineProps<{ form: Row; items: Entry[]; retry?: boolean }>();
const emit = defineEmits<{ added: [word: Entry]; changed: [] }>();
const session = useSession();
const paths = ref<Part[][]>([]),
  selected = ref(0),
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
    busy.value = false;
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
  <div class="termSplit">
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
      <TermChoices v-model:paths="paths" :selected="selected" :words="words" @choose="choose"/>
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
.missing{display:flex;align-items:center;gap:6px;justify-content:space-between;margin:8px 0;background:#fff8ec;padding:8px 10px;border-radius:5px;overflow-wrap:anywhere}
.missing strong{color:#9a5105}
.missing small{display:block;font-size:12px;color:#5c7086}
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
