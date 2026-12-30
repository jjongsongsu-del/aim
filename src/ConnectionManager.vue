<script setup lang="ts">
import AdminSave from "./AdminSave.vue";
import {computed, ref, onMounted, onActivated, watch} from "vue";
import {FileArchive, Server, Upload, X, Plus, Search, Download, ArrowRight, Copy, RefreshCw, CheckCircle2, PlugZap, Save, Trash2} from "lucide-vue-next";
import ServerJarPicker from "./ServerJarPicker.vue";
import JdbcClassPicker, {type JdbcCandidate} from "./JdbcClassPicker.vue";
import JdbcPropertyPicker from "./JdbcPropertyPicker.vue";
import {settingsForClass, sameSettings, type JdbcProfile} from "./jdbcDefaults";
import {joinJdbcOptions,splitJdbcOptions,optionIssue,type OptionPair} from "./jdbcOptions";
import {useSession} from "./session";
import {tabs} from "./adminMenu";
const props=defineProps<{mode:number}>();
const emit=defineEmits<{navigate:[name:string]}>();
const session=useSession();
const steps=["시스템","DB연결드라이버","DB연결정보","데이터베이스"];
const name=steps[props.mode];
type Driver=JdbcProfile&{autoLibraries:boolean;artifacts:string;jars:string;site:string;uses:number;revision:number};
type DriverRow={linked:string[];template:string;driver:Driver;libraries:{url:string;file:string}[];state:string};
type Profile={template:string;jdbcUrl:string;parameters:Record<string,string>;jobs:number;id:string;label:string;driver:string;driver_name:string;vendor:string;host:string;port:number;database:string;family:string;account:string;version:string;charset:string;properties:Record<string,string>;uses:number;revision:number;tested_at:string};
type System={code:string;id:string;name:string;description:string};
const blankDriver=():Driver=>({autoLibraries:false,category:"SQL",id:"",name:"",vendor:"",template:"jdbc:vendor://{host}:{port}/{database}",port:0,className:"",artifacts:"",jars:"",site:"",uses:0,preset:false,revision:0});
const blankProfile=()=>({vendor:"",template:"",jobs:0,id:"",label:"",family:"SQL",jdbcUrl:"",parameters:{} as Record<string,string>,driver:"",version:"",host:"",port:0,database:"",account:"",password:"",charset:"",revision:0,uses:0,tested_at:""});
const drivers=ref<DriverRow[]>([]),profiles=ref<Profile[]>([]),systems=ref<System[]>([]);
const driver=ref(blankDriver()),profile=ref(blankProfile()),system=ref<System>({id:"",code:"",name:"",description:""});
const pairs=ref<OptionPair[]>([]),jars=ref<string[]>([]);
const keyword=ref(""),filter=ref(""),busy=ref(false),error=ref(""),message=ref(""),dirty=ref(false);
const probe=ref<{version:string;schemas:string[]}>(),ready=ref(false);
const api=(path:string,body?:object)=>session.call("databases"+path,body);
const activeId=computed(()=>[system.value.id,driver.value.id,profile.value.id][props.mode]);
const current=computed(()=>drivers.value.find(r=>r.driver.id===(props.mode===2?profile.value.driver:driver.value.id)));
const locked=computed(()=>driver.value.uses>0||driver.value.id==="aim-mongo");
const states=computed(()=>[...new Set(drivers.value.map(d=>d.state))]);
const options=computed(()=>{
  const rows=props.mode===0? systems.value.map(s=>({id:s.id,label:s.name,detail:s.code+" · "+s.description,status:""})):
    props.mode===1?drivers.value.map(({driver:d,state})=>({id:d.id,label:d.name,detail:d.className||"Native",status:state})):
    profiles.value.map(p=>({id:p.id,label:p.label,detail:(p.vendor===p.driver_name?p.vendor:p.vendor+" / "+p.driver_name)+" · "+p.host+":"+p.port+" / "+p.database,status:p.uses+"개 DB"+(p.jobs?" · 작업 "+p.jobs:"")}));
  return rows.filter(r=>(!filter.value||r.status===filter.value)&&
    (r.label+" "+r.detail+" "+r.id).toLowerCase().includes(keyword.value.trim().toLowerCase()));
});
const categories:Record<string,string>={
  SQL:"관계형 · SQL",NOSQL:"NoSQL",CLOUD:"클라우드",ANALYTIC:"분석형 · DW",COLUMN:"컬럼형",
  BIGDATA:"빅데이터 · Hadoop",TIME:"시계열",SEARCH:"검색",GRAPH:"그래프",OBJECT:"객체형",
  SPATIAL:"공간정보",EMBEDDED:"임베디드",FILE:"파일",OTHER:"기타"
};
const category=ref("");
const collapsed=ref(new Set<string>());
const sections=computed(()=>Object.entries(categories).map(([key,label])=>({
  key,label,items:drivers.value.filter(r=>r.driver.category===key)
})).filter(g=>g.items.length));
const grouped=computed(()=>{
  if(props.mode!==1)return [{key:"",label:"",rows:options.value}];
  const matching=new Map(options.value.map(row=>[row.id,row]));
  return sections.value.filter(s=>!category.value||s.key===category.value).map(s=>({
    key:s.key,label:s.label,rows:s.items.filter(i=>matching.has(i.driver.id)).map(i=>matching.get(i.driver.id)!)
  })).filter(g=>g.rows.length);
});
const visibleCount=computed(()=>grouped.value.reduce((n,g)=>n+g.rows.length,0));
const referenced=computed(()=>profile.value.uses+profile.value.jobs>0);
const usage=computed(()=>"DB "+profile.value.uses+"개 · 자동생성 작업 "+profile.value.jobs+"건");
function toggleGroup(key:string){
  if(collapsed.value.has(key))collapsed.value.delete(key);
  else collapsed.value.add(key);
}
function expandGroups(expand:boolean){
  for(const {key} of grouped.value){
    if(expand)collapsed.value.delete(key);
    else collapsed.value.add(key);
  }
}
watch([category,filter,keyword],()=>collapsed.value.clear());
const direct=ref(false);
const optionKeys=ref(new Set<string>());
const optionSource=computed({
  get:()=>direct.value?profile.value.jdbcUrl.trim():profile.value.template,
  set:(value:string)=>{if(direct.value)profile.value.jdbcUrl=value;else profile.value.template=value;}
});
const urlParts=ref<{base:string;items:OptionPair[]}>({base:"",items:[]});
// Editing a row also changes the URL. Do not replace the input under the cursor.
let writingOptions=false;
watch([optionSource,optionKeys],([text,keys])=>{
  if(!writingOptions)urlParts.value=splitJdbcOptions(text,keys);
},{flush:"sync"});
const urlIssue=computed(()=>optionIssue(urlParts.value.items,optionKeys.value));
const urlNames=computed(()=>new Set(urlParts.value.items.map(p=>p.key.toLowerCase())));
const manualPairs=computed(()=>pairs.value.filter(p=>!urlNames.value.has(p.key.trim().toLowerCase())));
const visiblePairs=computed(()=>[...urlParts.value.items,...manualPairs.value]);
function updateOptions(){
  dirty.value=true;
  probe.value=undefined;
  message.value=error.value="";
  if(urlIssue.value)return;
  writingOptions=true;
  try{optionSource.value=joinJdbcOptions(urlParts.value.base,urlParts.value.items)}
  finally{writingOptions=false}
}
function removeOption(pair:OptionPair){
  if(pair.fromUrl){
    if(referenced.value)return;
    urlParts.value.items=urlParts.value.items.filter(p=>p!==pair);
    updateOptions();
  }else{
    pairs.value=pairs.value.filter(p=>p!==pair);
    dirty.value=true;
  }
}
const native=computed(()=>profile.value.driver==="aim-mongo");
const available=computed(()=>sections.value.find(s=>s.key===profile.value.family)?.items||[]);
// Show the registered text in the editor, but resolve optional JDBC tokens in the URL preview.
const template=computed(()=>{
  const raw=profile.value.template;
  if(raw===current.value?.driver.template)return current.value.template;
  let t=raw.replace(/[\[\]]/g,"").replace("{username}:{password}@","")
    .replace(/\{(db|service|sid)\}/g,"{database}");
  if(t.startsWith("jdbc:sqlserver://{host};"))t=t.replace("{host}","{host}:{port}");
  if(t.startsWith("jdbc:firebirdsql:"))t=t.replace("{file}","{database}");
  return t;
});
const customized=computed(()=>{
  const d=current.value?.driver,p=profile.value;
  return d&&(d.vendor!==p.vendor||d.template!==p.template||d.port!==p.port);
});
const network=computed(()=>native.value||template.value.startsWith("jdbc:")&&template.value.includes("{host}")&&template.value.includes("{port}"));
const addressTemplate=computed(()=>splitJdbcOptions(template.value,optionKeys.value).base);
const oracle=computed(()=>addressTemplate.value.startsWith("jdbc:oracle:thin:@")&&addressTemplate.value.endsWith("/{database}"));
type Address=Pick<Profile,"host"|"port"|"database"|"parameters">;
const parsed=ref<Address>(),parseError=ref(""),parsing=ref(false);
// Keep the fallback port separate from the explicit port in the last pasted URL.
watch(()=>direct.value?{
  driver:profile.value.driver,template:profile.value.template,
  port:Number(profile.value.port)||0,jdbcUrl:profile.value.jdbcUrl.trim()
}:null,(request,_,onCleanup)=>{
  parsed.value=undefined;
  parseError.value="";
  parsing.value=false;
  if(!request||!request.jdbcUrl||request.jdbcUrl.includes("{"))return;
  if(/(?:[?;&](?:user(?:name)?|password|pwd|passwd|token|secret)=|:\/\/[^/?;]*@)/i.test(request.jdbcUrl)){
    parseError.value="계정과 비밀번호는 URL에서 빼고 ID와 PWD에 입력하세요.";
    return;
  }
  parsing.value=true;
  const controller=new AbortController();
  const timer=window.setTimeout(async()=>{
    try{
      const result=await session.call("databases/connections/parse",request,controller.signal);
      if(!controller.signal.aborted){
        const {host,port,database,parameters}=result;
        parsed.value={host,port,database,parameters};
      }
    }catch(e){
      if(!controller.signal.aborted)parseError.value=(e as Error).message;
    }finally{
      if(!controller.signal.aborted)parsing.value=false;
    }
  },200);
  onCleanup(()=>{window.clearTimeout(timer);controller.abort()});
},{flush:"sync"});
const databaseLabel=computed(()=>{
  if(oracle.value)return (direct.value?parsed.value:profile.value)?.parameters.oracleMode==="sid"?"SID":"서비스명";
  if(addressTemplate.value.startsWith("jdbc:oracle:thin:@")&&addressTemplate.value.endsWith(":{database}"))return "SID";
  if(template.value.startsWith("jdbc:tibero:"))return "SID";
  if(template.value.startsWith("jdbc:sqlserver:"))return "데이터베이스명";
  if(template.value.includes("schema={database}"))return "스키마명";
  if(template.value.includes("collection={database}"))return "컬렉션명";
  if(native.value)return "인증 DB명";
  return "DB명 / 서비스명";
});
const showProperties=ref(false);
const usedProperties=computed(()=>[
  ...pairs.value.map(p=>p.key),...urlNames.value,...(profile.value.charset?["characterEncoding"]:[])
]);
function addProperties(items:OptionPair[]){
  pairs.value.push(...items);
  dirty.value=true;
}
const preview=computed(()=>{
  const p=profile.value;
  const t=oracle.value&&p.parameters.oracleMode==="sid"?template.value.replace("/{database}",":{database}"):template.value;
  const values:Record<string,string|number>={host:p.host,port:p.port,database:p.database,...p.parameters};
  return t.replace(/\{(\w+)\}/g,(token,key)=>String(values[key]||token));
});
let autoPreview="";
function setDirect(next:boolean){
  if(direct.value===next)return;
  if(!next){
    const address=parsed.value;
    const options=urlParts.value.items;
    direct.value=false;
    if(address){
      Object.assign(profile.value,address);
      const base=splitJdbcOptions(profile.value.template,optionKeys.value).base;
      profile.value.template=joinJdbcOptions(base,options);
      syncParameters();
    }
    autoPreview=preview.value;
  }
  if(next&&(!profile.value.jdbcUrl||autoPreview!==preview.value))profile.value.jdbcUrl=preview.value;
  direct.value=next;dirty.value=true;
}
watch([profile,pairs,direct],()=>{probe.value=undefined;message.value=error.value="";},{deep:true,flush:"sync"});
function leave(){return !busy.value&&(!dirty.value||confirm("작성 중인 내용을 닫으시겠습니까?"))}
defineExpose({leave});
async function run(fn:()=>Promise<void>){
  if(busy.value)return;
  busy.value=true;message.value=error.value="";
  try{await fn()}catch(e){error.value=(e as Error).message}finally{busy.value=false}
}
// Keep the original class defaults available when a preset is reassigned in this editor.
const originalPresets=new Map<string,JdbcProfile>();
async function load(){
  if(props.mode===0){systems.value=(await api("?manage=true")).systems;return}
  const data=await api("/drivers");
  if(props.mode===2)optionKeys.value=new Set<string>(data.urlOptionKeys);
  if(props.mode===1)for(const {driver:d} of data.drivers as DriverRow[]){
    if(d.preset&&!originalPresets.has(d.id))originalPresets.set(d.id,d);
  }
  drivers.value=data.drivers;
  if(props.mode===2)profiles.value=await api("/connections");
}
function choose(id="",force=false){
  if(!force&&!leave())return;
  if(props.mode===0)system.value={...systems.value.find(s=>s.id===id)??{id:"",code:"",name:"",description:""}};
  if(props.mode===1){
    driver.value={...drivers.value.find(d=>d.driver.id===id)?.driver??blankDriver()};
    jars.value=[...current.value?.linked??[]];
  }
  if(props.mode===2){
    const item=profiles.value.find(p=>p.id===id);
    profile.value={...blankProfile(),...item,parameters:{...item?.parameters},password:""};
    direct.value=!!profile.value.jdbcUrl;
    if(oracle.value&&!profile.value.parameters.oracleMode)profile.value.parameters.oracleMode=
      /:\d+:\w+$/.test(profile.value.jdbcUrl)?"sid":"service";
    pairs.value=Object.entries(item?.properties??{}).map(([key,value])=>({key,value}));
  }
  dirty.value=false;error.value=message.value="";
}
function refresh(){return run(async()=>{
  await load();ready.value=true;
  choose(activeId.value||options.value[0]?.id,true);
})}
onMounted(refresh);
onActivated(()=>{if(ready.value&&!busy.value)run(load)});
function applyDriverDefaults(){
  const d=current.value?.driver;
  profile.value.vendor=d?.vendor??"";
  profile.value.template=d?.template??"";
  profile.value.port=d?.port||0;
  profile.value.jdbcUrl="";
  direct.value=false;
  dirty.value=true;
  syncParameters();
}
function syncParameters(){
  const params=profile.value.parameters;
  for(const key of Object.keys(params)){
    if(key==="oracleMode"?!oracle.value:!template.value.includes("{"+key+"}"))delete params[key];
  }
  if(oracle.value)params.oracleMode??="service";
  if(template.value.includes("{scheme}"))params.scheme??="https";
  if(template.value.includes("{sqlDialect}"))params.sqlDialect??="tree";
}
function pickDriver(){
  profile.value.parameters={};
  applyDriverDefaults();
  profile.value.version=profile.value.password="";
  profile.value.host=profile.value.database=profile.value.account=profile.value.charset="";
  pairs.value=[];
}
function copy(){
  if(props.mode===1)driver.value={...driver.value,id:"",preset:false,autoLibraries:false,name:driver.value.name+" 복사",revision:0,uses:0,artifacts:"",site:""};
  else profile.value={...profile.value,id:"",label:profile.value.label+" 복사",revision:0,uses:0,jobs:0,password:"",tested_at:""};
  dirty.value=true;message.value=error.value="";
}
function payload(){
  if(urlIssue.value)throw Error(urlIssue.value);
  if(!profile.value.vendor.trim())throw Error("DB 종류를 입력하세요.");
  if(!direct.value&&(!Number.isInteger(profile.value.port)||profile.value.port<1||profile.value.port>65535))
    throw Error("기본 포트를 1부터 65535 사이의 정수로 입력하세요.");
  if(manualPairs.value.some(p=>!p.key.trim())||new Set(manualPairs.value.map(p=>p.key.trim().toLowerCase())).size!==manualPairs.value.length)
    throw Error("추가연결정보의 속성명을 중복 없이 입력하세요.");
  if(direct.value&&!parsed.value)throw Error(parseError.value||"JDBC 연결 URL을 확인하세요.");
  return {...profile.value,...parsed.value,id:profile.value.id||null,port:parsed.value?.port||Number(profile.value.port)||0,
    jdbcUrl:direct.value?profile.value.jdbcUrl.trim():"",parameters:direct.value?{}:profile.value.parameters,
    properties:Object.fromEntries(manualPairs.value.map(p=>[p.key.trim(),p.value]))}
}
async function test(){
  probe.value=undefined;
  const result=await api("/connections/test",payload());
  profile.value.version ||=result.version;
  probe.value=result;
  message.value="연결 성공 · "+result.schemas.length+"개 스키마 · "+result.version;
}
async function save(){
  let id:string;
  if(props.mode===0)id=await api("/system",{...system.value,id:system.value.id||null});
  else if(props.mode===1){
    const automatic=driver.value.autoLibraries&&!librariesChanged.value&&driver.value.className===current.value?.driver.className;
    id=await api("/drivers/save",{...driver.value,autoLibraries:automatic,jars:automatic?"":jars.value.join(",")});
  }
  else {
    if(!probe.value)throw Error("연결 테스트를 먼저 진행하세요.");
    if(referenced.value&&!confirm(usage.value+"에 함께 적용됩니다. 저장하시겠습니까?"))return;
    id=await api("/connections/save",payload());
  }
  keyword.value=filter.value="";
  await load();choose(id,true);
  message.value=name+" 저장 완료";
}
async function remove(){
  if(!confirm(name+" 항목을 삭제하시겠습니까?"))return;
  await api(props.mode===1?"/drivers/delete":"/connections/delete",{id:activeId.value,revision:props.mode===1?driver.value.revision:profile.value.revision});
  await load();choose("",true);message.value="삭제했습니다.";
}
const picker=ref<HTMLInputElement>();
const showServerFiles=ref(false);
const classOptions=ref<JdbcCandidate[]>();
async function findClasses(afterAdd=""){
  if(!jars.value.length)return;
  message.value="JDBC 클래스를 확인하고 있습니다…";
  try{
    const matches:JdbcCandidate[]=await api("/drivers/classes",{files:jars.value});
    if(afterAdd&&!locked.value){
      if(!matches.length){
        message.value=afterAdd+" · JDBC 클래스를 찾지 못했습니다. 드라이버 본체와 필수 라이브러리를 확인하세요.";
        return;
      }
      if(matches.length===1){
        selectClass(matches[0].className);
        message.value=afterAdd+" · JDBC 클래스 자동 입력 · "+matches[0].className;
        return;
      }
    }
    message.value=afterAdd;
    classOptions.value=matches;
  }catch(e){
    message.value="";
    throw Error((afterAdd?afterAdd+" · ":"")+"JDBC 클래스 조회 실패 · "+(e as Error).message);
  }
}
const catalogProfiles=computed(()=>drivers.value.flatMap(({driver:d})=>{
  const original=originalPresets.get(d.id);
  if(!original||original.className===d.className&&sameSettings(original,d))return [d];
  return [original,{...d,id:d.id+"-edited",preset:false}];
}));
const classProfiles=computed(()=>settingsForClass(catalogProfiles.value,driver.value.className));
const matchingProfile=computed(()=>classProfiles.value.find(p=>sameSettings(p,driver.value)));
function applyProfile(profile:JdbcProfile){
  if(locked.value)return;
  const {name,vendor,category,port,template}=profile;
  Object.assign(driver.value,{name,vendor,category,port,template});
  dirty.value=true;
  message.value=error.value="";
}
function chooseProfile(event:Event){
  const id=(event.target as HTMLSelectElement).value;
  const profile=classProfiles.value.find(p=>p.id===id);
  if(profile)applyProfile(profile);
}
function selectClass(name:string){
  if(locked.value||driver.value.className===name)return;
  driver.value.className=name;
  dirty.value=true;
  message.value=error.value="";
  const recommended=classProfiles.value[0];
  if(recommended)applyProfile(recommended);
}
const needsFiles=computed(()=>["파일 필요","다운로드 필요"].includes(current.value?.state||""));
const librariesChanged=computed(()=>jars.value.join(",")!==(current.value?.linked||[]).join(","));
const catalogFiles=computed(()=>current.value?.libraries.map(lib=>lib.file)??[]);
async function addFiles(names:string[],notice="파일 추가 완료"){
  if(locked.value)return;
  const next=[...new Set([...jars.value,...names])];
  if(next.length===jars.value.length){
    message.value=notice+" · 이미 연결된 파일입니다.";
    return;
  }
  jars.value=next;
  dirty.value=true;
  await findClasses(notice);
}
function unlink(file:string){
  if(locked.value)return;
  jars.value=jars.value.filter(f=>f!==file);
  dirty.value=true;
  error.value=message.value="";
}
async function download(){
  if(!current.value||!confirm("다음 파일을 Maven Central에서 AiM 서버로 다운로드합니다.\n\n"+catalogFiles.value.join("\n")))return;
  const names=catalogFiles.value;
  await api("/drivers/download",{id:current.value.driver.id});
  await load();
  if(!locked.value)await addFiles(names,"다운로드 완료");
  else {
    jars.value=[...current.value.linked];
    message.value="다운로드 완료";
  }
}
async function upload(event:Event){
  const input=event.target as HTMLInputElement;
  const batch=Array.from(input.files||[]);
  input.value="";
  if(!batch.length)return;
  await run(async()=>{
    const uploaded:string[]=[];
    const failed:string[]=[];
    for(const file of batch){
      try{
        if(file.size>150*1024*1024)throw Error("파일당 최대 150MB까지 업로드할 수 있습니다.");
        const result=await api("/drivers/upload?name="+encodeURIComponent(file.name),file.slice(0,file.size,"application/octet-stream"));
        uploaded.push(result.file);
      }catch(e){failed.push(file.name+" · "+(e as Error).message)}
    }
    if(uploaded.length){
      await load();
      await addFiles(uploaded);
    }
    if(failed.length)error.value=failed.join(" / ");
  });
}
async function saveFile(file:string){
  const blob=await api("/drivers/files/"+encodeURIComponent(file));
  const link=document.createElement("a");
  link.href=URL.createObjectURL(blob);link.download=file;
  link.click();setTimeout(()=>URL.revokeObjectURL(link.href),30000);
}
</script>
<template>
<div class="connections">
  <div class="steps">
    <template v-for="(s,i) in steps" :key="s">
      <ArrowRight v-if="i"/>
      <button :class="{here:i===mode}" @click="emit('navigate',tabs[[18,19,20,10][i]])"><b>{{i+1}}</b>{{s}}</button>
    </template>
  </div>
  <div v-if="error||message||busy" class="message" :class="{bad:error}" role="status">{{error||message||"처리 중입니다…"}}</div>
  <div class="work">
    <section>
      <div class="tools"><strong>{{name}} 목록</strong><b>{{visibleCount}}건</b>
        <button class="end" title="목록 새로고침" :disabled="busy" @click="leave()&&refresh()"><RefreshCw/></button>
        <button class="primary" @click="choose()"><Plus/>신규</button>
      </div>
      <div class="tools"><Search/><input v-model="keyword" :placeholder="mode===1?'드라이버명, 클래스 검색':name+' 검색'" aria-label="목록 검색">
        <select v-if="mode===1" v-model="filter" aria-label="설치 상태"><option value="">전체 상태</option><option v-for="s in states">{{s}}</option></select>
      </div>
      <div v-if="mode===1" class="tools groupTools">
        <select v-model="category" aria-label="드라이버 유형 필터">
          <option value="">전체 DB 유형</option>
          <option v-for="s in sections" :key="s.key" :value="s.key">{{s.label}} ({{s.items.length}})</option>
        </select>
        <button :disabled="!grouped.some(g=>collapsed.has(g.key))" @click="expandGroups(true)">펼치기</button>
        <button :disabled="!grouped.some(g=>!collapsed.has(g.key))" @click="expandGroups(false)">접기</button>
      </div>
      <div class="scroll">
        <template v-for="group in grouped" :key="group.key">
          <button v-if="mode===1" class="driverGroup" :aria-expanded="!collapsed.has(group.key)" @click="toggleGroup(group.key)">
            <span aria-hidden="true">{{collapsed.has(group.key)?'▸':'▾'}}</span>{{group.label}} <b>{{group.rows.length}}</b>
          </button>
          <template v-if="!collapsed.has(group.key)">
            <button v-for="row in group.rows" :key="row.id" class="record" :class="{selected:row.id===activeId}" :title="row.id" @click="choose(row.id)">
              <span><strong>{{row.label}}</strong><small>{{row.detail}}</small></span>
              <em v-if="row.status" :class="{installed:['내장','설치됨'].includes(row.status)}">{{row.status}}</em>
            </button>
          </template>
        </template>
        <p v-if="!visibleCount">표시할 항목이 없습니다.</p>
      </div>
    </section>
    <section>
      <div class="tools"><strong>{{name}} {{activeId?'상세':'등록'}}</strong>
        <span class="end"></span>
        <button v-if="mode&&activeId&&driver.id!=='aim-mongo'" :disabled="busy" @click="copy"><Copy/>복사</button>
        <button v-if="activeId&&(mode===1&&!driver.preset||mode===2)" :disabled="busy||!!(mode===1?driver.uses:referenced)" @click="run(remove)"><Trash2/>삭제</button>
        <AdminSave class="primary" :disabled="busy||!ready||(mode===0&&(!system.code||!system.name))||(mode===1&&locked)||(mode===2&&!probe)" @click="run(save)"><Save /></AdminSave>
      </div>
      <fieldset class="scroll editor" :key="activeId" :disabled="busy" @input="dirty=true" @change="dirty=true">
        <template v-if="mode===0">
          <label>시스템 코드 *<input v-model.trim="system.code" required maxlength="50" placeholder="예) CRM"></label>
          <label>시스템명 *<input v-model.trim="system.name" required maxlength="100"></label>
          <label class="wide">설명<textarea v-model="system.description" rows="5"/></label>
          <p>시스템을 등록한 뒤 드라이버와 연결정보를 준비하세요. 데이터베이스 등록 시 이 시스템을 선택할 수 있습니다.</p>
        </template>
        <template v-else-if="mode===1">
          <p v-if="locked">기본 네이티브 연결이거나 연결정보 {{driver.uses}}건에서 사용 중인 드라이버입니다.</p>
          <label>드라이버명 *<input v-model.trim="driver.name" maxlength="100" :readonly="locked"></label>
          <label>DB 종류 *<input v-model.trim="driver.vendor" maxlength="100" :readonly="locked"></label>
          <div class="wide library" :class="{priority:needsFiles}">
            <h3>라이브러리 <b>{{jars.length}}개</b>
              <em v-if="librariesChanged">저장 전</em>
              <em v-else-if="current">{{current.state}}</em>
            </h3>
            <template v-if="driver.id!=='aim-mongo'">
              <div class="tools fileActions">
                <button v-if="catalogFiles.length" :title="catalogFiles.join(', ')" @click="run(download)"><Download/>다운로드</button>
                <a v-else-if="driver.site" class="vendorLink" :href="driver.site" target="_blank" rel="noopener noreferrer" title="제조사 다운로드 안내 열기"><Download/>다운로드 ↗</a>
                <button v-else disabled title="자동 다운로드 경로가 없습니다. 파일을 직접 추가하세요."><Download/>다운로드</button>
                <button :disabled="locked" @click="picker?.click()"><Upload/>파일 추가</button>
                <button :disabled="locked" @click="showServerFiles=true"><Server/>서버 파일 추가</button>
                <input hidden type="file" accept=".jar" ref="picker" multiple @input.stop @change.stop="upload">
              </div>
              <div class="linkedList" role="list" aria-label="연결 라이브러리">
                <div v-for="file in jars" :key="file" class="jarRow" role="listitem">
                  <FileArchive/><span>{{file}}</span>
                  <button :title="file+' 다운로드'" :aria-label="file+' 다운로드'" @click="run(()=>saveFile(file))"><Download/></button>
                  <button :disabled="locked" :aria-label="file+' 제거'" title="드라이버에서만 연결 해제" @click="unlink(file)"><X/>제거</button>
                </div>
                <p v-if="!jars.length">{{current?.state==='내장'?'내장 드라이버를 사용합니다.':'연결된 JAR 파일이 없습니다.'}}</p>
              </div>
              <small v-if="librariesChanged">저장하면 변경 내용이 적용됩니다. 제거한 파일은 서버에 남습니다.</small>
              <small v-else-if="!jars.length&&needsFiles">{{catalogFiles.length?'다운로드를 누르면 기본 라이브러리를 서버에 설치합니다.':'제조사에서 받은 드라이버와 필수 라이브러리를 추가하세요.'}}</small>
              <div class="classField">
                <label>JDBC 클래스명 *<input :value="driver.className" :readonly="locked||driver.preset"
                  @input="selectClass(($event.target as HTMLInputElement).value.trim())"
                  placeholder="클래스 찾기 또는 직접 입력"></label>
                <button :disabled="!jars.length" :title="jars.length?'연결된 JAR에서 JDBC 드라이버 검색':'라이브러리를 먼저 추가하세요.'"
                  @click="run(()=>findClasses())"><Search/>클래스 찾기</button>
              </div>
              <details v-if="!locked"><summary>파일 추가 안내 · JAR당 최대 150MB</summary>
                <small>JDBC 클래스가 하나면 자동으로 입력되고, 여러 개면 선택 창이 열립니다. 드라이버는 서버에서 실행되므로 출처를 확인한 JAR을 추가하세요. 직접 연결한 JAR이 내장 드라이버보다 우선합니다.</small>
              </details>
            </template>
            <small v-else>MongoDB 네이티브 연결은 JAR 파일을 사용하지 않습니다.</small>
          </div>
          <div v-if="driver.className&&!locked" class="wide profileDefaults">
            <template v-if="classProfiles.length">
              <label v-if="classProfiles.length>1">클래스별 연결 설정
                <select aria-label="클래스별 연결 설정" :value="matchingProfile?.id||''" @change="chooseProfile">
                  <option disabled value="">직접 설정</option>
                  <option v-for="p in classProfiles" :key="p.id" :value="p.id" :title="p.template">
                    {{p.name}}{{p.vendor===p.name?'':' ('+p.vendor+')'}}{{p.id.endsWith('-edited')?' (수정)':''}} · {{categories[p.category]}} · {{p.port||'포트 없음'}}
                  </option>
                </select>
              </label>
              <small v-else>{{classProfiles[0].name}} · {{matchingProfile?'기본 설정':'직접 설정'}}</small>
              <button v-if="matchingProfile!==classProfiles[0]" @click="applyProfile(classProfiles[0])">기본값 적용</button>
            </template>
            <small v-else>등록된 설정이 없습니다. 드라이버명, DB 종류, DB 유형, 기본 포트, URL 템플릿을 직접 입력하세요.</small>
          </div>
          <div class="wide driverBasics">
            <label>드라이버 DB 유형<select v-model="driver.category" :disabled="locked"><option v-for="(label,key) in categories" :value="key">{{label}}</option></select></label>
            <label>기본 포트<input v-model.number="driver.port" type="number" min="0" max="65535" :readonly="locked"></label>
            <label>식별자<input readonly :value="driver.id||'자동 생성'"></label>
          </div>
          <label class="wide">URL 템플릿<input v-model.trim="driver.template" :readonly="locked" placeholder="jdbc:vendor://{host}:{port}/{database}"></label>
          <small class="wide">네트워크 연결 변수는 {host}, {port}, {database}입니다. 파일형 및 별도 플러그인 전용 항목은 네트워크 수집에 사용할 수 없습니다.</small>
        </template>
        <template v-else>
          <p v-if="referenced">{{usage}}에서 사용 중입니다. 접속 대상을 바꾸려면 복사해 새 연결정보를 등록하세요.</p>
          <label class="wide">연결정보명 *<input v-model.trim="profile.label" maxlength="100"></label>
          <label>DB 유형<select v-model="profile.family" aria-label="DB 유형" :disabled="referenced" @change="profile.driver='';pickDriver()">
            <option v-for="s in sections" :key="s.key" :value="s.key">{{s.label}} ({{s.items.length}})</option>
          </select></label>
          <label>버전<input v-model.trim="profile.version" placeholder="연결 테스트 시 자동 조회"></label>
          <label class="wide">DB연결드라이버 *
            <select v-model="profile.driver" @change="pickDriver" :disabled="referenced">
              <option value="">선택</option>
              <option v-for="r in available" :key="r.driver.id" :value="r.driver.id">{{r.driver.name}} · {{r.state}} · {{r.driver.id}}</option>
            </select>
          </label>
          <p v-if="!current">DB 유형을 선택한 후 연결할 드라이버를 선택하세요.</p>
          <template v-else>
            <label :class="{wide:direct}">DB 종류 *<input v-model.trim="profile.vendor" maxlength="100" :readonly="referenced||native" /></label>
            <label v-if="!direct">기본 포트 (PORT) *<input v-model.number="profile.port" type="number" min="1" max="65535" :readonly="referenced" /></label>
            <label class="wide">URL 템플릿
              <input v-model.trim="profile.template" maxlength="1024" spellcheck="false" :readonly="referenced||native||direct"
                @input="syncParameters" placeholder="jdbc:…://{host}:{port}/{database}" />
            </label>
            <div v-if="!referenced" class="wide profileDefaults">
              <small>{{direct?'포트와 템플릿은 자동 생성에서 수정하세요.':native?'MongoDB는 네이티브 연결을 사용합니다.':'수정한 값은 이 연결정보에만 저장됩니다.'}}</small>
              <button type="button" :disabled="!customized&&!direct" @click="applyDriverDefaults">드라이버 기본값 적용</button>
            </div>
          </template>
          <p v-if="current&&!network">네트워크 수집에는 {host}와 {port}가 포함된 URL 템플릿이 필요합니다.</p>
          <template v-if="current&&network">
          <p v-if="!['설치됨','내장'].includes(current.state)">드라이버 파일을 먼저 설치하세요. <button @click="emit('navigate',tabs[19])">DB연결드라이버 관리</button></p>
          <h3>연결 설정
            <span v-if="!native" class="tools modes">
              <button :disabled="referenced||parsing||!!urlIssue" :aria-pressed="!direct" @click="setDirect(false)">자동 생성</button>
              <button :disabled="referenced||!!urlIssue" :aria-pressed="direct" @click="setDirect(true)">URL 직접 입력</button>
            </span>
          </h3>
          <template v-if="!direct">
            <label>DB URL *<input v-model.trim="profile.host" placeholder="호스트명 또는 IP 주소" :readonly="referenced"></label>
            <label v-if="oracle">Oracle 연결 방식<select v-model="profile.parameters.oracleMode" :disabled="referenced">
              <option value="service">서비스명</option><option value="sid">SID</option>
            </select></label>
            <label v-if="template.includes('{database}')">{{databaseLabel}} *<input v-model.trim="profile.database" :readonly="referenced"></label>
            <label v-if="template.includes('{server}')">서버명 *<input v-model.trim="profile.parameters.server" :readonly="referenced"></label>
            <label v-if="template.includes('{scheme}')">프로토콜<select v-model="profile.parameters.scheme" :disabled="referenced"><option>https</option><option>http</option></select></label>
            <label v-if="template.includes('{sqlDialect}')">SQL 방언<select v-model="profile.parameters.sqlDialect" :disabled="referenced"><option>tree</option><option>table</option></select></label>
          </template>
          <label class="wide">{{native?'연결 URL':'JDBC 연결 URL'}}
            <textarea v-if="direct" v-model="profile.jdbcUrl" :readonly="referenced" :placeholder="template"
              :aria-invalid="!!parseError" maxlength="2048" rows="2" spellcheck="false"/>
            <textarea v-else readonly class="preview" :value="preview" rows="2"/>
          </label>
          <div v-if="direct" class="wide parsedAddress" :aria-busy="parsing">
            <label>DB URL<input readonly :value="parsed?.host??''" placeholder="호스트명 또는 IP 주소"></label>
            <label>PORT<input readonly :value="parsed?.port??''" placeholder="포트"></label>
            <label v-if="template.includes('{database}')">{{databaseLabel}}<input readonly :value="parsed?.database??''" placeholder="DB명"></label>
            <small class="wide" role="status" :class="{parseError}">
              {{parseError||(parsing?'URL 확인 중…':parsed?'URL에서 연결 정보를 가져왔습니다. 계정과 비밀번호는 아래에 따로 입력하세요.':'선택한 드라이버의 JDBC 연결 URL을 입력하세요.')}}
            </small>
          </div>
          <label>ID *<input v-model.trim="profile.account" autocomplete="off" :readonly="referenced"></label>
          <label>PWD *<input type="password" v-model="profile.password" autocomplete="new-password" :placeholder="profile.id?'접속 설정이 같으면 공란 유지':''"></label>
          <template v-if="!native">
          <label>언어셋<input v-model.trim="profile.charset" placeholder="기본값 또는 UTF-8"></label>
          <h3>추가연결정보<button @click="showProperties=true"><Plus/>속성 추가</button></h3>
          <small v-if="urlParts.items.length" class="wide optionNote">
            {{referenced?'사용 중인 URL 옵션은 복사 후 수정하세요.':'URL 표시가 있는 속성을 수정하거나 삭제하면 '+(direct?'JDBC 연결 URL':'URL 템플릿')+'에 반영됩니다.'}}
            <span v-if="manualPairs.length!==pairs.length">이름이 겹치는 수동 속성은 URL 값이 우선하며 저장에서 제외됩니다.</span>
          </small>
          <div class="wide tools optionRow" v-for="(pair,i) in visiblePairs" :key="i">
            <em v-if="pair.fromUrl">URL</em>
            <input v-model.trim="pair.key" placeholder="속성명" :aria-label="'속성명 '+(i+1)" :readonly="pair.fromUrl&&referenced"
              @input="pair.fromUrl&&updateOptions()">
            <input v-model="pair.value" placeholder="값" :aria-label="'속성값 '+(i+1)" :readonly="pair.fromUrl&&referenced"
              @input="pair.fromUrl&&updateOptions()">
            <button @click="removeOption(pair)" :disabled="pair.fromUrl&&referenced" :aria-label="'속성 삭제 '+(i+1)" title="속성 삭제"><Trash2/></button>
          </div>
          <small v-if="urlIssue" class="wide parseError" role="alert">{{urlIssue}}</small>
          </template>
          <div class="wide tools">
            <button @click="run(test)" :disabled="!profile.vendor||!!urlIssue||(direct&&!parsed)||!['설치됨','내장'].includes(current.state)"><PlugZap/>연결 테스트</button>
            <span v-if="probe" class="success"><CheckCircle2/>연결 성공 · {{probe.schemas.length}}개 스키마</span>
            <small v-else>{{profile.tested_at?'최근 확인 '+new Date(profile.tested_at).toLocaleString():'테스트에 성공하면 저장할 수 있습니다.'}}</small>
          </div>
          </template>
        </template>
      </fieldset>
    </section>
  </div>
  <ServerJarPicker v-if="showServerFiles" :linked="jars" :driver-name="driver.name" @add="names=>run(()=>addFiles(names))" @close="showServerFiles=false"/>
  <JdbcPropertyPicker v-if="showProperties&&mode===2&&current" :key="current.driver.id"
    :driver-id="current.driver.id" :driver-name="current.driver.name"
    :used="usedProperties" :remaining="Math.max(0,40-pairs.length)"
    @add="addProperties" @close="showProperties=false"/>
  <JdbcClassPicker v-if="classOptions" :files="jars" :candidates="classOptions" :current="driver.className" :locked="locked" @select="selectClass" @close="classOptions=undefined"/>
</div>
</template>
<style scoped>
.connections{height:100%;display:flex;flex-direction:column;gap:12px;color:#243c5e;font-size:13px}
.driverGroup{position:sticky;top:0;z-index:1;display:flex;justify-content:flex-start;gap:8px;border:0;border-radius:4px;width:100%;background:#edf3fd;color:#234c86;font-weight:700}
.driverGroup b{margin-left:auto;color:#3263b0;font-size:12px}
.driverGroup span{font-size:16px}
.driverBasics{display:grid;grid-template-columns:minmax(0,2fr) minmax(88px,1fr) minmax(0,1.5fr);gap:12px}
@media(max-width:1200px){
  .driverBasics{grid-template-columns:minmax(0,1fr) minmax(88px,1fr)}
  .driverBasics label:first-child{grid-column:1/-1}
}
.profileDefaults{display:flex;align-items:center;gap:8px;background:#f4f7fc;padding:8px 10px;border-radius:6px;min-width:0}
.editor .profileDefaults label{display:flex;align-items:center;gap:10px;flex:1;white-space:nowrap;font-size:12px}
.editor .profileDefaults select{flex:1;width:0;font-size:12px}
.profileDefaults button{margin-left:auto;font-size:12px;height:30px;padding:0 8px;flex:none}
.steps,.tools,h3,.success{display:flex;align-items:center;gap:8px}
.steps{gap:10px;flex-wrap:wrap}
.steps button{background:none;border:0;color:#60728f;font-weight:600}
.steps button.here{background:#e7efff;color:#154db2}
.steps b{display:grid;place-items:center;background:#e3eaf4;border-radius:50%;width:20px;height:20px}
.here b{color:white;background:#3569dc}
.steps>svg{color:#96a9c2}
.message,.preview{background:#edfaf5;color:#126349;border-radius:6px;padding:9px 13px;overflow-wrap:anywhere}
.message.bad{background:#fff2ee;color:#ac3029}
.work{display:grid;grid-template-columns:minmax(285px,2fr) minmax(380px,3fr);grid-template-rows:minmax(0,1fr);gap:15px;flex:1;min-height:0}
.work section{display:flex;flex-direction:column;height:100%;overflow:hidden;min-width:0;min-height:0;padding:15px;border:1px solid #d4deef;border-radius:9px;gap:12px;background:white}
.tools strong{font-size:15px}
.tools b{color:#3568cd}
.end{margin-left:auto}
.tools input{min-width:0;flex:1;width:0}
.scroll{overflow:auto;min-height:0;min-width:0;flex:1}
button.record{display:flex;justify-content:space-between;text-align:left;border-radius:0;border:0;border-bottom:1px solid #e2e8f2;gap:6px;width:100%;height:auto;padding:12px 9px}
.record span{display:grid;grid-template-columns:minmax(0,1fr);flex:1;gap:5px;min-width:0}
.record strong,.record small{overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
small,p{font-size:12px;color:#536886;line-height:1.6;font-weight:400}
.record.selected{background:#edf4ff;box-shadow:inset 3px 0 #396ee1;color:#194eab}
em{font-style:normal;background:#eef2f8;color:#4e627d;padding:4px 7px;border-radius:5px;font-size:11px;white-space:nowrap}
.installed,.success{color:#14745a;background:#e2f7ee}
.editor{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));align-content:start;gap:14px;padding:10px 6px 10px 2px;border:0;border-top:1px solid #e2e8f2;margin:0}
.editor label{display:grid;gap:6px;min-width:0;font-weight:600}
.parsedAddress{display:grid;grid-template-columns:minmax(0,1.3fr) 80px minmax(0,1fr);gap:8px 12px}
.parsedAddress input{background:#f4f7fc;color:#244773}
.parseError{color:#a12922}
.optionRow em{color:#1554ac;background:#e8f0ff;font-weight:600}
.optionNote span{display:block;color:#915111}
.editor .optionRow input{width:0}
@media(max-width:1150px){.parsedAddress{grid-template-columns:minmax(0,1fr) 80px}.parsedAddress label:nth-child(3){grid-column:1/-1}}
.editor label input:not([type=checkbox]),.editor select,.editor textarea{min-width:0;width:100%;font-weight:400}
.wide,h3,p{grid-column:1/-1;margin:0;overflow-wrap:anywhere}
h3{font-size:14px;justify-content:space-between}
.preview,.success{background:#f5f8fc;color:#29466f;border-radius:6px;padding:12px;gap:9px}
svg{width:16px;height:16px}
@media(max-width:1200px){
  .tools{gap:5px}
  .work section{padding:9px}
  .tools strong{font-size:13px}
  .tools button{padding:0 6px}
  .tools select{max-width:110px}
  .steps{gap:3px}
}
.library{display:grid;gap:10px;min-width:0}
.library.priority{order:-1}
.library h3{justify-content:flex-start;gap:8px}
.library h3 b{color:#3568cd;font-size:13px}
.library h3 em{margin-left:auto}
.library input[hidden]{display:none}
.fileActions{flex-wrap:wrap}
.classField{display:grid;grid-template-columns:minmax(0,1fr) auto;gap:8px;align-items:end}
.classField input{font-family:Consolas,monospace}
.classField button{color:#245ab7;border-color:#afc6e9;background:#f1f6ff}
.vendorLink{display:inline-flex;align-items:center;gap:6px;box-sizing:border-box;height:34px;padding:0 10px;color:#225ab8;border:1px solid #ccd8e9;border-radius:5px;text-decoration:none}
.linkedList{border:1px solid #dae4f0;border-radius:6px;overflow:hidden}
.linkedList p{text-align:center;background:#f7f9fc;padding:18px 8px}
.jarRow{display:flex;align-items:center;gap:7px;padding:7px 10px}
.jarRow+ .jarRow{border-top:1px solid #e5ebf4}
.jarRow>svg{color:#4273ba;flex:none}
.jarRow span{flex:1;min-width:0;overflow-wrap:anywhere}
.jarRow button{flex:none;height:28px;padding:0 6px;font-size:12px}
.jarRow button:last-child{color:#aa3442}
.library summary{font-size:12px;color:#456188;cursor:pointer}
.editor textarea{font-family:Consolas,monospace;resize:vertical;min-height:60px}
.modes button[aria-pressed=true]{background:#e7efff;border-color:#6999e2;color:#154db2}
.modes button{font-size:12px;padding:0 9px}
.message{max-height:105px;overflow:auto}
.tools.groupTools select{flex:1;min-width:0;max-width:none;width:0}
.groupTools button{flex-shrink:0;padding:0 8px}
</style>
