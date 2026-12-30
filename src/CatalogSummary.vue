<script setup lang="ts">
import { computed } from "vue";
import { dataTypes, kinds, type Entry, type Row } from "./catalog";
import { useSession } from "./session";

const props = defineProps<{ form: Row; items: Entry[] }>();
const session = useSession();
const kind = computed(() => props.form.targetTypeCd);
const d = computed(() => props.form.detail);
const physical = computed(() => kind.value === "DOMAIN" || kind.value === "CODE");
const alias = computed(() => kind.value === "FORBIDDEN" || kind.value === "SYNONYM");
const byId = (id: string) => props.items.find(item => item.wordId === id);
const parentWord = computed(() => d.value.parentId ? byId(d.value.parentId) : undefined);
const domain = computed(() => byId(d.value.domainId));
const domainName = computed(() => domain.value?.detail.infoType || domain.value?.wordNm || (d.value.domainId ? "만료" : "–"));
const domainType = computed(() => {
  const attr = domain.value?.detail;
  if (!attr) return "–";
  const size = attr.length ? "(" + attr.length + (attr.scale ? ", " + attr.scale : "") + ")" : "";
  return attr.dataType + size;
});
const infoType = computed(() => {
  const attr = d.value;
  return attr.infoType || props.form.wordNm + " " + (dataTypes[attr.dataType] || attr.dataType) +
    (attr.length || "") + (attr.scale ? "," + attr.scale : "");
});
const dimensions = {
  dataType:"데이터타입", length:"데이터길이", scale:"소수점길이",
  unit:"단위", minimum:"최소값", maximum:"최대값",
};
const flags = {
  restrictClass:"분류어 제한", autoTerm:"신규 승인 시 용어 자동등록",
  personal:"개인신용정보", encrypt:"암호화 대상", visible:"화면 사용", mask:"마스킹",
};
</script>

<template>
  <div class="catalogSummary" :data-kind="kind">
    <div class="subtitle">{{ kinds[kind] }} 정보</div>
    <div class="fields">
      <label>표준구분<input id="standardDivision" readonly :value="session.divisions[form.stdDivCd] || form.stdDivCd" /></label>
      <label v-if="physical">도메인그룹<input id="groupNm" readonly :value="d.groupNm" /></label>
      <label v-else>{{ kinds[kind] }}명<input id="wordNm" readonly :value="form.wordNm" :title="form.wordNm" /></label>
    </div>
    <div v-if="kind==='TERM'" class="fields">
      <label>도메인<input id="termDomain" readonly :value="domainName" :title="domainName" /></label>
      <label>데이터타입<input id="termDataType" readonly :value="domainType" /></label>
      <div v-if="domain?.detail.restrictClass" class="allowed">
        허용 분류어 · {{ domain.detail.classifiers.map(id=>byId(id)?.wordNm || "만료").join(", ") }}
      </div>
    </div>
    <div v-if="physical" class="fields">
      <label>도메인명<input id="wordNm" readonly :value="form.wordNm" :title="form.wordNm" /></label>
      <label>영문명<input id="engNm" readonly :value="form.engNm" :title="form.engNm" placeholder="–" /></label>
    </div>
    <div class="fields">
      <label>영문약어명<input id="engAbbrNm" readonly :value="form.engAbbrNm" :title="form.engAbbrNm" /></label>
      <label v-if="physical">인포타입명<input id="infoType" readonly :value="infoType" :title="infoType" /></label>
      <label v-else>영문명<input id="engNm" readonly :value="form.engNm" :title="form.engNm" /></label>
    </div>
    <template v-if="physical">
      <div class="fields triple">
        <label v-for="(label,key) in dimensions" :key="key">{{label}}<input :id="key" readonly :value="d[key]" /></label>
      </div>
      <div class="fields">
        <label>저장형식<input id="storage" readonly :value="d.storage" /></label>
        <label>표현형식<input id="display" readonly :value="d.display" /></label>
      </div>
    </template>
    <label class="description">설명<textarea id="description" readonly :value="form.wordDesc"/></label>
    <div v-if="alias" class="fields">
      <label>대응 표준단어명<input id="parentWordNm" readonly :value="parentWord?.wordNm || (d.parentId ? '만료' : '–')" :title="parentWord?.wordNm" /></label>
      <label>대응 표준단어 영문약어명<input id="parentEngAbbrNm" readonly :value="parentWord?.engAbbrNm || '–'" :title="parentWord?.engAbbrNm" /></label>
    </div>
    <div v-if="kind==='WORD'" class="classifier" role="group" aria-label="분류어 여부">
      분류어 여부
      <div class="radios">
        <label v-for="opt in ['Y','N']" :key="opt" class="radio">
          <input type="radio" disabled :checked="form.classYn===opt" />{{ opt==='Y'?'예':'아니요' }}
        </label>
      </div>
    </div>
    <template v-if="physical">
      <div class="flags">
        <label v-for="(label,key) in flags" :key="key" :title="label">
          <input type="checkbox" :aria-label="label" disabled :checked="d[key]" />
          <template v-if="key==='autoTerm'"><span><span class="long">신규 승인 시 </span>용어 자동등록</span></template>
          <template v-else-if="key==='encrypt'"><span>암호화<span class="long"> 대상</span></span></template>
          <template v-else>{{label}}</template>
        </label>
      </div>
      <div v-if="d.restrictClass && d.classifiers.length" class="allowed">
        허용 분류어 · {{ d.classifiers.map(id=>byId(id)?.wordNm || "만료").join(", ") }}
      </div>
    </template>
  </div>
</template>

<style scoped>
.catalogSummary{container-type:inline-size;display:grid;gap:12px;font-size:13px;color:#445167;font-weight:600}
.subtitle{margin:0;font-size:14px;color:#212936}
.fields{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px 14px}
.fields.triple{grid-template-columns:repeat(3,minmax(0,1fr))}
.fields label,.description{display:grid;min-width:0;gap:5px}
.fields input,textarea{width:100%;min-width:0;font-weight:400;text-overflow:ellipsis}
textarea{height:62px;resize:vertical}
.classifier,.radios{display:flex;align-items:center;gap:15px}
.radio{margin:0;font-weight:400}
.allowed{grid-column:1/-1;font-size:12px;font-weight:400;overflow-wrap:anywhere}
.flags{margin:0;flex-wrap:nowrap;justify-content:space-between;gap:6px;font-weight:400;white-space:nowrap}
.flags input{height:14px;width:14px}
@container (max-width: 640px){.flags{font-size:12px}.flags label{gap:3px}.long{display:none}}
@container (max-width: 490px){.flags{font-size:11px;gap:3px}.fields{gap:10px}}
</style>
