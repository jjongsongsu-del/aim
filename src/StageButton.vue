<script setup lang="ts">
import { onMounted, onUnmounted, ref } from "vue";
import { Send } from "lucide-vue-next";
const button = ref<HTMLButtonElement>();
function shortcut(event: KeyboardEvent) {
  if (
    !event.ctrlKey ||
    event.altKey ||
    event.shiftKey ||
    event.metaKey ||
    (event.code !== "KeyS" && event.key.toLowerCase() !== "s")
  )
    return;
  const el = button.value;
  if (!el?.getClientRects().length) return;
  event.preventDefault();
  if (
    event.isComposing ||
    event.repeat ||
    el.matches(":disabled") ||
    el.closest("[inert]")
  )
    return;
  const modal = el.closest("dialog");
  // A lookup or another modal must never submit the form underneath it.
  if (
    modal !== document.activeElement?.closest("dialog") ||
    (!modal && document.querySelector("dialog[open]"))
  )
    return;
  if (modal?.querySelector("dialog[open]")) return;
  el.click();
}
onMounted(() => window.addEventListener("keydown", shortcut, true));
onUnmounted(() => window.removeEventListener("keydown", shortcut, true));
</script>
<template>
  <button
    ref="button"
    type="button"
    class="primary"
    title="Ctrl+S를 누르면 신청 대상에 추가됩니다."
    aria-keyshortcuts="Control+S"
  >
    <Send /><span>신청추가(<u>S</u>)</span>
  </button>
</template>
