<script setup lang="ts">
import {computed,onMounted,onBeforeUnmount,ref} from "vue";
import {Check,Search,X,Plus} from "lucide-vue-next";
import {useSession} from "./session";
import type {OptionPair} from "./jdbcOptions";

type Property={key:string;defaultValue:string|null;description:string;choices:string[];required:boolean};
const props=defineProps<{driverId:string;driverName:string;used:string[];remaining:number}>();
const emit=defineEmits<{add:[items:OptionPair[]];close:[]}>();
const session=useSession(),dialog=ref<HTMLDialogElement>();
const loading=ref(true),notice=ref(""),rows=ref<Property[]>([]),query=ref("");
const manual=ref(false),name=ref(""),value=ref("");
const selected=ref(new Map<string,string>());
const used=computed(()=>new Set(props.used.map(x=>x.trim().toLowerCase())));
const taken=(key:string)=>used.value.has(key.trim().toLowerCase());
const results=computed(()=>{
  const q=query.value.trim().toLowerCase();
  return rows.value.filter(row=>[row.key,row.description,row.defaultValue,...row.choices].join(" ").toLowerCase().includes(q));
});
const manualError=computed(()=>{
  const key=name.value.trim();
  if(!key)return "";
  if(taken(key))return "이미 추가된 속성입니다.";
  if(!/^[A-Za-z][A-Za-z0-9_.-]{0,63}$/.test(key))return "영문으로 시작하고 영문, 숫자, 점, 밑줄, 하이픈만 사용하세요.";
  if(/password|passwd|pwd|secret|token|credential|user|url|host|port|factory|class|library|plugin|init|script|socket|file|path|deserial|interceptor|logger|provider|load|key/i.test(key)
    && !/^(socketTimeout|allowPublicKeyRetrieval)$/i.test(key))return "인증 정보나 주소, 실행 관련 속성은 추가할 수 없습니다.";
  return "";
});
const canAdd=computed(()=>props.remaining>0&&(manual.value
  ?!!name.value.trim()&&!manualError.value
  :selected.value.size>0&&selected.value.size<=props.remaining));
function toggle(row:Property){
  if(taken(row.key))return;
  if(selected.value.has(row.key))selected.value.delete(row.key);
  else if(selected.value.size<props.remaining)selected.value.set(row.key,row.defaultValue??"");
}
function apply(){
  if(!canAdd.value)return;
  const items=manual.value?[{key:name.value.trim(),value:value.value}]:
    Array.from(selected.value,([key,value])=>({key,value}));
  emit("add",items);
  dialog.value?.close();
}
const controller=new AbortController();
async function load(){
  loading.value=true;
  notice.value="";
  try{
    const data=await session.call("databases/drivers/"+encodeURIComponent(props.driverId)+"/properties",undefined,controller.signal);
    rows.value=data.properties;
    notice.value=data.notice;
  }catch(e){if(!controller.signal.aborted)notice.value=(e as Error).message}
  finally{loading.value=false}
}
onMounted(()=>{dialog.value?.showModal();load()});
onBeforeUnmount(()=>controller.abort());
</script>
<template>
  <dialog ref="dialog" aria-label="연결 속성 추가" @close="emit('close')" @keydown.stop>
    <header><strong>연결 속성 추가</strong><span>{{driverName}}</span>
      <button aria-label="닫기" @click="dialog?.close()"><X/></button>
    </header>
    <div class="body">
      <div class="switch">
        <button :aria-pressed="!manual" @click="manual=false">지원 속성 <b v-if="!loading">{{rows.length}}</b></button>
        <button :aria-pressed="manual" @click="manual=true">직접 입력</button>
      </div>
      <div v-if="manual" class="manual">
        <label>속성명 *<input v-model="name" maxlength="64" placeholder="드라이버에서 지원하는 속성명" @keydown.enter.prevent="apply"></label>
        <label>속성값<input v-model="value" maxlength="500" placeholder="추가 후에도 수정할 수 있습니다." @keydown.enter.prevent="apply"></label>
        <p role="alert" v-if="manualError">{{manualError}}</p>
        <p>계정과 비밀번호는 연결정보의 ID와 PWD에 입력하세요.</p>
      </div>
      <template v-else>
        <div class="searchBar">
          <label><Search/><input v-model="query" type="search" autofocus placeholder="속성명, 기본값, 설명 검색" aria-label="속성 검색"></label>
          <span>검색 결과 <b>{{results.length}}</b>개</span>
        </div>
        <p v-if="notice&&rows.length" role="status" class="reference">{{notice}}</p>
        <div class="results" :aria-busy="loading">
          <p v-if="loading" role="status">드라이버의 속성을 조회하고 있습니다.</p>
          <div class="empty" v-else-if="notice&&!rows.length">
            <p role="status">{{notice}}</p>
            <button @click="load">다시 조회</button>
            <button @click="manual=true"><Plus/>직접 입력하기</button>
          </div>
          <p v-else-if="!results.length">검색 결과가 없습니다.</p>
          <table v-else>
            <thead><tr><th>선택</th><th>속성명</th><th>기본값</th><th>설명</th></tr></thead>
            <tbody v-for="row in results" :key="row.key" :class="{chosen:selected.has(row.key),taken:taken(row.key)}">
              <tr class="property" @click="toggle(row)">
                <td><input type="checkbox" :checked="selected.has(row.key)" :aria-label="row.key" @click.stop @change="toggle(row)"
                  :disabled="taken(row.key)||(!selected.has(row.key)&&selected.size>=remaining)"></td>
                <td><strong>{{row.key}}</strong><small v-if="taken(row.key)">추가됨</small><small v-else-if="row.required">필수</small></td>
                <td>{{row.defaultValue==null?'미제공':row.defaultValue===''?'빈 문자열':row.defaultValue}}</td>
                <td><div class="description" :title="row.description">{{row.description||'드라이버 설명 미제공'}}</div></td>
              </tr>
              <tr v-if="selected.has(row.key)" class="setting">
                <td></td><td>설정값</td><td colspan="2">
                  <select v-if="row.choices.length" :aria-label="row.key+' 설정값'" :value="selected.get(row.key)"
                    @change="selected.set(row.key,($event.target as HTMLSelectElement).value)">
                    <option v-if="!row.choices.includes(row.defaultValue??'')" :value="row.defaultValue??''">{{row.defaultValue||'값 선택'}}</option>
                    <option v-for="choice in row.choices" :key="choice" :value="choice">{{choice}}</option>
                  </select>
                  <input v-else :aria-label="row.key+' 설정값'" maxlength="500" :value="selected.get(row.key)"
                    placeholder="추가 후에도 입력할 수 있습니다." @input="selected.set(row.key,($event.target as HTMLInputElement).value)">
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>
    </div>
    <footer>
      <span v-if="!remaining" role="alert">연결 속성은 최대 40개까지 추가할 수 있습니다.</span>
      <span v-else-if="!manual"><b>{{selected.size}}개 선택</b> · {{remaining}}개까지 추가 가능</span>
      <span v-else>직접 입력한 속성 1개를 추가합니다.</span>
      <button @click="dialog?.close()">취소</button>
      <button class="primary" :disabled="!canAdd" @click="apply"><Check/>{{manual?'직접 추가':'선택 추가'}}</button>
    </footer>
  </dialog>
</template>
<style scoped src="./jarDialog.css"></style>
<style scoped>
dialog{width:min(860px,94vw);max-height:94vh}
dialog[open]{display:flex;flex-direction:column}
header,footer{flex:none}
header span{font-size:13px;font-weight:600;color:#285eb1;border-radius:5px;background:#edf4ff;padding:5px 10px;overflow-wrap:anywhere}
header button{margin-left:auto}
.body{min-height:0;overflow:auto}
.switch{display:flex;gap:4px;margin-bottom:14px;border-bottom:1px solid #dae4f1}
.switch button{border:0;background:none;border-radius:0;border-bottom:2px solid transparent;color:#566982}
.switch button[aria-pressed=true]{color:#1d57b6;font-weight:700;border-bottom-color:#336ee4}
.switch b{font-size:12px}
.searchBar span,footer span,.manual p{font-size:12px;color:#566982}
.results{height:min(395px,47vh);max-height:none}
.reference{margin:0 0 10px;color:#43597a;font-size:12px;line-height:1.55}
table{width:100%;border-collapse:separate;border-spacing:0;table-layout:fixed;font-size:13px}
th,td{padding:10px 8px;white-space:normal;overflow-wrap:anywhere;text-align:left;line-height:1.5;border-bottom:1px solid #e4ebf5}
th:first-child,td:first-child{width:52px;text-align:center}
th:nth-child(2){width:26%}th:nth-child(3){width:17%}
th{position:sticky;top:0;z-index:1;background:#f0f5fc;color:#43597a}
.property{cursor:pointer}
.property:hover,.chosen{background:#eff5ff}
.taken{background:#f8fafc;color:#70829d}
.taken .property{cursor:default}
.results small{display:inline-block;margin-left:5px;background:#e2ebfa;padding:2px 5px;border-radius:4px;color:#2455a1}
.description{white-space:pre-line;font-size:12px;color:#546884}
tbody:not(.chosen) .description{display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}
.setting td{padding-block:6px}
.setting input,.setting select{width:100%;height:32px}
.manual{display:grid;gap:14px;padding-block:10px}
.manual label{display:grid;grid-template-columns:80px minmax(0,1fr);font-weight:600}
.manual input{width:100%}
.manual [role=alert],footer [role=alert]{color:#ac3029}
.empty{text-align:center;padding:20px}
.empty button{display:inline-flex;margin:0 4px}
</style>
