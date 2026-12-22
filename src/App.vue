<script setup lang="ts">
import WordBatch from "./WordBatch.vue";
import SheetBoard from "./SheetBoard.vue";
import SheetDesk from "./SheetDesk.vue";
import Metadata from "./Metadata.vue";
import DatabaseDesk from "./DatabaseDesk.vue";
import WorkspaceTools from "./WorkspaceTools.vue";
import DataTable from "./DataTable.vue";
import ImpactPanel from "./ImpactPanel.vue";
import StandardReports from "./StandardReports.vue";
import {active} from "./customFields";
import { computed, ref, onMounted, watch } from "vue";
import { AgGridVue } from "ag-grid-vue3";
import {
  themeQuartz,
  type ColDef,
  type CellClickedEvent,
  type GridApi,
} from "ag-grid-community";
import {
  Layers,
  Settings,
  Table2,
  BookOpen,
  FilePenLine,
  ListChecks,
  Search,
  Plus,
  Download,
  RefreshCw,
  ChevronLeft,
  ChevronRight,
  UserRound,
  Check,
  Send,
  Save,
  History,
  SquarePen,
  Trash2,
  Inbox,
  FileText,
  CheckCircle2,
  X,
} from "lucide-vue-next";
import { useWordCheck } from "./wordCheck";
import WordHint from "./WordHint.vue";
import GenerateAbbr from "./GenerateAbbr.vue";
import TermSplit from "./TermSplit.vue";
const termSplit=ref<InstanceType<typeof TermSplit>>();
import References from "./References.vue";
const referenceDialog = ref<HTMLDialogElement>();
const referencesOpen = ref(false);
import { useSession } from "./session";
type View = "requests" | "words" | "pending";
import Bulk from "./Bulk.vue";
import AttributesForm from "./AttributesForm.vue";
import {
  type Kind,
  type Row,
  type Entry,
  type Impact,
  attributes,
  kinds,
  groups,
  codeTypes,
  resources,
  warnings,
} from "./catalog";
const target = ref<Kind | "">("");
const group = ref("");
const items = ref<Entry[]>([]);
const impact = ref<Impact>();
const kind = computed(() => form.value.targetTypeCd);
const isWord = computed(() => kind.value === "WORD");
const alias = computed(() => ["SYNONYM", "FORBIDDEN"].includes(kind.value));
const wordLike = computed(() => isWord.value || alias.value);
const catalogKind = computed<Kind>(() =>
  target.value === "" ? "WORD" : target.value,
);
const filters = computed(() =>
  target.value === "DOMAIN"
    ? Object.fromEntries(groups.map((g) => [g, g]))
    : target.value === "CODE"
      ? { COMMON: "공통코드", INDIVIDUAL: "개별코드", ...codeTypes }
      : {},
);
const itemName = computed(() =>
  wordLike.value ? "단어명" : kind.value === "TERM" ? "용어명" : "도메인명",
);
const resource = computed(() => resources[kind.value]);
const publicDialog = ref<HTMLDialogElement>(),
  publicKeyword = ref(""),
  publicError = ref("");
const publicRows = ref<
  { name: string; eng: string; abbr: string; description: string }[]
>([]);
const publicPage = ref(0),
  publicTotal = ref(0),
  searching = ref(false);
async function publicSearch(page = 0) {
  if (searching.value) return;
  searching.value = true;
  publicTotal.value = 0;
  publicError.value = "";
  publicRows.value = [];
  try {
    const result = await session.call(
      "public-standard/" +
        (kind.value === "CODE" ? "domains" : resource.value) +
        "?keyword=" +
        encodeURIComponent(publicKeyword.value.trim()) +
        "&page=" +
        page,
    );
    publicPage.value = page;
    publicRows.value = result.content;
    publicTotal.value = result.totalElements;
    if (!publicRows.value.length)
      publicError.value = "조회된 공공표준이 없습니다.";
  } catch (e) {
    publicError.value = (e as Error).message;
  } finally {
    searching.value = false;
  }
}
const picker = ref<HTMLDialogElement>(),
  findExisting = ref(""),
  nextType = ref("");
const options = computed(() =>
  items.value.filter(
    (r) =>
      r.statusCd !== "TEMP" &&
      r.targetTypeCd === kind.value &&
      [r.wordNm, r.engNm, r.engAbbrNm, r.detail.infoType, r.detail.groupNm]
        .join(" ")
        .toLowerCase()
        .includes(findExisting.value.toLowerCase().trim()),
  ),
);
function selectType(event: Event) {
  const input = event.target as HTMLSelectElement;
  nextType.value = input.value;
  input.value = form.value.applyType;
  if (!leave()) return;
  if (nextType.value === "NEW") {
    changeKind(kind.value);
    return;
  }
  findExisting.value = "";
  picker.value?.showModal();
}
function useExisting(source: Row) {
  picker.value?.close();
  choose({
    ...source,
    reqId: undefined,
    baseId: source.reqId,
    applyType: nextType.value,
    statusCd: "TEMP",
    applyDtm: undefined,
    processedDtm: undefined,
  });
  if (nextType.value === "DELETE") showImpact();
}
const errors = ref<Record<string, string>>({});
function validate(f: Row, submit: boolean) {
  const bad: Record<string, string> = {};
  if (!f.wordNm.trim()) bad.wordNm = "이름을 입력하세요.";
  if ((isWord.value || kind.value === "FORBIDDEN") && !f.engNm.trim())
    bad.engNm = "영문명을 입력하세요.";
  if (
    !f.engAbbrNm.trim() &&
    (wordLike.value || kind.value === "TERM" || f.detail.parts.length > 0)
  )
    bad.engAbbrNm = "약어를 입력하세요.";
  if (kind.value !== "SYNONYM" && !f.wordDesc.trim())
    bad.wordDesc = "설명을 입력하세요.";
  if (submit) {
    if (
      !isWord.value &&
      kind.value !== "SYNONYM" &&
      !/^[가-힣A-Z0-9]+$/.test(f.wordNm.trim())
    )
      bad.wordNm = "한글, 영문 대문자, 숫자만 사용할 수 있습니다.";
    if (isWord.value && !/^[A-Z0-9]+$/.test(f.engAbbrNm.trim()))
      bad.engAbbrNm = "영문 대문자와 숫자만 입력하세요.";
    if (f.wordDesc.trim() === f.wordNm.trim())
      bad.wordDesc = "설명은 항목명과 달라야 합니다.";
  }
  if (submit) {
    const d = f.detail,
      find = (id: string) => items.value.find((w) => w.wordId === id);
    if (kind.value === "TERM") {
      if (!d.parts.length || d.parts.some((id) => !find(id)))
        bad.parts = "구성 단어를 선택하세요.";
      else if (
        d.parts.map((id) => find(id)?.wordNm).join("") !== f.wordNm.trim()
      )
        bad.wordNm = "구성 단어 순서와 용어명을 확인하세요.";
      else if (find(d.parts[d.parts.length - 1])?.classYn !== "Y")
        bad.parts = "마지막 단어는 분류어여야 합니다.";
      if (!find(d.domainId)) bad.domainId = "도메인을 연결하세요.";
    }
    if (kind.value === "DOMAIN" || kind.value === "CODE") {
      if (!d.groupNm) bad.groupNm = "도메인그룹을 선택하세요.";
      if (!Number.isInteger(d.length) || d.length <= 0)
        bad.length = "길이는 양의 정수로 입력하세요.";
      if (!Number.isInteger(d.scale) || d.scale < 0 || d.scale >= d.length)
        bad.scale = "소수점은 0 이상, 길이 미만으로 입력하세요.";
      if (d.restrictClass && !d.classifiers.length)
        bad.classifiers = "분류어 제한에 사용할 분류어를 선택하세요.";
    }
  }
  errors.value = bad;
  return !Object.keys(bad).length;
}
function changeKind(k: Kind) {
  errors.value = {};
  const div = form.value.stdDivCd;
  form.value = {
    ...empty(),
    stdDivCd: div,
    targetTypeCd: k,
    detail: attributes(k),
  };
  nameChecked.value = false;
}
function changeTarget(k: Kind | "") {
  if (!leave()) return;
  run(async () => {
    target.value = k;
    page.value = 0;
    group.value = "";
    query.value = "";
    filter.value = "";
    await load();
  });
}
function openStandard(result: { kind: Kind; reqId: string; listPage: number }) {
  run(async () => {
    target.value = result.kind;
    group.value = filter.value = query.value = "";
    page.value = result.listPage;
    await load(result.reqId);
    if (selected.value !== result.reqId) {
      choose();
      throw Error("표준 목록이 변경되었습니다. 통합검색에서 다시 조회하세요.");
    }
    gridApi?.ensureIndexVisible(rows.value.findIndex(r => r.reqId === result.reqId));
  });
}
let version = 0;
async function catalog() {
  const v = ++version;
  const data = await session.call(
    "standard/search?stdDivCd=" + form.value.stdDivCd,
  );
  const extra = edit.value
    ? (await session.call("sheets/drafts")).rows.filter(
        (r: Row) => r.stdDivCd === form.value.stdDivCd && r.applyType === "NEW",
      )
    : form.value.sheetId && form.value.statusCd !== "APPROVED"
      ? (await session.call("sheets/" + form.value.sheetId)).rows.filter(
          (r: Row) =>
            r.stdDivCd === form.value.stdDivCd &&
            r.applyType === "NEW" &&
            !data.content.some((entry: Row) => entry.wordId === r.wordId),
        )
      : [];
  if (v === version) items.value = [...data.content, ...extra];
}
async function getImpact() {
  impact.value = await session.call(
    "standard/" + resource.value + "/" + form.value.wordId + "/impact",
  );
  return impact.value!;
}
function showImpact() {
  run(async () => {
    await getImpact();
    tab.value = "변경영향";
  });
}

const session = useSession();
const toolsPanel=ref<InstanceType<typeof WorkspaceTools>>();
const databasePanel=ref<InstanceType<typeof DatabaseDesk>>();
const metadataPanel=ref<InstanceType<typeof Metadata>>();
const views = {
  requests: "표준 신청",
  words: "표준 조회",
  pending: "결재 대기",
};
const divisions = computed(() => session.divisions);
const account = ref(""),
  password = ref(""),
  initialized = ref(false);
const timeline = ref<{ route: any[]; events: any[] }>({
  route: [],
  events: [],
});
const actions: Record<string, string> = {
  ...{
    TEMP: "임시저장",
    APPLIED: "신청",
    IN_REVIEW: "검토",
    APPROVED: "승인",
    EXPIRED: "삭제 승인",
    REJECTED: "반려",
    WITHDRAWN: "철회",
    BRANCH: "조건 분기",
    DELIVERY: "통보",
    STEP_VOTE: "단계 결정",
    TRANSFER: "담당자 변경",
  },
};
const historyPage = ref(0),
  historyTotal = ref(0);
async function showTimeline() {
  run(async () => {
    timeline.value = await session.call(
      "approval/requests/" + selected.value + "/timeline",
    );
    tab.value = "결재내역";
  });
}
function logout() {
  if (leave()) {
    session.token = "";
    session.role = "";
    reset("requests");
    items.value = [];
    account.value = "";
    password.value = "";
  }
}
function display(v: unknown) {
  return v == null
    ? "–"
    : typeof v === "object"
      ? JSON.stringify(v)
      : String(v);
}
const states: Record<string, string> = {
  TEMP: "임시저장",
  STAGED: "신청서 담김",
  IN_REVIEW: "검토중",
  EXPIRED: "만료",
  APPLIED: "신청",
  APPROVED: "승인",
  REJECTED: "반려",
  WITHDRAWN: "철회",
};
const types: Record<string, string> = {
  NEW: "신규",
  UPDATE: "수정",
  DELETE: "삭제",
};
const view = ref<View>("requests"),
  query = ref(""),
  filter = ref(""),
  page = ref(0),
  total = ref(0);
const rows = ref<Row[]>([]),
  history = ref<Row[]>([]),
  tab = ref("기본속성"),
  busy = ref(false);
const msg = ref(""),
  error = ref(""),
  reason = ref(""),
  selected = ref(""),
  dirty = ref(false);
const fields = ["wordNm", "engNm", "engAbbrNm"] as const;
const labels = { wordNm: "단어명", engNm: "영문명", engAbbrNm: "영문약어명" };
const hints = { wordNm: "예) 사용자", engNm: "예) User", engAbbrNm: "예) USR" };
const empty = (): Row => ({
  targetTypeCd: catalogKind.value,
  detail: attributes(catalogKind.value),
  wordNm: "",
  engNm: "",
  engAbbrNm: "",
  classYn: "N",
  stdDivCd: session.defaultDivision,
  wordDesc: "",
  statusCd: "TEMP",
  applyType: "NEW",
});
const form = ref<Row>(empty());
const abbrOptions = ref<string[]>([]);
const nameChecked = ref(false);
const writer = computed(() => session.role === "writer");
const edit = computed(
  () => view.value === "requests" && form.value.statusCd === "TEMP",
);
const editable = computed(
  () => edit.value && form.value.applyType !== "DELETE",
);
const autoCheck = () => !alias.value && editable.value;
const checkAbbr = computed(
  () =>
    wordLike.value ||
    kind.value === "TERM" ||
    form.value.detail.parts.length > 0 ||
    !!form.value.engAbbrNm.trim(),
);
const checkLabel = computed(
  () => itemName.value + (checkAbbr.value ? "과 영문약어명" : ""),
);
const { result: nameResult, refresh: refreshName } = useWordCheck(
  () => form.value,
  autoCheck,
  "wordNm",
);
const { result: abbrResult, refresh: refreshAbbr } = useWordCheck(
  () => form.value,
  autoCheck,
  "engAbbrNm",
);
const wordStatus = computed(() => {
  const both = checkAbbr.value
    ? [nameResult.value, abbrResult.value]
    : [nameResult.value];
  return (
    both.find((r) => r.state === "failed") ||
    both.find((r) => r.state === "duplicate") ||
    both.find((r) => r.state === "checking") ||
    both.find((r) => r.state === "idle") ||
    both[0]
  );
});
const canApply = computed(
  () =>
    edit.value &&
    (form.value.applyType === "DELETE" ||
      (!alias.value
        ? wordStatus.value.state === "available"
        : nameChecked.value)),
);
const date = (v?: string) =>
  v
    ? new Date(v)
        .toLocaleString("sv-SE", { timeZone: "Asia/Seoul" })
        .slice(0, 16)
    : "–";
const theme = themeQuartz.withParams({
  accentColor: "#3b6fd8",
  headerBackgroundColor: "#f2f5fa",
  fontFamily: "Malgun Gothic, sans-serif",
  fontSize: 13,
  headerFontSize: 12,
  headerTextColor: "#414d60",
  borderColor: "#dce2eb",
  wrapperBorderRadius: 4,
  rowBorder: { color: "#e9edf3" },
  columnBorder: { color: "#edf0f5" },
  cellHorizontalPadding: 12,
});
const columns = computed<ColDef<Row>[]>(
  () =>
    [
      {
        headerName: "표준구분",
        field: "stdDivCd",
        valueFormatter: (p) => divisions.value[p.value],
        minWidth: 112,
      },
      ...(target.value === ""
        ? [
            {
              headerName: "표준대상",
              field: "targetTypeCd",
              minWidth: 86,
              valueFormatter: (p: any) => kinds[p.value as Kind],
            },
          ]
        : []),
      {
        headerName: target.value === "WORD" ? "단어명" : "항목명",
        field: "wordNm",
        cellClass: "strong",
        flex: 1.3,
      },
      ...(view.value === "words"
        ? [
            ...(["WORD", "FORBIDDEN", "SYNONYM"].includes(catalogKind.value)
              ? [{ headerName: "영문명", field: "engNm", minWidth: 95 }]
              : [
                  {
                    headerName: "인포타입명",
                    field: "detail.infoType",
                    minWidth: 118,
                  },
                ]),
            { headerName: "영문약어명", field: "engAbbrNm", minWidth: 103 },
            ...active(session.schemas[catalogKind.value]).map(f=>({
              headerName:f.head,colId:"custom-"+f.id,minWidth:130,
              valueGetter:(p:{data?:Row})=>p.data?.detail.custom?.[f.id]||"",
            })),
          ]
        : [
            {
              headerName: "신청유형",
              field: "applyType",
              valueFormatter: (p: any) => types[p.value],
              minWidth: 84,
            },
            {
              headerName: "신청상태",
              colId: "statusCd",
              valueGetter: (p: any) => p.data?.staged ? "STAGED" : p.data?.statusCd,
              valueFormatter: (p: any) => states[p.value],
              minWidth: 112,
              cellRenderer: (p: any) => {
                const el = document.createElement("span");
                el.className = "status " + p.value;
                el.textContent = states[p.value];
                return el;
              },
            },
          ]),
      {
        headerName: "신청일시",
        field: "applyDtm",
        minWidth: 144,
        valueFormatter: (p) => date(p.value),
      },
    ] as ColDef<Row>[],
);
let timer: number;
let anchor: { row: number; col: number } | null = null;
let gridApi: GridApi<Row> | undefined;
function selectCell(e: CellClickedEvent<Row>) {
  if (busy.value || e.rowIndex === null) return;
  const cols = e.api.getAllDisplayedColumns();
  const col = cols.indexOf(e.column);
  if ((e.event as MouseEvent)?.shiftKey && anchor) {
    const area: string[] = [];
    const left = Math.min(anchor.col, col),
      right = Math.max(anchor.col, col);
    for (
      let i = Math.min(anchor.row, e.rowIndex);
      i <= Math.max(anchor.row, e.rowIndex);
      i++
    ) {
      const node = e.api.getDisplayedRowAtIndex(i);
      if (node)
        area.push(
          cols
            .slice(left, right + 1)
            .map(
              (c) =>
                e.api.getCellValue({
                  rowNode: node,
                  colKey: c,
                  useFormatter: true,
                }) ?? "",
            )
            .join("\t"),
        );
    }
    navigator.clipboard
      .writeText(area.join("\n"))
      .then(() => notify("선택한 범위를 복사했습니다."))
      .catch(() => (error.value = "클립보드 권한을 확인하세요."));
    return;
  }
  if (e.data?.reqId !== selected.value && leave()) {
    choose(e.data);
    e.api.redrawRows();
  }
  anchor = { row: e.rowIndex, col };
}
function notify(message: string) {
  msg.value = message;
  clearTimeout(timer);
  timer = window.setTimeout(() => (msg.value = ""), 3200);
}
async function run(fn: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    await fn();
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
const batchOpen = ref(false);
const batchPanel = ref<InstanceType<typeof WordBatch>>();
function openBatch() {
  if (batchOpen.value || !leave()) return;
  run(async()=>{
    session.schemas=await session.call("custom-fields/STANDARD");
    reset("requests");
    board.value = true;
    batchOpen.value = true;
  });
}
function staged(id: string) {
  desk.value = { review: false, id };
}
function leave() {
  if (batchOpen.value) return batchPanel.value?.leave() ?? true;
  return !dirty.value || window.confirm("저장하지 않은 변경사항을 버릴까요?");
}
function choose(r?: Row) {
  document.querySelector(".detail .body")?.scrollTo(0, 0);
  anchor = null;
  errors.value = {};
  selected.value = r?.reqId || "";
  form.value = r ? JSON.parse(JSON.stringify(r)) : empty();
  impact.value = undefined;
  nameChecked.value = form.value.applyType !== "NEW";
  reason.value = "";
  tab.value = "기본속성";
  error.value = "";
  dirty.value = false;
}
function params() {
  return new URLSearchParams({
    keyword: query.value.trim(),
    targetTypeCd: target.value.trim(),
    groupFilter: group.value,
    stdDivCd: session.standard,
    statusCd: view.value === "words" ? "" : filter.value,
  });
}
let listVersion = 0;
async function load(id?: string, preserveForm = false) {
  const version = ++listVersion;
  const endpoint =
    view.value === "words"
      ? "standard/" + resources[catalogKind.value]
      : "approval/" + view.value;
  const data = await session.call(
    endpoint + "?" + params() + "&page=" + page.value,
  );
  if (version !== listVersion) return;
  rows.value = data.content;
  total.value = data.totalElements;
  if (page.value > 0 && !rows.value.length) {
    page.value--;
    await load(id, preserveForm);
    return;
  }
  if (preserveForm) return;
  choose(rows.value.find((r) => r.reqId === id) || rows.value[0]);
}
function changeListDivision(e: Event) {
  const select = e.target as HTMLSelectElement;
  if (!leave()) {
    select.value = session.standard;
    return;
  }
  dirty.value = false;
  session.selectDivision(select.value);
}
watch(
  () => session.standard,
  () => {
    if (!session.token || board.value || busy.value || desk.value) return;
    page.value = 0;
    const keep = dirty.value || (edit.value && !selected.value);
    if (keep && !dirty.value && !selected.value)
      form.value.stdDivCd = session.defaultDivision;
    load(undefined, keep).catch((e) => (error.value = e.message));
  },
  { flush: "post" },
);
function search(n = 0) {
  if (leave())
    run(async () => {
      page.value = n;
      await load();
    });
}
const board = ref(false),
  revision = ref(0),
  preferred = ref<number | string>();
const editingDraft = ref<string>();
function showBoard(id?: number | string) {
  editingDraft.value = undefined;
  if (!leave()) return;
  dirty.value = false;
  preferred.value = id;
  board.value = true;
  revision.value++;
}
function work(create = false) {
  board.value = false;
  gridApi = undefined;
  reset(view.value);
  run(async () => {
    await load();
    if (create) choose();
  });
}
function reset(v: View) {
  batchOpen.value = false;
  editingDraft.value = undefined;
  if (v === "words" && target.value === "") target.value = "WORD";
  if (v === "pending") target.value = "";
  group.value = "";
  view.value = v;
  page.value = 0;
  filter.value = "";
  query.value = "";
  rows.value = [];
  total.value = 0;
  choose();
}
function open(v: View) {
  if (leave())
    run(async () => {
      session.schemas=await session.call("custom-fields/STANDARD");
      reset(v);
      board.value = v !== "words";
      preferred.value = undefined;
      revision.value++;
      if (!board.value) await load();
    });
}
function login(role: string, pass?: string) {
  if (leave())
    run(async () => {
      await session.login(role, pass);
      password.value = "";
      target.value = "";
      reset(
        writer.value
          ? "requests"
          : session.role === "admin"
            ? "words"
            : "pending",
      );
      board.value = view.value !== "words";
      preferred.value = undefined;
      revision.value++;
      if (!board.value) await load();
    });
}
const desk = ref<{ review: boolean; id?: number | string }>();
function openDesk(id?: number | string) {
  if (!leave()) return;
  dirty.value = false;
  desk.value = {
    review: view.value === "pending",
    id: id ?? editingDraft.value,
  };
}
function editLine(row: Row, draft?: string) {
  if (batchOpen.value && !leave()) return;
  const review = view.value === "pending";
  board.value = false;
  desk.value = undefined;
  target.value = "";
  reset(review ? "pending" : "requests");
  editingDraft.value = draft;
  run(async () => {
    await load();
    choose(row);
    await catalog();
  });
}
function start(type = "NEW", retry = false) {
  if (!leave()) return;
  if (
    type !== "NEW" &&
    target.value !== "" &&
    target.value !== form.value.targetTypeCd
  )
    target.value = "";
  if (type === "NEW" && !retry && view.value === "requests") {
    choose();
    gridApi?.redrawRows();
    return;
  }
  const original = { ...form.value };
  run(async () => {
    reset("requests");
    await load();
    if (type === "NEW" && !retry) choose();
    else
      choose({
        ...original,
        applyType: type,
        reqId: undefined,
        statusCd: "TEMP",
        baseId: retry ? original.baseId : original.reqId,
        rejectReason: undefined,
        processedDtm: undefined,
        applyDtm: undefined,
      });
    gridApi?.redrawRows();
    dirty.value = retry;
    if (type === "DELETE") {
      await getImpact();
      tab.value = "변경영향";
    }
  });
}
watch(
  () => [
    session.token,
    form.value.stdDivCd,
    form.value.reqId,
    view.value,
    edit.value,
  ],
  () => {
    if (session.token) catalog().catch((e) => (error.value = e.message));
  },
);
watch(
  () => form.value.stdDivCd,
  () => {
    if (form.value.applyType === "NEW") nameChecked.value = false;
  },
);
function verifyName() {
  const key = "wordNm";
  const f = form.value;
  run(async () => {
    const value = f[key].trim();
    const args = new URLSearchParams({
      stdDivCd: f.stdDivCd,
      targetTypeCd: kind.value,
      checkType: "WORD_NM",
      checkValue: value,
      engNm: f.engNm,
      wordNm: f.wordNm,
      excludeWordId: f.applyType === "NEW" ? "" : f.wordId!,
    });
    const res = await session.call(
      "standard/" + resource.value + "/duplicate-check?" + args,
    );
    if (
      f !== form.value ||
      value !== f[key].trim() ||
      f.stdDivCd !== args.get("stdDivCd")
    )
      return;
    nameChecked.value = !res.isDuplicate;
    if (res.isDuplicate)
      throw Error(
        res.message || itemName.value + "이 이미 등록되었거나 결재 중입니다.",
      );
    notify(itemName.value + "을 사용할 수 있습니다.");
  });
}
function discard() {
  const f = form.value;
  if (
    !f.reqId ||
    f.statusCd !== "TEMP" ||
    !confirm(
      (f.staged ? "신청서에 담은 ‘" : "임시저장한 ‘") +
        f.wordNm +
        "’ 항목을 삭제하시겠습니까? 작성 중인 일반 신청서에서도 이 항목이 빠집니다.",
    )
  )
    return;
  run(async () => {
    await session.call("sheets/drafts/" + f.reqId + "/delete", {
      applyDtm: f.applyDtm,
    });
    dirty.value = false;
    await load();
    await catalog();
    notify(f.staged ? "신청서에 담은 항목을 삭제했습니다." : "임시저장 항목을 삭제했습니다.");
  });
}
function save(state: string) {
  const f = form.value;
  run(async () => {
    if (f.applyType !== "DELETE" && !validate(f, state === "APPLIED"))
      throw Error(Object.values(errors.value).join("\n"));
    if (state === "APPLIED") {
      const messages = warnings(f, items.value);
      if (f.applyType === "DELETE") {
        const related = await getImpact();
        messages.push(
          "변경영향 " +
            related.totalImpactCount +
            "건 · 승인되면 표준 조회에서 제외됩니다.",
        );
      }
      if (
        messages.length &&
        !confirm(messages.join("\n") + "\n신청서에 추가하시겠습니까?")
      )
        return;
    }
    const result = await session.call(
      state === "TEMP"
        ? "standard/" + resource.value + "/apply"
        : "sheets/add/" + resource.value,
      {
        ...f,
        refWordId: f.wordId,
        statusCd: state,
      },
    );
    query.value = "";
    filter.value = "";
    page.value = 0;
    if (target.value !== "") target.value = kind.value;
    group.value = "";
    await load(result.reqId);
    await catalog();
    notify(
      state === "TEMP" ? "임시저장했습니다." : f.staged ? "신청서 항목을 수정했습니다." : "신청서 작성에 추가했습니다.",
    );
  });
}
function decide(action: string) {
  if (
    !confirm(
      (
        {
          APPROVE: form.value.stepType === "AGREE" ? "합의" : "승인",
          REJECT: "반려",
          WITHDRAW: "철회",
        } as Record<string, string>
      )[action] + " 처리하시겠습니까?",
    )
  )
    return;
  run(async () => {
    await session.call("approval/requests/" + selected.value + "/process", {
      action,
      rejectReason: reason.value,
      stepNo: form.value.myOrderSeq,
    });
    await load(selected.value);
    await catalog();
    notify("처리했습니다.");
  });
}
function differences(a: Row, b?: Row) {
  if (!b) return [];
  const fields: Record<string, string> = {
    wordNm: "이름",
    engNm: "영문명",
    engAbbrNm: "영문약어명",
    wordDesc: "설명",
    classYn: "분류어 여부",
    groupNm: "도메인그룹",
    infoType: "인포타입명",
    dataType: "자료형",
    length: "길이",
    scale: "소수점",
    values: "유효값",
    parts: "구성 단어",
    domainId: "도메인",
    classifiers: "분류어",
    parentId: "대응 단어",
    sources: "참조 코드",
    personal: "개인신용정보",
    mask: "마스킹",
    visible: "화면 사용",
    encrypt: "암호화 대상",
    category: "코드구분",
    codeType: "코드유형",
    storage: "저장형식",
    display: "표현형식",
    unit: "단위",
    minimum: "최소값",
    maximum: "최대값",
    systemNm: "시스템",
    dbNm: "데이터베이스",
    tableNm: "테이블",
    restrictClass: "분류어 제한",
  };
  const stringify = (v: any): string =>
    Array.isArray(v)
      ? v
          .map((x) =>
            typeof x === "string"
              ? items.value.find((w) => w.wordId === x)?.wordNm || "만료"
              : x.value + " " + x.name + " (" + x.start + " ~ " + x.end + ")",
          )
          .join(", ")
      : typeof v === "boolean"
        ? v
          ? "예"
          : "아니요"
        : String(v || "–");
  const x: Record<string, any> = { ...a, ...a.detail },
    y: Record<string, any> = { ...b, ...b.detail };
  for(const f of session.schemas[a.targetTypeCd]?.fields||[]){
    fields[f.id]=f.head;
    x[f.id]=a.detail.custom?.[f.id];
    y[f.id]=b.detail.custom?.[f.id];
  }
  return Object.keys(fields)
    .filter((k) => JSON.stringify(x[k]) !== JSON.stringify(y[k]))
    .map((k) => fields[k] + " · " + stringify(y[k]) + " → " + stringify(x[k]));
}
function showHistory(pageNo = 0) {
  run(async () => {
    const data = await session.call(
      "standard/" +
        resource.value +
        "/" +
        form.value.wordId +
        "/history?size=20&page=" +
        pageNo,
    );
    history.value = data.content;
    historyPage.value = pageNo;
    historyTotal.value = data.totalPages;
    tab.value = "변경이력";
  });
}
function download() {
  run(async () => {
    const blob = await session.call("export/" + view.value + "?" + params());
    const a = document.createElement("a");
    a.href = URL.createObjectURL(blob);
    a.download = views[view.value] + ".xlsx";
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 10000);
  });
}
onMounted(async () => {
  try {
    session.local = (await (await fetch("/api/v1/mode")).json()).data;
    if (session.local) login("writer");
  } catch {
    error.value = "서버 연결을 확인하세요.";
  } finally {
    initialized.value = true;
  }
});
</script>

<template>
  <div v-if="initialized && !session.token" class="signin">
    <form @submit.prevent="login(account, password)">
      <h1>MDM 표준관리</h1>
      <label
        >아이디<input autocomplete="username" v-model.trim="account" required
      /></label>
      <label
        >비밀번호<input
          type="password"
          autocomplete="current-password"
          v-model="password"
          required /></label
      ><button class="primary">로그인</button>
      <button v-if="session.local" type="button" @click="login('writer')">
        개발 계정 사용
      </button>
    </form>
  </div>
  <template v-if="session.token && session.role">
    <header>
      <div class="brand">
        <Layers :size="30" color="#3769d7" :stroke-width="2.6" />MDM
      </div>
      <nav>
        <button
          v-if="writer"
          :class="{ active: !batchOpen && view === 'requests' }"
          @click="open('requests')"
        >
          <FilePenLine />표준 신청
        </button>
        <button v-if="writer" :class="{ active: batchOpen }" @click="openBatch">
          <Table2 />표준 일괄 작업
        </button>
        <button
          v-if="session.canReview"
          :class="{ active: view === 'pending' }"
          @click="open('pending')"
        >
          <ListChecks />결재 대기
        </button>
        <button :class="{ active: view === 'words' }" @click="open('words')">
          <BookOpen />표준 조회
        </button>
        <Metadata
          ref="metadataPanel"
          v-if="writer || session.role === 'admin'"
          :key="session.token"
          @saved="!dirty && !board && search()"
        />
        <DatabaseDesk ref="databasePanel" :key="'database-'+session.token+session.role"/>
        <button v-if="session.role==='admin'" @click="run(async()=>{await toolsPanel?.config()})"><Settings/>관리자</button>
      </nav>
      <span class="dev">{{ session.local ? "개발 환경" : session.dept }}</span>
      <WorkspaceTools ref="toolsPanel" :key="session.token" @switch="login" @logout="logout"
        @database="databasePanel?.open()" @metadata="metadataPanel?.open()" />
      <button
        v-if="session.local"
        class="role"
        @click="login(writer ? 'reviewer' : 'writer')"
      >
        <UserRound />{{ writer ? "신청자" : "결재자"
        }}<span>{{ writer ? "결재자" : "신청자" }}로 전환</span>
      </button>
    </header>
    <SheetDesk
      v-if="desk"
      :review="desk.review"
      :initial="desk.id"
      @close="desk = undefined"
      @changed="!batchOpen && showBoard($event)"
      @edit="editLine"
    />
    <main :aria-busy="busy" :inert="busy">
      <WordBatch v-if="batchOpen" ref="batchPanel" @staged="staged" />
      <SheetBoard
        v-else-if="board"
        :key="session.token + view"
        :review="view === 'pending'"
        :revision="revision"
        :initial="preferred"
        @work="work()"
        @create="work(true)"
        @open="openDesk"
        @edit="editLine"
      />
      <template v-else>
        <div class="heading">
          <button v-if="view !== 'words'" @click="showBoard()">
            <ChevronLeft />{{
              view === "requests" ? "신청 현황" : "결재 대기 목록"
            }}
          </button>
          <h1>{{ views[view] }}</h1>
          <div class="kindbar">
            <button
              v-if="view !== 'words'"
              :class="{ chosen: target === '' }"
              @click="changeTarget('')"
            >
              전체</button
            ><button
              v-for="(label, key) in kinds"
              :class="{ chosen: target === key }"
              @click="changeTarget(key)"
            >
              {{ label }}
            </button>
          </div>
          <button v-if="view !== 'words'" class="primary" @click="openDesk()">
            <FileText />{{ view === "pending" ? "신청서 결재" : "신청서 작성" }}
          </button>
          <StandardReports v-if="view === 'words'" @open="openStandard" />
          <template v-else><span>데이터 표준관리</span><ChevronRight />{{ views[view] }}</template>
        </div>
        <section>
          <article class="list">
            <div class="bar">
              <h2>
                <ListChecks />{{
                  view === "requests"
                    ? "신청 항목"
                    : view === "words"
                      ? (["SYNONYM", "FORBIDDEN"].includes(catalogKind)
                          ? ""
                          : "표준") +
                        kinds[catalogKind] +
                        " 목록"
                      : "결재 항목"
                }}
              </h2>
              <b>{{ total.toLocaleString() }}건</b>
              <div class="end">
                <Bulk
                  v-if="view === 'requests'"
                  @saved="
                    target = '';
                    filter = '';
                    query = '';
                    group = '';
                    search();
                  "
                />
                <button @click="download" title="엑셀 다운로드">
                  <Download />엑셀</button
                ><button
                  v-if="writer && view !== 'pending'"
                  class="primary"
                  @click="start()"
                >
                  <Plus />신규
                </button>
              </div>
            </div>
            <form class="filters" @submit.prevent="search()">
              <select
                :value="session.standard"
                :aria-label="
                  view === 'words' ? '목록 필터' : '신청 목록 표준구분'
                "
                @change="changeListDivision"
              >
                <option value="">전체 표준구분</option>
                <option v-for="(label, code) in divisions" :value="code">
                  {{ label }}
                </option>
              </select>
              <select
                v-if="view === 'requests'"
                v-model="filter"
                aria-label="목록 필터"
                @change="search()"
              >
                <option value="">전체 신청상태</option>
                <option v-for="(label, code) in states" :value="code === 'TEMP' ? 'SAVED' : code">
                  {{ label }}
                </option>
              </select>
              <select
                v-if="['CODE', 'DOMAIN'].includes(target)"
                v-model="group"
                aria-label="그룹 필터"
                @change="search()"
              >
                <option value="">전체 유형</option>
                <option v-for="(v, k) in filters" :value="k">{{ v }}</option>
              </select>
              <div class="find">
                <Search /><input
                  v-model="query"
                  placeholder="항목명, 영문명, 약어, 인포타입 검색"
                  aria-label="검색어"
                />
              </div>
              <button class="dark">조회</button
              ><button
                type="button"
                title="검색 초기화"
                @click="
                  query = '';
                  filter = '';
                  group = '';
                  search();
                "
              >
                <RefreshCw />
              </button>
            </form>
            <AgGridVue
              class="grid"
              :theme="theme"
              :columnDefs="columns"
              :rowData="rows"
              :defaultColDef="{
                flex: 1,
                minWidth: 95,
                sortable: true,
                resizable: true,
              }"
              :rowHeight="41"
              :headerHeight="39"
              :getRowId="(p) => p.data.reqId!"
              :rowClassRules="{ picked: (p) => p.data?.reqId === selected }"
              :enableCellTextSelection="true"
              :ensureDomOrder="true"
              :localeText="{ noRowsToShow: '조회된 데이터가 없습니다.' }"
              @grid-ready="gridApi = $event.api"
              @sort-changed="anchor = null"
              @cell-clicked="selectCell"
            />
            <small class="copyHelp"
              >첫 셀 클릭 후 Shift + 끝 셀 클릭으로 범위 복사</small
            >
            <div class="pager">
              <button :disabled="page === 0" @click="search(page - 1)">
                <ChevronLeft /></button
              >{{ page + 1 }} / {{ Math.max(1, Math.ceil(total / 20))
              }}<button
                :disabled="(page + 1) * 20 >= total"
                @click="search(page + 1)"
              >
                <ChevronRight />
              </button>
            </div>
          </article>
          <article class="detail">
            <div class="bar">
              <h2>
                <FileText />{{
                  view === "words" ? kinds[kind] + " 상세" : "신청 상세"
                }}
              </h2>
              <div class="end" v-if="edit">
                <button v-if="form.reqId" @click="discard" :disabled="busy">
                  <Trash2 />{{ form.staged ? "항목 삭제" : "임시저장 삭제" }}
                </button>
                <button v-if="!form.staged" title="항목만 저장합니다" @click="save('TEMP')"><Save />임시저장</button
                ><button
                  class="primary"
                  :disabled="!canApply"
                  @click="save('APPLIED')"
                >
                  <Send />{{ form.staged ? "수정 저장" : "신청 추가" }}
                </button>
              </div>
              <div
                class="end"
                v-else-if="view === 'words' && selected && writer"
              >
                <button @click="start('UPDATE')"><SquarePen />수정 신청</button
                ><button @click="start('DELETE')"><Trash2 />삭제 신청</button>
              </div>
              <button
                class="end"
                v-else-if="
                  view === 'requests' && writer && form.statusCd === 'APPLIED'
                "
                @click="
                  form.sheetId ? openDesk(form.sheetId) : decide('WITHDRAW')
                "
              >
                신청 철회
              </button>
              <button
                class="end primary"
                v-else-if="
                  writer && ['REJECTED', 'WITHDRAWN'].includes(form.statusCd)
                "
                @click="
                  form.sheetId
                    ? openDesk(form.sheetId)
                    : start(form.applyType, true)
                "
              >
                수정 후 재신청
              </button>
            </div>
            <div v-if="!selected && view !== 'requests'" class="empty">
              <Inbox />선택한 항목이 없습니다.
            </div>
            <template v-else>
              <div class="tabs">
                <button
                  :class="{ on: tab === '기본속성' }"
                  @click="tab = '기본속성'"
                >
                  기본속성</button
                ><button
                  :disabled="
                    !form.wordId ||
                    (form.applyType === 'NEW' && form.statusCd !== 'APPROVED')
                  "
                  :class="{ on: tab === '변경영향' }"
                  @click="showImpact"
                >
                  변경영향</button
                ><button
                  :disabled="!form.wordId"
                  :class="{ on: tab === '변경이력' }"
                  @click="showHistory()"
                >
                  변경이력</button
                ><button
                  v-if="selected"
                  :class="{ on: tab === '결재내역' }"
                  @click="showTimeline"
                >
                  결재내역
                </button>
              </div>
              <ImpactPanel
                v-if="tab === '변경영향' && impact"
                :impact="impact"
                :name="form.wordNm"
                :kind="kind"
              />
              <div v-else-if="tab === '결재내역'" class="impactPanel">
                <DataTable
                  :title="
                    timeline.route[0]?.version
                      ? '워크플로우 v' +
                        timeline.route[0].version +
                        ' · 진행 단계와 담당자'
                      : '신청 당시 결재선과 현재 담당자'
                  "
                  :columns="[
                    '순서',
                    '구분',
                    '지정',
                    '현재',
                    '결정',
                    '처리시각',
                  ]"
                  :rows="
                    timeline.route.map((x) => [
                      x.step_no,
                      x.step_nm
                        ? x.step_nm +
                          ' · ' +
                          (
                            {
                              ANY: '1인',
                              ALL: '전원',
                              MAJORITY: '과반',
                            } as Record<string, string>
                          )[x.vote_rule]
                        : x.final_step
                          ? '승인'
                          : x.majority
                            ? '과반 검토'
                            : '전원 검토',
                      x.original_user,
                      x.owner_id,
                      (
                        {
                          APPROVE: x.step_type === 'AGREE' ? '합의' : '승인',
                          REJECT: '반려',
                          SKIP: '생략',
                        } as Record<string, string>
                      )[x.decision] || '–',
                      date(x.decided_at),
                    ])
                  "
                />
                <DataTable
                  title="처리 기록"
                  :columns="['시각', '처리자', '작업', '변경 내용']"
                  :rows="
                    timeline.events.map((x) => [
                      date(x.event_dtm),
                      x.actor,
                      actions[x.event_cd],
                      x.note,
                    ])
                  "
                />
                <p v-if="form.rejectReason" class="reason">
                  {{ form.rejectReason }}
                </p>
              </div>
              <div v-else-if="tab === '변경이력'" class="impactPanel">
                <DataTable
                  title="신청·변경 이력"
                  :columns="[
                    '논리명',
                    '물리명',
                    '약어',
                    '그룹',
                    '인포타입',
                    '유형',
                    '상태',
                    '신청자',
                    '신청일시',
                  ]"
                  :rows="
                    history.map((h) => [
                      h.wordNm,
                      h.engNm,
                      h.engAbbrNm,
                      h.detail.groupNm,
                      h.detail.infoType,
                      types[h.applyType],
                      states[h.statusCd],
                      h.applicantNm,
                      date(h.applyDtm),
                    ])
                  "
                />
                <p v-if="!history.length">이력이 없습니다.</p>
                <details
                  v-for="h in history"
                  :key="h.reqId"
                  class="historyDetail"
                >
                  <summary>
                    {{ date(h.applyDtm) }} · {{ types[h.applyType] }} ·
                    {{ states[h.statusCd] }} · {{ h.applicantNm }}
                  </summary>
                  <p>
                    처리자 {{ h.processor || "–" }}　{{
                      date(h.processedDtm)
                    }}　{{ h.rejectReason }}
                  </p>
                  <DataTable
                    title="변경 항목"
                    :columns="['항목', '변경 전', '변경 후']"
                    :rows="
                      (h.changedFields || []).map((c) => [
                        c.fieldNm,
                        display(c.beforeVal),
                        display(c.afterVal),
                      ])
                    "
                  />
                </details>
                <div class="pager" v-if="historyTotal > 1">
                  <button
                    :disabled="historyPage === 0"
                    @click="showHistory(historyPage - 1)"
                  >
                    이전</button
                  >{{ historyPage + 1 }} / {{ historyTotal
                  }}<button
                    :disabled="historyPage + 1 >= historyTotal"
                    @click="showHistory(historyPage + 1)"
                  >
                    다음
                  </button>
                </div>
              </div>
              <div
                v-else
                class="body"
                @input="
                  dirty = true;
                  errors = {};
                "
                @change="dirty = true"
              >
                <div class="meta">
                  <label
                    >표준구분<select
                      aria-label="신청 항목 표준구분"
                      v-model="form.stdDivCd"
                      @change="
                        session.selectDivision(form.stdDivCd);
                        form.detail.parts = [];
                        form.detail.sources = [];
                        form.detail.domainId = '';
                        form.detail.classifiers = [];
                        form.detail.parentId = '';
                      "
                      :disabled="!editable || form.applyType !== 'NEW'"
                    >
                      <option v-for="(d, k) in divisions" :value="k">
                        {{ d }}
                      </option>
                    </select></label
                  ><label
                    >표준대상<select
                      aria-label="표준대상"
                      :value="kind"
                      :disabled="
                        !editable || !!selected || form.applyType !== 'NEW'
                      "
                      @change="
                        changeKind(
                          ($event.target as HTMLSelectElement).value as Kind,
                        )
                      "
                    >
                      <option v-for="(v, k) in kinds" :value="k">
                        {{ v }}
                      </option>
                    </select></label
                  ><label
                    >신청유형<select
                      aria-label="신청유형"
                      :disabled="!edit || !!selected"
                      :value="form.applyType"
                      @change.stop="selectType"
                    >
                      <option v-for="(label, t) in types" :value="t">
                        {{ label }}
                      </option>
                    </select></label
                  >
                </div>
                <div class="subtitle">
                  {{ kinds[kind] }} 정보
                  <button v-if="editable && !alias && form.applyType !== 'DELETE'"
                    @click="referencesOpen = true; referenceDialog?.showModal()">
                    참조사전 검색
                  </button>
                  <button
                    v-if="editable && form.applyType === 'NEW' && !alias"
                    @click="
                      publicKeyword = form.wordNm;
                      publicRows = [];
                      publicTotal = 0;
                      publicError = '';
                      publicDialog?.showModal();
                    "
                  >
                    공공표준 검색</button
                  ><small><i>*</i> 필수 입력</small>
                </div>
                <div
                  class="line"
                  v-for="key in fields"
                  v-show="
                    key !== 'engNm' || kind !== 'SYNONYM'
                  "
                >
                  <label :for="key"
                    >{{ key === "wordNm" ? itemName : labels[key] }}
                    <i
                      v-if="
                        (key !== 'engNm' || isWord || kind === 'FORBIDDEN') &&
                        (key !== 'engAbbrNm' ||
                          wordLike ||
                          kind === 'TERM' ||
                          form.detail.parts.length > 0)
                      "
                      >*</i
                    ></label
                  >
                  <WordHint
                    :options="key === 'engAbbrNm' && editable && isWord ? abbrOptions : undefined"
                    @select-abbr="form.engAbbrNm = $event"
                    :checked="
                      key === 'wordNm' ? nameResult.matches : abbrResult.matches
                    "
                    :enabled="autoCheck()"
                    :row="form"
                    :field="key"
                    ><input
                      :id="key"
                      :aria-invalid="!!errors[key]"
                      :title="errors[key]"
                      v-model="form[key]"
                      :placeholder="
                        wordLike
                          ? hints[key]
                          : key === 'wordNm'
                            ? itemName + ' 입력'
                            : labels[key] + ' 입력'
                      "
                      :readonly="
                        !editable ||
                        (kind === 'TERM' && key !== 'wordNm') ||
                        ((key === 'wordNm' ||
                          (key === 'engAbbrNm' &&
                            ['DOMAIN', 'CODE'].includes(kind))) &&
                          form.applyType !== 'NEW')
                      "
                      @input="key === 'wordNm' && (nameChecked = false)"
                    />
                  </WordHint>
                  <button v-if="editable && kind==='TERM' && key==='wordNm'" :disabled="!form.wordNm.trim() || termSplit?.busy" @click="termSplit?.split()">분할</button>
                  <GenerateAbbr
                    v-if="editable && isWord && key === 'engNm'"
                    :row="form"
                    @error="error = $event"
                    @generated="form.engAbbrNm = $event"
                    @choices="abbrOptions = $event"
                  />
                  <button
                    v-if="
                      editable &&
                      alias &&
                      key === 'wordNm' &&
                      form.applyType === 'NEW'
                    "
                    :class="{ passed: nameChecked }"
                    :disabled="!form[key].trim()"
                    @click="verifyName()"
                  >
                    <Check v-if="nameChecked" />{{
                      nameChecked ? "확인완료" : "중복확인"
                    }}
                  </button>
                </div>
                <TermSplit v-if="editable && kind==='TERM'" ref="termSplit" :items="items" :form="form"
                  @changed="dirty=true; errors={}" @added="items.push($event)" />
                <div class="line" v-if="isWord">
                  <label>분류어 여부</label
                  ><label v-for="opt in ['Y', 'N']" class="radio"
                    ><input
                      type="radio"
                      :disabled="!editable"
                      v-model="form.classYn"
                      :value="opt"
                    />{{ opt === "Y" ? "예" : "아니요" }}</label
                  >
                </div>
                <div class="line">
                  <label for="description"
                    >설명 <i v-if="kind !== 'SYNONYM'">*</i></label
                  ><textarea
                    id="description"
                    :aria-invalid="!!errors.wordDesc"
                    :title="errors.wordDesc"
                    v-model="form.wordDesc"
                    :readonly="!editable"
                    placeholder="의미와 사용 기준을 입력하세요."
                    maxlength="2000"
                  />
                </div>
                <AttributesForm
                  :errors="errors"
                  :form="form"
                  :items="items"
                  :editable="editable"
                  @changed="dirty = true"
                  @error="error = $event"
                />
                <p
                  v-if="autoCheck()"
                  class="hint"
                  role="status"
                  :data-check="wordStatus.state"
                  :style="{
                    color: ['failed', 'duplicate'].includes(wordStatus.state)
                      ? '#af3034'
                      : wordStatus.state === 'available'
                        ? '#157557'
                        : undefined,
                  }"
                >
                  <template v-if="wordStatus.state === 'checking'"
                    >중복 확인 중…</template
                  >
                  <template v-else-if="wordStatus.state === 'available'"
                    >사용 가능한 {{ checkLabel }}입니다.</template
                  >
                  <template v-else-if="wordStatus.state === 'failed'"
                    >중복 확인 실패 · {{ wordStatus.message }}
                    <button
                      @click="
                        refreshName();
                        refreshAbbr();
                      "
                    >
                      다시 시도
                    </button></template
                  >
                  <template v-else-if="wordStatus.state === 'duplicate'">{{
                    wordStatus.message
                  }}</template>
                  <template v-else
                    >{{ checkLabel }}을 입력하면 중복을 자동으로
                    확인합니다.</template
                  >
                </p>
                <p class="hint" v-else-if="edit && !canApply">
                  {{ itemName }} 중복확인 후 신청할 수 있습니다.
                </p>
                <div
                  v-if="
                    form.applyType === 'UPDATE' && form.statusCd !== 'APPROVED'
                  "
                  class="comparison"
                >
                  <div class="subtitle">변경 전후 비교</div>
                  <p
                    v-for="change in differences(
                      form,
                      items.find((r) => r.reqId === form.baseId),
                    )"
                  >
                    {{ change }}
                  </p>
                  <small v-if="!items.some((r) => r.reqId === form.baseId)"
                    >원본이 변경되었거나 만료되었습니다.</small
                  >
                </div>
                <div class="subtitle">처리 정보</div>
                <dl>
                  <dt>신청상태</dt>
                  <dd>
                    <span v-if="selected" :class="['status', form.staged ? 'STAGED' : form.statusCd]">{{
                      states[form.staged ? "STAGED" : form.statusCd]
                    }}</span><span v-else>작성 중</span>
                    <small v-if="form.staged"> 신청서 제출 후 결재가 시작됩니다.</small>
                  </dd>
                  <dt>신청자</dt>
                  <dd>
                    {{ form.applicantNm || session.name }}
                    <small>· {{ form.applicantDeptNm || session.dept }}</small>
                  </dd>
                  <dt>신청일시</dt>
                  <dd>{{ date(form.applyDtm) }}</dd>
                  <dt>처리일시</dt>
                  <dd>{{ date(form.processedDtm) }}</dd>
                </dl>
                <p v-if="form.rejectReason" class="reason">
                  반려 사유 · {{ form.rejectReason }}
                </p>
                <p
                  v-if="view === 'pending' && form.stepName"
                  style="color: #2455aa; font-weight: 600"
                >
                  {{ form.myOrderSeq }}단계 · {{ form.stepName }} ·
                  {{
                    form.voteRule === "ANY"
                      ? "후보 1인 결정"
                      : form.voteRule === "ALL"
                        ? "전원 동의"
                        : "과반 동의"
                  }}
                </p>
                <div v-if="view === 'pending' && form.sheetId" class="review">
                  <button class="primary" @click="openDesk(form.sheetId)">
                    신청서 #{{ form.sheetId }} 결재
                  </button>
                </div>
                <div v-else-if="view === 'pending'" class="review">
                  <input
                    placeholder="반려 시 사유를 입력하세요."
                    v-model="reason"
                    maxlength="500"
                    @input.stop
                    @change.stop
                  /><button @click="decide('REJECT')">반려</button
                  ><button class="primary" @click="decide('APPROVE')">
                    {{ form.stepType === "AGREE" ? "합의" : "승인" }}
                  </button>
                </div>
              </div>
            </template>
          </article>
        </section>
      </template>
    </main>
    <dialog ref="picker" class="lookup">
      <div class="bar">
        <h2>{{ kinds[kind] }} {{ types[nextType] }} 대상 선택</h2>
        <button class="end" @click="picker?.close()">닫기</button>
      </div>
      <p>{{ divisions[form.stdDivCd] }} · 승인된 항목 {{ options.length }}건</p>
      <input
        class="searchBox"
        v-model="findExisting"
        placeholder="이름, 영문명, 약어, 인포타입 검색"
      />
      <DataTable
        title="변경 대상"
        :columns="[
          '이름',
          '영문명',
          '영문약어',
          '도메인그룹',
          '인포타입',
          '설명',
        ]"
        :rows="
          options.map((r) => [
            r.wordNm,
            r.engNm,
            r.engAbbrNm,
            r.detail.groupNm,
            r.detail.infoType,
            r.wordDesc,
          ])
        "
        selectable
        @pick="(i) => useExisting(options[i])"
      />
    </dialog>
    <dialog ref="referenceDialog" style="width:min(1080px,94vw)" @close="referencesOpen=false">
      <References v-if="referencesOpen" :row="form" @close="referenceDialog?.close()" />
    </dialog>
    <dialog ref="publicDialog">
      <div class="bar">
        <h2>공공표준 검색</h2>
        <button class="end" @click="publicDialog?.close()">닫기</button>
      </div>
      <form class="filters" @submit.prevent="publicSearch()">
        <input v-model="publicKeyword" required placeholder="검색어" /><button
          class="primary"
        >
          검색
        </button>
      </form>
      <p>{{ searching ? "조회 중…" : publicError }}</p>
      <div class="bar" v-if="publicTotal">
        총 {{ publicTotal }}건 · {{ publicPage + 1 }} /
        {{ Math.ceil(publicTotal / 20) }}쪽
        <button
          class="end"
          :disabled="!publicPage"
          @click="publicSearch(publicPage - 1)"
        >
          이전</button
        ><button
          :disabled="(publicPage + 1) * 20 >= publicTotal"
          @click="publicSearch(publicPage + 1)"
        >
          다음
        </button>
      </div>
      <button
        class="option"
        v-for="p in publicRows"
        @click="
          form.wordNm = p.name;
          if(kind!=='TERM'){ form.engNm = p.eng; form.engAbbrNm = p.abbr; }
          form.wordDesc = p.description;
          nameChecked = false;
          dirty = true;
          publicDialog?.close();
        "
      >
        {{ p.name }} · {{ p.abbr }} {{ p.eng }}
        <small>{{ p.description }}</small>
      </button>
    </dialog>
  </template>
  <div v-if="error || msg" role="alert" class="toast" :class="{ error }">
    <CheckCircle2 v-if="!error" />{{ error || msg
    }}<button
      @click="
        error = '';
        msg = '';
      "
    >
      <X />
    </button>
  </div>
</template>
