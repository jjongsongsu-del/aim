<script setup lang="ts">
import AdminSave from "./AdminSave.vue";
import { computed, onMounted, ref } from "vue";
import { Save, RefreshCw } from "lucide-vue-next";
import { useSession } from "./session";
import {
  labels,
  levels,
  wordSummary,
  type Setup,
  type Dictionary,
} from "./checkRules";
const session = useSession(),
  div = ref(session.defaultDivision),
  kind = ref<Dictionary>("WORD");
const setup = ref<Setup>(),
  original = ref(""),
  busy = ref(false),
  error = ref(""),
  notice = ref("");
const config = computed(() => setup.value?.config);
const dirty = computed(
  () => !!config.value && original.value !== JSON.stringify(config.value),
);
function leave() {
  return (
    !busy.value &&
    (!dirty.value ||
      confirm("저장하지 않은 점검 기준 변경을 취소하시겠습니까?"))
  );
}
defineExpose({ leave });
async function load(next: string) {
  if (!leave()) return;
  busy.value = true;
  error.value = notice.value = "";
  try {
    const data: Setup = await session.call(
      "quality/" + encodeURIComponent(next),
    );
    setup.value = data;
    div.value = next;
    original.value = JSON.stringify(data.config);
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function change(el: HTMLSelectElement) {
  await load(el.value);
  el.value = div.value;
}
async function save() {
  if (!setup.value || busy.value) return;
  busy.value = true;
  error.value = notice.value = "";
  try {
    const data = await session.call(
      "quality/" + encodeURIComponent(div.value) + "/settings",
      setup.value.config,
    );
    setup.value.config = data;
    original.value = JSON.stringify(data);
    notice.value = "저장했습니다. 다음 점검부터 적용됩니다.";
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
onMounted(() => load(div.value));
</script>
<template>
  <div class="policy">
    <div class="toolbar">
      <label
        >표준사전
        <select
          :value="div"
          :disabled="busy"
          @change="change($event.target as HTMLSelectElement)"
        >
          <option v-for="(name, id) in session.divisions" :value="id">
            {{ name }}
          </option>
        </select></label
      >
      <span v-if="error" role="alert">{{ error }}</span>
      <span v-else role="status">{{
        dirty ? "저장 전 변경사항이 있습니다." : notice
      }}</span>
      <button class="end" :disabled="busy" @click="load(div)">
        <RefreshCw />다시 불러오기
      </button>
      <AdminSave label="기준 저장" class="primary" :disabled="!dirty || busy" @click="save"><Save /></AdminSave>
    </div>
    <fieldset v-if="setup && config" :disabled="busy">
      <div class="options">
        <label
          >설명 최소 길이
          <input
            type="number"
            min="1"
            max="2000"
            v-model.number="config.minDescription"
          />
          자</label
        >
        <span
          >선택한 표준사전의 단어·용어·도메인·코드에 적용됩니다. ‘사용 안 함’ 항목은 점검
          화면에서 숨깁니다.</span
        >
      </div>
      <div class="tabs">
        <button
          v-for="(label, key) in labels"
          :class="{ on: kind === key }"
          @click="kind = key"
        >
          {{ label }}
        </button>
      </div>
      <p v-if="kind === 'WORD'">
        단어사전 기준과 연동 · {{ wordSummary(setup.word) }}
      </p>
      <p v-if="kind === 'TERM'">
        도메인과 코드의 그룹별 끝말 기준을 용어의 도메인 오매핑 검사에도
        적용합니다.
      </p>
      <div
        v-for="r in setup.rules.filter((r) => r.kind === kind)"
        :key="r.id"
        class="rule"
      >
        <label :for="r.id">{{ r.label }}</label>
        <span>{{ r.help }}</span>
        <select :id="r.id" v-model="config.levels[r.id]">
          <option v-for="(value, id) in levels" :value="id">{{ value }}</option>
        </select>
      </div>
      <template v-if="kind === 'DOMAIN' || kind === 'CODE'">
        <h3>데이터타입별 허용 기준</h3>
        <p>
          도메인과 코드에 공통으로 적용합니다. 길이 필수와 선택 유형에서는
          소수점이 0이어야 합니다.
        </p>
        <div class="mapping">
          <label v-for="(_, name) in config.types"
            >{{ name }}
            <select v-model="config.types[name]">
              <option value="LENGTH">길이 필수</option>
              <option value="DECIMAL">길이 필수 · 소수 허용</option>
              <option value="OPTIONAL">길이 선택</option>
              <option value="OFF">허용 안 함</option>
            </select>
          </label>
        </div>
        <h3>도메인그룹별 끝말</h3>
        <p>
          쉼표로 구분하고, 겹치면 가장 긴 끝말을 우선합니다. 빈 그룹은 다른
          그룹의 끝말과 일치할 때만 점검합니다.
        </p>
        <div class="mapping">
          <label v-for="(_, name) in config.suffixes"
            >{{ name }}
            <input
              v-model="config.suffixes[name]"
              maxlength="500"
              :aria-label="name + ' 그룹 끝말'"
              placeholder="제한 없음"
            />
          </label>
        </div>
      </template>
    </fieldset>
  </div>
</template>
<style scoped>
.policy {
  font-size: 13px;
  color: #253e5d;
}
.toolbar,
.options,
.toolbar label {
  display: flex;
  align-items: center;
  gap: 10px;
}
.toolbar {
  position: sticky;
  top: -8px;
  background: white;
  padding: 14px 0;
  z-index: 1;
  flex-wrap: wrap;
}
.toolbar span {
  color: #087459;
}
.toolbar [role="alert"] {
  color: #b23b2c;
}
fieldset {
  margin: 0;
  padding: 0;
  border: none;
  min-width: 0;
}
.options {
  background: #f1f6fe;
  border-radius: 7px;
  padding: 12px 14px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}
.options input {
  width: 84px;
  margin: 0 5px;
}
.rule {
  display: grid;
  grid-template-columns: 180px 1fr 130px;
  align-items: center;
  gap: 15px;
  padding: 8px 6px;
  border-bottom: 1px solid #ebeff5;
}
.rule label,
.options label,
.mapping label {
  font-weight: 600;
}
.rule span,
.options span,
p {
  color: #62748d;
  line-height: 1.6;
}
.mapping {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(254px, 1fr));
  gap: 10px 24px;
}
.mapping label {
  display: grid;
  grid-template-columns: 88px minmax(0, 1fr);
  align-items: center;
}
.mapping input,
.mapping select {
  min-width: 0;
}
h3 {
  margin: 24px 0 8px;
  font-size: 15px;
}
</style>
