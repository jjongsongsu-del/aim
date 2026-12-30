<script setup lang="ts">
import {ref,watch,computed} from "vue";
import {Database, X, PlugZap} from "lucide-vue-next";
import {useSession} from "./session";
const props=defineProps<{job:{id:string;revision:number;total:number}}>();
const emit=defineEmits<{saved:[]}>();
const api=useSession();
const ports:Record<string,number>={PostgreSQL:5432,Oracle:1521,Tibero:8629,MSSQL:1433,MySQL:3306,MariaDB:3306};
const blank=()=>({system:"",label:"",vendor:"PostgreSQL",host:"",port:5432,database:"",account:"",password:""});
type Profile={id:string;label:string;vendor:string;driver:string;version:string};
type Binding={connection:string;system:string;label:string};
const linked=ref(true),connection=ref(""),profiles=ref<Profile[]>([]),bindings=ref<Binding[]>([]),systems=ref<{code:string;name:string}[]>([]);
const profile=computed(()=>profiles.value.find(p=>p.id===connection.value));
const matches=computed(()=>bindings.value.filter(b=>b.connection===connection.value));
const dialog=ref<HTMLDialogElement>(),form=ref(blank()),busy=ref(false),error=ref("");
const schemas=ref<string[]>([]),version=ref(""),selected=ref<string[]>([]),filter=ref("");
const visible=computed(()=>schemas.value.filter(s=>s.toLowerCase().includes(filter.value.trim().toLowerCase())));
function clearSchemas(){schemas.value=[];selected.value=[];version.value=error.value=filter.value=""}
watch(form,()=>{if(!linked.value)clearSchemas()},{deep:true,flush:"sync"});
function mode(saved:boolean){
 linked.value=saved;connection.value="";form.value=blank();clearSchemas();
}
async function open(){
 mode(true);profiles.value=[];bindings.value=[];systems.value=[];
 dialog.value?.showModal();busy.value=true;
 try{
  const data=await api.call("generation/"+props.job.id+"/connections");
  profiles.value=data.profiles;systems.value=data.systems;bindings.value=data.bindings;
 }catch(e){error.value=(e as Error).message}finally{busy.value=false}
}
function useBinding(index:number){
 const db=matches.value[index];
 form.value.system=db?.system??"";
 form.value.label=db?.label??profile.value?.label??"";
}
function pick(){
 clearSchemas();
 useBinding(matches.value.length===1?0:-1);
 if(connection.value)act(false);
}
defineExpose({open});
async function act(save:boolean){
 if(busy.value)return;
 if(save&&props.job.total&&!confirm("DB 추가 시 수집 대상이 달라집니다. 기존 수집본을 지우고 다시 수집할까요?"))return;
 error.value="";busy.value=true;
 try{
  const base="generation/"+props.job.id;
  const input=linked.value?{connection:connection.value,system:form.value.system,label:form.value.label}:form.value;
  if(save){
   await api.call(base+"/sources?revision="+props.job.revision,{...input,schemas:selected.value});
   dialog.value?.close();emit("saved");
  }else{
   schemas.value=selected.value=[];version.value="";
   const result=await api.call(base+"/test",input);
   schemas.value=result.schemas;version.value=result.version;
   if(!schemas.value.length)error.value="접근 가능한 스키마가 없습니다.";
  }
 }catch(e){error.value=(e as Error).message}finally{busy.value=false}
}
</script>
<template>
<dialog ref="dialog" aria-label="DB 등록" @close="form=blank()" @cancel="busy&&$event.preventDefault()">
 <div class="box">
 <div class="row"><h2><Database/>DB 등록</h2><button aria-label="DB 등록 닫기" :disabled="busy" @click="dialog?.close()"><X/></button></div>
 <div class="scroll" :inert="busy">
 <div class="choice">
   <button :aria-pressed="linked" @click="!linked&&mode(true)">등록 연결정보</button>
   <button :aria-pressed="!linked" @click="linked&&mode(false)">직접 입력</button>
 </div>
 <template v-if="linked">
   <label class="profile">DB 연결정보
     <select v-model="connection" aria-label="DB 연결정보" @change="pick">
       <option value="">관리자에 등록된 연결정보 선택</option>
       <option v-for="p in profiles" :key="p.id" :value="p.id">{{p.label}} · {{p.vendor===p.driver?p.driver:p.vendor+' / '+p.driver}} {{p.version}}</option>
     </select>
   </label>
   <p v-if="!busy&&!profiles.length&&!error">등록된 JDBC 연결정보가 없습니다. 관리자 → DB연결정보 관리에서 등록하거나 직접 입력하세요.</p>
   <label v-if="matches.length>1" class="profile">등록 DB에서 이름 가져오기
     <select :key="connection" @change="useBinding(Number(($event.target as HTMLSelectElement).value))">
       <option value="-1">직접 지정</option>
       <option v-for="(db,i) in matches" :value="i">{{db.system}} / {{db.label}}</option>
     </select>
   </label>
 </template>
 <div class="inputs">
  <label>시스템명<input v-model.trim="form.system" maxlength="200" list="generationSystems" placeholder="선택 또는 입력"/></label>
  <datalist id="generationSystems"><option v-for="s in systems" :value="s.name">{{s.code}}</option></datalist>
  <label>DB명<input v-model="form.label" maxlength="200" placeholder="작업 내에서 구분할 이름"/></label>
  <template v-if="!linked">
  <label>DB 종류<select v-model="form.vendor" @change="form.port=ports[form.vendor]"><option v-for="(_,name) in ports" :key="name">{{name}}</option></select></label>
  <label>접속 DB명 / 서비스명<input v-model="form.database" placeholder="실제 접속 대상"/></label>
  <label>호스트<input v-model="form.host"/></label>
  <label>포트<input type="number" min="1" max="65535" v-model.number="form.port"/></label>
  <label>계정<input v-model="form.account" autocomplete="off"/></label>
  <label>비밀번호<input type="password" v-model="form.password" autocomplete="new-password"/></label>
  </template>
 </div>
 <div class="row"><span>{{version?'연결 성공 · '+version:linked?'연결정보를 선택하면 스키마를 조회합니다.':'대상 DB의 호스트와 포트를 입력한 후 연결을 테스트하세요.'}}</span><button :disabled="linked&&!profile" @click="act(false)"><PlugZap/>{{linked?'스키마 조회':'연결테스트'}}</button></div>
 <template v-if="schemas.length">
 <div class="row"><strong>스키마 선택 · {{selected.length}} / {{schemas.length}}</strong><input type="search" placeholder="스키마 검색" aria-label="스키마 검색" v-model="filter"/>
 <button @click="selected=[...new Set([...selected,...visible])]">검색 결과 선택</button><button @click="selected=[]">전체 해제</button></div>
 <div class="checks"><label v-for="s in visible" :key="s"><input type="checkbox" v-model="selected" :value="s"/>{{s}}</label></div>
 </template>
 </div>
 <div class="row"><span role="alert">{{busy?"처리 중입니다…":error}}</span><button class="primary" :disabled="busy||!selected.length||!form.system.trim()||!form.label.trim()" @click="act(true)">선택 스키마 등록</button></div>
 </div>
</dialog>
</template>
<style scoped>
dialog{width:700px;padding:0}
.choice{display:flex;gap:6px;margin-bottom:14px}
.choice [aria-pressed=true]{color:#1750bd;background:#eaf2ff;border-color:#89acf5}
.profile{display:grid;gap:6px;margin-bottom:14px}
.profile select{width:100%;min-width:0}
.row input[type=search]{flex:1;min-width:0}
.box{display:flex;flex-direction:column;gap:12px;padding:20px;max-height:90vh}
.scroll{overflow:auto;min-height:0;padding-right:5px}
.row{display:flex;align-items:center;justify-content:space-between;gap:12px;min-height:38px}
.scroll .row{margin-top:12px;color:#456188}.row span{overflow-wrap:anywhere}.row [role=alert]{color:#b52f3b}
h2{margin:0}.inputs,.checks{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px}
.inputs label{display:grid;gap:6px}.checks{max-height:155px;overflow:auto;background:#f4f8fc;padding:12px;margin-top:6px;border-radius:6px}
.checks label{display:flex;gap:8px;overflow-wrap:anywhere;align-items:center;cursor:pointer}
.checks input{height:16px}
</style>
