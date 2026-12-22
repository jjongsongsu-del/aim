<script setup lang="ts">
import { computed, useId } from "vue";
import { type Field, selected, issue } from "./customFields";
const props = defineProps<{ field: Field; readonly?: boolean }>();
const value = defineModel<string>({ default: "" });
const id = useId();
const choices = computed(() => selected(value.value));
const invalid = computed(() => value.value && issue(props.field, value.value));
function check(label: string) {
  const next = new Set(choices.value);
  if (next.has(label)) next.delete(label);
  else if (!props.field.multi) {
    next.clear();
    next.add(label);
  } else next.add(label);
  value.value = props.field.options.filter((x) => next.has(x)).join("|");
}
</script>
<template>
  <div class="customControl" :title="field.hint">
    <span v-if="readonly" class="read">{{ value || "—" }}</span>
    <textarea
      v-else-if="field.type === 'TEXTAREA'"
      :aria-label="field.head"
      v-model="value"
      :maxlength="field.maxLength"
      :placeholder="field.hint"
    />
    <input
      v-else-if="field.type === 'INPUT'"
      :aria-label="field.head"
      v-model="value"
      :maxlength="field.maxLength"
      :placeholder="field.hint"
    />
    <select
      v-else-if="field.type === 'COMBO'"
      :aria-label="field.head"
      v-model="value"
    >
      <option value="">선택</option>
      <option v-for="opt in field.options" :key="opt" :value="opt">
        {{ opt }}
      </option>
    </select>
    <div v-else class="choices" role="group" :aria-label="field.head">
      <label v-for="opt in field.options" :key="opt">
        <input
          v-if="field.type === 'RADIO'"
          type="radio"
          :name="id"
          :value="opt"
          v-model="value"
        />
        <input
          v-else
          type="checkbox"
          :checked="choices.includes(opt)"
          @change="check(opt)"
        />
        {{ opt }}
      </label>
      <button
        v-if="field.type === 'RADIO' && value"
        type="button"
        @click="value = ''"
      >
        해제
      </button>
    </div>
    <small v-if="invalid && !readonly"
      >{{ value }} · {{ invalid }}
      <button type="button" @click="value = ''">지우기</button></small
    >
  </div>
</template>
<style scoped>
.customControl {
  min-width: 0;
  flex: 1;
  font-size: 13px;
}
.customControl > input,
.customControl > textarea,
.customControl > select {
  width: 100%;
  min-width: 0;
}
.customControl > textarea {
  height: 66px;
  resize: vertical;
  padding: 7px 10px;
}
.choices,
.choices label {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  width: auto;
  line-height: 1.5;
}
.choices {
  min-height: 32px;
  gap: 6px 14px;
}
.choices input {
  margin: 0;
  height: 15px;
  width: 15px;
  flex: none;
  accent-color: #396fd1;
}
.customControl button {
  display: inline-flex;
  height: 23px;
  font-size: 11px;
  padding: 1px 6px;
}
.read,
small {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
small {
  display: block;
  color: #ad3629;
}
</style>
