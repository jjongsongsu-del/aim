<script setup lang="ts">
import { ref } from "vue";
import { useSession } from "./session";
import { kinds, type Kind } from "./catalog";
import { FileUp } from "lucide-vue-next";
const division = ref("");
const emit = defineEmits<{ saved: [] }>();
const session = useSession(),
  dialog = ref<HTMLDialogElement>(),
  type = ref<Kind>("WORD"),
  file = ref<HTMLInputElement>();
const result = ref<{
  successCount: number;
  failCount: number;
  errors: { rowNo: number; fieldNm: string; errorMsg: string }[];
}>();
const error = ref(""),
  busy = ref(false);
function reset() {
  if (file.value) file.value.value = "";
  result.value = undefined;
  error.value = "";
}
async function request(upload = false) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  result.value = undefined;
  try {
    const body = new FormData();
    if (upload) {
      const f = file.value?.files?.[0];
      if (!f || !/[.]xlsx?$/i.test(f.name))
        throw Error("Excel 파일을 선택하세요.");
      if (f.size > 10485760) throw Error("10MB 이하 파일을 선택하세요.");
      body.append("file", f);
      body.append("stdDivCd", division.value);
    }
    const res = await fetch(
      "/api/v1/bulk-apply/" +
        (upload ? "upload" : "template") +
        "?targetTypeCd=" +
        type.value,
      {
        method: upload ? "POST" : "GET",
        body: upload ? body : undefined,
        headers: { Authorization: "Bearer " + session.token },
      },
    );
    if (!res.ok)
      throw Error((await res.json()).message || "파일을 확인하세요.");
    if (!upload) {
      const a = document.createElement("a");
      a.href = URL.createObjectURL(await res.blob());
      a.download = "표준" + kinds[type.value] + "_양식.xlsx";
      a.click();
      setTimeout(() => URL.revokeObjectURL(a.href), 10000);
    } else {
      result.value = (await res.json()).data;
      if (result.value?.successCount) {
        emit("saved");
        file.value!.value = "";
      }
    }
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <button
    @click="
      division = session.standard;
      reset();
      dialog?.showModal();
    "
  >
    <FileUp />일괄신청
  </button>
  <dialog ref="dialog">
    <div class="bar">
      <h2>엑셀 일괄신청</h2>
      <button class="end" @click="dialog?.close()" :disabled="busy">
        닫기
      </button>
    </div>
    <p>
      양식의 첫 시트에 입력하세요. 정상 행은 임시저장되며 개별 검토 후 신청할 수
      있습니다.
    </p>
    <div class="filters">
      <select
        v-model="division"
        aria-label="일괄신청 표준구분"
        @change="
          session.selectDivision(division);
          reset();
        "
      >
        <option value="">행별 표준구분</option>
        <option v-for="(v, k) in session.divisions" :value="k">{{ v }}</option>
      </select>
      <select v-model="type" @change="reset">
        <option v-for="k in ['WORD', 'DOMAIN', 'TERM'] as const" :value="k">
          표준{{ kinds[k] }}
        </option></select
      ><button @click="request()">양식 다운로드</button>
    </div>
    <div class="filters">
      <input ref="file" type="file" accept=".xlsx,.xls" /><button
        :disabled="busy"
        class="primary"
        @click="request(true)"
      >
        업로드
      </button>
    </div>
    <p v-if="error" class="reason">{{ error }}</p>
    <template v-if="result"
      ><strong
        >임시저장 {{ result.successCount }}건 · 오류
        {{ result.failCount }}건</strong
      >
      <p v-for="e in result.errors" class="reason">
        {{ e.rowNo }}행 · {{ e.fieldNm }} · {{ e.errorMsg }}
      </p></template
    >
  </dialog>
</template>
