<script setup lang="ts">
import { ref } from "vue";
import {
  UserRound,
  LockKeyhole,
  Eye,
  EyeOff,
  ArrowRight,
} from "lucide-vue-next";
defineProps<{ busy: boolean; error: string; local: boolean }>();
const emit = defineEmits<{ login: [account: string, password?: string] }>();
const account = ref(""),
  password = ref(""),
  reveal = ref(false);
</script>
<template>
  <div class="signin">
    <div class="scene">
      <div class="headline">
        <div class="logo"><img src="/aim.svg" alt="" />AiM</div>
        <div class="name">Ai MetaData<br />Management System</div>
      </div>
      <svg class="art" aria-hidden="true" viewBox="0 0 760 490" fill="none">
        <defs>
          <linearGradient id="glass" x1="0" y1=".2" x2="1" y2=".8">
            <stop stop-color="#67eaff" stop-opacity=".76" />
            <stop offset=".45" stop-color="#387eff" stop-opacity=".83" />
            <stop offset="1" stop-color="#7045ed" stop-opacity=".83" />
          </linearGradient>
          <linearGradient id="edge">
            <stop stop-color="#a4ffff" />
            <stop offset=".52" stop-color="#5f91ff" />
            <stop offset="1" stop-color="#a393ff" />
          </linearGradient>
          <linearGradient id="side">
            <stop stop-color="#1fb8fa" />
            <stop offset=".5" stop-color="#3063f4" />
            <stop offset=".51" stop-color="#392ab0" />
            <stop offset="1" stop-color="#6657ff" />
          </linearGradient>
          <pattern
            id="grid"
            width="88"
            height="44"
            patternUnits="userSpaceOnUse"
          >
            <path
              d="M0 22 44 0 88 22 44 44Z"
              stroke="#6fbbff"
              stroke-width=".7"
              opacity=".38"
            />
          </pattern>
          <filter id="glow" x="-200%" y="-200%" width="500%" height="500%">
            <feGaussianBlur stdDeviation="6" />
          </filter>
          <g id="plate">
            <path
              d="M-181 0v14q0 5 9 10L-12 104q12 6 24 0l160-80q9-5 9-10V0Z"
              fill="url(#side)"
              stroke="url(#edge)"
            />
            <path
              d="M-172-9-12-89Q0-95 12-89L172-9Q190 0 172 9L12 89Q0 95-12 89L-172 9Q-190 0-172-9Z"
              fill="url(#glass)"
              stroke="url(#edge)"
              stroke-width="2"
            />
            <path
              d="M-158 0 0-79 158 0 0 79Z"
              fill="url(#grid)"
              stroke="#cdfbff"
              opacity=".5"
            />
            <path
              d="M-154 23l34 17"
              stroke="#a4ffff"
              stroke-linecap="round"
              stroke-width="3"
            />
          </g>
        </defs>
        <path
          d="M-140 288 380 28 920 298 390 563Z"
          fill="url(#grid)"
          opacity=".67"
        />
        <g stroke="url(#edge)" stroke-width="2" opacity=".8">
          <path
            d="M-24 261 86 206 303 314M440 357 616 269 698 310 794 262M644 124 503 194M444 261 599 184 804 286M120 432 242 371 294 397 375 357M15 359 146 293 225 332M324 245 111 139"
          />
        </g>
        <g transform="translate(380 174)">
          <use href="#plate" y="157" />
          <use href="#plate" y="79" />
          <use href="#plate" />
          <g stroke="#80f9ff" stroke-dasharray="4 5">
            <path d="M-153 26v144M153 26v144M0 106v143" />
          </g>
          <g
            transform="matrix(1 .5 -1 .5 0 0)"
            stroke="#d6ffff"
            stroke-width="3"
          >
            <path d="M-54-40H0V40H54M-54 40H0V-40H54M-54 0H54" />
            <g v-for="x in [-54, 0, 54]" :transform="'translate(' + x + ' 0)'">
              <rect
                v-for="y in [-40, 0, 40]"
                :y="y - 9"
                x="-9"
                width="18"
                height="18"
                rx="5"
                :fill="x === 0 ? '#b5ffff' : '#4f87fc'"
              />
            </g>
          </g>
        </g>
        <g
          v-for="[x, y, h] in [
            [86, 206, 56],
            [146, 293, 74],
            [242, 371, 37],
            [616, 269, 92],
            [698, 310, 36],
            [644, 124, 38],
            [111, 139, 23],
            [380, 84, 54],
          ]"
          :transform="'translate(' + x + ' ' + y + ')'"
        >
          <ellipse rx="14" ry="7" stroke="#7ceeff" />
          <ellipse rx="7" ry="3.5" fill="#65f5ff" />
          <path :d="'M0 0V-' + h" stroke="#79f8ff" />
          <circle :cy="-h" r="9" fill="#57fbff" filter="url(#glow)" />
          <circle :cy="-h" r="4" fill="#d2ffff" />
        </g>
      </svg>
    </div>
    <div class="loginSide">
      <form @submit.prevent="emit('login', account, password)">
        <div class="mini"><img src="/aim.svg" alt="" />AiM</div>
        <h1>로그인</h1>
        <p>AiM 계정으로 로그인해 주세요.</p>
        <label for="aim-user">아이디</label>
        <div class="input">
          <UserRound /><input
            id="aim-user"
            autocomplete="username"
            placeholder="아이디 입력"
            v-model.trim="account"
            required
          />
        </div>
        <label for="aim-pass">비밀번호</label>
        <div class="input">
          <LockKeyhole /><input
            id="aim-pass"
            :type="reveal ? 'text' : 'password'"
            autocomplete="current-password"
            placeholder="비밀번호 입력"
            v-model="password"
            required
          />
          <button
            type="button"
            :aria-label="reveal ? '비밀번호 숨기기' : '비밀번호 보기'"
            :aria-pressed="reveal"
            @click="reveal = !reveal"
          >
            <EyeOff v-if="reveal" /><Eye v-else />
          </button>
        </div>
        <div v-if="error" class="loginError" role="alert">{{ error }}</div>
        <button class="primary" :disabled="busy">
          {{ busy ? "로그인 중…" : "로그인" }}<ArrowRight />
        </button>
        <button
          v-if="local"
          type="button"
          class="devLogin"
          :disabled="busy"
          @click="emit('login', 'writer')"
        >
          개발 계정 사용
        </button>
      </form>
    </div>
  </div>
</template>
<style scoped lang="scss">
.signin {
  display: grid;
  grid-template-columns: 54fr 46fr;
  min-height: 100dvh;
  background: white;
  color: #142749;
  letter-spacing: -0.3px;
}
.scene {
  isolation: isolate;
  position: relative;
  display: flex;
  justify-content: center;
  flex-direction: column;
  overflow: hidden;
  background:
    radial-gradient(ellipse at 75% 65%, #424adf 0, transparent 42%),
    radial-gradient(ellipse at 18% 76%, #0871bf 0, transparent 46%),
    linear-gradient(142deg, #07183c, #0d3284 48%, #121950);
  color: white;
}
.headline {
  padding: 5vh 10% 0;
}
.logo,
.mini {
  display: flex;
  align-items: center;
  gap: 10px;
  font: 800 39px Arial;
  letter-spacing: -2px;
}
.logo img {
  width: 52px;
  background: #fff;
  padding: 5px;
  border-radius: 14px;
}
.name {
  font: 600 clamp(34px, 3.2vw, 66px)/1.13 Arial;
  letter-spacing: -1.6px;
  margin-top: 5vh;
}
.signin .scene .art {
  width: 108%;
  height: min(59vh, 39vw);
  margin-left: -4%;
  margin-top: -1vh;
}
.loginSide {
  display: grid;
  place-items: center;
  padding: 42px 24px;
}
form {
  width: min(380px, 100%);
}
.mini {
  font-size: 29px;
  gap: 6px;
}
.mini img {
  width: 36px;
}
h1 {
  font-size: 31px;
  letter-spacing: -1px;
  margin: 36px 0 10px;
}
p {
  color: #60728e;
  margin: 0 0 34px;
  font-size: 15px;
}
label {
  display: block;
  font-weight: 600;
  margin-bottom: 9px;
}
.input {
  border: 1px solid #d2dcea;
  border-radius: 9px;
  display: flex;
  align-items: center;
  padding: 0 14px;
  gap: 12px;
  margin-bottom: 21px;
  color: #788ba6;
  &:focus-within {
    border-color: #3266db;
    box-shadow: 0 0 0 3px #286bea15;
  }
  input {
    height: 50px;
    flex: 1;
    min-width: 0;
    padding: 0;
    border: 0;
    outline: 0;
    font-size: 15px;
    color: #172943;
  }
  button {
    padding: 0;
    width: 30px;
    border: 0;
  }
}
.signin form svg {
  width: 19px;
  height: 19px;
}
.primary {
  width: 100%;
  height: 52px;
  background: #295bda;
  font-size: 16px;
  border-radius: 9px;
  gap: 12px;
  margin-top: 9px;
  box-shadow: 0 6px 14px #2355cf21;
}
.devLogin {
  margin: 20px auto 0;
  color: #536883;
  border: 0;
}
.loginError {
  color: #b3253e;
  margin-bottom: 10px;
}
@media (max-height: 680px) {
  h1 {
    margin-top: 16px;
  }
  p {
    margin-bottom: 20px;
  }
  .loginSide {
    padding: 20px;
  }
}
@media (max-width: 850px) {
  .scene {
    display: none;
  }
  .signin {
    grid-template-columns: 1fr;
  }
}
</style>
