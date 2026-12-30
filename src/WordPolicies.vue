<script setup lang="ts">
import AdminSave from "./AdminSave.vue";
import { ref, onMounted } from "vue";
import { useSession } from "./session";
type Policy = {
  hangul: boolean;
  upper: boolean;
  lower: boolean;
  digits: boolean;
  special: string;
  nameMin: number;
  nameMax: number;
  unit: string;
  homonyms: boolean;
  synonyms: boolean;
  min: number;
  preferred: number;
  max: number;
  shortNames: boolean;
  conjunctions: boolean;
  pairs: string;
  dictionary: string;
  verbs: string;
  nouns: string;
};
const session = useSession(),
  div = ref(session.defaultDivision),
  p = ref<Policy>(),
  pending = ref(false),
  error = ref(""),
  saved = ref("");
const chars = {
  hangul: "한글",
  upper: "영문 대문자",
  lower: "영문 소문자",
  digits: "숫자",
};
async function request(save = false) {
  pending.value = true;
  error.value = saved.value = "";
  if (!save) p.value = undefined;
  try {
    p.value = await session.call(
      "settings/word-rules/" + encodeURIComponent(div.value),
      save ? p.value : undefined,
    );
    if (save)
      saved.value = session.divisions[div.value] + " 기준을 저장했습니다.";
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    pending.value = false;
  }
}
onMounted(() => request());
</script>
<template>
  <div class="rules" @input="saved = ''">
    <div class="toolbar">
      <label
        >단어사전<select
          v-model="div"
          :disabled="pending"
          @change="
            session.selectDivision(div);
            request();
          "
        >
          <option v-for="(label, code) in session.divisions" :value="code">
            {{ label }}
          </option>
        </select></label
      >
      <span role="alert" v-if="error">{{ error }}</span><span
        v-else
        role="status"
        >{{ saved }}</span
      >
      <AdminSave label="기준 저장"
        class="savePolicy"
        :disabled="!p || pending"
        @click="request(true)" />
    </div>
    <div v-if="p" class="columns">
      <div class="box">
        <h3>단어명</h3>
        <b>허용 문자</b>
        <div class="options">
          <label v-for="(label, key) in chars"
            ><input type="checkbox" v-model="p[key]" />{{ label }}</label
          >
        </div>
        <label
          >허용 특수문자<input
            class="stretch"
            v-model="p.special"
            placeholder="예) _-·  구분자 없이 입력"
        /></label>
        <div class="options">
          <label
            >최소<input
              aria-label="단어명 최소"
              type="number"
              min="1"
              v-model.number="p.nameMin" /></label
          ><label
            >최대<input
              aria-label="단어명 최대"
              type="number"
              min="1"
              v-model.number="p.nameMax" /></label
          ><select aria-label="단어명 길이 기준" v-model="p.unit">
            <option value="CHAR">글자</option>
            <option value="BYTE">Byte (UTF-8)</option>
          </select>
        </div>
        <p>최대 100자까지 저장합니다. UTF-8에서 한글 한 글자는 3 Byte입니다.</p>
        <div class="options">
          <label
            ><input type="checkbox" v-model="p.homonyms" />동음이의어
            허용</label
          ><label
            ><input type="checkbox" v-model="p.synonyms" />이음동의어
            허용</label
          >
        </div>
        <h3>동사형 금지</h3>
        <p>
          ‘하다’, ‘되다’ 등 동사 어미를 검사합니다. 목록은 쉼표로 구분하세요.
        </p>
        <label>추가 금지어<input class="stretch" v-model="p.verbs" /></label>
        <label
          >어미 검사 제외 명사<input
            class="stretch"
            v-model="p.nouns"
            placeholder="예) 더하기"
        /></label>
      </div>
      <div class="box">
        <h3>영문약어 · 대문자와 숫자</h3>
        <div class="options">
          <label
            v-for="(label, key) in {
              min: '최소',
              preferred: '기본',
              max: '최대',
            }"
            >{{ label
            }}<input
              type="number"
              :aria-label="'약어 ' + label"
              min="1"
              max="30"
              v-model.number="p[key]"
          /></label>
        </div>
        <label
          >두 단어 배분<select v-model="p.pairs">
            <option value="AUTO">자동 (관용 약어 우선)</option>
            <option>2+2</option>
            <option>2+3</option>
            <option>3+2</option>
          </select></label
        >
        <label
          ><input type="checkbox" v-model="p.shortNames" />4자 이하 영문명은
          그대로 사용</label
        >
        <label
          ><input type="checkbox" v-model="p.conjunctions" />중복 대안이 없으면
          and, or, that 포함</label
        >
        <p>
          관사를 빼고 첫 글자와 대표 자음을 우선합니다. 5자 기준으로 세 단어는
          1+2+2, 네 단어는 1+1+1+2, 다섯 단어 이상은 앞 다섯 단어의 첫 글자를
          사용합니다.
        </p>
        <h3>관용 약어와 두문자어</h3>
        <textarea
          aria-label="관용 약어"
          v-model="p.dictionary"
          rows="6"
          spellcheck="false"
        />
        <p>
          한 줄에 영문명=약어를 입력하세요. 이음동의어 허용 시 같은 영문명과
          약어를 공유할 단어를 지정할 수 있습니다. 예) CUSTOMER=CUST=고객,거래처
        </p>
      </div>
    </div>
  </div>
</template>
<style scoped>
.rules {
  color: #243950;
  text-align: left;
  white-space: normal;
  font-size: 13px;
}
.toolbar,
.options,
.rules label {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.toolbar {
  margin: 4px 0 12px;
  gap: 16px;
}
.toolbar span {
  color: #116658;
  flex: 1;
}
.toolbar [role="alert"] {
  color: #ba2733;
}
.rules .savePolicy {
  background: #1763ac;
  color: white;
  border-color: #1763ac;
}
.columns {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(365px, 100%), 1fr));
  gap: 12px;
}
.box {
  border: 1px solid #d3dfec;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  border-radius: 5px;
}
.rules h3 {
  font-size: 14px;
  margin: 0;
  color: #194e82;
  border-bottom: 1px solid #e3ebf4;
  padding-bottom: 9px;
}
.rules p {
  margin: 0;
  color: #55697e;
  line-height: 1.55;
  font-size: 12px;
}
.rules input[type="number"] {
  width: 62px;
}
.rules input[type="checkbox"] {
  width: 15px;
  height: 15px;
  margin: 0;
}
.rules .stretch {
  flex: 1;
  min-width: 80px;
}
.rules textarea {
  width: 100%;
  height: 120px;
  line-height: 1.5;
  resize: vertical;
}
.options {
  gap: 12px;
}
</style>
