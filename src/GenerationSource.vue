<script setup lang="ts">
import {ref,watch,computed} from "vue";
import {Database, X, PlugZap} from "lucide-vue-next";
import {useSession} from "./session";
const props=defineProps<{job:{id:string;revision:number;total:number}}>();
const emit=defineEmits<{saved:[]}>();
const api=useSession();
const ports:Record<string,number>={PostgreSQL:5432,Oracle:1521,Tibero:8629,MSSQL:1433,MySQL:3306,MariaDB:3306};
const blank=()=>({system:"",label:"",vendor:"PostgreSQL",host:"",port:5432,database:"",account:"",password:""});
const dialog=ref<HTMLDialogElement>(),form=ref(blank()),busy=ref(false),error=ref("");
const schemas=ref<string[]>([]),version=ref(""),selected=ref<string[]>([]),filter=ref("");
const visible=computed(()=>schemas.value.filter(s=>s.toLowerCase().includes(filter.value.trim().toLowerCase())));
watch(form,()=>{schemas.value=[];selected.value=[];version.value=error.value=filter.value=""},{deep:true,flush:"sync"});
function open(){form.value=blank();dialog.value?.showModal()}
defineExpose({open});
async function act(save:boolean){
 if(busy.value)return;
 if(save&&props.job.total&&!confirm("DB 추가 시 수집 대상이 달라집니다. 기존 수집본을 지우고 다시 수집할까요?"))return;
 error.value="";busy.value=true;
 try{
  const base="generation/"+props.job.id;
  if(save){
   await api.call(base+"/sources?revision="+props.job.revision,{...form.value,schemas:selected.value});
   dialog.value?.close();emit("saved");
  }else{
   schemas.value=selected.value=[];version.value="";
   const result=await api.call(base+"/test",form.value);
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
 <div class="inputs">
  <label>시스템명<input v-model="form.system" maxlength="200" autofocus/></label>
  <label>DB명<input v-model="form.label" maxlength="200" placeholder="작업 내에서 구분할 이름"/></label>
  <label>DB 종류<select v-model="form.vendor" @change="form.port=ports[form.vendor]"><option v-for="(_,name) in ports" :key="name">{{name}}</option></select></label>
  <label>접속 DB명 / 서비스명<input v-model="form.database" placeholder="실제 접속 대상"/></label>
  <label>호스트<input v-model="form.host"/></label>
  <label>포트<input type="number" min="1" max="65535" v-model.number="form.port"/></label>
  <label>계정<input v-model="form.account" autocomplete="off"/></label>
  <label>비밀번호<input type="password" v-model="form.password" autocomplete="new-password"/></label>
 </div>
 <div class="row"><span>{{version?'연결 성공 · '+version:'대상 DB의 호스트와 포트를 입력한 후 연결을 테스트하세요.'}}</span><button @click="act(false)"><PlugZap/>연결테스트</button></div>
 <template v-if="schemas.length">
 <div class="row"><strong>스키마 선택 · {{selected.length}} / {{schemas.length}}</strong><input type="search" placeholder="스키마 검색" aria-label="스키마 검색" v-model="filter"/></div>
 <div class="checks"><label v-for="s in visible" :key="s"><input type="checkbox" v-model="selected" :value="s"/>{{s}}</label></div>
 </template>
 </div>
 <div class="row"><span role="alert">{{busy?"처리 중입니다…":error}}</span><button class="primary" :disabled="busy||!selected.length" @click="act(true)">선택 스키마 등록</button></div>
 </div>
</dialog>
</template>
<style scoped>
dialog{width:700px;padding:0}
.box{display:flex;flex-direction:column;gap:12px;padding:20px;max-height:90vh}
.scroll{overflow:auto;min-height:0;padding-right:5px}
.row{display:flex;align-items:center;justify-content:space-between;gap:12px;min-height:38px}
.scroll .row{margin-top:12px;color:#456188}.row span{overflow-wrap:anywhere}.row [role=alert]{color:#b52f3b}
h2{margin:0}.inputs,.checks{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px}
.inputs label{display:grid;gap:6px}.checks{max-height:155px;overflow:auto;background:#f4f8fc;padding:12px;margin-top:6px;border-radius:6px}
.checks label{display:flex;gap:8px;overflow-wrap:anywhere;align-items:center;cursor:pointer}
.checks input{height:16px}
</style>
