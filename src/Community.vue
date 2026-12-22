<script setup lang="ts">
import { ref, computed, watch } from "vue";
import {
  Paperclip,
  ChevronRight,
  ChevronLeft,
  Download,
  Plus,
  X,
  Search,
  Megaphone,
  MessagesSquare,
  FolderOpen,
} from "lucide-vue-next";
import { useSession } from "./session";
const session = useSession();
const tabs = {
  NOTICE: { label: "공지사항", icon: Megaphone },
  BOARD: { label: "게시판", icon: MessagesSquare },
  LIBRARY: { label: "자료실", icon: FolderOpen },
};
const category = ref<keyof typeof tabs>("NOTICE");
const canWrite = computed(
  () => category.value !== "NOTICE" || session.canAdmin,
);
type Post = {
  id: number;
  title: string;
  body: string;
  writer: string;
  created_at: string;
  revision: number;
  filename?: string;
  bytes: number;
  editable: boolean;
};
type List = { total: number; rows: Post[] };
const recent = ref<List>(),
  list = ref<List>(),
  post = ref<Post>(),
  previewError = ref("");
const dialog = ref<HTMLDialogElement>(),
  mode = ref<"list" | "detail" | "edit">("list");
const page = ref(0),
  keyword = ref(""),
  query = ref(""),
  error = ref(""),
  busy = ref(false);
const title = ref(""),
  body = ref(""),
  file = ref<File>(),
  remove = ref(false);
const date = (v: string) =>
  new Date(v).toLocaleString("sv-SE", { timeZone: "Asia/Seoul" });
const path = () => "posts?category=" + category.value;
let seq = 0;
async function refresh() {
  const id = ++seq;
  try {
    const data = await session.call(path() + "&size=4");
    if (id === seq) {
      recent.value = data;
      previewError.value = "";
    }
  } catch (e) {
    if (id === seq) previewError.value = (e as Error).message;
  }
}
watch(
  category,
  () => {
    recent.value = undefined;
    refresh();
  },
  { immediate: true },
);
defineExpose({ refresh });
async function run(action: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    await action();
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
function open() {
  if (dialog.value?.open) return;
  page.value = 0;
  keyword.value = query.value = error.value = "";
  post.value = list.value = undefined;
  mode.value = "list";
  dialog.value?.showModal();
}
async function load(n: number) {
  mode.value = "list";
  list.value = undefined;
  post.value = undefined;
  const data = await session.call(
    path() + "&page=" + n + "&keyword=" + encodeURIComponent(query.value),
  );
  if (n && data.total <= n * 10) return load(0);
  list.value = data;
  page.value = n;
}
function browse(n = 0) {
  open();
  if (!n) query.value = keyword.value;
  run(() => load(n));
}
function view(id: number) {
  open();
  run(async () => {
    post.value = await session.call("posts/" + id);
    mode.value = "detail";
  });
}
function compose(original?: Post) {
  open();
  mode.value = "edit";
  error.value = "";
  post.value = original;
  title.value = original?.title || "";
  body.value = original?.body || "";
  file.value = undefined;
  remove.value = false;
}
function cancel(close = false) {
  if (busy.value) return;
  if (
    mode.value === "edit" &&
    (title.value !== (post.value?.title || "") ||
      body.value !== (post.value?.body || "") ||
      file.value ||
      remove.value) &&
    !confirm("작성 중인 내용을 버릴까요?")
  )
    return;
  file.value = undefined;
  error.value = "";
  if (close) dialog.value?.close();
  else if (mode.value === "edit" && post.value) mode.value = "detail";
  else run(() => load(page.value));
}
function save() {
  run(async () => {
    if (!title.value.trim() || !body.value.trim())
      throw Error("제목과 내용을 입력하세요.");
    if (file.value && (!file.value.size || file.value.size > 10485760))
      throw Error("빈 파일이나 10MB를 초과한 파일은 첨부할 수 없습니다.");
    if (
      category.value === "LIBRARY" &&
      !file.value &&
      (!post.value?.filename || remove.value)
    )
      throw Error("자료실은 첨부파일이 필요합니다.");
    const form = new FormData();
    form.set("category", category.value);
    form.set("title", title.value);
    form.set("body", body.value);
    if (post.value) {
      form.set("id", String(post.value.id));
      form.set("revision", String(post.value.revision));
    }
    form.set("removeFile", String(remove.value));
    if (file.value) form.set("file", file.value);
    await session.call("posts", form);
    file.value = undefined;
    query.value = keyword.value = "";
    refresh();
    await load(0);
  });
}
function erase(p: Post) {
  if (!confirm("이 게시물과 첨부파일을 삭제할까요?")) return;
  run(async () => {
    await session.call("posts/" + p.id + "/delete", { revision: p.revision });
    refresh();
    await load(page.value);
  });
}
function download(p: Post) {
  run(async () => {
    const link = document.createElement("a");
    link.href = URL.createObjectURL(
      await session.call("posts/" + p.id + "/file"),
    );
    link.download = p.filename!;
    link.click();
    setTimeout(() => URL.revokeObjectURL(link.href), 30000);
  });
}
</script>
<template>
  <div class="community">
    <div class="commBar">
      <button
        v-for="(tab, key) in tabs"
        class="commTab"
        :aria-pressed="category === key"
        @click="category = key"
      >
        {{ tab.label
        }}<small v-if="category === key && recent?.total">{{
          recent.total
        }}</small>
      </button>
      <button class="write" v-if="canWrite" @click="compose()">
        <Plus />글쓰기
      </button>
      <button class="more" @click="browse()">전체보기 <ChevronRight /></button>
    </div>
    <div v-if="recent?.rows.length" class="recents">
      <button
        v-for="p in recent.rows"
        :key="p.id"
        class="postRow"
        @click="view(p.id)"
      >
        <span :title="p.title">{{ p.title }}</span><Paperclip
          v-if="p.filename"
        /><small>{{ p.writer }}</small
        ><time>{{ date(p.created_at).slice(0, 10) }}</time>
      </button>
    </div>
    <div v-else class="noPost">
      <component :is="tabs[category].icon" />{{
        previewError ||
        (recent
          ? "등록된 " +
            (category === "BOARD"
              ? "게시글"
              : category === "NOTICE"
                ? "공지사항"
                : "자료") +
            "이 없습니다."
          : "조회 중…")
      }}
    </div>
    <Teleport to="body">
      <dialog
        ref="dialog"
        class="postsDialog"
        @cancel.prevent="cancel(true)"
        :aria-label="tabs[category].label"
      >
        <div class="dialogBar">
          <h2>
            <component :is="tabs[category].icon" />{{ tabs[category].label }}
            {{ mode === "edit" ? (post ? "수정" : "글쓰기") : "" }}
          </h2>
          <button aria-label="닫기" :disabled="busy" @click="cancel(true)">
            <X />
          </button>
        </div>
        <p v-if="error" role="alert">{{ error }}</p>
        <fieldset :disabled="busy">
          <template v-if="mode === 'list'">
            <form class="actions" @submit.prevent="browse()">
              <input
                type="search"
                placeholder="제목, 내용, 작성자, 파일명"
                aria-label="게시물 검색"
                maxlength="100"
                v-model="keyword"
              /><button><Search />검색</button>
              <button
                type="button"
                v-if="canWrite"
                class="primary"
                @click="compose()"
              >
                <Plus />글쓰기
              </button>
            </form>
            <button
              v-for="p in list?.rows"
              :key="p.id"
              class="postRow"
              @click="view(p.id)"
            >
              <span>{{ p.title }}</span
              ><Paperclip v-if="p.filename" /><small>{{ p.writer }}</small
              ><time>{{ date(p.created_at).slice(0, 10) }}</time>
            </button>
            <div class="noPost" v-if="list && !list.rows.length">
              조회된 게시물이 없습니다.
            </div>
            <div class="actions" v-if="list">
              <span>총 {{ list.total }}건</span
              ><button
                aria-label="이전 페이지"
                :disabled="!page"
                @click="run(() => load(page - 1))"
              >
                <ChevronLeft /></button
              >{{ page + 1 }} / {{ Math.max(1, Math.ceil(list.total / 10))
              }}<button
                aria-label="다음 페이지"
                :disabled="(page + 1) * 10 >= list.total"
                @click="run(() => load(page + 1))"
              >
                <ChevronRight />
              </button>
            </div>
          </template>
          <form
            v-else-if="mode === 'edit'"
            class="compose"
            @submit.prevent="save"
          >
            <label
              >제목<input v-model="title" required maxlength="150"
            /></label>
            <label
              >내용<textarea v-model="body" required maxlength="20000" />
            </label>
            <label
              >첨부파일 {{ category === "LIBRARY" ? "(필수)" : "" }} · 최대 10MB
              <input
                type="file"
                accept=".pdf,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.hwp,.hwpx,.txt,.csv,.zip,.png,.jpg,.jpeg"
                @change="file = ($event.target as HTMLInputElement).files?.[0]"
            /></label>
            <div v-if="post?.filename">
              {{ post.filename }}
              <label v-if="!file && category !== 'LIBRARY'"
                ><input type="checkbox" v-model="remove" /> 기존 파일
                삭제</label
              ><span v-else-if="file">교체 예정</span>
            </div>
            <div class="actions">
              <button type="button" @click="cancel()">취소</button
              ><button class="primary">
                {{ post ? "수정 저장" : "등록" }}
              </button>
            </div>
          </form>
          <template v-else-if="post">
            <h3>{{ post.title }}</h3>
            <small
              >{{ post.writer }} · {{ date(post.created_at).slice(0, 16) }}
              {{ post.revision > 1 ? "· 수정됨" : "" }}</small
            >
            <p class="content">{{ post.body }}</p>
            <button
              class="attachment"
              v-if="post.filename"
              @click="download(post)"
            >
              <Download />{{ post.filename }} ({{
                Math.ceil(post.bytes / 1024)
              }}
              KB)
            </button>
            <div class="actions">
              <button @click="cancel()">목록</button
              ><template v-if="post.editable"
                ><button @click="erase(post)">삭제</button
                ><button class="primary" @click="compose(post)">
                  수정
                </button></template
              >
            </div>
          </template>
        </fieldset>
      </dialog>
    </Teleport>
  </div>
</template>
<style scoped>
.commBar,
.actions,
.dialogBar {
  display: flex;
  align-items: center;
  gap: 10px;
}
.commBar {
  height: clamp(48px, 6.6vh, 72px);
  border-bottom: 1px solid #e7ecf3;
  gap: clamp(12px, 1.4vw, 26px);
}
.commBar button,
.postRow {
  padding: 0;
  background: none;
  border: 0;
}
.commBar .commTab {
  font-size: 16px;
  height: 100%;
  border-radius: 0;
  color: #677690;
  letter-spacing: -0.5px;
}
.commBar .commTab[aria-pressed="true"] {
  color: #2e5fcf;
  box-shadow: 0 2px #3268e5;
}
.commTab small {
  background: #ecf2ff;
  border-radius: 15px;
  padding: 2px 7px;
  font-size: 12px;
}
.commTab:nth-child(3) {
  margin-right: auto;
}
.commBar .write {
  color: #345fc0;
  gap: 3px;
}
.more {
  gap: 3px;
  color: #526782;
}
.recents,
.noPost {
  flex: 1;
  display: grid;
  grid-auto-rows: 1fr;
  padding: 4px 0 10px;
  min-height: 0;
}
.noPost {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: #697b96;
  min-height: 112px;
}
.noPost svg {
  width: 37px !important;
  height: 37px !important;
  color: #819bc7;
  background: #eff4fd;
  border-radius: 12px;
  padding: 8px;
}
.postRow {
  width: 100%;
  height: 44px;
  min-width: 0;
  font-size: 14px;
  font-weight: 500;
  border-bottom: 1px solid #edf1f6;
  justify-content: flex-start;
}
.recents .postRow {
  height: 100%;
  min-height: 0;
}
.postRow:last-child {
  border: none;
}
.postRow span,
.postRow small {
  text-overflow: ellipsis;
  overflow: hidden;
}
.postRow small,
time {
  color: #667890;
  font-size: 13px;
  flex-shrink: 0;
}
.postRow small {
  margin-left: auto;
  max-width: 20%;
}
.postRow svg {
  color: #477add;
  flex-shrink: 0;
}
time {
  margin-left: 15px;
}
.postsDialog {
  width: 730px;
  max-height: 90vh;
  overflow: auto;
  overflow-wrap: anywhere;
  color: #1a3253;
}
.dialogBar {
  justify-content: space-between;
  padding: 16px 0;
  border-bottom: 1px solid #dde4ef;
}
.dialogBar h2 {
  margin: 0;
}
fieldset {
  border: 0;
  margin: 0;
  padding: 0;
  min-width: 0;
}
.actions {
  justify-content: flex-end;
  margin-top: 18px;
}
.actions span,
.actions input {
  margin-right: auto;
}
.actions input {
  width: 55%;
}
.compose,
.compose > label {
  display: grid;
  gap: 10px;
  font-weight: bold;
}
.compose {
  padding-top: 16px;
  gap: 16px;
}
.compose input,
.compose textarea {
  font-weight: 400;
}
.compose textarea {
  height: 24vh;
  padding: 12px;
  resize: vertical;
}
.compose input[type="file"] {
  border: 0;
  padding: 4px 0;
}
.compose input[type="checkbox"] {
  vertical-align: middle;
  height: auto;
}
.content {
  line-height: 1.8;
  white-space: pre-wrap;
  min-height: 150px;
  max-height: 43vh;
  overflow: auto;
  border-block: 1px solid #dde4ef;
  padding: 16px 0;
}
.attachment {
  max-width: 100%;
  white-space: normal;
  height: auto;
  padding-block: 8px;
}
[role="alert"] {
  color: #b62840;
}
</style>
