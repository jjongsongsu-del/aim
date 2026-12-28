<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted } from "vue";
import { Bell, LogOut } from "lucide-vue-next";
import { useSession } from "./session";
const session = useSession();
defineProps<{busy:boolean}>();
const emit = defineEmits<{ switch: [login: string]; logout: []; read: [] }>();
const inbox = ref<HTMLDialogElement>();
const notices = ref<any[]>([]);
const count = computed(() => notices.value.filter((n) => !n.read_at).length);
async function refresh() {
  try {
    notices.value = await session.call("notices");
    await session.refreshAccess();
  } catch {
    notices.value = [];
  }
}
let timer: number;
function checkAccess() {
  session.refreshAccess().catch(() => {});
}
onMounted(() => {
  refresh();
  window.addEventListener("focus", checkAccess);
  timer = window.setInterval(refresh, 20000);
});
onUnmounted(() => {
  clearInterval(timer);
  window.removeEventListener("focus", checkAccess);
});
async function showInbox() {
  await refresh();
  inbox.value?.showModal();
}
async function read() {
  await session.call("notices/read", {});
  emit("read");
  await refresh();
}
defineExpose({showInbox});
const roles = {
  writer: "신청자",
  inspector: "검토자",
  reviewer: "승인자",
  admin: "관리자",
};
</script>
<template>
  <button title="알림" @click="showInbox">
    <Bell />알림 {{ count || "" }}
  </button>
  <select
    v-if="session.local"
    aria-label="개발 계정 전환"
    :disabled="busy"
    :value="session.loginId"
    @change="emit('switch', ($event.target as HTMLSelectElement).value)"
  >
    <option
      v-for="(label, login) in { ...roles, alternate: '대체 승인자' }"
      :value="login"
    >
      {{ label }}
    </option>
  </select>
  <span v-else>{{ session.dept }} · {{ session.name }}</span>
  <button title="로그아웃" :disabled="busy" @click="emit('logout')"><LogOut /></button>
  <dialog ref="inbox" class="toolsDialog">
    <div class="bar">
      <h2>내 알림 · 최근 100건</h2>
      <button class="end" @click="read">모두 읽음</button
      ><button @click="inbox?.close()">닫기</button>
    </div>
    <p v-if="!notices.length">새 알림이 없습니다.</p>
    <div
      class="notice"
      style="white-space: pre-wrap; overflow-wrap: anywhere"
      v-for="n in notices"
      :class="{ unread: !n.read_at }"
    >
      {{ n.message
      }}<small>{{ new Date(n.created_at).toLocaleString("ko-KR") }}</small>
    </div>
  </dialog>
</template>
