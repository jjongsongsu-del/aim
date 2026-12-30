<script lang="ts">
export type FilterRule = {
  field: string;
  join: "AND" | "OR";
  mode: "PATTERN" | "REGEX";
  value: string;
};
export type CollectionFilters = { include: FilterRule[]; exclude: FilterRule[] };
type ScopedFilters = { [K in keyof CollectionFilters]?: FilterRule[] | null };
export type FilterSource = {
  id:string;
  system_nm:string;
  db_nm:string;
  vendor:string;
  connection_label?:string;
  version:string;
  schemaList:string[];
  dbFilters?:ScopedFilters | null;
  schemaFilters:Record<string,ScopedFilters>;
};
</script>

<script setup lang="ts">
import { computed, nextTick, ref } from "vue";
import { Filter, ListFilterPlus, ListFilter, Plus, Trash2, X } from "lucide-vue-next";
import { useSession } from "./session";

const props = defineProps<{job:{id:string;revision:number};filters:CollectionFilters}>();
const emit = defineEmits<{saved:[]}>();
const api = useSession();
const dialog = ref<HTMLDialogElement>();
const draft = ref<CollectionFilters>({include:[],exclude:[]});
const busy = ref(false), error = ref("");
const fields = {
  table_en:"테이블영문명", table_ko:"테이블한글명",
  col_en:"컬럼영문명", col_ko:"컬럼한글명", data_type:"데이터타입", data_len:"길이",
};
const names = {include:"수집대상",exclude:"제외대상"};
type Side = keyof CollectionFilters;
const side = ref<Side>("include");
const source=ref<FilterSource>();
const schema=ref("");
const parent=ref<CollectionFilters>({include:[],exclude:[]});
const inherited=ref({include:false,exclude:false});
const original=ref("");
const readOnly=computed(()=>inherited.value[side.value]);
const parentName=(k:Side)=>schema.value&&source.value?.dbFilters?.[k]!=null?"DB 조건":"전체 공통 조건";
const effective=(k:Side)=>inherited.value[k]?parent.value[k]:draft.value[k];
const rows=computed(()=>effective(side.value));
const payload=computed(()=>({
  include:inherited.value.include?null:draft.value.include,
  exclude:inherited.value.exclude?null:draft.value.exclude
}));
const changed=computed(()=>JSON.stringify(payload.value)!==original.value);
const scopeTitle=computed(()=>source.value?
  [source.value.system_nm, source.value.db_nm, schema.value].filter(Boolean).join(" › "):"전체 DB 공통");

async function add(){
  if(readOnly.value||rows.value.length>=50)return;
  rows.value.push({join:"AND",field:side.value==="include"?"data_type":"table_en",mode:"PATTERN",value:""});
  error.value="";
  await nextTick();
  dialog.value?.querySelectorAll<HTMLInputElement>(".rule input")[rows.value.length-1]?.focus();
}
function open(target:Side,db?:FilterSource,name=""){
  source.value=db;
  schema.value=name;
  const local=name?db?.schemaFilters[name]:db?.dbFilters;
  for(const k of ["include","exclude"] as const){
    parent.value[k]=(name?db?.dbFilters?.[k]:null)??props.filters[k];
    inherited.value[k]=!!db&&local?.[k]==null;
    // Start with a copy so a local edit never mutates the parent.
    draft.value[k]=JSON.parse(JSON.stringify(local?.[k]??parent.value[k]));
  }
  original.value=JSON.stringify(payload.value);
  side.value=target;
  error.value="";
  dialog.value?.showModal();
}
defineExpose({open});
function remove(index:number){
  rows.value.splice(index,1);
  if(rows.value.length)rows.value[0].join="AND";
  error.value="";
}
function close(){
  if(!busy.value&&(!changed.value||confirm("저장하지 않은 수집 조건을 버릴까요?")))dialog.value?.close();
}
function example(rule:FilterRule){
  if(rule.mode==="REGEX")return rule.field==="data_len"?"^(10|20)$":"예) ^(TMP|TEST)_";
  switch(rule.field){
    case "data_type":return "VARCHAR, CHAR, NUMBER, CH%";
    case "data_len":return "10, 20, 50";
    case "table_en":return "예) %TEMP, TMP_%";
    case "col_en":return "예) ID, %_CD";
    default:return "예) 고객%, %번호";
  }
}
async function save(){
  if(busy.value)return;
  for(const k of ["include","exclude"] as const){
    if(inherited.value[k])continue;
    const index=draft.value[k].findIndex(r=>!r.value.trim());
    if(index>=0){
      side.value=k;
      error.value=names[k]+" "+(index+1)+"번째 조건 값을 입력하거나 행을 삭제하세요.";
      return;
    }
  }
  busy.value=true;
  error.value="";
  try{
    const params=new URLSearchParams({revision:String(props.job.revision)});
    if(source.value)params.set("source",source.value.id);
    if(schema.value)params.set("schema",schema.value);
    await api.call("generation/"+props.job.id+"/filters?"+params,payload.value);
    dialog.value?.close();
    emit("saved");
  }catch(e){
    error.value=(e as Error).message;
    if(error.value.includes("제외대상"))side.value="exclude";
    if(error.value.includes("수집대상"))side.value="include";
  }finally{busy.value=false}
}
</script>

<template>
<dialog ref="dialog" class="filterDialog" aria-label="DB 수집 조건" @cancel.prevent="close">
  <div class="frame">
    <div class="top"><h2><Filter/>DB 수집 조건</h2><span class="scopeLabel">{{schema?'스키마':source?'DB':'공통'}}</span>
      <strong :title="scopeTitle">{{scopeTitle}}</strong><button aria-label="수집 조건 닫기" @click="close"><X/></button></div>
    <div class="switches" :inert="busy">
      <button v-for="(name,k) in names" :key="k" :aria-pressed="side===k" @click="side=k;error=''">
        <ListFilterPlus v-if="k==='include'"/><ListFilter v-else/>{{name}} 선택 <b>{{effective(k).length}}</b>
        <small v-if="source">{{inherited[k]?parentName(k):'직접 설정'}}</small>
      </button>
    </div>
    <div v-if="source" class="scopeMode" :inert="busy">
      <label><input type="radio" name="scopeMode" v-model="inherited[side]" :value="true" @change="error=''"/>{{parentName(side)}} 사용</label>
      <label><input type="radio" name="scopeMode" v-model="inherited[side]" :value="false" @change="error=''"/>직접 설정</label>
      <span>{{readOnly?'상위 조건이 바뀌면 함께 변경됩니다.':'이 탭의 조건만 상위 조건 대신 적용합니다.'}}</span>
    </div>
    <div class="guide">
      <strong>{{side==='include'?'조건에 맞는 컬럼만 수집합니다. 조건이 없으면 전체가 대상입니다.':'조건에 맞는 컬럼을 제외합니다. 수집대상과 겹치면 제외가 우선합니다.'}}</strong>
      <p>값은 쉼표로 구분합니다. <code>CH%</code>는 CH로 시작하는 값, <code>%TEMP</code>는 TEMP로 끝나는 값입니다.</p>
      <p>정규식은 행마다 한 식을 입력합니다. 대소문자를 구분하지 않으며 AND를 OR보다 먼저 계산합니다.</p>
    </div>
    <div class="toolbar" :inert="busy"><strong>{{names[side]}} 조건 {{rows.length}}개</strong>
      <span v-if="readOnly">조건을 바꾸려면 직접 설정을 선택하세요.</span>
      <template v-else>
        <button :disabled="!rows.length" @click="draft[side]=[];error=''">조건 초기화</button>
        <button :disabled="rows.length>=50" @click="add"><Plus/>조건 추가</button>
      </template>
    </div>
    <div class="ruleList" :inert="busy">
      <div class="rule headingRow"><span>연결</span><span>기준 항목</span><span>비교 방식</span><span>조건 값</span></div>
      <template v-if="readOnly">
        <div v-for="(r,i) in rows" :key="i" class="rule inheritedRule">
          <span>{{i?r.join:'시작'}}</span><span>{{fields[r.field as keyof typeof fields]}}</span>
          <span>{{r.mode==='REGEX'?'정규식':'값 / % 패턴'}}</span><code>{{r.value}}</code>
        </div>
      </template>
      <template v-else>
      <div v-for="(r,i) in rows" :key="i" class="rule" :class="{or:i&&r.join==='OR'}">
        <select v-if="i" v-model="r.join" :aria-label="(i+1)+'행 연결'"><option>AND</option><option>OR</option></select>
        <span v-else class="initial">시작</span>
        <select v-model="r.field" :aria-label="(i+1)+'행 항목'"><option v-for="(label,key) in fields" :key="key" :value="key">{{label}}</option></select>
        <select v-model="r.mode" :aria-label="(i+1)+'행 비교 방식'"><option value="PATTERN">값 / % 패턴</option><option value="REGEX">정규식</option></select>
        <input v-model="r.value" :placeholder="example(r)" maxlength="512" :aria-label="(i+1)+'행 조건 값'" spellcheck="false"/>
        <button :aria-label="(i+1)+'행 삭제'" @click="remove(i)"><Trash2/></button>
      </div>
      </template>
      <div v-if="!rows.length" class="emptyRules">{{side==='include'?'전체 컬럼이 수집대상입니다.':'제외할 조건이 없습니다.'}}<button v-if="!readOnly" @click="add"><Plus/>첫 조건 추가</button></div>
    </div>
    <div class="foot">
      <span v-if="error" role="alert">{{error}}</span>
      <span v-else-if="source">두 탭의 설정을 함께 저장합니다. 직접 설정에서 조건을 비우면 해당 탭의 제한이 해제됩니다.</span>
      <span v-else>개별 설정이 없는 DB와 스키마에 공통으로 적용됩니다.</span>
      <button :disabled="busy" @click="close">취소</button><button class="primary" :disabled="busy||!changed" @click="save">조건 저장</button>
    </div>
  </div>
</dialog>
</template>

<style scoped>
.filterDialog{width:min(900px,95vw);padding:0;max-height:94dvh;border:0;border-radius:12px;color:#263953}
.frame{display:flex;flex-direction:column;max-height:94dvh;padding:18px 22px;gap:13px}
.top,.toolbar,.switches,.foot,.emptyRules{display:flex;align-items:center;gap:8px}
.top h2,.toolbar strong,.foot span{margin:0 auto 0 0}
.top svg{color:#3466cc}
.top h2{margin:0;flex-shrink:0}
.top strong{margin-right:auto;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
.scopeLabel{color:#2959af;background:#e9f2ff;border-radius:5px;font-size:12px;padding:4px 8px;margin-left:6px;white-space:nowrap}
.scopeMode,.scopeMode label{display:flex;gap:6px;align-items:center}
.scopeMode{gap:20px}.scopeMode label{cursor:pointer;font-weight:600}
.scopeMode input{margin:0;height:16px;accent-color:#326ad5}
.scopeMode span,.toolbar span,.switches small{color:#5e7290;font-size:12px}
.inheritedRule{min-height:43px;background:#fafcff;color:#50647f}
.inheritedRule code{overflow-wrap:anywhere}
@media(max-height:680px){
  .frame{gap:7px;padding-block:11px}.guide{padding:7px 12px}
  .emptyRules{min-height:60px}
}
.switches{border-bottom:1px solid #d9e2f1;gap:0}
.switches button{border:0;border-bottom:3px solid transparent;border-radius:0;height:39px;color:#536884}
.switches button[aria-pressed=true]{color:#245bc8;border-color:#386de0}
.switches b{padding:1px 7px;border-radius:10px;background:#edf3fc}
.guide{background:#f3f7fd;color:#50647f;padding:11px 14px;line-height:1.65;border-radius:7px}
.guide strong,code{color:#234f91}.guide p{margin:0;line-height:inherit}
.ruleList{overflow:auto;min-height:80px}
.rule{display:grid;grid-template-columns:84px 158px 128px minmax(180px,1fr) 36px;gap:8px;align-items:center;padding:7px 10px;border-bottom:1px solid #e0e7f2}
.rule>*{min-width:0}.headingRow{font-size:12px;font-weight:600;background:#eef3fa;position:sticky;top:0}
.initial{padding-left:12px;color:#607897}.or{background:#f7faff;border-top:1px solid #bdd2f9}
.or select:first-child{color:#2054bb;font-weight:600}
.emptyRules{justify-content:center;min-height:98px;color:#60738c;gap:16px}
.foot{border-top:1px solid #e2e8f3;padding-top:13px;color:#5b6e87}
[role=alert]{color:#b32940;overflow-wrap:anywhere}
</style>
