<script setup lang="ts">
import AdminSave from "./AdminSave.vue";
import { computed, onMounted, ref } from "vue";
import { Plus, Save, Workflow, Trash2 } from "lucide-vue-next";
import { useSession } from "./session";
import { kinds, type Kind } from "./catalog";
type T = {
  code: string;
  name: string;
  targets: string[];
  revision: number;
  enabled: boolean;
};
type Line = { id: string; requestType: string; name: string; div: string };
const props = defineProps<{
  flows: {
    div: string;
    kind: Kind;
    design: string;
    published?: string;
    version: number;
  }[];
}>();
const session = useSession(),
  types = ref<T[]>([]),
  lines = ref<Line[]>([]),
  targets = ref<{ name: string; code: string; module: string }[]>([]);
const blank = (): T => ({
  code: "",
  name: "",
  revision: 0,
  enabled: true,
  targets: [],
});
const form = ref<T>(blank()),
  base = ref(""),
  busy = ref(false),
  error = ref(""),
  message = ref("");
const div = ref(session.defaultDivision),
  source = ref(""),
  lineName = ref("");
const dirty = computed(
  () => !!base.value && base.value !== JSON.stringify(form.value),
);
function leave() {
  return (
    !busy.value &&
    (!(dirty.value || lineName.value) ||
      confirm("저장하지 않은 신청유형과 결재라인 입력을 취소할까요?"))
  );
}
defineExpose({ leave });
function select(t: T) {
  form.value = JSON.parse(JSON.stringify(t));
  base.value = JSON.stringify(t);
  lineName.value = source.value = "";
  message.value = error.value = "";
}
const templates = computed(() => {
  const list: { label: string; plan: object }[] = [];
  for (const f of props.flows.filter((f) => f.div === div.value)) {
    if (f.published)
      list.push({
        label: kinds[f.kind] + " · 게시 v" + f.version,
        plan: JSON.parse(f.published),
      });
    if (f.design && f.design !== f.published)
      list.push({
        label: kinds[f.kind] + " · 저장된 설계",
        plan: JSON.parse(f.design),
      });
  }
  return list;
});
function starter(review: boolean) {
  const node = (
    id: string,
    type: string,
    label: string,
    x: number,
    y: number,
    next = "",
    alt = "",
    actors: string[] = [],
  ) => ({ id, type, label, x, y, next, alt, actors, rule: "ANY" });
  const x = review ? 540 : 290;
  return {
    nodes: [
      node("start", "START", "신청", 40, 50, review ? "agree" : "approve"),
      ...(review
        ? [
            node("agree", "AGREE", "사전 합의", 290, 50, "approve", "reject", [
              "RIGHT:STANDARD_REVIEW",
            ]),
          ]
        : []),
      node("approve", "APPROVE", "최종 승인", x, 50, "done", "reject", [
        "RIGHT:STANDARD_APPROVE",
      ]),
      node("done", "DONE", "승인 완료", x + 250, 50),
      node("reject", "REJECT", "반려", x, 245),
    ],
  };
}
async function refresh(action = "load", line?: Line) {
  if (busy.value) return;
  busy.value = true;
  error.value = message.value = "";
  try {
    const current = form.value.code;
    if (action === "save")
      await session.call("settings/request-types", form.value);
    if (action === "add") {
      const plan =
        source.value === "approve" || source.value === "review"
          ? starter(source.value === "review")
          : templates.value[Number(source.value)].plan;
      await session.call("settings/request-lines", {
        requestType: current,
        name: lineName.value,
        div: div.value,
        plan,
      });
    }
    if (action === "disable")
      await session.call("settings/request-lines/" + line!.id + "/disable", {});
    const data = await session.call("settings/request-types");
    types.value = data.types;
    targets.value = data.targets;
    lines.value = data.lines;
    select(types.value.find((t) => t.code === current) || types.value[0]);
    if (action !== "load")
      message.value =
        action === "save"
          ? "신청유형을 저장했습니다."
          : action === "add"
            ? "선택 가능한 결재라인을 게시했습니다."
            : "신규 신청의 선택 목록에서 제외했습니다.";
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
function disable(line: Line) {
  if (confirm(line.name + "을 중지할까요? 제출한 신청서의 결재는 유지됩니다."))
    refresh("disable", line);
}
onMounted(() => refresh());
</script>
<template>
  <div class="typeAdmin" :inert="busy">
    <div class="typeList">
      <button @click="leave() && select(blank())"><Plus />유형 추가</button>
      <button
        v-for="t in types"
        :key="t.code"
        :class="{ chosen: t.code === form.code }"
        @click="leave() && select(t)"
      >
        {{ t.name
        }}<span>{{ t.enabled ? t.targets.length + "개" : "중지" }}</span>
      </button>
    </div>
    <div>
      <div class="row">
        <h3>신청유형과 신청 항목</h3>
        <AdminSave label="유형 저장"
          class="primary end"
          :disabled="!dirty || !form.code || !form.name.trim()"
          @click="refresh('save')"><Save /></AdminSave>
      </div>
      <p role="alert" v-if="error">{{ error }}</p>
      <p role="status" v-if="message">{{ message }}</p>
      <div class="row">
        <label
          >유형 코드<input
            :disabled="!!form.revision"
            v-model.trim="form.code"
            maxlength="40"
            placeholder="예) DATA_CHANGE"
        /></label>
        <label>유형명<input v-model="form.name" maxlength="60" /></label>
        <label><input type="checkbox" v-model="form.enabled" />사용</label>
      </div>
      <p>
        이 유형으로 제출할 수 있는 항목을 선택하세요. 준비 중인 항목은 해당
        기능이 열리면 신청할 수 있습니다.
      </p>
      <div class="targets">
        <label v-for="t in targets"
          ><input type="checkbox" v-model="form.targets" :value="t.code" />{{
            t.name
          }}<small v-if="t.module !== 'STANDARD'">준비 중</small></label
        >
      </div>
      <h3><Workflow />선택 결재라인</h3>
      <p>
        표준사전별로 신청자가 선택할 결재라인을 게시합니다. 결재선 메뉴에서
        저장한 설계를 복사하거나 권한별 기본 구성을 사용할 수 있습니다.
      </p>
      <p>
        게시한 사본은 원본을 편집해도 유지됩니다. 선택하지 않으면 각 항목의 기본
        결재선을 따릅니다.
      </p>
      <div class="row">
        <select
          v-model="div"
          aria-label="결재라인 표준사전"
          @change="source = ''"
        >
          <option v-for="(v, k) in session.divisions" :value="k">
            {{ v }}
          </option>
        </select>
        <select v-model="source" aria-label="결재라인 원본">
          <option value="">워크플로우 선택</option>
          <option value="approve">표준승인 권한자 1인</option>
          <option value="review">표준검토 1인 → 표준승인 1인</option>
          <option v-for="(t, i) in templates" :value="String(i)">
            {{ t.label }}
          </option>
        </select>
        <input
          v-model="lineName"
          placeholder="결재라인 이름"
          aria-label="결재라인 이름"
          maxlength="60"
        />
        <button
          class="primary"
          :disabled="!form.revision || dirty || !source || !lineName.trim()"
          @click="refresh('add')"
        >
          결재라인 게시
        </button>
      </div>
      <p v-if="dirty">유형을 먼저 저장하세요.</p>
      <div
        class="row listed"
        v-for="line in lines.filter((l) => l.requestType === form.code)"
        :key="line.id"
      >
        <span>{{ session.divisions[line.div] }}</span><b>{{ line.name }}</b
        ><button
          class="end"
          :disabled="dirty || !!lineName"
          @click="disable(line)"
        >
          <Trash2 />사용 중지
        </button>
      </div>
    </div>
  </div>
</template>
<style scoped>
.typeAdmin {
  display: grid;
  grid-template-columns: 185px minmax(0, 1fr);
  gap: 24px;
  padding: 15px 0;
  font-size: 13px;
  color: #293e60;
}
.typeList {
  display: grid;
  align-content: start;
  gap: 7px;
}
.typeList button {
  justify-content: flex-start;
  min-height: 39px;
  height: auto;
  padding: 9px;
  white-space: normal;
  overflow-wrap: anywhere;
  text-align: left;
}
.typeList span {
  margin-left: auto;
  white-space: nowrap;
  font-size: 12px;
}
.chosen {
  color: #245fc5;
  background: #eef4ff;
  border-color: #86a8ef;
}
.row,
h3,
label {
  display: flex;
  align-items: center;
  gap: 9px;
  flex-wrap: wrap;
}
h3 {
  font-size: 16px;
  margin: 28px 0 8px;
}
.row h3 {
  margin: 0;
}
.row {
  margin-bottom: 15px;
}
.targets {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(143px, 1fr));
  gap: 10px;
  background: #f3f7fd;
  border-radius: 8px;
  padding: 16px;
}
input[type="checkbox"] {
  width: 16px;
  height: 16px;
  accent-color: #3866ce;
}
p {
  color: #62748b;
  line-height: 1.6;
}
[role="alert"] {
  color: #ae2842;
}
[role="status"] {
  color: #107859;
}
.listed {
  padding: 10px;
  border-top: 1px solid #dae3f0;
  margin: 0;
  overflow-wrap: anywhere;
}
.listed b {
  max-width: 55%;
}
</style>
