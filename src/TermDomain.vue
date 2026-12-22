<script setup lang="ts">
import { computed } from "vue";
import type { Entry } from "./catalog";
const props = defineProps<{
  domainId: string;
  items: Entry[];
  editable: boolean;
  error?: string;
}>();
const emit = defineEmits<{ pick: [] }>();
const byId = (id: string) => props.items.find((w) => w.wordId === id);
const domain = computed(() => byId(props.domainId));
</script>
<template>
  <div class="termDomain">
    <div class="line">
      <label>도메인 <i>*</i></label>
      <input
        aria-label="도메인"
        readonly
        :aria-invalid="!!error"
        :value="domain?.detail.infoType || (domainId ? '만료' : '')"
        placeholder="도메인을 선택하세요"
      />
      <button v-if="editable" @click="emit('pick')">도메인 검색</button>
    </div>
    <div class="line" v-if="domain">
      <label>데이터타입</label>{{ domain.detail.dataType }} ({{
        domain.detail.length
      }}{{ domain.detail.scale ? ", " + domain.detail.scale : "" }})
      {{
        domain.detail.restrictClass
          ? " · 허용 분류어 " +
            domain.detail.classifiers.map((id) => byId(id)?.wordNm).join(", ")
          : ""
      }}
    </div>
  </div>
</template>
<style scoped>
.termDomain {
  grid-column: 1/-1;
  min-width: 0;
}
.termDomain .line {
  margin: 0;
}
.termDomain .line + .line {
  margin-top: 8px;
  font-size: 12px;
  color: #526886;
}
</style>
