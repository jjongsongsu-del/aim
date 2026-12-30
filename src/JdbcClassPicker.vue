<script setup lang="ts">
import {computed, onMounted, ref, watch} from "vue";
import {Check, FileArchive, Search, X} from "lucide-vue-next";
export type JdbcCandidate={className:string;file:string;provider:boolean};
const props=defineProps<{files:string[];candidates:JdbcCandidate[];current:string;locked:boolean}>();
const emit=defineEmits<{select:[className:string];close:[]}>();
const dialog=ref<HTMLDialogElement>();
const query=ref(""),selected=ref(props.current);
const results=computed(()=>{
  const key=query.value.trim().toLowerCase();
  return props.candidates.filter(c=>(c.className+" "+c.file).toLowerCase().includes(key));
});
watch(results,rows=>{
  if(!rows.some(c=>c.className===selected.value))selected.value=rows[0]?.className??"";
},{immediate:true});
function apply(cls=selected.value){
  if(props.locked||!results.value.some(c=>c.className===cls))return;
  emit("select",cls);
  dialog.value?.close();
}
onMounted(()=>dialog.value?.showModal());
</script>

<template>
  <dialog ref="dialog" aria-label="JDBC 클래스 찾기" @close="emit('close')" @keydown.stop>
    <header>
      <strong>JDBC 클래스 찾기</strong>
      <button aria-label="닫기" @click="dialog?.close()"><X/></button>
    </header>
    <div class="body">
      <p>연결 라이브러리 <b>{{files.length}}개</b> · JDBC 드라이버 <b>{{candidates.length}}개</b></p>
      <div class="searchBar">
        <label><Search/><input v-model="query" type="search" autofocus aria-label="클래스 검색"
          placeholder="클래스명 또는 JAR 파일명 검색" @keydown.enter.prevent="apply()"></label>
      </div>
      <div class="results" role="radiogroup" aria-label="JDBC 드라이버 클래스">
        <p v-if="!candidates.length">사용할 수 있는 JDBC 드라이버 클래스가 없습니다.<br>드라이버 본체와 필수 라이브러리가 모두 연결되어 있는지 확인하세요.</p>
        <p v-else-if="!results.length">검색 결과가 없습니다.</p>
        <template v-else>
          <label v-for="c in results" :key="c.className" @dblclick="apply(c.className)">
            <input v-model="selected" type="radio" name="jdbcCandidate" :value="c.className" :aria-label="c.className"
              @keydown.enter.prevent="apply(c.className)">
            <span class="candidate">
              <strong>{{c.className}}</strong>
              <span><FileArchive/>{{c.file}}</span>
            </span>
            <small v-if="c.className===current">현재 설정</small>
            <small v-else-if="c.provider" title="JAR에 JDBC 서비스 제공자로 등록된 클래스">서비스 등록</small>
          </label>
        </template>
      </div>
      <p v-if="locked" class="hint">사용 중인 드라이버입니다. 클래스를 변경하려면 드라이버를 복사하세요.</p>
    </div>
    <footer>
      <span>검색 결과 <b>{{results.length}}</b>개</span>
      <button @click="dialog?.close()">취소</button>
      <button class="primary" :disabled="locked||!selected" @click="apply()"><Check/>선택</button>
    </footer>
  </dialog>
</template>

<style scoped src="./jarDialog.css"></style>
<style scoped>
dialog{width:min(620px,92vw)}
.candidate{display:grid;min-width:0;flex:1;gap:6px;overflow-wrap:anywhere}
.candidate span{display:flex;align-items:center;gap:5px;color:#5a6e89;font-size:12px}
.results small{background:#e0edff;color:#275aa4;border-radius:4px;padding:4px 7px}
.hint{margin:12px 0 0;color:#635336}
</style>
