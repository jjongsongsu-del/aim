<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { ListFilterPlus, ListFilter, Plus, Database, FileSpreadsheet, Download, Upload, ClipboardPaste, ChevronLeft, ChevronRight, Check, X, List, Trash2, RefreshCw, Search, Layers, Table2, Columns3, Server, AlertCircle, BarChart3, FolderOpen, ArrowRight } from "lucide-vue-next";
import {useSession} from "./session";
import Metadata from "./Metadata.vue";
import GenerationSource from "./GenerationSource.vue";
import GenerationFilters, { type CollectionFilters, type FilterSource } from "./GenerationFilters.vue";

type Job={id:string;title:string;author:string;updated_at:string;revision:number;analyzed:boolean;method:"FILE"|"DB";total:number;connections:number;stale?:boolean};
type Detail=Job&{filters?:CollectionFilters;scanned?:number;excluded?:number;sources:FilterSource[];
 report?:{counts:Record<string,number>;differences:Record<string,number>}};
const api=useSession();
const steps=["수집 방법","컬럼정의서","통계 확인"];
const methods={FILE:"직접등록",DB:"DB연결"};
const totals=[["systems","시스템",Server],["databases","DB",Database],["schemas","스키마",Layers],["tables","테이블",Table2],["columns","컬럼",Columns3]] as const;
const distinct={en:"영문명",ko:"한글명",en_ko:"영문명 + 한글명",en_type:"영문명 + 타입",en_ko_type:"영문명 + 한글명 + 타입",full_key:"영문명 + 한글명 + 타입 + 길이(소수점)"};
const diffs:Record<string,string>={EN_KO:"같은 영문명 · 다른 한글명",KO_EN:"같은 한글명 · 다른 영문명",EN_TYPE:"같은 영문명 · 다른 데이터타입",EN_LENGTH:"같은 영문명과 타입 · 다른 길이"};
const highlight:Record<string,number[]>={EN_KO:[6,7],KO_EN:[7,6],EN_TYPE:[6,8],EN_LENGTH:[6,8,9]};
const jobs=ref<Job[]>([]), headers=ref<string[]>([]),canConnect=ref(false);
const job=ref<Detail>(),step=ref(0),method=ref<Job["method"]>("FILE"),title=ref(""),keyword=ref("");
const filtered=computed(()=>jobs.value.filter(j=>j.title.toLowerCase().includes(keyword.value.trim().toLowerCase())));
const busy=ref(false),error=ref(""),notice=ref("");
const pasted=ref(""),append=ref(false),fileInput=ref<HTMLInputElement>(),pasteBox=ref<HTMLDialogElement>();
const sourceBox=ref<InstanceType<typeof GenerationSource>>();
const filterBox=ref<InstanceType<typeof GenerationFilters>>();
const difference=ref(""),page=ref(0),total=ref(0),rows=ref<string[][]>([]);
const report=computed(()=>job.value?.report);
const path=computed(()=>"generation/"+job.value?.id);
const num=(n:number)=>n.toLocaleString("ko-KR");
const date=(s:string)=>new Date(s).toLocaleString("sv-SE",{timeZone:"Asia/Seoul"}).slice(0,16);
const label=(j:Job)=>j.stale?"재수집 필요":j.analyzed?"통계 확인":j.total?"컬럼 등록 완료":j.method==="DB"&&j.connections?"수집 대기":"등록 중";
function leave(){return !busy.value&&(!(step.value===1&&title.value.trim())||confirm("입력 중인 작업명을 버릴까요?"))}
defineExpose({busy,leave});
async function run(fn:()=>Promise<void>){
 if(busy.value)return;
 busy.value=true;error.value=notice.value="";
 try{await fn()}catch(e){error.value=(e as Error).message}finally{busy.value=false}
}
async function list(){
 const data=await api.call("generation");
 jobs.value=data.jobs;headers.value=data.headers;canConnect.value=data.canConnect;
 step.value=0;job.value=undefined;rows.value=[];pasted.value="";title.value="";
}
onMounted(()=>run(list));
function create(){
 method.value="FILE";title.value="";notice.value=error.value="";step.value=1;
}
async function loadRows(index=0,d=""){
 const data=await api.call(path.value+"/rows?revision="+job.value!.revision+"&page="+index+(d?"&difference="+d:""));
 rows.value=data.rows;total.value=data.total;page.value=index;difference.value=d;
}
async function open(id:string,stats=false){
 const data:Detail=await api.call("generation/"+id+"?report="+stats);
 job.value=data;step.value=data.report?3:2;
 difference.value="";rows.value=[];page.value=total.value=0;
 if(!data.report&&data.total)await loadRows();
}
async function next(){
 if(step.value===1){
  const id=await api.call("generation",{title:title.value.trim(),method:method.value});
  append.value=false;
  await open(id);
 }else if(job.value){
  if(!job.value.analyzed)await api.call(path.value+"/analyze?revision="+job.value.revision,{});
  await open(job.value.id,true);
 }
}
async function remove(j:Job){
 if(!confirm("‘"+j.title+"’ 작업과 이 작업의 접속정보 및 컬럼정의서를 삭제할까요?"))return;
 await api.call("generation/"+j.id+"/delete?revision="+j.revision,{});
 await list();notice.value="작업을 삭제했습니다.";
}
async function download(){
 const blob=await api.call("export/table",{headers:headers.value,rows:[]});
 const link=document.createElement("a");
 link.href=URL.createObjectURL(blob);link.download="AiM_컬럼정의서.xlsx";link.click();
 setTimeout(()=>URL.revokeObjectURL(link.href),5000);
}
function paste(){
 pasted.value="";error.value="";pasteBox.value?.showModal();
}
function pasteCells(event:ClipboardEvent){
 if(step.value!==2||job.value?.method!=="FILE")return;
 const text=event.clipboardData?.getData("text/plain");
 if(text){event.preventDefault();paste();pasted.value=text}
}
function chooseFile(event:Event){
 const el=event.target as HTMLInputElement;
 const file=el.files?.[0];el.value="";
 if(file)run(()=>upload(file));
}
async function upload(file?:File){
 const j=job.value!;
 if(j.total&&!append.value&&!confirm("기존 컬럼정의서 "+num(j.total)+"건을 교체할까요?"))return;
 const form=new FormData();
 if(file)form.set("file",file);else form.set("text",pasted.value);
 await api.call(path.value+"/import?revision="+j.revision+"&append="+append.value,form);
 pasteBox.value?.close();pasted.value="";
 await open(j.id);
 notice.value="컬럼정의서 "+num(job.value!.total)+"건을 저장했습니다.";
}
async function filtersSaved(){
 await open(job.value!.id);
 notice.value=job.value!.stale ? "" : "수집 조건을 저장했습니다.";
}
async function mutate(action:string){
 const j=job.value!;
 if(action==="collect"){
  if(j.total&&!confirm("저장한 조건으로 모든 등록 DB의 선택한 스키마를 다시 수집해 기존 컬럼정의서를 교체할까요?"))return;
 }else if(!confirm("이 DB 연결을 삭제할까요?"+(j.total?" 현재 수집본을 지우고 다시 수집해야 합니다.":"")))return;
 await api.call(path.value+"/"+action+"?revision="+j.revision,{});
 await open(j.id);
 notice.value=action==="collect"?"컬럼 "+num(job.value!.total)+"건을 수집했습니다.":"DB 연결을 삭제했습니다.";
}
function emphasize(col:number){
 const cols=highlight[difference.value]||[];
 return cols.includes(col)?cols.at(-1)===col?"different":"key":"";
}
</script>
<template>
<div class="generation">
<div class="heading">
 <h1>표준 자동생성</h1>
 <template v-if="!step">
  <Metadata/>
  <button class="primary" @click="create" :disabled="busy"><Plus/>표준자동생성작업 생성</button>
 </template>
 <template v-else>
  <div class="steps" aria-label="작업 단계">
    <span v-for="(s,i) in steps" :key="s" :class="{current:step===i+1,done:step>i+1}"><b><Check v-if="step>i+1"/><template v-else>{{i+1}}</template></b>{{s}}</span>
  </div>
  <button :disabled="busy" @click="leave()&&run(list)"><List/>작업 목록</button>
 </template>
</div>
<div v-if="busy||error||notice" class="message" :class="{hasError:error}" role="status">{{busy?'처리 중입니다…':error||notice}}</div>
<div v-if="!step" class="panel" :inert="busy">
 <div class="tools"><h2><FolderOpen/>표준자동생성 작업 목록 <em>{{filtered.length}}건</em></h2>
  <label class="search"><Search/><input aria-label="작업명 검색" placeholder="작업명 검색" v-model="keyword"/></label>
  <button aria-label="목록 새로고침" @click="run(list)"><RefreshCw/></button></div>
 <div class="scroll">
 <table aria-label="표준자동생성 작업 목록"><thead><tr><th>작업명</th><th>메타수집 방법</th><th>진행 상태</th><th>등록 DB</th><th>컬럼 수</th><th>최종 작업일시</th><th>작업 관리</th></tr></thead>
 <tbody><tr v-for="j in filtered" :key="j.id"><td><button class="link" @click="run(()=>open(j.id,j.analyzed))">{{j.title}}</button></td>
 <td>{{methods[j.method]}}</td><td><span class="statusTag" :class="{ready:j.analyzed}">{{label(j)}}</span></td>
 <td>{{j.method==='DB'?j.connections:'—'}}</td><td>{{num(j.total)}}</td><td>{{date(j.updated_at)}}</td>
 <td><div class="actions"><button @click="run(()=>open(j.id,j.analyzed))">이어서 작업<ChevronRight/></button><button :aria-label="j.title+' 삭제'" @click="run(()=>remove(j))"><Trash2/></button></div></td></tr></tbody></table>
 <div v-if="!filtered.length&&!busy" class="blank">
 <FolderOpen/><strong>{{keyword?"일치하는 작업이 없습니다.":"등록된 작업이 없습니다."}}</strong>
 <span>{{keyword?"다른 작업명으로 검색하세요.":"표준자동생성작업을 생성하고 컬럼정의서를 등록하세요."}}</span></div>
 </div>
</div>
<template v-else>
 <div v-if="step===1" class="panel scroll" :inert="busy">
 <div class="start">
  <h2>표준자동생성작업 생성</h2>
  <label>작업명<input v-model="title" placeholder="예) 고객계 표준 정비" maxlength="100" @keydown.enter="title.trim()&&run(next)"/></label>
  <h3>메타수집 방법</h3>
  <div class="methods">
  <button v-for="(name,k) in methods" :key="k" :aria-pressed="method===k" @click="method=k">
   <component :is="k==='DB'?Database:FileSpreadsheet"/><strong>{{name}}</strong>
   <span>{{k==='DB'?'여러 DB의 스키마를 선택해 컬럼 정보를 수집합니다.':'컬럼정의서 양식에 맞춰 엑셀 파일을 올리거나 붙여넣습니다.'}}</span><Check v-if="method===k"/>
  </button></div>
  <div v-if="method==='DB'&&!canConnect" class="connectionNotice" role="alert">
    <AlertCircle aria-hidden="true"/>
    <span>DB연결에는 전체 범위의 <strong>스키마수집</strong> 권한이 필요합니다. 관리자에서 역할과 권한을 확인하세요.</span>
  </div>
 </div>
 </div>
 <div v-else-if="job" class="panel" :inert="busy">
  <div class="tools"><h2 :title="job.title">{{job.title}}</h2><span class="statusTag">{{methods[job.method]}}</span>
   <template v-if="step===2&&job.method==='FILE'">
    <select v-if="job.total" class="push" aria-label="등록 방식" v-model="append"><option :value="false">전체 교체</option><option :value="true">기존에 추가</option></select>
    <button :class="{push:!job.total}" @click="run(download)"><Download/>컬럼정의서 양식</button>
    <button @click="paste"><ClipboardPaste/>붙여넣기</button>
    <button class="primary" @click="fileInput?.click()"><Upload/>엑셀 불러오기</button>
    <input hidden type="file" ref="fileInput" accept=".xlsx,.xls" @change="chooseFile"/>
   </template>
   <template v-else-if="step===2">
    <button class="push" :disabled="!canConnect" @click="sourceBox?.open()"><Plus/>DB 등록</button>
    <button class="primary" :disabled="!canConnect||!job.sources.length" @click="run(()=>mutate('collect'))"><Database/>컬럼정의서 수집</button>
   </template>
   <button v-else-if="difference" class="push" @click="difference=''"><ChevronLeft/>통계로 돌아가기</button>
  </div>
  <div v-if="step===2&&job.method==='DB'" class="dbList">
    <div v-if="!job.sources.length" class="hint">DB 등록에서 관리자가 등록한 연결정보를 선택한 뒤 수집할 스키마를 지정하세요.</div>
    <table v-else aria-label="등록 DB"><thead><tr><th>시스템명</th><th>DB명</th><th>종류</th><th>DB 수집 조건</th><th>스키마별 수집 조건</th><th>관리</th></tr></thead>
    <tbody><tr v-for="s in job.sources" :key="s.id"><td>{{s.system_nm}}</td><td :title="s.connection_label||'직접 입력'">{{s.db_nm}}<small v-if="s.connection_label" class="profileName">{{s.connection_label}}</small></td><td :title="s.version">{{s.vendor}}</td><td>
      <button class="scopeButton" :class="{custom:!!s.dbFilters}" :aria-label="s.db_nm+' DB 조건 설정'" :disabled="!canConnect" @click="filterBox?.open('include',s)">
       <ListFilter/>DB 조건 설정 <small>{{s.dbFilters?'개별':'공통'}}</small>
      </button>
     </td>
     <td class="schemaCell"><div class="schemaButtons">
      <button v-for="name in s.schemaList" :key="name" class="scopeButton"
       :class="{custom:Object.hasOwn(s.schemaFilters,name)}"
       :aria-label="s.db_nm+' '+name+' 스키마 조건 설정'" :title="name+' 스키마 조건 설정'"
       :disabled="!canConnect" @click="filterBox?.open('include',s,name)">
       <Layers/><span>{{name}}</span><small>{{Object.hasOwn(s.schemaFilters,name)?'개별':s.dbFilters?'DB':'공통'}}</small>
      </button>
     </div></td>
    <td><button :aria-label="s.db_nm+' 삭제'" :disabled="!canConnect" @click="run(()=>mutate('sources/'+s.id+'/remove'))"><Trash2/></button></td></tr></tbody></table>
  </div>
  <div v-if="step===2&&job.filters" class="collectionBar">
    <strong>전체 DB 공통 조건</strong>
    <button :disabled="!canConnect" @click="filterBox?.open('include')"><ListFilterPlus/>수집대상 선택 <b>{{job.filters.include.length||'전체'}}</b></button>
    <button :disabled="!canConnect" @click="filterBox?.open('exclude')"><ListFilter/>제외대상 선택 <b>{{job.filters.exclude.length||'없음'}}</b></button>
    <span v-if="job.stale" class="pending"><AlertCircle/>이전 수집본입니다. 변경한 조건으로 다시 수집하세요.</span>
    <span v-else-if="job.total&&job.scanned!=null" class="hint">조회 {{num(job.scanned)}}건 · 대상 외 {{num(job.scanned-job.total-(job.excluded||0))}}건 · 제외 {{num(job.excluded||0)}}건 · 수집 {{num(job.total)}}건</span>
    <span v-else class="hint">DB 조건 설정 또는 스키마명을 눌러 개별 조건을 지정하세요.</span>
  </div>
  <template v-if="step===2||difference">
   <div class="tools"><h2>{{difference?diffs[difference]:"컬럼정의서"}} <em>{{num(total)}}건</em></h2>
    <span v-if="step===2&&job.method==='FILE'" class="hint">필수 항목은 시스템명, DB명, 스키마명, 테이블영문명, 컬럼영문명, 데이터타입입니다.</span>
    <template v-if="total>100"><button class="push" aria-label="이전 페이지" :disabled="!page" @click="run(()=>loadRows(page-1,difference))"><ChevronLeft/></button>{{page+1}} / {{Math.ceil(total/100)}}<button aria-label="다음 페이지" :disabled="(page+1)*100>=total" @click="run(()=>loadRows(page+1,difference))"><ChevronRight/></button></template>
   </div>
   <div class="scroll preview" :key="page+'-'+difference" @paste="pasteCells" tabindex="0">
    <table aria-label="컬럼정의서"><thead><tr><th v-for="(head,i) in headers" :key="head" :class="emphasize(i)">{{head}}</th></tr></thead>
    <tbody><tr v-for="(row,index) in rows" :key="index"><td v-for="(v,i) in row" :key="i" :class="emphasize(i)" :title="v">{{v}}</td></tr></tbody></table>
    <div v-if="!rows.length" class="blank"><Table2/><strong>컬럼정의서가 없습니다.</strong><span>{{job.method==='DB'?'DB를 모두 등록한 뒤 컬럼정의서 수집을 누르세요.':'엑셀 파일을 불러오거나 표의 내용을 붙여넣으세요.'}}</span></div>
   </div>
  </template>
  <div v-else-if="report" class="scroll report">
   <h2><BarChart3/>컬럼정의서 현황</h2>
   <div class="totals"><div v-for="[k,name,icon] in totals" :key="k"><component :is="icon"/>{{name}}<strong>{{num(report.counts[k])}}</strong></div></div>
   <div class="panels">
    <div><h3>중복 제외 컬럼 수 <small>DISTINCT</small></h3>
     <div v-for="(label,k) in distinct" :key="k" class="stat">{{label}}<b>{{num(report.counts[k])}}</b></div>
    </div>
    <div><h3>상이 항목 <small>기준별 그룹 수</small></h3>
     <button v-for="(name,k) in diffs" :key="k" class="stat" :disabled="!report.differences[k]" @click="run(()=>loadRows(0,String(k)))">{{name}}<b>{{num(report.differences[k])}}</b><ChevronRight/></button>
     <p><AlertCircle/>건수를 누르면 해당하는 원본 컬럼을 비교할 수 있습니다.</p>
    </div>
   </div>
   <p>한글명 미등록 {{num(report.counts.missing)}}건은 한글명이 포함된 집계에서 제외합니다. 길이 상이는 길이 값이 있는 컬럼끼리 비교합니다.</p>
  </div>
 </div>
 <div class="bottom">
  <button v-if="step===3&&job" :disabled="busy" @click="run(()=>open(job!.id))"><ChevronLeft/>이전</button>
  <span>{{step===1?'다음을 누르면 작업이 생성됩니다.':'등록한 내용은 작업 목록에서 이어서 확인할 수 있습니다.'}}</span>
  <button v-if="step!==3" class="primary push" :disabled="busy||(step===1?(!title.trim()||method==='DB'&&!canConnect):!job?.total||job.stale)" @click="run(next)">다음<ArrowRight/></button>
  <button v-else class="primary push" :disabled="busy" @click="run(list)">목록으로</button>
 </div>
</template>
<dialog ref="pasteBox" aria-label="컬럼정의서 붙여넣기" @cancel="busy&&$event.preventDefault()">
 <div class="tools"><h2>컬럼정의서 붙여넣기</h2><button class="push" :disabled="busy" aria-label="닫기" @click="pasteBox?.close();error=''"><X/></button></div>
 <p>엑셀 머리글을 포함하거나 아래 양식 순서대로 데이터를 붙여넣으세요.</p>
 <p>{{headers.join(" · ")}}</p>
 <textarea v-model="pasted" autofocus aria-label="컬럼정의서 내용" placeholder="엑셀의 셀을 복사해 여기에 붙여넣으세요."/>
 <div class="tools"><span class="pasteError" role="alert">{{error}}</span><button class="primary push" :disabled="busy||!pasted.trim()" @click="run(()=>upload())">등록</button></div>
</dialog>
<GenerationFilters v-if="job?.filters" ref="filterBox" :job="job" :filters="job.filters" @saved="run(filtersSaved)"/>
<GenerationSource v-if="job?.method==='DB'" ref="sourceBox" :job="job" @saved="run(()=>open(job!.id))"/>
</div>
</template>
<style scoped>
.generation,.panel{display:flex;flex-direction:column;flex:1;min-height:0}
.generation{color:#273c59;font-size:13px}
.generation .heading{height:58px;flex:none}
.panel,dialog{background:white;border:1px solid #dae3f0;border-radius:10px;padding:0 18px 14px;box-shadow:0 2px 6px #263b5906}
.scroll{min-height:0;overflow:auto;flex:1}
.tools,.actions,.bottom,.steps,.steps span,.search,.totals>div,.stat,.panels p{display:flex;align-items:center;gap:8px}
.tools{min-height:54px;flex-shrink:0}
.tools h2{font-size:16px;max-width:42%;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;display:block;margin:0}
.tools h2 svg,.report h2 svg{vertical-align:middle;margin-right:6px;color:#426ed0}
.push,.search,.stat b{margin-left:auto}
.search{position:relative}.search input{padding-left:32px}.search svg{position:absolute;left:10px;color:#7288a6}
h2,h3{font-weight:650;margin:0}h3{font-size:15px}em,.link{color:#275ec8;font-style:normal}
em{font-size:13px;margin-left:6px}.link{border:0;background:none;padding:0;white-space:normal;text-align:left;height:auto}.link:hover{text-decoration:underline}
table{border-spacing:0;width:100%;font-size:13px;text-align:left}
th,td{border-bottom:1px solid #e0e8f2;padding:9px 10px;overflow-wrap:anywhere;max-width:420px}
th{background:#f0f4fa;position:sticky;top:0;color:#50627b;white-space:nowrap;font-size:12px;z-index:1}
tr:hover{background:#f6faff}
.actions button,.dbList button{height:29px}
.blank{display:grid;justify-items:center;align-content:center;gap:10px;min-height:135px;height:75%;color:#697d99}
.blank svg{width:34px;height:34px;color:#83a0d3}.blank strong{font-size:16px;color:#334d70}
.statusTag{display:inline-block;background:#edf3fe;color:#285dbf;padding:5px 9px;border-radius:5px;font-size:12px;white-space:nowrap}
.ready,.message{color:#087867;background:#e5f7f2}
.message{padding:8px 12px;border-radius:6px;margin-bottom:8px}
.pasteError,.message.hasError{color:#942133}
.message.hasError{background:#fff2f0}
.connectionNotice{
  display:flex;
  align-items:flex-start;
  gap:9px;
  margin-top:14px;
  padding:11px 14px;
  border:1px solid #f0c4bf;
  border-radius:7px;
  color:#852133;
  background:#fff4f2;
  line-height:1.6;
  word-break:keep-all;
}
.connectionNotice svg{flex:none;margin-top:2px}
.steps{margin-right:auto;gap:24px}
.steps span{color:#7b8ba1;font-weight:600}
.steps b{display:grid;place-items:center;border-radius:50%;width:24px;height:24px;background:#e3e9f2}
.steps .current,.steps .done{color:#285ec0}
.current b{color:white;background:#366ed8}.done b{background:#dceaff}
.start{width:min(680px,90%);margin:auto;padding:28px 0}
.start h2{font-size:21px;margin-bottom:25px}
.start label{display:grid;gap:8px;font-size:14px;font-weight:600;margin-bottom:26px}
.start input{height:40px;font-weight:400}
.methods,.panels,.totals{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:16px;margin-top:12px}
.methods button{display:grid;height:auto;padding:22px;gap:10px;white-space:normal;text-align:left;position:relative;border-radius:10px;color:#203a5a}
.methods button[aria-pressed=true]{background:#f5f9ff;border-color:#3367d9;box-shadow:0 0 0 1px #3367d9}
.methods svg{width:25px;height:25px;color:#386aca}
.methods svg:nth-of-type(2){position:absolute;right:15px;top:15px}
.methods span{word-break:keep-all}
@media (max-height:710px){
  .start{padding:10px 0}
  .start h2,.start label{margin-bottom:12px}
  .methods{margin-top:8px}
  .methods button{padding:12px 16px;gap:6px}
  .connectionNotice{margin-top:10px;padding:8px 12px}
}
.methods strong{font-size:17px}.methods span,.hint,p,.bottom{color:#667a95;font-weight:400;line-height:1.6}
.bottom{padding-top:12px;flex-shrink:0}.bottom .primary{min-width:100px}
.preview table{white-space:nowrap}.preview td{max-width:240px;text-overflow:ellipsis;overflow:hidden}
.different{background:#fff0da;color:#9f4d09;font-weight:600}.key{background:#ecf5ff;color:#235cb4}
.collectionBar,.pending{display:flex;align-items:center;gap:8px}
.collectionBar{flex-shrink:0;margin-top:12px;padding:10px 13px;background:#f5f8fd;border:1px solid #e0e8f3;border-radius:7px;flex-wrap:wrap}
.collectionBar strong{margin-right:6px}
.collectionBar b{color:#2164b9;background:#e9f3ff;padding:2px 6px;border-radius:5px}
.collectionBar button+button b{background:#fff0e6;color:#a74a17}
.collectionBar span{margin-left:auto}.pending{color:#9b4e0f}
.dbList{max-height:27%;overflow:auto;border-bottom:1px solid #dce6f0;flex-shrink:0}
.dbList .hint{padding:12px 0}
.profileName{display:block;color:#456188;overflow:hidden;text-overflow:ellipsis}
.dbList .schemaCell{width:49%;max-width:none}
.schemaButtons{display:flex;flex-wrap:wrap;gap:6px}
.dbList .scopeButton{height:auto;min-height:30px;font-size:12px;gap:6px;padding:4px 8px;max-width:100%;color:#405d84}
.scopeButton span{white-space:normal;overflow-wrap:anywhere;text-align:left}
.scopeButton small{font-size:11px;border-radius:4px;background:#edf1f7;color:#526580;padding:2px 5px}
.dbList .scopeButton.custom{color:#1752ad;background:#eff6ff;border-color:#9dbff1}
.scopeButton.custom small{color:white;background:#3168ca}
.scopeButton svg{flex:none;width:14px;height:14px}
.report{padding:14px 3px;border-top:1px solid #e1e8f1}.report h2{font-size:15px}
.totals{grid-template-columns:repeat(5,1fr);gap:12px;margin-bottom:18px}
.totals>div{background:#f3f7fd;border:1px solid #e2ebf9;border-radius:9px;padding:17px;font-weight:600}
.totals svg{color:#3d70d6;width:20px;height:20px}.totals strong{margin-left:auto;color:#2352a6;font-size:23px}
.panels>div{border:1px solid #dce5f1;border-radius:9px;padding:16px 19px}
.panels h3{margin-bottom:10px}.panels small{font-weight:400;color:#6e819d;margin-left:5px}
.stat{font-size:13px;border:0;border-top:1px solid #e8edf5;color:#344963;width:100%;height:40px;padding:0 6px;font-weight:400;border-radius:0}
.stat b{font-size:16px;color:#225fc7;font-variant-numeric:tabular-nums}
button.stat b{color:#b6541e}button.stat:disabled{opacity:1;color:#6d7f98}button.stat:disabled b{color:inherit}
dialog{width:820px}textarea{height:200px;padding:12px;width:100%;white-space:pre}
</style>
