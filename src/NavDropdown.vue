<script setup lang="ts">
import {nextTick, onUnmounted, ref, watch, type Component} from "vue";
import {ChevronDown, Check} from "lucide-vue-next";
import type {Page} from "./workTabs";

const props=defineProps<{
  label:string;
  active:boolean;
  current:Page;
  groups:{label?:string;items:{key:Page;label:string;icon:Component}[]}[];
}>();
const opened=defineModel<string>({required:true});
const emit=defineEmits<{select:[key:Page]; shortcut:[]}>();
const trigger=ref<HTMLButtonElement>();
const panel=ref<HTMLElement>();
const root=ref<HTMLElement>();
const position=ref({left:"0px",top:"0px"});
let delay:number|undefined;
function cancel(){window.clearTimeout(delay);}
function close(){
  cancel();
  if(opened.value===props.label)opened.value="";
}
function leave(){
  cancel();
  delay=window.setTimeout(close,180);
}
function place(){
  if(!trigger.value||!panel.value)return;
  const rect=trigger.value.getBoundingClientRect();
  const width=panel.value.offsetWidth;
  const left=props.groups.length>1 ? rect.right-width : rect.left;
  position.value={
    left:Math.max(8,Math.min(left,document.documentElement.clientWidth-width-8))+"px",
    top:rect.bottom+"px",
  };
}
function items(){
  return Array.from(panel.value?.querySelectorAll<HTMLButtonElement>("button")??[]);
}
async function show(focus?:number){
  cancel();
  opened.value=props.label;
  await nextTick();
  place();
  if(focus!==undefined)items().at(focus)?.focus({preventScroll:true});
}
function press(e:MouseEvent){
  if(e.detail===0){show(0);return;}
  if((e as PointerEvent).pointerType==="touch"){
    if(opened.value===props.label)close();else show();
    return;
  }
  close();
  emit("shortcut");
}
function move(e:KeyboardEvent,step:number){
  const buttons=items();
  const current=buttons.indexOf(e.target as HTMLButtonElement);
  buttons[(current+step+buttons.length)%buttons.length]?.focus();
}
function select(key:Page){
  if(panel.value?.contains(document.activeElement))trigger.value?.focus({preventScroll:true});
  close();
  emit("select",key);
}
function outside(e:Event){
  if(!root.value?.contains(e.target as Node))close();
}
function escape(e:KeyboardEvent){
  if(e.key!=="Escape")return;
  if(root.value?.contains(document.activeElement))trigger.value?.focus({preventScroll:true});
  close();
}
watch(()=>opened.value===props.label,(isOpen,_,cleanup)=>{
  if(!isOpen)return;
  document.addEventListener("pointerdown",outside,true);
  document.addEventListener("focusin",outside);
  document.addEventListener("keydown",escape);
  window.addEventListener("resize",place);
  window.addEventListener("scroll",place,true);
  cleanup(()=>{
    document.removeEventListener("pointerdown",outside,true);
    document.removeEventListener("focusin",outside);
    document.removeEventListener("keydown",escape);
    window.removeEventListener("resize",place);
    window.removeEventListener("scroll",place,true);
  });
});
onUnmounted(cancel);
</script>

<template>
  <div ref="root" class="navGroup" @pointerleave="$event.pointerType==='mouse' && leave()" @pointerenter="cancel">
    <button ref="trigger" class="trigger" :class="{active}" :aria-expanded="opened===label"
      :aria-controls="opened===label?'submenu-'+label:undefined"
      @pointerenter="$event.pointerType==='mouse' && show()" @click="press"
      @keydown.down.prevent="show(0)" @keydown.up.prevent="show(-1)">
      <slot/>{{label}}<ChevronDown class="caret" aria-hidden="true"/>
    </button>
    <div v-if="opened===label" ref="panel" :id="'submenu-'+label" class="flyout"
      role="group" :aria-label="label+' 하위 메뉴'" :style="position" :class="{wide:groups.length>1}"
      @pointerenter="cancel" @keydown.down.prevent="move($event,1)" @keydown.up.prevent="move($event,-1)"
      @keydown.home.prevent="items()[0]?.focus()" @keydown.end.prevent="items().at(-1)?.focus()">
      <div v-for="group in groups" :key="group.label" class="section">
        <strong v-if="group.label">{{group.label}}</strong>
        <button v-for="item in group.items" :key="item.key" class="menuItem"
          :aria-current="current===item.key ? 'page' : undefined" @click="select(item.key)">
          <component :is="item.icon" aria-hidden="true"/>{{item.label}}
          <Check v-if="current===item.key" class="tick" aria-hidden="true"/>
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.navGroup{height:100%;flex:none}
.trigger[aria-expanded=true]{color:#2356b7;background:#f2f6ff;border-bottom-color:#426dd0}
.trigger .caret{width:13px!important;height:13px!important;margin-left:-3px;transition:transform .15s}
.trigger[aria-expanded=true] .caret{transform:rotate(180deg)}
.flyout{position:fixed;z-index:1100;display:grid;width:211px;max-width:calc(100vw - 16px);max-height:calc(100dvh - 80px);
  overflow:auto;background:#fff;padding:7px;border:1px solid #d8e1ef;border-radius:0 0 10px 10px;
  box-shadow:0 12px 28px #182f5424,0 2px 5px #182f540a}
.wide{width:446px;grid-template-columns:1fr 1fr;gap:12px 14px;padding:12px}
.section{display:flex;flex-direction:column;gap:2px}
.section strong{font-size:12px;color:#617599;padding:4px 10px 6px}
.flyout .menuItem{border:0;border-radius:6px;background:white;justify-content:flex-start;gap:11px;
  height:37px;padding:0 11px;color:#354766;font-size:14px;font-weight:500}
.menuItem svg{width:17px!important;height:17px!important;color:#6d82a2}
.flyout .menuItem[aria-current]{background:#e9f1ff;color:#204fba;font-weight:700}
.flyout .menuItem:is(:hover,:focus-visible){background:#f0f5ff;color:#174da9}
.menuItem:is(:hover,:focus-visible,[aria-current]) svg{color:inherit}
.menuItem .tick{margin-left:auto;width:15px!important}
@media(max-width:480px){.wide{grid-template-columns:1fr}}
</style>
