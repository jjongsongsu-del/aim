<script setup lang="ts">
import { computed, ref, toRefs } from "vue";
import { Check } from "lucide-vue-next";
import { kinds, resources, type Entry, type Row } from "./catalog";
import { useWordCheck } from "./wordCheck";
import WordHint from "./WordHint.vue";
import GenerateAbbr from "./GenerateAbbr.vue";
import References from "./References.vue";
const referenceDialog = ref<HTMLDialogElement>();
const referencesOpen = ref(false);
import { useSession } from "./session";
import AttributesForm from "./AttributesForm.vue";
import TermDomain from "./TermDomain.vue";
const attributes = ref<InstanceType<typeof AttributesForm>>();
const props = withDefaults(
  defineProps<{
    form: Row;
    items: Entry[];
    editable: boolean;
    errors: Record<string, string>;
    prefix?: string;
    splitting?: boolean;
    additional?: import("./catalog").InfoType[];
  }>(),
  { prefix: "" },
);
const emit = defineEmits<{
  changed: [];
  error: [message: string];
  verify: [];
  split: [];
}>();
const nameChecked = defineModel<boolean>("nameChecked", { default: false });
const { form, editable } = toRefs(props);
const session = useSession();
const kind = computed(() => form.value.targetTypeCd);
const isWord = computed(() => kind.value === "WORD");
const alias = computed(() => ["SYNONYM", "FORBIDDEN"].includes(kind.value));
const wordLike = computed(() => isWord.value || alias.value);
const itemName = computed(() =>
  wordLike.value ? "단어명" : kind.value === "TERM" ? "용어명" : "도메인명",
);
const resource = computed(() => resources[kind.value]);
const publicDialog = ref<HTMLDialogElement>(),
  publicKeyword = ref(""),
  publicError = ref("");
const publicRows = ref<
  { name: string; eng: string; abbr: string; description: string }[]
>([]);
const publicPage = ref(0),
  publicTotal = ref(0),
  searching = ref(false);
async function publicSearch(page = 0) {
  if (searching.value) return;
  searching.value = true;
  publicTotal.value = 0;
  publicError.value = "";
  publicRows.value = [];
  try {
    const result = await session.call(
      "public-standard/" +
        (kind.value === "CODE" ? "domains" : resource.value) +
        "?keyword=" +
        encodeURIComponent(publicKeyword.value.trim()) +
        "&page=" +
        page,
    );
    publicPage.value = page;
    publicRows.value = result.content;
    publicTotal.value = result.totalElements;
    if (!publicRows.value.length)
      publicError.value = "조회된 공공표준이 없습니다.";
  } catch (e) {
    publicError.value = (e as Error).message;
  } finally {
    searching.value = false;
  }
}
const fields = ["wordNm", "engNm", "engAbbrNm"] as const;
const labels = { wordNm: "단어명", engNm: "영문명", engAbbrNm: "영문약어명" };
const hints = { wordNm: "예) 사용자", engNm: "예) User", engAbbrNm: "예) USR" };
const abbrOptions = ref<string[]>([]);
const autoCheck = () => !alias.value && editable.value;
const checkAbbr = computed(
  () =>
    wordLike.value ||
    kind.value === "TERM" ||
    form.value.detail.parts.length > 0 ||
    !!form.value.engAbbrNm.trim(),
);
const checkLabel = computed(
  () => itemName.value + (checkAbbr.value ? "과 영문약어명" : ""),
);
const { result: nameResult, refresh: refreshName } = useWordCheck(
  () => form.value,
  autoCheck,
  "wordNm",
);
const { result: abbrResult, refresh: refreshAbbr } = useWordCheck(
  () => form.value,
  autoCheck,
  "engAbbrNm",
);
const wordStatus = computed(() => {
  const both = checkAbbr.value
    ? [nameResult.value, abbrResult.value]
    : [nameResult.value];
  return (
    both.find((r) => r.state === "failed") ||
    both.find((r) => r.state === "duplicate") ||
    both.find((r) => r.state === "checking") ||
    both.find((r) => r.state === "idle") ||
    both[0]
  );
});
defineExpose({
  available: computed(() => wordStatus.value.state === "available"),
});
</script>
<template>
  <div class="subtitle">
    {{ kinds[kind] }} 정보
    <button
      v-if="editable && !alias && form.applyType !== 'DELETE'"
      @click="
        referencesOpen = true;
        referenceDialog?.showModal();
      "
    >
      참조사전 검색
    </button>
    <button
      v-if="editable && form.applyType === 'NEW' && !alias"
      @click="
        publicKeyword = form.wordNm;
        publicRows = [];
        publicTotal = 0;
        publicError = '';
        publicDialog?.showModal();
      "
    >
      공공표준 검색</button
    ><small><i>*</i> 필수 입력</small>
  </div>
  <div
    :class="{
      paired: kind === 'CODE' || kind === 'TERM' || (isWord && !editable),
    }"
  >
    <template
      v-for="key in fields.filter(
        (k) => k !== 'engNm' || !['SYNONYM', 'CODE'].includes(kind),
      )"
      :key="prefix + key"
    >
      <div
        class="line"
        :class="{
          wide: kind === 'TERM' && key === 'wordNm',
          short: isWord && !editable && key === 'engAbbrNm',
        }"
      >
        <label :for="prefix + key"
          >{{ key === "wordNm" ? itemName : labels[key] }}
          <i
            v-if="
              (key !== 'engNm' || isWord || kind === 'FORBIDDEN') &&
              (key !== 'engAbbrNm' ||
                wordLike ||
                kind === 'TERM' ||
                form.detail.parts.length > 0)
            "
            >*</i
          ></label
        >
        <WordHint
          :options="
            key === 'engAbbrNm' && editable && isWord ? abbrOptions : undefined
          "
          @select-abbr="form.engAbbrNm = $event"
          :checked="key === 'wordNm' ? nameResult.matches : abbrResult.matches"
          :enabled="autoCheck()"
          :row="form"
          :field="key"
          ><input
            :id="prefix + key"
            :aria-invalid="!!errors[key]"
            :title="errors[key]"
            v-model="form[key]"
            :placeholder="
              kind === 'CODE' && key === 'engAbbrNm'
                ? '구성 단어로 자동 입력'
                : wordLike
                  ? hints[key]
                  : key === 'wordNm'
                    ? itemName + ' 입력'
                    : labels[key] + ' 입력'
            "
            :readonly="
              !editable ||
              (kind === 'CODE' && key === 'engAbbrNm') ||
              (kind === 'TERM' && key !== 'wordNm') ||
              ((key === 'wordNm' ||
                (key === 'engAbbrNm' && ['DOMAIN', 'CODE'].includes(kind))) &&
                form.applyType !== 'NEW')
            "
            @input="key === 'wordNm' && (nameChecked = false)"
          />
        </WordHint>
        <button
          v-if="editable && kind === 'TERM' && key === 'wordNm'"
          :disabled="!form.wordNm.trim() || splitting"
          @click="emit('split')"
        >
          분할
        </button>
        <GenerateAbbr
          v-if="editable && isWord && key === 'engNm'"
          :row="form"
          @error="emit('error', $event)"
          @generated="form.engAbbrNm = $event"
          @choices="abbrOptions = $event"
        />
        <button
          v-if="
            editable && alias && key === 'wordNm' && form.applyType === 'NEW'
          "
          :class="{ passed: nameChecked }"
          :disabled="!form[key].trim()"
          @click="emit('verify')"
        >
          <Check v-if="nameChecked" />{{
            nameChecked ? "확인완료" : "중복확인"
          }}
        </button>
      </div>
      <TermDomain
        v-if="kind === 'TERM' && key === 'wordNm'"
        :domain-id="form.detail.domainId"
        :items="items"
        :editable="editable"
        :error="errors.domainId"
        @pick="attributes?.pickDomain()"
      />
    </template>
    <div class="line classifier" v-if="isWord">
      <label>분류어 여부</label>
      <div class="radios">
        <label v-for="opt in ['Y', 'N']" class="radio">
          <input
            type="radio"
            :disabled="!editable"
            v-model="form.classYn"
            :value="opt"
          />
          {{ opt === "Y" ? "예" : "아니요" }}
        </label>
      </div>
    </div>
  </div>
  <slot />
  <div class="line">
    <label :for="prefix + 'description'"
      >설명 <i v-if="kind !== 'SYNONYM'">*</i></label
    ><textarea
      :id="prefix + 'description'"
      :aria-invalid="!!errors.wordDesc"
      :title="errors.wordDesc"
      v-model="form.wordDesc"
      :readonly="!editable"
      placeholder="의미와 사용 기준을 입력하세요."
      maxlength="2000"
    />
  </div>
  <AttributesForm
    ref="attributes"
    :additional="additional"
    :errors="errors"
    :form="form"
    :items="items"
    :editable="editable"
    @changed="emit('changed')"
    @error="emit('error', $event)"
  />
  <p
    v-if="autoCheck()"
    class="hint"
    role="status"
    :data-check="wordStatus.state"
    :style="{
      color: ['failed', 'duplicate'].includes(wordStatus.state)
        ? '#af3034'
        : wordStatus.state === 'available'
          ? '#157557'
          : undefined,
    }"
  >
    <template v-if="wordStatus.state === 'checking'">중복 확인 중…</template>
    <template v-else-if="wordStatus.state === 'available'"
      >사용 가능한 {{ checkLabel }}입니다.</template
    >
    <template v-else-if="wordStatus.state === 'failed'"
      >중복 확인 실패 · {{ wordStatus.message }}
      <button
        @click="
          refreshName();
          refreshAbbr();
        "
      >
        다시 시도
      </button></template
    >
    <template v-else-if="wordStatus.state === 'duplicate'">{{
      wordStatus.message
    }}</template>
    <template v-else
      >{{ checkLabel }}을 입력하면 중복을 자동으로 확인합니다.</template
    >
  </p>
  <dialog
    ref="referenceDialog"
    @input.stop
    @change.stop
    style="width: min(1080px, 94vw)"
    @close="referencesOpen = false"
  >
    <References
      v-if="referencesOpen"
      :row="form"
      @close="
        referenceDialog?.close();
        emit('changed');
      "
    />
  </dialog>
  <dialog ref="publicDialog">
    <div class="bar">
      <h2>공공표준 검색</h2>
      <button class="end" @click="publicDialog?.close()">닫기</button>
    </div>
    <form class="filters" @input.stop @submit.prevent="publicSearch()">
      <input v-model="publicKeyword" required placeholder="검색어" /><button
        class="primary"
      >
        검색
      </button>
    </form>
    <p>{{ searching ? "조회 중…" : publicError }}</p>
    <div class="bar" v-if="publicTotal">
      총 {{ publicTotal }}건 · {{ publicPage + 1 }} /
      {{ Math.ceil(publicTotal / 20) }}쪽
      <button
        class="end"
        :disabled="!publicPage"
        @click="publicSearch(publicPage - 1)"
      >
        이전</button
      ><button
        :disabled="(publicPage + 1) * 20 >= publicTotal"
        @click="publicSearch(publicPage + 1)"
      >
        다음
      </button>
    </div>
    <button
      class="option"
      v-for="p in publicRows"
      @click="
        form.wordNm = p.name;
        if (kind !== 'TERM' && kind !== 'CODE') {
          form.engNm = p.eng;
          form.engAbbrNm = p.abbr;
        }
        form.wordDesc = p.description;
        nameChecked = false;
        emit('changed');
        publicDialog?.close();
      "
    >
      {{ p.name }} · {{ p.abbr }} {{ p.eng }}
      <small>{{ p.description }}</small>
    </button>
  </dialog>
</template>
<style scoped>
.radios {
  display: flex;
  min-height: 34px;
  align-items: center;
}
.paired .wide {
  grid-column: 1/-1;
  margin: 0;
}
.paired .short {
  grid-area: 1/2;
}
.paired {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}
.paired .line:not(.wide) {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 5px;
  margin: 0;
  align-content: start;
}
</style>
