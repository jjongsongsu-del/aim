<script setup lang="ts">
import {computed, onMounted, ref} from "vue";
import {FileArchive, Plus, RefreshCw, Search, X} from "lucide-vue-next";
import {useSession} from "./session";

const props=defineProps<{linked:string[];driverName:string}>();
const emit=defineEmits<{add:[names:string[]];close:[]}>();
const session=useSession();
const dialog=ref<HTMLDialogElement>();
const files=ref<string[]>([]), selected=ref<string[]>([]);
const query=ref(""), error=ref(""), loading=ref(false);
const linked=computed(()=>new Set(props.linked));
const results=computed(()=>files.value.filter(f=>f.toLowerCase().includes(query.value.trim().toLowerCase())));

async function refresh(){
  loading.value=true;
  error.value="";
  try{
    files.value=await session.call("databases/drivers/files");
    selected.value=selected.value.filter(f=>files.value.includes(f)&&!linked.value.has(f));
  }catch(e){error.value=(e as Error).message}
  finally{loading.value=false}
}
function add(){
  if(loading.value||error.value||!selected.value.length)return;
  emit("add",selected.value);
  dialog.value?.close();
}
onMounted(()=>{
  dialog.value?.showModal();
  refresh();
});
</script>

<template>
  <dialog ref="dialog" aria-label="서버 파일 추가" @close="emit('close')" @keydown.stop>
    <header>
      <strong>서버 파일 추가</strong>
      <button aria-label="닫기" @click="dialog?.close()"><X/></button>
    </header>
    <div class="body">
      <p><b>{{driverName||"새 드라이버"}}</b>에 연결할 JAR 파일을 선택하세요.</p>
      <div class="searchBar">
        <label><Search/><input v-model="query" type="search" autofocus aria-label="서버 파일 검색" placeholder="파일명 검색"></label>
        <button title="서버 파일 새로고침" :disabled="loading" @click="refresh"><RefreshCw/></button>
      </div>
      <div class="results">
        <p v-if="loading" role="status">파일을 불러오고 있습니다.</p>
        <p v-else-if="error" role="alert">{{error}}</p>
        <p v-else-if="!results.length">{{files.length?"검색 결과가 없습니다.":"서버에 등록된 JAR 파일이 없습니다."}}</p>
        <template v-else>
          <label v-for="file in results" :key="file" :class="{linked:linked.has(file)}">
            <input v-if="linked.has(file)" type="checkbox" checked disabled :aria-label="file">
            <input v-else v-model="selected" type="checkbox" :value="file" :aria-label="file">
            <FileArchive/><span>{{file}}</span><small v-if="linked.has(file)">연결됨</small>
          </label>
        </template>
      </div>
    </div>
    <footer>
      <span>선택 <b>{{selected.length}}</b>개</span>
      <button @click="dialog?.close()">취소</button>
      <button class="primary" :disabled="loading||!!error||!selected.length" @click="add"><Plus/>선택 추가</button>
    </footer>
  </dialog>
</template>

<style scoped src="./jarDialog.css"></style>
