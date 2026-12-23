<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { X, RefreshCw } from "lucide-vue-next";
import { kinds, type Row, type Usage } from "./catalog";
import { useSession } from "./session";

type Related = Row & {depth:number};
type Analysis = {items:Related[], usages:Usage[]};
const props=defineProps<{selection: Map<string,Row>}>();
const emit=defineEmits<{toggle:[rows:Row[]]}>();
const session=useSession();
const data=ref<Record<string,Analysis>>({});
const ids=computed(()=>[...props.selection.keys()]);
const retry=ref(0),error=ref(""),loading=ref(true);
const remaining=computed(()=>{
  const result=new Map<string,Related>();
  for(const id of ids.value)for(const r of data.value[id]?.items||[])
    if(!props.selection.has(r.reqId!))result.set(r.reqId!,r);
  return [...result.values()];
});
const ready=computed(()=>!loading.value&&!error.value);
defineExpose({ready,remaining});
watch([ids,retry],([keys],_,cleanup)=>{
  error.value="";
  loading.value=false;
  if(!keys.length||keys.length>500){data.value={};return;}
  loading.value=true;
  let active=true;
  const timer=setTimeout(async()=>{
    try{
      const result=await session.call("standard/deletion-impacts",keys);
      if(active)data.value=result;
    }catch(e){
      if(active)error.value=(e as Error).message;
    }finally{if(active)loading.value=false;}
  },160);
  cleanup(()=>{active=false;clearTimeout(timer);});
},{immediate:true,flush:"sync"});
</script>

<template>
  <div v-if="error" class="impactNote problem" role="alert">{{error}}<button @click="retry++"><RefreshCw/>다시 분석</button></div>
  <div v-else-if="loading" class="impactNote" role="status">변경영향 분석 중…</div>
  <div v-else-if="remaining.length" class="impactNote">
    <span>함께 검토할 표준 <b>{{remaining.length}}건</b></span>
    <button :disabled="remaining.length+selection.size>500" @click="emit('toggle',remaining)">관련 항목 전체 선택</button>
  </div>
  <div class="deletionRows">
    <table aria-label="항목별 삭제 영향">
      <thead><tr><th>삭제 신청 대상 · 변경영향</th><th>해제</th></tr></thead>
      <tbody>
        <tr v-for="[id,r] in selection" :key="id">
          <td>
            <div class="impactSubject"><small>{{kinds[r.targetTypeCd]}}</small>
              <strong>{{r.wordNm}}</strong> {{r.engAbbrNm}} · {{session.divisions[r.stdDivCd]}}
            </div>
            <template v-if="data[id]&&!error">
              <div v-if="data[id].items.length" class="relations">
                <b>참조 표준 {{data[id].items.length}}건</b>
                <label v-for="item in data[id].items" :key="item.reqId" :class="{included:selection.has(item.reqId!)}">
                  <input type="checkbox" :checked="selection.has(item.reqId!)"
                    :aria-label="r.wordNm+' 관련 '+kinds[item.targetTypeCd]+' '+item.wordNm+' 삭제 선택'"
                    @change="emit('toggle',[item])"/>
                  <span>{{kinds[item.targetTypeCd]}}</span> {{item.wordNm}} ({{item.engAbbrNm}})
                  <small v-if="item.depth>1">간접 참조</small>
                </label>
              </div>
              <details v-if="data[id].usages.length">
                <summary>모델·컬럼 사용처 {{data[id].usages.length}}건 · 조회 전용</summary>
                <div v-for="(u,i) in data[id].usages" :key="i">
                  {{[u.system,[u.model,u.entity,u.attribute].filter(Boolean).join("."),[u.db,u.table_name,u.column_name].filter(Boolean).join(".")].filter(Boolean).join(" · ")}}
                </div>
              </details>
              <span v-if="!data[id].items.length&&!data[id].usages.length" class="none">변경영향 없음</span>
            </template>
          </td>
          <td><button :aria-label="r.wordNm+' 선택 해제'" @click="emit('toggle',[r])"><X/></button></td>
        </tr>
      </tbody>
    </table>
  </div>
</template>

<style scoped>
.impactNote,.impactSubject,.relations label{display:flex;align-items:center;gap:7px;flex-wrap:wrap}
.impactNote{justify-content:space-between;margin-bottom:9px;color:#315589}
.problem,details{color:#96521b}
.deletionRows table{table-layout:fixed}
.deletionRows td{vertical-align:top;padding-block:12px}
.impactSubject{justify-content:flex-start;color:#60738a;font-size:12px}
.impactSubject strong{font-size:14px;color:#233955}
.impactSubject small{color:#2457aa;background:#e9f1ff;border-radius:4px;padding:3px 6px}
.relations{margin-top:8px;padding:9px 12px;background:#f6f8fc;border-radius:6px}
.relations b,.none{font-size:12px;color:#637791}
.none{display:block;margin-top:5px}
.relations label{margin-top:6px;cursor:pointer}
.relations label.included{color:#2159ba}
.relations input{width:16px;height:16px;margin:0;accent-color:#315ec5}
.relations span,.relations small{font-size:12px;color:#526784}
details{margin-top:7px;font-size:12px;line-height:1.8}
summary{cursor:pointer}
</style>
