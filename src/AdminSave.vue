<script setup lang="ts">
defineProps<{ label?: string }>();
</script>
<template>
  <button type="button" title="Ctrl+S를 누르면 저장됩니다." aria-keyshortcuts="Control+S">
    <slot /><span>{{ label || '저장' }}<span aria-hidden="true">(<u>S</u>)</span></span>
  </button>
</template>
