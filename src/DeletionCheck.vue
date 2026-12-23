<script setup lang="ts">
import {computed} from "vue";
import type {Row} from "./catalog";

// AG Grid supplies data for a cell. The header controls only the visible page.
const props=defineProps<{params:{
  data?:Row;
  pageRows:()=>Row[];
  allowed:(row:Row)=>boolean;
  selected:(row:Row)=>boolean;
  toggle:(rows:Row[])=>void;
}}>();
const targets=computed(()=>{
  const p=props.params;
  return (p.data?[p.data]:p.pageRows()).filter(p.allowed);
});
const count=computed(()=>targets.value.filter(props.params.selected).length);
</script>
<template>
  <input type="checkbox"
    :aria-label="params.data ? params.data.wordNm+' 삭제 선택' : '현재 페이지 전체 선택'"
    :title="targets.length ? undefined : '신청 가능한 항목이 없습니다.'"
    :disabled="!targets.length"
    :checked="count>0 && count===targets.length"
    :indeterminate="count>0 && count<targets.length"
    @click.stop @change="params.toggle(targets)" />
</template>
<style scoped>
input[type=checkbox]{display:block;width:16px;height:16px;margin:auto;padding:0;accent-color:#315ec5;cursor:pointer}
input:disabled{cursor:default}
</style>
