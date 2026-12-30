<script setup lang="ts">
import AdminSave from "./AdminSave.vue";
import { computed, ref } from "vue";
import { Plus, ArrowUp, ArrowDown, Save, RotateCcw } from "lucide-vue-next";
import { controls, type Field, type Schema } from "./customFields";
import FieldInput from "./FieldInput.vue";
import { useSession } from "./session";
const session = useSession();
const props = defineProps<{
  module: string;
  targets: Record<string, string>;
  schemas: Record<string, Schema>;
}>();
const emit = defineEmits<{ saved: [target: string, schema: Schema] }>();
const target = ref(Object.keys(props.targets)[0]),
  index = ref(0),
  draft = ref<Schema>({ revision: 0, fields: [] }),
  message = ref(""),
  error = ref(""),
  busy = ref(false),
  preview = ref("");
const current = computed(() => draft.value.fields[index.value]);
const options = computed({
  get: () => current.value.options.join("\n"),
  set: (v: string) => (current.value.options = v.split("\n")),
});
const text = computed(() =>
  ["INPUT", "TEXTAREA"].includes(current.value?.type),
);
const baseline = ref("");
function load(k: string) {
  target.value = k;
  index.value = 0;
  message.value = error.value = preview.value = "";
  baseline.value = JSON.stringify(
    props.schemas[k] || { revision: 0, fields: [] },
  );
  draft.value = JSON.parse(baseline.value);
}
load(target.value);
const dirty = computed(() => baseline.value !== JSON.stringify(draft.value));
function leave() {
  return (
    !busy.value &&
    (!dirty.value || confirm("적용하지 않은 속성 변경을 취소할까요?"))
  );
}
defineExpose({ leave });
function select(i: number) {
  index.value = i;
  preview.value = "";
  message.value = error.value = "";
}
function add() {
  const next: Field = {
    id: "",
    head: "",
    type: "INPUT",
    options: [],
    maxLength: 200,
    enabled: true,
    multi: false,
    required: false,
    hint: "",
  };
  select(draft.value.fields.push(next) - 1);
}
function move(n: number) {
  const list = draft.value.fields;
  list.splice(index.value + n, 0, ...list.splice(index.value, 1));
  select(index.value + n);
}
async function apply() {
  busy.value = true;
  error.value = message.value = "";
  try {
    const result: Schema = await session.call(
      "custom-fields/" + props.module + "/" + target.value,
      {
        ...draft.value,
        fields: draft.value.fields.map((f) => ({
          ...f,
          options: f.options.map((s) => s.trim()).filter(Boolean),
        })),
      },
    );
    emit("saved", target.value, result);
    baseline.value = JSON.stringify(result);
    draft.value = JSON.parse(baseline.value);
    message.value = "적용했습니다. 등록·조회 화면과 엑셀 양식에 반영됩니다.";
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <fieldset class="fm" :disabled="busy">
    <div class="actions">
      <button
        v-for="(label, k) in targets"
        :class="{ chosen: target === k }"
        @click="k !== target && leave() && load(String(k))"
      >
        {{ label }} ·
        {{ schemas[k]?.fields.filter((f) => f.enabled).length || 0 }}
      </button>
      <button class="end" @click="add"><Plus />항목 추가</button>
      <button :disabled="!dirty" @click="leave() && load(target)">
        <RotateCcw />취소
      </button>
      <AdminSave class="primary" :disabled="!dirty" @click="apply"><Save /></AdminSave>
    </div>
    <p>
      모든 표준사전에 적용됩니다. 등록한 순서대로 신청 화면과 조회 목록에 표시됩니다.
      사용을 해제해도 저장된 값은 유지됩니다.
    </p>
    <div class="editor">
      <div class="fields">
        <button
          v-for="(f, i) in draft.fields"
          :class="{ chosen: i === index }"
          @click="select(i)"
        >
          {{ i + 1 }}
          <strong>{{ f.head || "새 항목" }}{{ f.required ? " *" : "" }}</strong
          ><small>{{ f.enabled ? f.type : "사용 안 함" }}</small>
        </button>
        <p v-if="!draft.fields.length">등록된 항목이 없습니다.</p>
      </div>
      <div v-if="current" class="setup">
        <div class="actions">
          <strong>{{ targets[target] }} 속성 설정</strong>
          <button
            class="end"
            aria-label="위로"
            :disabled="!index"
            @click="move(-1)"
          >
            <ArrowUp />
          </button>
          <button
            aria-label="아래로"
            :disabled="index + 1 === draft.fields.length"
            @click="move(1)"
          >
            <ArrowDown />
          </button>
          <button
            v-if="!current.id"
            @click="
              draft.fields.splice(index, 1);
              select(0);
            "
          >
            추가 취소
          </button>
        </div>
        <div class="pair">
          <label
            >HEAD 명<input
              v-model="current.head"
              maxlength="50"
              placeholder="예) 관리부서"
          /></label>
          <label
            >항목 유형<select v-model="current.type" @change="preview = ''">
              <option v-for="(label, k) in controls" :value="k">
                {{ k }} · {{ label }}
              </option>
            </select></label
          >
        </div>
        <div class="actions">
          <label><input type="checkbox" v-model="current.enabled" />사용</label>
          <label
            ><input type="checkbox" v-model="current.required" />필수</label
          >
          <label v-if="text"
            >최대 길이<input
              type="number"
              min="1"
              max="2000"
              v-model.number="current.maxLength"
          /></label>
          <label v-if="current.type === 'CHECKBOX'"
            >선택 방식<select v-model="current.multi" @change="preview = ''">
              <option :value="false">Single · 하나 선택</option>
              <option :value="true">Multi · 복수 선택</option>
            </select></label
          >
        </div>
        <label v-if="!text"
          >선택 목록 · 라벨을 한 줄에 하나씩 입력<textarea
            v-model="options"
            placeholder="개발팀&#10;운영팀"
          />
        </label>
        <label
          >도움말<input
            v-model="current.hint"
            maxlength="200"
            placeholder="입력할 내용이나 작성 예시"
        /></label>
        <div class="sample">
          <strong
            >미리보기 · {{ current.head || "새 항목"
            }}{{ current.required ? " *" : "" }}</strong
          >
          <FieldInput v-model="preview" :field="current" />
        </div>
      </div>
      <button v-else class="start" @click="add">
        <Plus />{{ targets[target] }}에 첫 속성 추가
      </button>
    </div>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-else-if="message" role="status">{{ message }}</p>
  </fieldset>
</template>
<style scoped>
.fm {
  font-size: 13px;
}
.fm > .actions { flex-wrap: wrap; }
.actions,
.actions label {
  display: flex;
  align-items: center;
  gap: 8px;
}
.actions input[type="checkbox"] {
  height: 16px;
  width: 16px;
  accent-color: #396fd1;
}
.actions input[type="number"] {
  width: 95px;
}
.chosen {
  color: #2555bc;
  border-color: #90abe7;
  background: #edf4ff;
}
.editor {
  display: grid;
  grid-template-columns: 32% 1fr;
  gap: 20px;
  min-height: 300px;
}
.fields {
  padding: 10px;
  background: #f1f4f9;
  border-radius: 7px;
  max-height: 420px;
  overflow: auto;
}
.fields button {
  width: 100%;
  min-height: 42px;
  height: auto;
  margin-bottom: 7px;
  justify-content: flex-start;
  text-align: left;
  padding: 9px;
  white-space: normal;
  overflow-wrap: anywhere;
}
.fields small {
  margin-left: auto;
  white-space: nowrap;
}
.setup,
.pair,
.pair label,
.setup > label,
.sample {
  display: grid;
  gap: 8px;
}
.setup {
  gap: 14px;
}
.pair {
  grid-template-columns: 1fr 1fr;
}
textarea {
  height: 78px;
  padding: 8px;
  resize: vertical;
}
.start {
  margin: auto;
  color: #315dbd;
}
.sample {
  padding: 13px;
  border: 1px dashed #b6c8e8;
  border-radius: 6px;
}
p,
small {
  color: #63758c;
}
[role="alert"] {
  color: #ba3125;
}
[role="status"] {
  color: #157557;
}
</style>
