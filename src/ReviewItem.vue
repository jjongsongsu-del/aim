<script setup lang="ts">
import {computed, ref} from "vue";
import {PencilLine, X} from "lucide-vue-next";
import type {Line} from "./sheetSelection";
import {kinds,type Entry} from "./catalog";
import {labels,formatField} from "./sheetFields";
import {useSession} from "./session";
import AttributesForm from "./AttributesForm.vue";
import TermSplit from "./TermSplit.vue";
import TermDomain from "./TermDomain.vue";

const props=defineProps<{line:Line; review:boolean}>();
const emit=defineEmits<{approved:[]}>();
const api=useSession();
const extra={
 WORD:["classYn","synonym"],TERM:["domainId","parts","infoType","personal","encrypt","mask","visible","usages"],
 DOMAIN:["groupNm","infoType","dataType","length","scale","unit","minimum","maximum","storage","display","restrictClass","classifiers","parts","autoTerm"],
 CODE:["groupNm","infoType","dataType","length","scale","category","codeType","parts","values","sources","systemNm","dbNm","tableNm","columnNm","codeId","codeSources","unit","minimum","maximum","autoTerm"],
 FORBIDDEN:["parentId"],SYNONYM:["parentId"]
};
const values=computed(()=>{
 const r=props.line;
 const data:Record<string,unknown>={...r,...r.detail};
 const fields=["wordNm","engAbbrNm","engNm",...extra[r.targetTypeCd],"wordDesc"];
 return fields.filter(k=>data[k]!=null&&data[k]!==""&&(!Array.isArray(data[k])||data[k].length))
 .map(k=>({label:k==="wordNm"?kinds[r.targetTypeCd]+"명":labels[k]||k,value:formatField(k,data[k],r.referenceNames),
 changed:r.changes?.some(change=>change.field===k)}));
});
const amended=computed(()=>{
 const a=props.line.correction;
 if(!a)return [];
 return [...new Set([...Object.keys(a.before),...Object.keys(a.after)])]
 .filter(k=>JSON.stringify(a.before[k])!==JSON.stringify(a.after[k]))
 .map(k=>({label:labels[k]||k,old:formatField(k,a.before[k],props.line.referenceNames),next:formatField(k,a.after[k],props.line.referenceNames)}));
});
const dialog=ref<HTMLDialogElement>(),edit=ref<Line>(),items=ref<Entry[]>([]),attributes=ref<InstanceType<typeof AttributesForm>>();
const busy=ref(false),ready=ref(false),reason=ref(""),error=ref("");
async function open(){
 edit.value=JSON.parse(JSON.stringify(props.line));
 reason.value=error.value="";
 busy.value=true;ready.value=false;
 dialog.value?.showModal();
 try{
   items.value=(await api.call("standard/search?stdDivCd="+encodeURIComponent(props.line.stdDivCd))).content;
   ready.value=true;
 }catch(e){error.value=(e as Error).message}finally{busy.value=false}
}
async function submit(){
 const row=edit.value;
 if(!row||busy.value||!reason.value.trim()||!confirm("이 항목의 정정 내용과 사유를 기록하고 최종 승인할까요?"))return;
 error.value="";busy.value=true;
 try{
  const {wordNm,engNm,engAbbrNm,classYn,wordDesc,detail}=row;
  await api.call("sheets/correct/"+row.reqId,{step:row.myOrderSeq,reason:reason.value.trim(),
    item:{origin:row.reqId,wordNm,engNm,engAbbrNm,classYn,wordDesc,detail}});
  dialog.value?.close();emit("approved");
 }catch(e){error.value=(e as Error).message}finally{busy.value=false}
}
</script>
<template>
 <button v-if="review&&line.canCorrect" class="primary correct" @click="open"><PencilLine/>직권정정</button>
 <div v-if="review" class="facts">
  <div><span>표준구분</span>{{api.divisions[line.stdDivCd]}}</div>
  <div><span>신청유형</span>{{({NEW:'신규',UPDATE:'변경',DELETE:'폐기'} as Record<string,string>)[line.applyType]}}</div>
  <div v-for="f in values" :key="f.label" :class="{wide:f.value.length>28||f.label==='설명',changed:f.changed}"><span>{{f.label}}</span>{{f.value}}</div>
 </div>
 <div v-if="line.correction" class="amended">
  <strong>직권정정 승인 · {{line.correction.actor}}</strong> · {{new Date(line.correction.at).toLocaleString("ko-KR")}}
  <p>사유 · {{line.correction.reason}}</p>
  <div v-for="a in amended" :key="a.label"><b>{{a.label}}</b> {{a.old}} → {{a.next}}</div>
 </div>
 <dialog ref="dialog" aria-label="직권정정" @cancel="busy&&$event.preventDefault()">
  <div v-if="edit" class="editor">
   <div class="bar"><h2>직권정정 · {{line.wordNm}}</h2><button :disabled="busy" aria-label="직권정정 닫기" @click="dialog?.close()"><X/></button></div>
   <div class="contents" :inert="busy">
    <div class="fields2">
     <label>{{kinds[edit.targetTypeCd]}}명<input v-model="edit.wordNm" maxlength="100" :readonly="edit.applyType!=='NEW'"/></label>
     <label>영문약어명<input v-model="edit.engAbbrNm" maxlength="30" :readonly="['TERM','CODE'].includes(edit.targetTypeCd)||edit.targetTypeCd==='DOMAIN'&&edit.applyType!=='NEW'"/></label>
     <label v-if="edit.targetTypeCd!=='CODE'">영문명<input v-model="edit.engNm" maxlength="160" :readonly="edit.targetTypeCd==='TERM'"/></label>
     <label v-if="edit.targetTypeCd==='WORD'">분류어 여부<select v-model="edit.classYn"><option value="N">아니요</option><option value="Y">예</option></select></label>
    </div>
    <template v-if="ready&&edit.targetTypeCd==='TERM'">
     <TermDomain :items="items" :domain-id="edit.detail.domainId" editable @pick="attributes?.pickDomain()"/>
     <TermSplit :form="edit" :items="items" retry/>
    </template>
    <label>설명<textarea v-model="edit.wordDesc" maxlength="2000"/></label>
    <AttributesForm v-if="ready" ref="attributes" :form="edit" :items="items" editable :errors="{}" @error="error=$event"/>
   </div>
   <label>직권정정 사유<input v-model="reason" maxlength="500" :disabled="busy" placeholder="신청자에게 전달할 정정 사유를 입력하세요."/></label>
   <div class="bar"><span role="alert">{{error}}</span><button class="primary" :disabled="!ready||busy||!reason.trim()" @click="submit">정정 후 승인</button></div>
  </div>
 </dialog>
</template>
<style scoped>
.facts,.fields2{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px}
.facts{background:#fff;border:1px solid #dfe6f2;border-radius:7px;padding:15px;gap:16px;margin:12px 0}
.facts div,.amended{white-space:pre-wrap;overflow-wrap:anywhere;line-height:1.6}
.facts span{display:block;font-size:12px;color:#596e8b;margin-bottom:2px}
.changed{color:#195ac2;font-weight:bold}.wide{grid-column:1/-1}
.amended{margin:10px 0;padding:12px;border:1px solid #c7dedb;background:#f1fcfa;border-radius:6px;color:#12645a}
.correct{margin:12px 0 10px auto}
dialog{width:min(900px,95vw);padding:0}
.editor{padding:18px;display:flex;flex-direction:column;gap:12px;max-height:90vh}
.bar{justify-content:space-between}.bar span{color:#b62236}
.contents{overflow:auto;padding:5px 8px 10px 0}
label{display:grid;gap:6px;font-size:13px}
textarea{height:72px;padding:8px}.contents>label{margin:12px 0}
</style>
