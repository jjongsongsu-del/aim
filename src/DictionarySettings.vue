<script setup lang="ts">
import AdminSave from "./AdminSave.vue";
import {computed,ref,onMounted,onActivated,onUnmounted} from "vue";
import {Plus,Search,Save,Trash2,X,ArrowLeft,BookOpen,Layers,Pencil,FolderOpen} from "lucide-vue-next";
import {domainTypes,domainSubtypes,useSession,type DomainGroup,type DomainClass,type DomainSubtype,type DomainRules} from "./session";
import {tabs} from "./adminMenu";

const props=defineProps<{groupMode:boolean}>();
const emit=defineEmits<{navigate:[tab:string]}>();
const session=useSession();
const noun=computed(()=>props.groupMode?"도메인그룹":"표준사전");
const saving=ref(false), message=ref(""), failed=ref(false);
const find=ref(""), typeFilter=ref("");
const returning=ref(false);
const basicClass="00000000-0000-0000-0000-000000000001";
const classEdit=ref<DomainClass>();
const classError=ref("");
const blankRules=():DomainRules=>({minimum:"",maximum:"",unit:"",currency:"",category:"ANY",formats:[]});
const blank=()=>({id:"",code:"",name:"",type:"GROUP" as DomainGroup["type"],description:"",basic:false,
  classId:basicClass,subtype:"TEXT" as DomainSubtype,rules:blankRules()});
const form=ref(blank());
const subtypes=computed<DomainSubtype[]>(()=>form.value.type==="GROUP"?["NUMERIC","FORMAT","TEXT"]:["IDENTIFIER","CODE"]);
const className=(id:string)=>session.domainClasses.find(c=>c.id===id)?.name;
function changeType(){
  form.value.subtype=form.value.type==="GROUP"?"TEXT":"IDENTIFIER";
  form.value.rules.category ||= "ANY";
}
async function saveClass(item:DomainClass,remove=false){
  if(saving.value||remove&&!confirm(item.name+" 분류를 삭제하시겠습니까?"))return;
  saving.value=true;
  classError.value="";
  try{
    const id=await session.call("settings/domain-classes"+(remove?"/"+item.id+"/delete":""),{id:item.id||null,name:item.name});
    await session.refreshDictionaries();
    classEdit.value=undefined;
    if(remove && form.value.classId===item.id)form.value.classId=basicClass;
    if(!remove&&!item.id&&!form.value.id)form.value.classId=id;
    notify(remove?"분류를 삭제했습니다.":"분류를 저장했습니다.");
  }catch(e){
    if(remove)notify((e as Error).message,true);
    else classError.value=(e as Error).message;
  }finally{saving.value=false}
}
const original=ref(JSON.stringify(form.value));
const dirty=computed(()=>JSON.stringify(form.value)!==original.value);
const selected=computed(()=>session.domainGroups.filter(g=>form.value.classId
  ?g.classId===form.value.classId:session.domainLinks[form.value.id]?.includes(g.id)));
const dictionaries=computed(()=>Object.entries(session.divisions).map(([code,name])=>({code,name,ids:session.domainLinks[code]||[]})));
const linked=computed(()=>dictionaries.value.filter(d=>d.ids.includes(form.value.id)));
const matches=(text:string,term:string)=>text.toLowerCase().includes(term.trim().toLowerCase());
const dictionaryRows=computed(()=>dictionaries.value.filter(d=>matches(d.code+" "+d.name,find.value)));
function filterGroups(term:string,type:string){
  return session.domainGroups.filter(g=>(!type||type===g.type)&&matches(g.name+" "+g.description,term));
}
const groupRows=computed(()=>filterGroups(find.value,typeFilter.value));
const tree=computed(()=>session.domainClasses.map(c=>({...c,items:groupRows.value.filter(g=>g.classId===c.id)}))
  .sort((a,b)=>Number(a.id===basicClass)-Number(b.id===basicClass)));
function leave(){
  return !saving.value&&(!(dirty.value||classEdit.value?.name)||confirm("저장하지 않은 "+noun.value+" 설정을 닫으시겠습니까?"));
}
defineExpose({leave,saving});
function edit(id="",force=false){
  if(!force&&!leave())return false;
  const next=blank();
  if(id&&props.groupMode){
    const item=session.domainGroups.find(g=>g.id===id);
    if(!item)return false;
    Object.assign(next,item,{rules:{...blankRules(),...JSON.parse(JSON.stringify(item.rules))}});
  }else if(id){
    next.code=next.id=id;
    next.name=session.divisions[id];
    next.classId=session.dictionaryClasses[id]||"";
  }
  form.value=next;
  classEdit.value=undefined;
  original.value=JSON.stringify(next);
  message.value="";
  return true;
}
function addInClass(id:string){
  if(edit())form.value.classId=id;
}
function notify(text:string,error=false){
  message.value=text;
  failed.value=error;
}
function openGroup(){
  session.groupTask="new:"+(form.value.classId||basicClass);
  emit("navigate",tabs[17]);
}
function back(id=""){
  session.groupTask=id;
  returning.value=false;
  emit("navigate",tabs[2]);
}
function resume(){
  const task=session.groupTask;
  if(!task)return;
  if(props.groupMode&&task.startsWith("new:")){
    session.groupTask="";
    if(!edit()){back();return}
    form.value.classId=task.slice(4);
    returning.value=true;
  }else if(!props.groupMode){
    session.groupTask="";
    const group=session.domainGroups.find(g=>g.id===task);
    if(group){
      form.value.classId=group.classId;
      notify("새 그룹이 속한 분류를 선택했습니다. 저장하면 해당 분류의 모든 그룹이 적용됩니다.");
    }
  }
}
onMounted(resume);
onActivated(resume);
onUnmounted(()=>{if(!props.groupMode)session.groupTask=""});
async function save(){
  if(saving.value)return;
  const f=form.value;
  const code=f.code.trim().toUpperCase(),name=f.name.trim();
  if(!name)return notify(noun.value+"명을 입력하세요.",true);
  if(!props.groupMode){
    if(!/^[A-Z][A-Z0-9_]{0,7}$/.test(code))return notify("표준사전코드는 영문 대문자로 시작하고 영문 대문자, 숫자, 밑줄만 사용할 수 있습니다.",true);
    if(!f.classId)return notify("도메인그룹분류를 선택하세요.",true);
  }
  saving.value=true;
  try{
    let id=code;
    if(props.groupMode){
      id=await session.call("settings/domain-groups",{id:f.id||null,name,type:f.type,description:f.description.trim(),
        classId:f.classId,subtype:f.subtype,rules:f.rules});
    }else{
      await session.call("settings/division",{code,label:name,classId:f.classId,create:!f.id});
    }
    await session.refreshDictionaries();
    edit(id,true);
    find.value=typeFilter.value="";
    notify(props.groupMode?"도메인그룹을 저장했습니다.":"표준사전을 저장했습니다.");
    if(props.groupMode&&returning.value){
      saving.value=false;
      back(id);
    }
  }catch(e){notify((e as Error).message,true)}
  finally{saving.value=false}
}
async function remove(){
  if(!form.value.id||!confirm(form.value.name+" 도메인그룹을 삭제하시겠습니까?"))return;
  saving.value=true;
  try{
    await session.call("settings/domain-groups/"+form.value.id+"/delete",{});
    await session.refreshDictionaries();
    edit("",true);
    notify("도메인그룹을 삭제했습니다.");
  }catch(e){notify((e as Error).message,true)}
  finally{saving.value=false}
}
</script>

<template>
  <div class="dictionarySettings">
    <div class="records">
      <div class="lineHead">
        <component :is="groupMode?Layers:BookOpen"/>
        <strong>{{noun}} 목록</strong><b>{{groupMode?groupRows.length:dictionaryRows.length}}건</b>
        <button v-if="groupMode" :disabled="saving" @click="classEdit={id:'',name:''};classError=''"><Plus/>분류 추가</button>
        <button v-else :disabled="saving" @click="edit()"><Plus/>신규</button>
      </div>
      <form data-save-scope v-if="groupMode&&classEdit" class="classEditor" @submit.prevent="saveClass(classEdit)">
        <strong>도메인그룹분류 {{classEdit.id?'수정':'등록'}}</strong>
        <div class="tools">
          <input v-model="classEdit.name" required maxlength="100" aria-label="분류명" placeholder="예) 계정계, 기간계"/>
          <AdminSave type="submit" label="분류 저장" :disabled="saving" class="primary" />
          <button type="button" @click="classEdit=undefined" aria-label="분류 편집 취소"><X/></button>
        </div>
        <div role="alert" v-if="classError" class="failed">{{classError}}</div>
      </form>
      <div class="tools">
        <select v-if="groupMode" v-model="typeFilter" aria-label="도메인 유형 필터">
          <option value="">전체 유형</option>
          <option v-for="(v,k) in domainTypes" :key="k" :value="k">{{v}}</option>
        </select>
        <div class="find"><Search/><input v-model="find" :aria-label="noun+' 검색'" :placeholder="groupMode?'그룹명, 설명':'사전코드, 사전명'"/></div>
      </div>
      <div class="recordsList">
        <template v-if="groupMode">
          <details v-for="c in tree" :key="c.id" open v-show="c.items.length||(!find&&!typeFilter)">
            <summary>
              <FolderOpen/><strong>{{c.name}}</strong><b>{{c.items.length}}</b>
              <button type="button" :title="c.name+' 하위 그룹 추가'" @click.prevent="addInClass(c.id)"><Plus/></button>
              <template v-if="c.id!==basicClass">
                <button type="button" :title="c.name+' 분류 수정'" @click.prevent="classEdit={id:c.id,name:c.name};classError=''"><Pencil/></button>
                <button type="button" :title="c.name+' 분류 삭제'" @click.prevent="saveClass(c,true)"><Trash2/></button>
              </template>
            </summary>
            <button v-for="g in c.items" :key="g.id" class="record" :class="{active:g.id===form.id}"
              :aria-pressed="g.id===form.id" :disabled="saving" @click="edit(g.id)">
              <span class="tag" :class="g.type">{{domainTypes[g.type]}}</span><span>{{g.name}}</span>
              <small>{{domainSubtypes[g.subtype]}}</small>
            </button>
            <button v-if="!c.items.length" class="emptyGroup" @click="addInClass(c.id)">첫 도메인그룹 등록</button>
          </details>
          <p v-if="!groupRows.length&&(find||typeFilter)">조회된 그룹이 없습니다.</p>
        </template>
        <template v-else>
          <button v-for="d in dictionaryRows" :key="d.code" class="record" :class="{active:d.code===form.id}"
            :aria-pressed="d.code===form.id" :disabled="saving" @click="edit(d.code)">
            <span class="dictCode">{{d.code}}</span><span>{{d.name}}</span><small>{{className(session.dictionaryClasses[d.code])||'기존 연결'}} · {{d.ids.length}}개</small>
          </button>
          <p v-if="!dictionaryRows.length">조회된 표준사전이 없습니다.</p>
        </template>
      </div>
    </div>
    <form data-save-scope @submit.prevent="save">
      <fieldset :disabled="saving">
        <div class="lineHead">
          <strong>{{noun}} {{form.id?'수정':'등록'}}</strong>
          <button v-if="groupMode" type="button" @click="edit()"><Plus/>신규</button>
          <button v-if="groupMode && form.id && !form.basic" type="button" @click="remove" class="danger"><Trash2/>삭제</button>
          <AdminSave :label="returning?'저장 후 표준사전으로':'저장'" type="submit" class="primary"><Save /></AdminSave>
        </div>
        <div v-if="message" :role="failed?'alert':'status'" :class="{failed}" class="notice">{{message}}</div>
        <template v-if="groupMode">
          <button type="button" class="backLink" v-if="returning" @click="back()"><ArrowLeft/>표준사전으로 돌아가기</button>
          <div class="pair">
            <label>도메인그룹분류<select v-model="form.classId" required>
              <option v-for="c in session.domainClasses" :key="c.id" :value="c.id">{{c.name}}</option>
            </select></label>
            <label>도메인그룹명<input v-model="form.name" maxlength="100" :readonly="form.basic" placeholder="도메인그룹명 입력" required/></label>
          </div>
          <div class="pair">
            <label>도메인 구분<select v-model="form.type" @change="changeType">
              <option v-for="(v,k) in domainTypes" :key="k" :value="k">{{v}}</option>
            </select></label>
            <label>도메인 유형<select v-model="form.subtype">
              <option v-for="k in subtypes" :key="k" :value="k">{{domainSubtypes[k]}}</option>
            </select></label>
          </div>
          <div class="rules">
            <div class="ruleHelp">{{ form.type==="GROUP"?"하나의 도메인명에 여러 인포타입을 등록할 수 있습니다.":"하나의 도메인명에 인포타입 한 개만 등록할 수 있습니다." }}</div>
            <template v-if="form.subtype==='NUMERIC'">
              <div class="pair">
                <label>유효 범위 최소값<input v-model.trim="form.rules.minimum" inputmode="decimal" placeholder="하한 없음"/></label>
                <label>유효 범위 최대값<input v-model.trim="form.rules.maximum" inputmode="decimal" placeholder="상한 없음"/></label>
              </div>
              <div class="pair">
                <label>단위<input v-model.trim="form.rules.unit" maxlength="60" placeholder="예) 원, 개, %"/></label>
                <label>통화<input v-model.trim="form.rules.currency" list="currencyList" maxlength="30" placeholder="예) KRW"/></label>
                <datalist id="currencyList"><option v-for="v in ['KRW','USD','EUR','JPY','CNY']" :key="v">{{v}}</option></datalist>
              </div>
            </template>
            <label v-else-if="form.subtype==='CODE'">코드구분
              <select v-model="form.rules.category">
                <option value="COMMON">공통코드</option><option value="INDIVIDUAL">개별코드</option>
                <option value="ANY">공통코드 및 개별코드</option>
              </select>
            </label>
            <template v-else>
              <div class="lineHead"><strong>유효형식</strong><b>{{form.rules.formats.length}}건</b>
                <button type="button" @click="form.rules.formats.push({kind:'PATTERN',value:''})"><Plus/>유효형식 추가</button>
              </div>
              <div class="tools" v-for="(format,i) in form.rules.formats" :key="i">
                <select v-model="format.kind" :aria-label="'형식 종류 '+(i+1)">
                  <option value="PATTERN">패턴</option><option value="REGEX">정규식</option>
                </select>
                <input required v-model="format.value" maxlength="500" :aria-label="'유효형식 '+(i+1)" :placeholder="format.kind==='REGEX'?'예) ^[0-9]{8}$':'예) YYYY-MM-DD'"/>
                <button type="button" :aria-label="'유효형식 삭제 '+(i+1)" @click="form.rules.formats.splice(i,1)"><Trash2/></button>
              </div>
            </template>
          </div>
          <label>설명<textarea v-model="form.description" maxlength="1000" rows="4" placeholder="그룹의 적용 기준 또는 용도를 입력하세요."/></label>
          <template v-if="form.id">
            <strong>연결된 표준사전 <b>{{linked.length}}건</b></strong>
            <div class="tags"><span v-for="d in linked" :key="d.code">{{d.name}} · {{d.code}}</span>
              <small v-if="!linked.length">연결된 표준사전이 없습니다.</small>
            </div>
          </template>
        </template>
        <template v-else>
          <div class="pair">
            <label>표준사전코드<input aria-label="표준사전코드" v-model="form.code" maxlength="8" :readonly="!!form.id" placeholder="영문 대문자로 시작, 최대 8자" required/></label>
            <label>표준사전명<input v-model="form.name" maxlength="60" placeholder="표준사전명 입력" required/></label>
          </div>
          <label>도메인그룹분류
            <select v-model="form.classId" aria-label="도메인그룹분류" required>
              <option disabled value="">기존 연결 유지 중 · 분류 선택</option>
              <option v-for="c in session.domainClasses" :key="c.id" :value="c.id">{{c.name}}</option>
            </select>
          </label>
          <div class="groupActions">
            <strong>적용 도메인그룹 <b>{{selected.length}}개</b></strong>
            <button type="button" @click="openGroup"><Plus/>도메인그룹 신규 등록</button>
          </div>
          <small v-if="form.classId">선택한 분류에 속한 모든 그룹이 적용됩니다. 이후 추가되는 그룹도 자동으로 반영됩니다.</small>
          <small v-else>기존 연결이 여러 분류에 걸쳐 있습니다. 분류를 선택하면 적용 대상이 바뀝니다.</small>
          <div class="tags" aria-label="적용 도메인그룹">
            <span v-for="g in selected" :key="g.id" :class="g.type"
              :title="className(g.classId)+' · '+domainTypes[g.type]+' · '+domainSubtypes[g.subtype]">{{g.name}}</span>
            <small v-if="!selected.length">등록된 도메인그룹이 없습니다.</small>
          </div>
        </template>
      </fieldset>
    </form>
  </div>
</template>

<style scoped>
summary{display:flex;gap:5px;align-items:center;cursor:pointer;background:#f4f7fb;border-radius:6px;padding:5px;margin-top:6px}
summary strong{overflow-wrap:anywhere}
summary svg{width:16px;height:16px;color:#456fc1;flex:none}
summary button{height:26px;padding:0 5px;border:none;background:transparent}
summary button:first-of-type{margin-left:auto}
.classEditor,.rules{padding:12px;border:1px solid #d7e1f0;background:#f8faff;border-radius:7px;margin-bottom:14px}
.classEditor .tools{margin:8px 0 0}
.tools>input{min-width:0;flex:1}
.tools>select{max-width:27%}
.rules .pair{grid-template-columns:repeat(2,minmax(0,1fr));margin-bottom:10px}
.rules .pair:last-child,.rules .lineHead:last-child{margin:0}
.rules>label{display:grid;gap:6px}
.ruleHelp{font-size:12px;color:#395b8b;margin-bottom:12px}
.emptyGroup{width:100%;border:0;color:#2557b2}
.dictionarySettings{display:grid;grid-template-columns:minmax(280px, 35%) minmax(0,1fr);gap:22px;padding-top:10px;color:#283b55;font-size:13px;min-height:100%}
.records{display:flex;flex-direction:column;min-width:0;border-right:1px solid #e3e9f2;padding-right:20px}
.lineHead,.tools,.groupActions,.tags{display:flex;align-items:center;gap:8px}
.lineHead{min-height:36px;margin-bottom:14px}
.lineHead strong{font-size:15px}
.lineHead>svg,b{color:#315fd5}
.lineHead button:first-of-type,.groupActions button:first-of-type,.record small{margin-left:auto}
button{font-size:13px;padding:0 10px;gap:5px}
button svg{width:15px;height:15px}
.tools{margin-bottom:10px}
.tools select{padding:0 4px}
.recordsList{overflow:auto;max-height:max(230px,calc(100vh - 360px))}
.record{display:flex;justify-content:flex-start;width:100%;height:auto;min-height:43px;padding:9px 7px;border:0;border-radius:4px;border-bottom:1px solid #eaf0f6;gap:10px;white-space:normal;text-align:left;font-weight:500;overflow-wrap:anywhere}
.record.active{background:#ebf2ff;color:#154cb8;font-weight:700}
small{font-size:12px;white-space:nowrap;color:#63738c}
.dictCode{font-size:12px;color:#395c93;min-width:70px}
form,fieldset{min-width:0;margin:0;padding:0;border:0}
.pair{display:grid;grid-template-columns:minmax(0,2fr) minmax(0,3fr);gap:16px;margin-bottom:20px}
.pair label,fieldset>label{display:grid;min-width:0;gap:7px;font-weight:600}
.pair input,.pair select,textarea{min-width:0;width:100%;font-weight:400}
textarea{height:115px;resize:vertical;margin-bottom:20px}
.groupActions,.tags{flex-wrap:wrap}
.groupActions{margin:18px 0 8px}
fieldset>label select{width:100%}
.tags{margin:10px 0 16px;padding:12px;background:#f7f9fc;border:1px solid #e1e7ef;border-radius:7px;min-height:55px}
.tag,.tags button,.tags span{font-weight:500;font-size:12px;color:#245cbb;background:#e7efff;border:0;border-radius:5px;padding:4px 8px;white-space:normal;overflow-wrap:anywhere;height:auto;min-width:0}
.tag{white-space:nowrap;flex:none}
.INDIVIDUAL,.tags .INDIVIDUAL{color:#126758;background:#dff6ef}
.notice{margin-bottom:16px;background:#edf5ff;color:#1448a6;border-radius:6px;padding:11px;overflow-wrap:anywhere}
.failed,.danger{color:#af2137}
.failed{background:#fff1f1}
.backLink{margin-bottom:16px;color:#204e9a}
@media(max-width:1250px){
  .dictionarySettings{gap:14px;grid-template-columns:265px minmax(0,1fr)}
  .records{padding-right:12px}
  .groupActions button{font-size:12px;padding:0 6px}
  .groupActions strong{width:100%}
  .groupActions button:first-of-type{margin-left:0}
  small{white-space:normal}
}
</style>
