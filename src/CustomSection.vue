<script setup lang="ts">
import { computed } from "vue";
import FieldInput from "./FieldInput.vue";
import { active, type Schema, type FieldValues } from "./customFields";
const props = defineProps<{
  title?: string;
  schema?: Schema;
  values: FieldValues;
  editable: boolean;
}>();
const emit = defineEmits<{ changed: [] }>();
const fields = computed(() => active(props.schema));
</script>
<template>
  <div v-if="fields.length" class="customSection">
    <strong>{{title || "사용자정의속성"}}</strong>
    <div v-for="f in fields" :key="f.id" class="customRow">
      <span>{{ f.head }}<b v-if="f.required && editable"> *</b></span>
      <FieldInput
        :field="f"
        :readonly="!editable"
        :model-value="values[f.id] || ''"
        @update:model-value="
          values[f.id] = $event;
          emit('changed');
        "
      />
    </div>
  </div>
</template>
<style scoped>
.customSection {
  border-top: 1px solid #dce3ed;
  padding: 15px 0 5px;
  margin-top: 14px;
  width: 100%;
  font-size: 13px;
}
.customSection strong {
  color: #385ea9;
}
.customRow {
  display: grid;
  grid-template-columns: 120px 1fr;
  align-items: center;
  gap: 12px;
  margin-top: 10px;
  overflow-wrap: anywhere;
}
.customRow b {
  color: #c94335;
}
</style>
