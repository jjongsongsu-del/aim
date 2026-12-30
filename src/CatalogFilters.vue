<script setup lang="ts">
import {computed,ref,onMounted,onUnmounted,onDeactivated} from "vue";
import {ChevronDown,History,Plus,RefreshCw,Star,X} from "lucide-vue-next";
import {useSession} from "./session";
import type {Kind} from "./catalog";
import {emptySearch,operators,searchFields,type Criteria,type Condition} from "./catalogSearch";

type Preset=Criteria & {group:string;initial:string};
const props=defineProps<{kind:Kind; applied:Criteria; group:string; initial:string; groups:Record<string,string>}>();
const emit=defineEmits<{apply:[value:Preset];reset:[]}>();
const session=useSession();
const fields=computed(()=>searchFields(props.kind,session.schemas[props.kind],session.groupsFor(session.standard)));
const field=(key:string)=>fields.value.find(f=>f.key===key);
const main=ref(props.applied.field);
const keyword=ref(props.applied.keyword);
const draft=ref<Condition[]>([]);
const panel=ref<""|"detail"|"history">("");
const root=ref<HTMLFormElement>();
const notice=ref("");
function close(){
  panel.value="";
  notice.value="";
}
function outside(e:Event){
  if(!root.value?.contains(e.target as Node))close();
}
onMounted(()=>document.addEventListener("pointerdown",outside));
onUnmounted(()=>document.removeEventListener("pointerdown",outside));
onDeactivated(close);
function toggle(target:"detail"|"history"){
  if(panel.value===target)return close();
  notice.value="";
  panel.value=target;
  if(target==="detail"){
    draft.value=props.applied.rules.map(r=>({...r}));
    if(!draft.value.length)add();
  }
}
function add(){
  const key=(!draft.value.length&&main.value!=="all"?main.value:undefined)??fields.value.find(f=>f.key!=="all"&&!draft.value.some(r=>r.field===f.key))?.key??"wordNm";
  draft.value.push(fresh(key));
}
function fresh(key:string):Condition{
  const f=field(key);
  return {field:key,op:f?.options||f?.number?"eq":"contains",value:""};
}
function ops(key:string){
  const f=field(key);
  return f?.options?["eq","exclude"]:f?.number?["eq","gte","lte","between"]:["contains","eq","starts","ends","exclude","pattern"];
}
function label(rule:Condition){
  return [field(rule.field)?.label||"삭제된 항목",operators[rule.op],rule.value,rule.op==="between"?"~ "+rule.upper:""].filter(Boolean).join(" ");
}
function describe(s:Preset){
  return [props.groups[s.group],s.initial,s.keyword&&field(s.field)?.label+" · "+s.keyword,...s.rules.map(label)].filter(Boolean).join(" / ");
}
const storeKey="aim.catalog.search."+session.loginId+"."+props.kind;
type HistoryData={recent:Preset[];saved:Preset[]};
function read():HistoryData{
  try{
    const stored=JSON.parse(localStorage.getItem(storeKey)||"null");
    const valid=(s:Preset)=>s&&field(s.field)&&typeof s.keyword==="string"&&Array.isArray(s.rules)&&s.rules.every(r=>r&&field(r.field)&&ops(r.field).includes(r.op));
    if(stored)return {recent:stored.recent.filter(valid),saved:stored.saved.filter(valid)};
  }catch{}
  return {recent:[],saved:[]};
}
const history=ref(read());
const lists={saved:"저장한 검색",recent:"최근 검색"};
function save(){
  try{localStorage.setItem(storeKey,JSON.stringify(history.value));}
  catch{notice.value="이 브라우저에 검색 조건을 저장할 수 없습니다.";}
}
function record(s:Preset,list:keyof HistoryData){
  history.value[list]=[s,...history.value[list].filter(x=>JSON.stringify(x)!==JSON.stringify(s))].slice(0,list==="saved"?20:8);
  save();
}
function apply(s:Preset){
  main.value=s.field;
  keyword.value=s.keyword;
  close();
  if(s.keyword||s.rules.length||s.group||s.initial)record(s,"recent");
  emit("apply",s);
}
function submit(){
  const rules=panel.value==="detail"?draft.value.filter(r=>r.value.trim()||r.upper?.trim()).map(r=>({...r,value:r.value.trim()})):props.applied.rules;
  if(rules.some(r=>!r.value||r.op==="between"&&(!r.upper||Number(r.upper)<Number(r.value)))){
    notice.value="범위의 시작값과 끝값을 순서대로 입력하세요.";
    return;
  }
  const s={field:main.value,keyword:keyword.value.trim(),rules,group:props.group,initial:props.initial};
  if(encodeURIComponent(JSON.stringify(s)).length>6800){
    notice.value="검색 조건이 너무 깁니다. 검색어 길이나 조건 수를 줄여 주세요.";
    return;
  }
  apply(s);
}
function remove(i:number){
  apply({...props.applied,group:props.group,initial:props.initial,rules:props.applied.rules.filter((_,n)=>n!==i)});
}
function reset(){
  close();
  main.value=emptySearch().field;
  keyword.value="";
  emit("reset");
}
</script>

<template>
  <form class="filters catalogFilters" ref="root" @submit.prevent="submit" @keydown.esc.stop="close">
    <div class="searchLine">
      <slot/>
      <select aria-label="검색항목" :title="field(main)?.label" v-model="main" @change="keyword=''">
        <option v-for="f in fields" :key="f.key" :value="f.key">{{f.label}}</option>
      </select>
      <select v-if="field(main)?.options" v-model="keyword" aria-label="검색어" class="keyword">
        <option value="">전체</option>
        <option v-for="option in field(main)?.options" :key="option">{{option}}</option>
      </select>
      <input v-else v-model="keyword" class="keyword" aria-label="검색어" maxlength="200"
        :placeholder="main==='all'?'검색어 입력':field(main)?.label+' 검색'" />
      <button class="dark">조회</button>
      <button type="button" :class="{chosen: panel==='detail'||applied.rules.length}" :aria-expanded="panel==='detail'" @click="toggle('detail')">상세검색<ChevronDown/></button>
      <button type="button" class="square" title="최근 검색 및 저장한 검색" aria-label="검색 기록" :aria-expanded="panel==='history'" @click="toggle('history')"><History/></button>
      <button type="button" class="square" title="검색 초기화" @click="reset"><RefreshCw/></button>
    </div>
    <div v-if="applied.rules.length" class="applied">
      <button type="button" v-for="(rule,i) in applied.rules" :key="i" @click="remove(i)" :title="label(rule)+' 삭제'"><span>{{label(rule)}}</span><X/></button>
    </div>
    <div v-if="panel==='detail'" class="searchPopup">
      <div class="searchHead"><strong>상세검색</strong><span>입력한 조건을 모두 만족하는 항목을 찾습니다.</span>
        <button type="button" class="square" aria-label="상세검색 닫기" @click="close"><X/></button>
      </div>
      <div class="searchBody">
        <div v-for="(r,i) in draft" :key="i" class="condition">
          <select :aria-label="'조건 항목 '+(i+1)" :value="r.field" @change="draft[i]=fresh(($event.target as HTMLSelectElement).value)">
            <option v-for="f in fields.slice(1)" :key="f.key" :value="f.key">{{f.label}}</option>
          </select>
          <select :aria-label="'검색 방식 '+(i+1)" v-model="r.op" @change="delete r.upper">
            <option v-for="op in ops(r.field)" :key="op" :value="op">{{operators[op]}}</option>
          </select>
          <select v-if="field(r.field)?.options" :aria-label="'조건 값 '+(i+1)" v-model="r.value" class="keyword">
            <option value="">선택</option>
            <option v-for="v in field(r.field)?.options" :key="v">{{v}}</option>
          </select>
          <input v-else :inputmode="field(r.field)?.number?'numeric':'text'" :pattern="field(r.field)?.number?'[0-9]{1,9}':undefined" :aria-label="'조건 값 '+(i+1)" class="keyword" v-model="r.value" maxlength="200" :placeholder="r.op==='pattern'?'% 여러 글자, _ 한 글자':r.op==='between'?'최소':'검색어 입력'"/>
          <template v-if="r.op==='between'">~<input inputmode="numeric" pattern="[0-9]{1,9}" class="keyword" v-model="r.upper" :aria-label="'최댓값 '+(i+1)" placeholder="최대"/></template>
          <button type="button" class="square" :aria-label="'조건 삭제 '+(i+1)" @click="draft.splice(i,1)"><X/></button>
        </div>
      </div>
      <div class="searchFoot">
        <button type="button" @click="add" :disabled="draft.length>=10"><Plus/>조건 추가</button>
        <button type="button" @click="draft=[]">조건 비우기</button>
        <button class="dark">조건 적용</button>
      </div>
      <div v-if="notice" role="alert">{{notice}}</div>
    </div>
    <div v-else-if="panel==='history'" class="searchPopup">
      <div class="searchHead"><strong>검색 기록</strong><span>별표를 눌러 이 브라우저에 저장합니다.</span>
        <button type="button" class="square" aria-label="검색 기록 닫기" @click="close"><X/></button>
      </div>
      <div class="searchBody">
        <template v-for="(title,list) in lists" :key="list">
          <b>{{title}}</b>
          <div v-if="!history[list].length" class="none">검색 기록이 없습니다.</div>
          <div class="preset" v-for="(s,i) in history[list]" :key="i">
            <button type="button" @click="apply(s)" :title="describe(s)"><span>{{describe(s)}}</span></button>
            <button type="button" v-if="list==='recent'" class="square" title="검색 조건 저장" @click="record(s,'saved')"><Star/></button>
            <button type="button" class="square" :title="title+' 삭제'" @click="history[list].splice(i,1);save()"><X/></button>
          </div>
        </template>
      </div>
      <div v-if="notice" role="alert">{{notice}}</div>
    </div>
    <div v-else-if="notice" role="alert">{{notice}}</div>
  </form>
</template>

<style scoped>
.catalogFilters{position:relative;display:block;flex:none;container-type:inline-size;z-index:3;margin-bottom:12px}
.searchLine,.searchHead,.condition,.searchFoot,.applied,.preset{display:flex;align-items:center;gap:6px}
.searchLine select,.searchLine :slotted(select){width:112px;max-width:23%;min-width:0;padding:0 6px;text-overflow:ellipsis}
.searchLine :slotted(select:nth-child(2)){width:106px}
.searchLine .keyword,.condition .keyword{flex:1;min-width:0;max-width:none}
button{gap:4px;padding:0 9px}
button.square{width:32px;padding:0;flex:none}
svg{width:15px;height:15px;flex:none}
.chosen,.applied button{color:#164da0;background:#edf5ff;border-color:#bcd5f5}
.applied{margin-top:6px;overflow:auto}
.applied button{height:25px;font-size:12px;max-width:90%;flex:none}
.applied span,.preset span{overflow:hidden;text-overflow:ellipsis}
.applied svg{width:13px}
.searchPopup{position:absolute;top:calc(100% + 4px);left:0;right:0;border:1px solid #c5d3e6;border-radius:8px;box-shadow:0 8px 24px #1e3c6724;background:white;padding:10px 12px;font-size:13px;display:grid;gap:8px;grid-template-columns:minmax(0,1fr)}
.searchHead strong{font-size:14px;color:#1b375d;margin-right:5px}
.searchHead span,.none{font-size:12px;color:#61738c}
.searchHead button,.searchFoot button:last-child{margin-left:auto}
.searchHead button,.preset button{border:0;height:28px}
.searchBody{overflow-y:auto;max-height:clamp(80px,calc(100vh - 545px),250px)}
.condition+.condition{margin-top:6px}
.condition select,.condition input{height:32px;padding:0 6px}
.condition select:first-child{width:30%;text-overflow:ellipsis}
.condition select:nth-child(2){width:78px}
.searchFoot{border-top:1px solid #e2ebf6;padding-top:8px}
.searchBody b{display:block;padding:6px 0;color:#526989}
.preset button:first-child{justify-content:flex-start;min-width:0;flex:1;font-weight:400}
[role=alert]{color:#ad233e;font-size:12px}
@container (max-width:660px){
  .searchLine{gap:4px}
  .searchLine select,.searchLine :slotted(select){width:100px;padding:0 3px;font-size:12px}
  .searchLine button{padding:0 6px;font-size:12px}
  .searchLine button.square{width:29px}
  .searchLine button:not(.square) svg{display:none}
  .searchLine input{padding:0 5px;font-size:12px}
  .searchLine:has(:nth-child(8)) select:not(.keyword){width:88px}
  .searchLine :slotted(select:nth-child(2)){width:91px}
  .searchLine .keyword{font-size:12px}
}
</style>
