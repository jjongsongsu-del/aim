<script setup lang="ts">
import {computed,nextTick,onMounted,ref,shallowReactive,watch} from "vue";
import {LayoutDashboard,Database,WandSparkles,Boxes,GitBranch,ShieldCheck,Settings,Table2,BookOpen,FilePenLine,ListChecks,UserRound,X,ChevronLeft,ChevronRight,Columns3,Layers,History} from "lucide-vue-next";
import NavDropdown from "./NavDropdown.vue";
import AimLogin from "./AimLogin.vue";
import WorkspaceTools from "./WorkspaceTools.vue";
import App from "./App.vue";
import {useSaveShortcut} from "./saveShortcut";
import {useSession} from "./session";
import {dbTitles,standardTitles,title,type Page,type Destination,type PageControl} from "./workTabs";

const session=useSession();
useSaveShortcut();
const initialized=ref(false),busy=ref(false),error=ref("");
const tools=ref<InstanceType<typeof WorkspaceTools>>();
const writer=computed(()=>session.canRequest);
const MAX_TABS=8; // Includes the pinned dashboard.
const tabs=ref<{key:Page;initial?:Destination}[]>([{key:"home"}]);
const current=ref<Page>("home");
const standardArea=computed(()=>current.value in standardTitles);
const databaseArea=computed(()=>current.value in dbTitles);
const adminOpen=computed(()=>current.value.startsWith("admin:"));
const controls=shallowReactive(new Map<Page,PageControl>());
const accountBusy=computed(()=>busy.value||[...controls.values()].some(page=>page.busy()));
const strip=ref<HTMLDivElement>();
const history:Page[]=[];
const opened=ref("");
const standardIcons={words:BookOpen,requests:FilePenLine,batch:Table2,check:ListChecks,generation:WandSparkles,pending:ListChecks};
const databaseIcons={db:Database,TABLE:Table2,COLUMN:Columns3,OTHER:Layers,sync:History};
const standardMenu=computed(()=>[{
  items:(Object.keys(standardIcons) as (keyof typeof standardIcons)[]).filter(allowed)
    .map(key=>({key,label:standardTitles[key],icon:standardIcons[key]}))
}]);
const databaseMenu=[{
  items:(Object.keys(dbTitles) as (keyof typeof dbTitles)[])
    .map(key=>({key,label:dbTitles[key],icon:databaseIcons[key]}))
}];
function selectDatabase(key:Page){
  go(key,controls.get(current.value)?.databaseContext?.());
}
function allowed(key:Page){
  if(key.startsWith("admin:"))return session.canAdmin;
  if(key==="pending")return session.canReview;
  if(["requests","editor","batch","generation"].includes(key))return writer.value;
  return true;
}
function clearTabs(){
  opened.value="";
  current.value="home";
  tabs.value=[{key:"home"}];
  controls.clear();
  history.length=0;
}
function canLeaveAll(){
  return Array.from(controls.values()).every(page=>page.leave());
}
function logout(){
  if(!canLeaveAll())return;
  session.canAdmin=false;
  session.token=session.role="";
  error.value="";
  clearTabs();
}
async function login(role:string,pass?:string){
  if(busy.value)return;
  if(session.token&&!canLeaveAll()){
    await nextTick();
    const select=document.querySelector<HTMLSelectElement>('[aria-label="개발 계정 전환"]');
    if(select)select.value=session.loginId;
    return;
  }
  busy.value=true;
  error.value="";
  try{
    await session.login(role,pass);
    clearTabs();
  }catch(e){error.value=(e as Error).message;}
  finally{busy.value=false;}
}
watch(()=>session.token,()=>clearTabs(),{flush:"sync"});
watch(()=>[session.canAdmin,session.canRequest,session.canReview],()=>{
  for(const t of [...tabs.value])if(!allowed(t.key))closeTab(t.key,true);
});
function reveal(focus=false){
  nextTick(()=>{
    const el=strip.value?.querySelector<HTMLElement>('[aria-selected=true]');
    el?.scrollIntoView({block:"nearest",inline:"nearest"});
    if(focus)el?.focus({preventScroll:true});
  });
}
function go(key:Page,destination?:Destination){
  opened.value="";
  if(!allowed(key)||busy.value)return;
  const pane=controls.get(key);
  if(current.value===key&&!destination){
    if(key==="home")pane?.activate();
    return;
  }
  if(destination && pane && (destination.row||destination.system) && !pane.leave())return;
  if(!tabs.value.some(t=>t.key===key)){
    if(tabs.value.length>=MAX_TABS){
      // The strip stays in opening order even when the user revisits older tabs.
      const oldest=tabs.value.find(t=>t.key!=="home")!;
      if(!removeTab(oldest.key))return;
    }
    tabs.value.push({key,initial:destination});
  }
  history.splice(0,history.length,...history.filter(id=>id!==key),key);
  current.value=key;
  reveal();
  if(pane)nextTick(()=>{if(current.value===key)pane.activate(destination);});
}
function removeTab(key:Page,force=false){
  if(key==="home")return false;
  const pane=controls.get(key);
  if(!force && pane?.busy()){
    error.value=title(key)+" 작업이 끝난 뒤 다시 시도해 주세요.";
    return false;
  }
  if(!force && pane?.leave()===false)return false;
  controls.delete(key);
  tabs.value=tabs.value.filter(t=>t.key!==key);
  const index=history.indexOf(key);
  if(index>=0)history.splice(index,1);
  return true;
}
function closeTab(key:Page,force=false){
  if(!removeTab(key,force))return;
  if(current.value===key)go(history.at(-1)??"home");
  else reveal();
}
function openAdmin(){
  if(!adminOpen.value)go(history.slice().reverse().find(id=>id.startsWith("admin:"))??"admin:결재선");
}
function back(){
  go(history.slice().reverse().find(id=>!id.startsWith("admin:"))??"home");
}
function moveTab(step:number){
  const list=tabs.value;
  const i=list.findIndex(t=>t.key===current.value);
  go(list[(i+step+list.length)%list.length].key);
  reveal(true);
}
onMounted(async () => {
  try {
    session.local = (await (await fetch("/api/v1/mode")).json()).data;
    if (session.local && !new URLSearchParams(location.search).has("login")) await login("writer");
  } catch {
    error.value = "서버 연결을 확인하세요.";
  } finally {
    initialized.value = true;
  }
});
</script>
<template>
  <AimLogin v-if="initialized && !session.token" :busy="busy" :error="error" :local="session.local" @login="login" />
  <template v-if="session.token && session.role && initialized">
    <header class="compactNav" :class="{standardArea}">
      <div class="brand">
        <img src="/aim.svg" alt="" width="32" height="32" title="Ai MetaData Management System" />AiM
      </div>
      <nav aria-label="메인 메뉴">
        <button :class="{active: current==='home'}" @click="go('home')">
          <LayoutDashboard />대시보드
        </button>
        <NavDropdown v-model="opened" label="표준사전관리" :active="standardArea" :groups="standardMenu"
          :current="current==='editor'?'requests':current" @select="go" @shortcut="!standardArea && go('words')"><BookOpen/></NavDropdown>
        <NavDropdown v-model="opened" label="데이터베이스관리" :active="databaseArea" :groups="databaseMenu"
          :current="current" @select="selectDatabase" @shortcut="!databaseArea && go('db')"><Database/></NavDropdown>
        <button disabled title="준비 중"><Boxes/>모델관리</button>
        <button disabled title="준비 중"><GitBranch/>흐름관리</button>
        <button disabled title="준비 중"><ShieldCheck/>품질관리</button>
        <button v-if="session.canAdmin" :disabled="busy" :class="{active:adminOpen}"
          @pointerenter="opened=''" @click="openAdmin"><Settings/>관리자</button>
      </nav>
      <span class="dev">{{ session.local ? "개발 환경" : session.dept }}</span>
      <WorkspaceTools ref="tools" :key="session.token" :busy="accountBusy" @switch="login" @logout="logout" @read="controls.get('home')?.activate()" />
      <button
        v-if="session.local && session.role!=='admin'"
        :disabled="accountBusy"
        class="role"
        @click="login(writer ? 'reviewer' : 'writer')"
      >
        <UserRound />{{ writer ? "신청자" : "결재자"
        }}<span>{{ writer ? "결재자" : "신청자" }}로 전환</span>
      </button>
    </header>
    <div v-if="tabs.length>1" class="workTabs">
      <button aria-label="이전 작업 탭" @click="moveTab(-1)"><ChevronLeft/></button>
      <div ref="strip" role="tablist" aria-label="열린 작업" @keydown.left.prevent="moveTab(-1)" @keydown.right.prevent="moveTab(1)">
        <div v-for="t in tabs" :key="t.key" class="workTab" :class="{selected:current===t.key}">
          <button role="tab" :aria-selected="current===t.key" :tabindex="current===t.key?0:-1"
            @click="go(t.key)" @keydown.delete.prevent="closeTab(t.key)">
            <LayoutDashboard v-if="t.key==='home'"/>{{title(t.key)}}
          </button>
          <button v-if="t.key!=='home'" class="closeTab" :aria-label="title(t.key)+' 탭 닫기'" @click="closeTab(t.key)"><X/></button>
        </div>
      </div>
      <button aria-label="다음 작업 탭" @click="moveTab(1)"><ChevronRight/></button>
    </div>
    <KeepAlive v-for="t in tabs" :key="session.token+'-'+t.key">
      <App v-if="current===t.key" :page="t.key" :initial="t.initial"
        @register="controls.set(t.key,$event)" @navigate="go" @back="back" @inbox="tools?.showInbox()" />
    </KeepAlive>
    <div v-if="error" class="toast error" role="alert">{{error}}<button @click="error=''"><X/></button></div>
  </template>
</template>
<style scoped>
.workTabs,.workTabs [role=tablist],.workTab{display:flex;align-items:center;min-width:0}
.workTabs{flex:none;gap:5px;background:#e7edf6;border-bottom:1px solid #cbd7e8;padding:4px 18px 0}
.workTabs [role=tablist]{flex:1;overflow-x:auto;gap:4px;scrollbar-width:none}
.workTabs [role=tablist]::-webkit-scrollbar{display:none}
.workTab{flex:none;gap:1px;border:1px solid transparent;border-bottom:0;border-radius:6px 6px 0 0;padding-right:4px}
.workTab.selected{background:white;border-color:#d5deed;box-shadow:inset 0 2px #3668cf}
.workTabs button{height:29px;border:0;background:none;color:#4d607d;padding:0 9px;font-size:13px}
.workTabs .selected button{color:#2356b7}
.workTabs button:hover{background:#dbe6f8}
.workTabs .closeTab,.workTabs>button{width:23px;height:23px;padding:0;flex:none}
.workTabs .closeTab svg{width:14px;height:14px}
.workTabs .closeTab:hover{background:#fee6e6;color:#af2633}
</style>
