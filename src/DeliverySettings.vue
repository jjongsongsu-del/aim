<script setup lang="ts">
import AdminSave from "./AdminSave.vue";
import { ref, watch } from "vue";
import { Mail, MessageSquare } from "lucide-vue-next";
type Config = {
  mode: string;
  rev: number;
  ready: boolean;
  host: string;
  port: number;
  from: string;
  user: string;
  domain: string;
  hasSecret: boolean;
  locked: boolean;
};
const props = defineProps<{ configs: Record<string, Config> }>();
const emit = defineEmits<{ save: [channel: string, body: object] }>();
const channel = ref("MAIL");
const blank = () => ({
  mode: "ADMIN",
  rev: 0,
  host: "",
  port: 587,
  from: "",
  user: "",
  password: "",
  webhook: "",
  token: "",
  clearToken: false,
});
const form = ref(blank());
function reset() {
  const c = props.configs[channel.value];
  form.value = {
    ...blank(),
    mode: c.mode,
    rev: c.rev,
    host: c.host,
    port: c.port,
    from: c.from,
    user: c.user,
  };
}
watch([channel, () => props.configs], reset, { immediate: true });
function save() {
  const f = form.value,
    c = props.configs[channel.value];
  if (
    c.mode === "ADMIN" &&
    f.mode !== "ADMIN" &&
    !confirm("저장한 관리자 설정과 인증 정보를 삭제하고 적용할까요?")
  )
    return;
  emit(
    "save",
    channel.value,
    f.mode === "ADMIN" ? { ...f } : { mode: f.mode, rev: f.rev },
  );
}
</script>
<template>
  <div class="integration">
    <div class="switches">
      <button
        v-for="(name, key) in { MAIL: '메일 서버', CHAT: '메신저 연동' }"
        :class="{ selected: channel === key }"
        @click="channel = key"
        :aria-pressed="channel === key"
      >
        <component :is="key === 'MAIL' ? Mail : MessageSquare" />{{ name
        }}<small>{{
          configs[key].locked
            ? "설정 오류"
            : configs[key].mode === "OFF"
              ? "사용 중지"
              : configs[key].ready
                ? "설정됨"
                : "미설정"
        }}</small>
      </button>
    </div>
    <form data-save-scope autocomplete="off" @submit.prevent="save">
      <div class="source">
        <label
          >사용 방식<select
            v-model="form.mode"
            @change="
              form.password = form.webhook = form.token = '';
              form.clearToken = false;
            "
          >
            <option value="ADMIN">관리자 설정</option>
            <option value="ENV">서버 환경 변수</option>
            <option value="OFF">사용 중지</option>
          </select></label
        >
        <button
          v-if="form.mode === 'ENV'"
          type="button"
          @click="form.mode = 'ADMIN'"
        >
          직접 설정
        </button>
      </div>
      <p v-if="configs[channel].locked" class="warning">
        서버의 환경 변수 또는 발송 설정 암호화 키를 확인하세요.
      </p>
      <p v-if="form.mode === 'OFF'">
        새 발송 요청은 보류됩니다. 다시 활성화한 뒤 발송 내역에서 재발송할 수
        있습니다.
      </p>
      <p v-else-if="form.mode === 'ENV'">
        서버에 등록한 {{ channel === "MAIL" ? "SMTP" : "웹훅" }} 환경 변수를
        사용합니다. 직접 설정하려면 관리자 설정을 선택하세요.
      </p>
      <template v-else-if="channel === 'MAIL'">
        <div class="mailgrid">
          <label
            >SMTP 호스트<input
              required
              v-model.trim="form.host"
              placeholder="smtp.example.com"
              maxlength="253"
          /></label>
          <label
            >포트<input
              required
              type="number"
              v-model.number="form.port"
              min="1"
              max="65535"
          /></label>
          <label
            >발신 메일 주소<input
              required
              type="email"
              v-model.trim="form.from"
              placeholder="mdm@example.com"
              maxlength="254"
          /></label>
        </div>
        <div class="pair">
          <label
            >인증 계정<input
              v-model.trim="form.user"
              placeholder="인증이 없으면 비워 두세요"
              autocomplete="off"
          /></label>
          <label
            >비밀번호<input
              type="password"
              autocomplete="new-password"
              :disabled="!form.user"
              v-model="form.password"
              :placeholder="
                configs.MAIL.mode === 'ADMIN' && configs.MAIL.hasSecret
                  ? '변경할 때만 입력'
                  : 'SMTP 비밀번호'
              "
          /></label>
        </div>
        <p>
          465 포트는 TLS, 그 외에는 STARTTLS를 사용합니다. 서버·포트·계정을
          바꾸면 비밀번호를 다시 입력하세요.
        </p>
      </template>
      <template v-else>
        <label
          >웹훅 URL<input
            type="password"
            autocomplete="new-password"
            v-model.trim="form.webhook"
            :placeholder="
              configs.CHAT.mode === 'ADMIN' && configs.CHAT.domain
                ? configs.CHAT.domain + ' · 변경할 때만 입력'
                : 'https://…'
            "
            maxlength="4096"
        /></label>
        <label
          >인증 토큰 (Bearer)<input
            type="password"
            autocomplete="new-password"
            :disabled="form.clearToken"
            v-model.trim="form.token"
            :placeholder="
              configs.CHAT.mode === 'ADMIN' && configs.CHAT.hasSecret
                ? '저장됨 · 변경할 때만 입력'
                : '선택 입력'
            "
        /></label>
        <label
          class="remove"
          v-if="configs.CHAT.mode === 'ADMIN' && configs.CHAT.hasSecret"
          ><input
            type="checkbox"
            v-model="form.clearToken"
            @change="form.token = ''"
          />저장된 토큰 삭제</label
        >
        <p>
          수신자 ID를 받는 HTTPS 웹훅을 사용합니다. 주소를 바꾸면 토큰을 다시
          입력하거나 삭제하세요.
        </p>
      </template>
      <div class="actions">
        <button type="button" @click="reset">변경 취소</button
        ><AdminSave :label="channel === 'MAIL' ? '메일 설정 저장' : '메신저 설정 저장'" class="primary" type="submit" />
      </div>
    </form>
  </div>
</template>
<style scoped>
.integration {
  margin: 10px 0 18px;
  border: 1px solid #d7e1ed;
  border-radius: 8px;
  overflow: hidden;
}
.switches {
  display: flex;
  background: #f5f8fc;
  border-bottom: 1px solid #d7e1ed;
}
.switches button {
  flex: 1;
  height: 44px;
  border: 0;
  border-radius: 0;
  background: transparent;
  gap: 9px;
}
.switches .selected {
  background: white;
  color: #245acd;
  box-shadow: inset 0 -2px #3564da;
  font-weight: 700;
}
.switches small {
  margin: 0;
  font-size: 11px;
  background: #e7eef9;
  padding: 3px 7px;
  border-radius: 8px;
  color: #455e84;
}
form {
  display: grid;
  gap: 12px;
  padding: 16px;
  grid-template-columns: minmax(0, 1fr);
}
label {
  display: grid;
  gap: 6px;
  min-width: 0;
  font-size: 13px;
  font-weight: 600;
}
input,
select {
  width: 100%;
  min-width: 0;
  font-weight: 400;
}
.pair,
.mailgrid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}
.mailgrid {
  grid-template-columns: 1fr 90px 1fr;
}
.source,
.source label,
.actions,
.remove {
  display: flex;
  align-items: center;
  gap: 9px;
}
.source select {
  width: 170px;
}
.remove input {
  width: auto;
}
.actions {
  justify-content: flex-end;
}
p {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
  color: #526886;
}
.warning {
  color: #b13143;
}
@media (max-width: 700px) {
  .pair,
  .mailgrid {
    grid-template-columns: 1fr;
  }
}
</style>
