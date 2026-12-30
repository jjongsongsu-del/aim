<script setup lang="ts">
import CodeValueImport from "./CodeValueImport.vue";
import { dictionary, splitTerm } from "./termSplit";
import DataTable from "./DataTable.vue";
import CustomSection from "./CustomSection.vue";
import { computed, ref, watch } from "vue";
import { useSession,domainSubtypes,domainTypes } from "./session";
import {
  type Row,
  type Entry,
  type InfoType,
  type CodeValue,
  dataTypes,
  codeTypes,
  kinds,
} from "./catalog";
const props = defineProps<{
  errors: Record<string, string>;
  form: Row;
  items: Entry[];
  editable: boolean;
  physicalLookup?: boolean;
  additional?: InfoType[];
}>();
const emit = defineEmits<{ changed: []; error: [text: string] }>();
const session = useSession(),
  d = computed(() => props.form.detail),
  kind = computed(() => props.form.targetTypeCd);
const isTerm = computed(() => kind.value === "TERM"),
  isCode = computed(() => kind.value === "CODE");
const alias = computed(() => ["FORBIDDEN", "SYNONYM"].includes(kind.value));
const groups = computed(() => session.groupsFor(props.form.stdDivCd,isCode.value));
const groupInfo=computed(()=>session.domainGroups.find(g=>g.name===d.value.groupNm && session.domainLinks[props.form.stdDivCd]?.includes(g.id)));
const selectedRules=computed(()=>groupInfo.value?.rules);
function applyGroup(){
  const info=groupInfo.value, rules=info?.rules;
  if(!props.editable||!rules||props.form.applyType!=="NEW")return;
  if(info.subtype==="NUMERIC"){
    d.value.minimum ||= rules.minimum||"";
    d.value.maximum ||= rules.maximum||"";
    d.value.unit ||= rules.unit||"";
    if(!["NUMERIC","NUMBER"].includes(d.value.dataType))d.value.dataType="NUMBER";
  }
  if(isCode.value && rules.category && rules.category!=="ANY"&&!d.value.values.length&&!d.value.sources.length&&!d.value.codeSources?.length){
    d.value.category=rules.category;
    d.value.codeType=rules.category==="COMMON"?"SINGLE":"";
    if(rules.category==="INDIVIDUAL")addSource();
  }
}
watch([groups,kind,()=>props.form,()=>props.editable],()=>{
  if(!props.editable || !["DOMAIN","CODE"].includes(kind.value))return;
  if(!groups.value.includes(d.value.groupNm)){
    d.value.groupNm=groups.value.length===1 ? groups.value[0] : "";
    if(d.value.groupNm)applyGroup();
  }
},{immediate:true});
const words = computed(() =>
  props.items.filter((w) => w.targetTypeCd === "WORD"),
);
const byId = (id: string) => props.items.find((w) => w.wordId === id);
defineExpose({ pickDomain: () => pick("도메인") });
const infoName = (t:InfoType) => props.form.wordNm.trim()+" "+dataTypes[t.dataType]+(t.length||"")+(t.scale ? ","+t.scale : "");
const info = computed(()=>infoName(d.value));
const multi = computed(()=> props.additional && props.editable && kind.value==="DOMAIN" &&
  props.form.applyType==="NEW" && !props.form.reqId && !props.form.baseId && groupInfo.value?.type==="GROUP");
function addType(){
  const list=props.additional!;
  const last=list.at(-1)??d.value;
  list.push({dataType:last.dataType,length:last.length,scale:last.scale});
  emit("changed");
}
const typeErrors=computed(()=>{
  const seen=new Set([info.value]);
  return (props.additional??[]).map(t=>{
    if(!Number.isInteger(t.length)||t.length<1)return "데이터길이는 양의 정수로 입력하세요.";
    if(!Number.isInteger(t.scale)||t.scale<0||t.scale>=t.length)return "소수점길이는 0 이상, 데이터길이 미만이어야 합니다.";
    const name=infoName(t);
    if(seen.has(name))return "위에 입력한 인포타입과 중복됩니다.";
    seen.add(name);
    return "";
  });
});
const recommended = computed(() =>
  d.value.parts.map((id) => byId(id)?.engAbbrNm).join("_"),
);
const codeWords = computed(() =>
  dictionary(
    isCode.value && props.editable ? props.items : [],
    props.form.stdDivCd,
  ),
);
const codeNew = computed(
  () => isCode.value && props.editable && props.form.applyType === "NEW",
);
watch(
  [() => props.form, () => props.form.wordNm, codeWords, codeNew],
  ([form, name, index, enabled], prev) => {
    if (!enabled) return;
    const text = name.trim();
    const current = form.detail.parts.map(byId);
    if (
      current.length &&
      current.every((w) => w && w.stdDivCd === form.stdDivCd) &&
      current.map((w) => w!.wordNm).join("") === text
    )
      return;
    if (
      form !== prev?.[0] &&
      current.length &&
      !props.items.some((w) => w.stdDivCd === form.stdDivCd)
    )
      return;
    const best =
      text && text.length <= 100 ? splitTerm(text, index)[0] : undefined;
    form.detail.parts = best?.map((p) => p.wordId!) ?? [];
    form.engAbbrNm = best?.map((p) => p.engAbbrNm).join("_") ?? "";
  },
  { immediate: true },
);
watch(
  [recommended, codeNew, () => d.value.parts],
  () => {
    if (codeNew.value && selectedParts.value.every(Boolean))
      props.form.engAbbrNm = recommended.value;
  },
  { deep: true },
);
const canCompose = computed(
  () => props.editable && !isTerm.value && (!isCode.value || codeNew.value),
);
const sourceIndex = ref(0);
function addSource() {
  d.value.codeSources.push({ tableNm: "", columnNm: "", codeId: "" });
  emit("changed");
}
watch(
  [() => props.form, () => props.editable],
  () => {
    const detail = d.value;
    if (
      !isCode.value ||
      detail.category !== "INDIVIDUAL" ||
      detail.codeSources?.length
    )
      return;
    detail.codeSources ??= [];
    if (detail.tableNm)
      detail.codeSources.push({
        tableNm: detail.tableNm,
        columnNm: "",
        codeId: "",
        systemNm: detail.systemNm,
        dbNm: detail.dbNm,
      });
  },
  { immediate: true },
);
function changeCategory(event: Event) {
  const el = event.target as HTMLSelectElement,
    detail = d.value;
  if (
    (detail.values.length ||
      detail.sources.length ||
      detail.codeSources?.some((r) => r.tableNm || r.columnNm || r.codeId)) &&
    !confirm(
      "코드구분을 바꾸면 기존 유효값 또는 코드 연결 정보가 지워집니다. 변경하시겠습니까?",
    )
  ) {
    el.value = detail.category;
    return;
  }
  detail.category = el.value;
  detail.sources = [];
  detail.values = [];
  detail.systemNm = detail.dbNm = detail.tableNm = "";
  detail.codeSources = [];
  detail.codeType = el.value === "COMMON" ? "SINGLE" : "";
  if (el.value === "INDIVIDUAL") addSource();
  emit("changed");
}
const flags = ["personal", "encrypt", "visible", "mask"] as const;
const captions = {
  personal: "개인신용정보",
  encrypt: "암호화 대상",
  visible: "화면 사용",
  mask: "마스킹",
};
const usageLabels = {
  subject: "주제영역",
  physicalModel: "물리모델명",
  dataType: "자료형(길이)",
  system: "시스템",
  model: "모델",
  entity: "엔터티",
  attribute: "속성",
  db: "DB",
  table_name: "테이블",
  column_name: "컬럼",
};
const group = ref("");
const candidates = ref<Entry[][]>([]),
  note = ref(""),
  keyword = ref(""),
  resolved = ref<CodeValue[]>([]),
  resolvedError = ref("");
const dialog = ref<HTMLDialogElement>(),
  purpose = ref("구성 단어");
const matches = computed(() =>
  props.items.filter((w) => {
    const allowed =
      purpose.value === "도메인"
        ? ["DOMAIN", "CODE"]
        : purpose.value === "원본 코드"
          ? ["CODE"]
          : ["WORD"];
    return (
      (purpose.value !== "도메인" ||
        !group.value ||
        group.value === w.detail.groupNm) &&
      allowed.includes(w.targetTypeCd) &&
      w.wordId !== props.form.wordId &&
      (purpose.value !== "원본 코드" ||
        (w.detail.category === "COMMON" &&
          !d.value.sources.includes(w.wordId))) &&
      (purpose.value !== "분류어" ||
        (w.classYn === "Y" && !d.value.classifiers.includes(w.wordId))) &&
      [
        w.wordNm,
        w.engAbbrNm,
        w.engNm,
        w.detail.infoType,
        w.wordDesc,
        w.detail.groupNm,
        session.divisions[w.stdDivCd],
        kinds[w.targetTypeCd],
        w.detail.dataType,
        w.detail.scale,
        w.detail.length,
      ]
        .join(" ")
        .toLowerCase()
        .includes(keyword.value.trim().toLowerCase())
    );
  }),
);
const codeTables = ref<
  { system_nm: string; db_nm: string; table_nm: string }[]
>([]);
const sourceList = computed(() =>
  codeTables.value.filter((r) =>
    Object.values(r)
      .join(" ")
      .toLowerCase()
      .includes(keyword.value.toLowerCase()),
  ),
);
async function pick(label: string) {
  if (label === "테이블")
    try {
      codeTables.value = await session.call("code-sources");
    } catch (e) {
      emit("error", (e as Error).message);
      return;
    }
  purpose.value = label;
  group.value = "";
  keyword.value = "";
  candidates.value = [];
  dialog.value?.showModal();
}
const selectedParts = computed(() => d.value.parts.map((id) => byId(id)));
const codeTypeLabel = computed(() =>
  d.value.category === "INDIVIDUAL" ? "해당 없음" :
    codeTypes[d.value.codeType as keyof typeof codeTypes] || "–",
);
const valueColumns = computed(() => [
  "유효값", "유효값명",
  ...(d.value.codeType === "TREE" ? ["코드 경로", "상위 유효값", "상위값명"] : []),
  "순서", "설명", "시작일", "종료일",
]);
const codeRows = computed(() => {
  const list = (
    ["REFERENCE", "MERGE"].includes(d.value.codeType)
      ? resolved.value
      : d.value.values
  )
    .slice()
    .sort((a, b) => a.position - b.position);
  const dict = new Map(list.map((v) => [v.value, v]));
  const path = (v: CodeValue) => {
    const parts = [v.value],
      seen = new Set([v.value]);
    while (
      d.value.codeType === "TREE" &&
      v.parent &&
      dict.has(v.parent) &&
      !seen.has(v.parent)
    ) {
      seen.add(v.parent);
      v = dict.get(v.parent)!;
      parts.unshift(v.value);
    }
    return parts.join(" › ");
  };
  if (d.value.codeType === "TREE")
    list.sort((a, b) =>
      path(a).localeCompare(path(b), "ko", { numeric: true }),
    );
  if (props.physicalLookup) return list.map((v) => [
    v.value, v.name,
    ...(d.value.codeType === "TREE" ? [path(v), v.parent || "–", dict.get(v.parent)?.name || "–"] : []),
    v.position, v.description, v.start, v.end,
  ]);
  return list.map((v) => [
    path(v),
    v.name,
    dict.get(v.parent)?.name || "–",
    v.position,
    v.description,
    v.start,
    v.end,
  ]);
});
const selectHeaders = computed(() => [
  "표준구분",
  "대상",
  "이름",
  "영문명",
  "약어",
  "그룹",
  "인포타입",
  "타입",
  "길이",
  "소수",
  "설명",
]);
const selectRows = computed(() =>
  matches.value.map((w) => [
    session.divisions[w.stdDivCd],
    kinds[w.targetTypeCd],
    w.wordNm,
    w.engNm,
    w.engAbbrNm,
    w.detail.groupNm,
    w.detail.infoType,
    w.detail.dataType,
    w.detail.length || "–",
    w.detail.scale,
    w.wordDesc,
  ]),
);
function select(w: Entry) {
  const data = d.value;
  switch (purpose.value) {
    case "도메인":
      data.domainId = w.wordId;
      break;
    case "대응 단어":
      data.parentId = w.wordId;
      break;
    case "분류어":
      data.classifiers.push(w.wordId);
      break;
    case "원본 코드":
      data.sources.push(w.wordId);
      break;
    default:
      data.parts.push(w.wordId);
  }
  emit("changed");
  dialog.value?.close();
}
function useParts(group: Entry[]) {
  d.value.parts = group.map((w) => w.wordId);
  props.form.engAbbrNm = recommended.value;
  emit("changed");
  dialog.value?.close();
}
async function split() {
  try {
    if (isCode.value) {
      const name = props.form.wordNm.trim();
      if (!name || name.length > 100)
        throw Error("도메인명을 1~100자로 입력하세요.");
      candidates.value = splitTerm(name, codeWords.value) as Entry[][];
      note.value = "선택한 단어 순서대로 영문약어명이 입력됩니다.";
      purpose.value = "단어 조합";
      dialog.value?.showModal();
      return;
    }
    if (words.value.some((w) => w.statusCd === "TEMP")) {
      const name = props.form.wordNm;
      const paths: Entry[][][] = Array.from(
        { length: name.length + 1 },
        () => [],
      );
      paths[0].push([]);
      for (let i = 0; i < name.length; i++)
        for (const w of words.value) {
          if (!w.wordNm || !name.startsWith(w.wordNm, i)) continue;
          const next = paths[i + w.wordNm.length];
          for (const path of paths[i])
            if (next.length < 10) next.push([...path, w]);
        }
      candidates.value = paths[name.length];
      note.value = "작성 중인 신규 단어를 포함합니다.";
      purpose.value = "단어 조합";
      dialog.value?.showModal();
      return;
    }
    const data = await session.call("standard/terms/morpheme-analyze", {
      stdDivCd: props.form.stdDivCd,
      termNm: props.form.wordNm,
    });
    candidates.value = data.candidates.map((p: { words: Entry[] }) => p.words);
    note.value = data.alternatives.join(" · ");
    purpose.value = "단어 조합";
    dialog.value?.showModal();
  } catch (e) {
    emit("error", (e as Error).message);
  }
}
function addValue() {
  const values = d.value.values;
  values.push({
    value: "",
    name: "",
    description: "",
    position: values.length + 1,
    start: new Date().toLocaleDateString("sv-SE"),
    end: "9999-12-31",
    parent: "",
  });
}
function expire(v: CodeValue, i: number) {
  if (props.form.applyType === "NEW" || !v.value) d.value.values.splice(i, 1);
  else {
    const date = new Date();
    date.setDate(date.getDate() - 1);
    v.end = date.toLocaleDateString("sv-SE");
    if (v.start > v.end) v.start = v.end;
  }
  emit("changed");
}
let version = 0;
watch(
  () => [props.form.reqId, d.value.sources.join(","), d.value.codeType],
  async () => {
    const token = ++version;
    resolved.value = [];
    resolvedError.value = "";
    if (!isCode.value || !["MERGE", "REFERENCE"].includes(d.value.codeType))
      return;
    try {
      const parts = await Promise.all(
        d.value.sources.map((id) =>
          byId(id)?.statusCd === "TEMP" &&
          byId(id)?.detail.codeType === "SINGLE"
            ? { values: byId(id)!.detail.values }
            : session.call("standard/codes/" + id + "/values?activeOnly=false"),
        ),
      );
      if (token === version) resolved.value = parts.flatMap((p) => p.values);
    } catch (e) {
      if (token === version)
        resolvedError.value = "원본 코드가 만료되었거나 연결되지 않았습니다.";
    }
  },
  { immediate: true },
);
const links = computed(() =>
  props.items.filter(
    (w) =>
      w.detail.parentId === props.form.wordId &&
      ["SYNONYM", "FORBIDDEN"].includes(w.targetTypeCd),
  ),
);
</script>
<template>
  <div class="extra" :class="{physicalLookup}">
    <CustomSection
      :schema="session.schemas[kind]"
      :values="d.custom"
      :editable="editable"
      @changed="emit('changed')"
    />
    <CustomSection
      v-if="
        d.autoTerm &&
        form.applyType === 'NEW' &&
        (kind === 'DOMAIN' || kind === 'CODE')
      "
      title="자동 등록 용어의 사용자정의속성"
      :schema="session.schemas.TERM"
      :values="d.autoTermCustom"
      :editable="editable"
      @changed="emit('changed')"
    />
    <div v-if="kind === 'WORD'" class="wordLinks">
      <div
        class="line"
        v-for="k in ['FORBIDDEN', 'SYNONYM'] as const"
        v-show="form.wordId"
      >
        <label>{{ kinds[k] }}</label><span>{{
          links
            .filter((x) => x.targetTypeCd === k)
            .map((x) => x.wordNm + " (" + x.engAbbrNm + ")")
            .join(", ") || "–"
        }}</span>
      </div>
    </div>
    <div v-else-if="alias" class="line">
      <label>대응 표준단어 <i>*</i></label
      ><input
        readonly
        :value="byId(d.parentId)?.wordNm || (d.parentId ? '만료' : '')"
        placeholder="표준단어 선택"
      /><button v-if="editable" @click="pick('대응 단어')">검색</button>
    </div>
    <template v-else>
      <div class="subtitle">
        구성 단어
        <template v-if="canCompose"
          ><button @click="split" :disabled="!form.wordNm">자동분할</button
          ><button @click="pick('구성 단어')">단어 추가</button></template
        >
      </div>
      <div class="chips" v-if="!isTerm || !editable">
        <span v-for="(id, i) in d.parts"
          >{{ byId(id)?.wordNm || "만료" }} · {{ byId(id)?.engAbbrNm
          }}<button
            v-if="canCompose"
            @click="
              d.parts.splice(i, 1);
              emit('changed');
            "
            title="구성 단어 제거"
          >
            ×
          </button></span
        ><small v-if="codeNew && form.wordNm && !d.parts.length"
          >단어사전에서 조합을 찾지 못했습니다. 구성 단어를 확인하세요.</small
        >
        <small v-else-if="!d.parts.length">연결한 단어가 없습니다.</small>
      </div>
      <DataTable
        v-if="d.parts.length"
        title="구성 단어 상세"
        :columns="['단어명', '영문명', '약어', '설명', '분류어']"
        :rows="
          selectedParts.map((w) => [
            w?.wordNm || '미승인 또는 만료',
            w?.engNm,
            w?.engAbbrNm,
            w?.wordDesc,
            w?.classYn,
          ])
        "
      />
      <div class="line" v-if="editable && !isTerm && !isCode && d.parts.length">
        <label>추천 영문약어</label><strong>{{ recommended }}</strong
        ><button
          v-if="isTerm || form.applyType === 'NEW'"
          @click="
            form.engAbbrNm = recommended;
            emit('changed');
          "
        >
          적용
        </button>
      </div>
      <template v-if="!isTerm && !physicalLookup">
        <fieldset :disabled="!editable" class="attrs">
          <label
            >도메인그룹 *<select
              v-model="d.groupNm"
              :disabled="!!additional?.length"
              @change="applyGroup"
              :aria-invalid="!!errors.groupNm"
            >
              <option value="">선택</option>
              <option v-for="g in groups">{{ g }}</option>
            </select></label
          >
          <label>인포타입명<input readonly :value="info" /></label>
        </fieldset>
        <div class="ruleSummary" v-if="groupInfo && editable">
          {{domainTypes[groupInfo.type]}} · {{domainSubtypes[groupInfo.subtype]}}
          <span v-if="selectedRules?.currency">통화 {{selectedRules.currency}}</span>
          <span v-if="selectedRules?.category==='COMMON'">공통코드</span>
          <span v-if="selectedRules?.category==='INDIVIDUAL'">개별코드</span>
          <span v-for="(format,i) in selectedRules?.formats" :key="i">{{format.kind==='REGEX'?'정규식':'패턴'}} {{format.value}}</span>
        </div>
        <div v-if="multi" class="infoActions">
          <strong>인포타입 {{additional!.length+1}}개</strong>
          <button type="button" :disabled="additional!.length>=499" @click="addType">＋ 인포타입 추가</button>
        </div>
        <fieldset :disabled="!editable" class="attrs triples">
          <label
            >데이터타입 *<select v-model="d.dataType" @change="d.scale = 0">
              <option v-for="(_, k) in dataTypes">{{ k }}</option>
            </select></label
          >
          <label
            >데이터길이 *<input
              type="number"
              min="1"
              v-model.number="d.length"
              :aria-invalid="!!errors.length"
          /></label>
          <label
            >소수점길이<input
              type="number"
              min="0"
              :disabled="!['NUMBER', 'NUMERIC'].includes(d.dataType)"
              v-model.number="d.scale"
              :aria-invalid="!!errors.scale"
          /></label>
        </fieldset>
        <template v-if="additional?.length">
          <div v-for="(t,i) in additional" :key="i" class="extraInfo">
            <div class="infoActions">
              <strong>{{i+2}}. {{infoName(t)}}</strong>
              <button type="button" :aria-label="(i+2)+'번째 인포타입 삭제'" @click="additional.splice(i,1);emit('changed')">삭제</button>
            </div>
            <fieldset class="attrs triples">
              <label>데이터타입 *<select v-model="t.dataType" @change="t.scale=0" :aria-label="(i+2)+'번째 데이터타입'">
                <option v-for="(_,k) in dataTypes">{{k}}</option>
              </select></label>
              <label>데이터길이 *<input type="number" min="1" v-model.number="t.length" :aria-label="(i+2)+'번째 데이터길이'"></label>
              <label>소수점길이<input type="number" min="0" v-model.number="t.scale" :aria-label="(i+2)+'번째 소수점길이'"
                :disabled="!['NUMBER','NUMERIC'].includes(t.dataType)"></label>
            </fieldset>
            <small v-if="typeErrors[i]" role="alert">{{typeErrors[i]}}</small>
          </div>
          <p class="ruleSummary">나머지 속성은 공통으로 적용하며, 저장 후 인포타입별로 수정할 수 있습니다.
            <span v-if="d.autoTerm">용어 자동등록은 첫 인포타입에만 적용됩니다.</span>
          </p>
        </template>
        <fieldset :disabled="!editable" class="attrs triples">
          <label>단위<input v-model="d.unit" /></label>
          <label>최소값<input v-model="d.minimum" /></label>
          <label>최대값<input v-model="d.maximum" /></label>
        </fieldset>
        <fieldset :disabled="!editable" class="attrs">
          <label>저장형식<input v-model="d.storage" /></label>
          <label>표현형식<input v-model="d.display" /></label>
        </fieldset>
        <div class="flags">
          <label
            ><input
              type="checkbox"
              v-model="d.restrictClass"
              :aria-invalid="!!errors.classifiers"
              :disabled="!editable"
            />분류어 제한</label
          ><label
            ><input
              type="checkbox"
              v-model="d.autoTerm"
              :disabled="!editable || form.applyType !== 'NEW'"
            />신규 승인 시 용어 자동등록</label
          >
        </div>
        <div v-if="d.restrictClass" class="chips">
          <span v-for="(id, i) in d.classifiers"
            >{{ byId(id)?.wordNm || "만료"
            }}<button
              v-if="editable"
              @click="
                d.classifiers.splice(i, 1);
                emit('changed');
              "
            >
              ×
            </button></span
          ><button v-if="editable" @click="pick('분류어')">분류어 추가</button>
        </div>
      </template>
      <div v-if="!physicalLookup" class="flags">
        <label v-for="k in flags"
          ><input type="checkbox" v-model="d[k]" :disabled="!editable" />{{
            captions[k]
          }}</label
        >
      </div>
      <template v-if="isTerm && (editable || d.usages.length)">
        <div class="subtitle">
          모델·컬럼 연결 {{ d.usages.length }}건
          <button
            v-if="editable"
            @click="
              d.usages.push({
                system: '',
                model: '',
                entity: '',
                attribute: '',
                db: '',
                table_name: '',
                column_name: '',
              });
              emit('changed');
            "
          >
            연결 추가
          </button>
        </div>
        <fieldset
          class="valueRow"
          v-for="(u, i) in d.usages"
          :disabled="!editable"
        >
          <div class="attrs">
            <label v-for="(label, k) in usageLabels"
              >{{ label }}<input v-model.trim="u[k]" maxlength="128"
            /></label>
          </div>
          <button
            v-if="editable"
            @click="
              d.usages.splice(i, 1);
              emit('changed');
            "
          >
            연결 제거
          </button>
        </fieldset>
      </template>
      <template v-if="isCode && physicalLookup">
        <div class="subtitle">코드 정의</div>
        <div class="codeDefinition">
          <label>코드구분<input readonly :value="d.category === 'INDIVIDUAL' ? '개별코드' : '공통코드'" /></label>
          <label>코드유형<input readonly :value="codeTypeLabel" /></label>
        </div>
        <DataTable v-if="d.category === 'INDIVIDUAL'" title="개별코드 연결"
          :columns="['코드테이블','코드컬럼','코드ID','시스템명','DB명']"
          :rows="d.codeSources.map(s=>[s.tableNm,s.columnNm,s.codeId,s.systemNm,s.dbNm])" />
        <template v-else>
          <DataTable :key="d.codeType" title="유효값 상세" :columns="valueColumns" :rows="codeRows" />
          <div v-if="['REFERENCE','MERGE'].includes(d.codeType)" class="chips">
            원본 코드
            <span v-for="id in d.sources" :key="id">{{ byId(id)?.wordNm || "만료" }}</span>
          </div>
          <p v-if="resolvedError" role="alert">{{ resolvedError }}</p>
        </template>
      </template>
      <template v-else-if="isCode">
        <div class="subtitle">코드 정의</div>
        <fieldset class="attrs" :disabled="!editable">
          <label
            >코드구분<select :value="d.category" @change="changeCategory">
              <option value="COMMON">공통코드</option>
              <option value="INDIVIDUAL">개별코드</option>
            </select></label
          >
          <label v-if="d.category === 'COMMON'"
            >코드유형<select v-model="d.codeType" @change="d.sources = []">
              <option v-for="(v, k) in codeTypes" :value="k">{{ v }}</option>
            </select></label
          >
        </fieldset>
        <template v-if="d.category === 'INDIVIDUAL'">
          <div class="subtitle">
            개별코드 연결 {{ d.codeSources?.length || 0 }}건
            <button v-if="editable" @click="addSource">연결 추가</button>
          </div>
          <fieldset
            v-for="(link, i) in d.codeSources"
            class="valueRow"
            :disabled="!editable"
          >
            <div class="attrs">
              <label
                >코드테이블 *<input
                  v-model.trim="link.tableNm"
                  maxlength="128"
                  @input="link.systemNm = link.dbNm = ''"
              /></label>
              <label
                >코드컬럼 *<input v-model.trim="link.columnNm" maxlength="128"
              /></label>
              <label
                >코드ID *<input v-model.trim="link.codeId" maxlength="128"
              /></label>
            </div>
            <div class="sourceActions">
              <span v-if="link.systemNm || link.dbNm"
                >{{ link.systemNm }} · {{ link.dbNm }}</span
              >
              <button
                v-if="editable"
                @click="
                  sourceIndex = i;
                  pick('테이블');
                "
              >
                테이블 검색
              </button>
              <button
                v-if="editable"
                class="end"
                @click="
                  d.codeSources.splice(i, 1);
                  emit('changed');
                "
              >
                행 삭제
              </button>
            </div>
          </fieldset>
        </template>
        <template v-else-if="d.category === 'COMMON'">
          <DataTable
            v-if="
              (!editable ||
                ['MERGE', 'REFERENCE', 'TREE'].includes(d.codeType)) &&
              codeRows.length
            "
            title="유효값 목록"
            :columns="[
              '코드 경로',
              '유효값명',
              '상위값명',
              '순서',
              '설명',
              '시작일',
              '종료일',
            ]"
            :rows="codeRows"
          />
          <template v-if="['MERGE', 'REFERENCE'].includes(d.codeType)">
            <div class="chips">
              <span v-for="(id, i) in d.sources"
                >{{ byId(id)?.wordNm || "만료"
                }}<button
                  v-if="editable"
                  @click="
                    d.sources.splice(i, 1);
                    emit('changed');
                  "
                >
                  ×
                </button></span
              ><button
                v-if="editable && (!d.sources.length || d.codeType === 'MERGE')"
                @click="pick('원본 코드')"
              >
                원본 코드 선택
              </button>
            </div>
            <p v-if="resolvedError">{{ resolvedError }}</p>
            <div class="valueRow" v-for="v in resolved">
              <strong>{{ v.value }}</strong> {{ v.name }} · {{ v.start }} ~
              {{ v.end }}
            </div>
          </template>
          <template v-else>
            <div class="subtitle">
              {{ editable ? "유효값 목록" : "유효값 상세" }}
              {{ d.values.length }}건<button
                v-if="editable"
                @click="
                  addValue();
                  emit('changed');
                "
              >
                행 추가
              </button>
            </div>
            <CodeValueImport
              v-if="editable"
              :key="form.reqId"
              :detail="d"
              @changed="emit('changed')"
            />
            <fieldset
              class="valueRow"
              v-for="(v, i) in d.values"
              :disabled="!editable"
            >
              <div class="attrs">
                <label>유효값<input v-model="v.value" /></label
                ><label>유효값명<input v-model="v.name" /></label
                ><label
                  >순서<input
                    type="number"
                    v-model.number="v.position"
                    min="1" /></label
                ><label v-if="d.codeType === 'TREE'"
                  >상위 유효값<input v-model="v.parent" /></label
                ><label>시작일<input type="date" v-model="v.start" /></label
                ><label>종료일<input type="date" v-model="v.end" /></label
                ><label>값 설명<input v-model="v.description" /></label>
              </div>
              <button v-if="editable" @click="expire(v, i)">
                {{ form.applyType === "NEW" ? "행 삭제" : "유효 종료" }}
              </button>
            </fieldset>
          </template>
        </template>
      </template>
    </template>
    <dialog class="lookup" ref="dialog" @input.stop @change.stop>
      <div class="bar">
        <h2>{{ purpose }} 선택</h2>
        <button class="end" @click="dialog?.close()">닫기</button>
      </div>
      <template v-if="purpose === '테이블'"
        ><input
          v-model="keyword"
          class="searchBox"
          placeholder="시스템·DB·테이블 검색" /><DataTable
          title="등록된 테이블"
          :columns="['시스템', 'DB', '테이블']"
          :rows="sourceList.map((r) => [r.system_nm, r.db_nm, r.table_nm])"
          selectable
          @pick="
            (i) => {
              const row = sourceList[i];
              const link = d.codeSources[sourceIndex];
              link.systemNm = row.system_nm;
              link.dbNm = row.db_nm;
              link.tableNm = row.table_nm;
              emit('changed');
              dialog?.close();
            }
          "
      /></template>
      <template v-else-if="purpose === '단어 조합'">
        <p v-if="!candidates.length">
          단어사전에서 조합을 찾지 못했습니다. 구성 단어를 먼저 등록하세요.
        </p>
        <p v-if="note">{{ note }}</p>
        <button
          class="option"
          v-for="path in candidates"
          @click="useParts(path)"
        >
          {{ path.map((w) => w.wordNm + " (" + w.engAbbrNm + ")").join(" + ") }}
        </button>
      </template>
      <template v-else>
        <select v-if="purpose === '도메인'" v-model="group" class="searchBox">
          <option value="">전체 그룹</option>
          <option v-for="g in groups">{{ g }}</option>
        </select>
        <input
          v-model="keyword"
          placeholder="이름, 영문명, 약어 검색"
          class="searchBox"
        />
        <p v-if="!matches.length">
          같은 표준구분에서 선택할 수 있는 항목이 없습니다.
        </p>
        <DataTable
          :title="purpose + ' 검색 결과'"
          :columns="selectHeaders"
          :rows="selectRows"
          selectable
          @pick="(i) => select(matches[i])"
        />
      </template>
    </dialog>
  </div>
</template>
<style scoped>
.infoActions {display:flex;align-items:center;justify-content:space-between;gap:8px;margin:6px 0;color:#214d83;font-size:13px;overflow-wrap:anywhere}
.infoActions button {flex-shrink:0}
.extraInfo {padding:4px 10px 10px;border:1px solid #cdddee;border-radius:6px;background:#f6faff;margin:8px 0}
.extraInfo small {color:#af2737;display:block;margin-top:6px}
.physicalLookup { display: flex; flex-direction: column; }
.ruleSummary {display:flex;flex-wrap:wrap;gap:10px;color:#305785;font-size:12px;overflow-wrap:anywhere;margin:6px 0}
.physicalLookup > .customSection { order: 1; }
.codeDefinition { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:14px; }
.codeDefinition label { display:grid; gap:5px; min-width:0; font-size:13px; color:#445167; font-weight:600; }
.codeDefinition input { width:100%; min-width:0; font-weight:400; }
.wordLinks {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}
.wordLinks .line {
  display: grid;
  align-content: start;
  gap: 6px;
}
.wordLinks span {
  font-size: 13px;
  line-height: 1.6;
}
.attrs.triples {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}
.sourceActions {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
}
</style>
