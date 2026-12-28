<script setup lang="ts">
import {computed} from "vue";
import {ChevronsLeft, ChevronsRight} from "lucide-vue-next";

const props=defineProps<{params:{expanded:()=>boolean; available:()=>boolean; toggle:()=>void}}>();
const label=computed(()=>!props.params.available() ? "등록된 사용자정의항목이 없습니다" :
  props.params.expanded() ? "사용자정의항목 접기" : "사용자정의항목 펼치기");
</script>
<template>
  <button type="button" class="columnToggle" :title="label" :aria-label="label"
    :aria-expanded="params.expanded()" :disabled="!params.available()"
    @click.stop="params.toggle()" @keydown.stop>
    <ChevronsLeft v-if="params.expanded()" aria-hidden="true"/>
    <ChevronsRight v-else aria-hidden="true"/>
  </button>
</template>
<style>
.customToggleHeader .columnToggle {
  flex: none;
  width: 26px;
  height: 26px;
  padding: 0;
  border: 0;
  color: #2957b0;
  background: #e4edff;
}
.customToggleHeader .columnToggle:hover:not(:disabled),
.customToggleHeader .columnToggle[aria-expanded=true] {
  color: white;
  background: #3564c4;
}
.customToggleHeader .columnToggle:disabled { background: transparent; color: #8696af; }
</style>
