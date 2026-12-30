<script setup lang="ts">
import { Send } from "lucide-vue-next";
</script>
<template>
  <button
    type="button"
    class="primary"
    title="Ctrl+S를 누르면 신청 대상에 추가됩니다."
    aria-keyshortcuts="Control+S"
  >
    <Send /><span>신청추가(<u>S</u>)</span>
  </button>
</template>
