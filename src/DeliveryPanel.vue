<script setup lang="ts">
import AdminSave from "./AdminSave.vue";
import DeliverySettings from "./DeliverySettings.vue";
import { onMounted, ref } from "vue";
import { RefreshCw } from "lucide-vue-next";
import { useSession } from "./session";
type Person = {
  login: string;
  display_nm: string;
  email: string;
  messenger: string;
};
type Delivery = {
  id: string;
  word_nm: string;
  recipient: string;
  step_nm: string;
  channel: string;
  status: string;
  created_at: string;
  sent_at: string;
  tries: number;
  error: string;
};
const api = useSession();
const data = ref<{
  channels: InstanceType<typeof DeliverySettings>["$props"]["configs"];
  mail: boolean;
  chat: boolean;
  contacts: Person[];
  rows: Delivery[];
}>();
const channels: Record<string, string> = {
  MAIL: "메일",
  CHAT: "메신저",
  NOTICE: "앱 알림",
};
const states: Record<string, string> = {
  QUEUED: "대기",
  WAITING: "설정 필요",
  FAILED: "실패",
  SENDING: "발송 중",
  SENT: "전달 완료",
};
const busy = ref(false),
  feedback = ref(""),
  failed = ref(false);
async function refresh(action = "", body: object = {}) {
  if (busy.value) return;
  busy.value = true;
  feedback.value = "";
  failed.value = false;
  try {
    if (action) await api.call("settings/" + action, body);
    data.value = await api.call("settings/delivery");
    if (action)
      feedback.value = action.startsWith("delivery/config/")
        ? "발송 설정을 저장했습니다."
        : action === "contact"
          ? "연락처를 저장했습니다."
          : "재발송을 요청했습니다.";
  } catch (e) {
    failed.value = true;
    feedback.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
onMounted(() => refresh());
function retry(r: Delivery) {
  if (
    confirm(r.recipient + "에게 " + channels[r.channel] + "을 다시 보낼까요?")
  )
    refresh("delivery/" + r.id + "/retry");
}
</script>
<template>
  <section class="deliveryPanel" :inert="busy">
    <div class="bar">
      <h3>발송 관리</h3>
      <button class="end" @click="refresh()"><RefreshCw />새로고침</button>
    </div>
    <p role="status" :class="{ reason: failed }">{{ feedback }}</p>
    <template v-if="data">
      <DeliverySettings
        :configs="data.channels"
        @save="(channel, body) => refresh('delivery/config/' + channel, body)"
      />
      <details>
        <summary>사용자별 연락처 · {{ data.contacts.length }}명</summary>
        <div data-save-scope class="contact" v-for="c in data.contacts" :key="c.login">
          <span>{{ c.display_nm }} ({{ c.login }})</span>
          <input
            type="email"
            placeholder="메일 주소"
            v-model.trim="c.email"
            maxlength="254"
          />
          <input
            placeholder="메신저 ID"
            v-model.trim="c.messenger"
            maxlength="160"
          />
          <AdminSave @click="refresh('contact', c)" />
        </div>
      </details>
      <h4>발송 내역 · 미처리 우선 최대 200건</h4>
      <div class="tableScroll">
        <table>
          <thead>
            <tr>
              <th>항목 · 단계</th>
              <th>채널</th>
              <th>수신자</th>
              <th>상태</th>
              <th>처리 시각</th>
              <th>관리</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in data.rows" :key="r.id">
              <td>{{ r.word_nm }} · {{ r.step_nm }}</td>
              <td>{{ channels[r.channel] }}</td>
              <td>{{ r.recipient }}</td>
              <td>
                {{ states[r.status]
                }}<small v-if="r.error">{{ r.error }}</small>
              </td>
              <td>
                {{
                  new Date(r.sent_at || r.created_at).toLocaleString("ko-KR")
                }}
              </td>
              <td>
                <button
                  v-if="['WAITING', 'FAILED'].includes(r.status)"
                  @click="retry(r)"
                >
                  재발송
                </button>
              </td>
            </tr>
          </tbody>
        </table>
        <p v-if="!data.rows.length">발송 내역이 없습니다.</p>
      </div>
    </template>
  </section>
</template>
<style scoped>
.deliveryPanel {
  display: block;
  padding: 8px 0;
  overflow: auto;
}
.bar {
  gap: 16px;
  flex-wrap: wrap;
}
.contact {
  display: grid;
  grid-template-columns: 1fr 1.3fr 1fr auto;
  gap: 6px;
  align-items: center;
  margin: 6px 0;
}
.contact input {
  min-width: 0;
}
small {
  display: block;
  color: #b13143;
}
summary {
  cursor: pointer;
  color: #215eb1;
  font-weight: 600;
}
p {
  line-height: 1.6;
  font-size: 13px;
}
</style>
