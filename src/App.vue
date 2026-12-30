<script setup lang="ts">
import DeletionImpacts from "./DeletionImpacts.vue";
import CustomColumnToggle from "./CustomColumnToggle.vue";
import DeletionCheck from "./DeletionCheck.vue";
import { dbTitles, type Page, type Destination, type PageControl } from "./workTabs";
import StageButton from "./StageButton.vue";
import StandardCheck from "./StandardCheck.vue";
import WordBatch from "./WordBatch.vue";
import SheetBoard from "./SheetBoard.vue";
import SheetDesk from "./SheetDesk.vue";
import GenerationDesk from "./GenerationDesk.vue";
import DatabaseDesk from "./DatabaseDesk.vue";
import AdminWorkspace from "./AdminWorkspace.vue";
import DataTable from "./DataTable.vue";
import ImpactPanel from "./ImpactPanel.vue";
import StandardReports from "./StandardReports.vue";
import {active} from "./customFields";
import { computed, ref, onMounted, onActivated, onDeactivated, onUnmounted, watch } from "vue";
import { AgGridVue } from "ag-grid-vue3";
import {domainRows, domainKey, groupHeading, domainNameCell, type DomainNode} from "./domainTree";
import "./domainTree.css";
import { requestName } from "./catalog";
import {
  themeQuartz,
  type ColDef,
  type CellClickedEvent,
  type ICellRendererParams,
  type GridApi,
} from "ag-grid-community";
import {
  ListChecks,
  Search,
  Plus,
  Download,
  RefreshCw,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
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
import EntryFields from "./EntryFields.vue";
import CatalogSummary from "./CatalogSummary.vue";
import CustomSection from "./CustomSection.vue";
import CatalogFilters from "./CatalogFilters.vue";
import {emptySearch,highlightCells,type Criteria} from "./catalogSearch";
import AttributesForm from "./AttributesForm.vue";
import {entryErrors} from "./entryValidation";
const entryFields=ref<InstanceType<typeof EntryFields>>();
import TermSplit from "./TermSplit.vue";
const termSplit=ref<InstanceType<typeof TermSplit>>();

import { useSession } from "./session";
import Dashboard from "./Dashboard.vue";
const props=defineProps<{page:Page;initial?:Destination}>();
const emit=defineEmits<{navigate:[key:Page,destination?:Destination]; register:[page:PageControl]; back:[]; inbox:[]}>();
const pageActive=ref(true);
const home=props.page==="home";
const adminOpen=props.page.startsWith("admin:");
const database=props.page in dbTitles;
const family=props.page==="TABLE"||props.page==="COLUMN"||props.page==="OTHER"?props.page:"";
const boardPanel=ref<InstanceType<typeof SheetBoard>>();
const dashboard = ref<InstanceType<typeof Dashboard>>();
const dbDesk = ref<InstanceType<typeof DatabaseDesk>>();
const mainArea=ref<HTMLElement>();
type View = "requests" | "words" | "pending";
import Bulk from "./Bulk.vue";

import {
  type Kind,
  type Row,
  type Entry,
  type Impact,
  attributes,
  kinds,
  codeTypes,
  resources,
  warnings,
} from "./catalog";
const criteria=ref(emptySearch());
const searchVersion=ref(0);
const renderer=computed(()=>highlightCells(criteria.value));
function applyCriteria(s:Criteria & {group:string;initial:string}){
  criteria.value={field:s.field,keyword:s.keyword,rules:s.rules};
  group.value=s.group;
  initial.value=s.initial;
  if(s.initial && /[a-z0-9]/i.test(s.initial))initialsExpanded.value=true;
  search();
}
const initial = ref("");
const initialsExpanded = ref(false);
function resetCatalogSearch() {
  criteria.value=emptySearch();
  searchVersion.value++;
  initial.value = "";
  initialsExpanded.value = false;
}
const initialGroups = ["ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ", "abcdefghijklmnopqrstuvwxyz", "0123456789"];
const target = ref<Kind | "">(props.initial?.category??(props.page==="words"?"WORD":""));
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
    ? Object.fromEntries(session.groupsFor(session.standard).map((g) => [g, g]))
    : target.value === "CODE"
      ? { COMMON: "공통코드", INDIVIDUAL: "개별코드", ...codeTypes }
      : {},
);
const itemName = computed(() =>
  wordLike.value ? "단어명" : kind.value === "TERM" ? "용어명" : "도메인명",
);
const resource = computed(() => resources[kind.value]);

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
    resetCatalogSearch();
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
    resetCatalogSearch();
    target.value = result.kind;
    group.value = filter.value = query.value = "";
    page.value = result.listPage;
    await load(result.reqId);
    if (selected.value !== result.reqId) {
      choose();
      throw Error("표준 목록이 변경되었습니다. 통합검색에서 다시 조회하세요.");
    }
    requestAnimationFrame(()=>gridApi?.ensureIndexVisible(gridRows.value.findIndex(r => r.reqId === result.reqId)));
  });
}
let version = 0;
const loadingCatalog=ref(false);
async function catalog() {
  const v = ++version;
  loadingCatalog.value=true;
  try {
    await readCatalog(v);
  } finally {
    if(v===version)loadingCatalog.value=false;
  }
}
async function readCatalog(v:number){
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
const adminPanel=ref<InstanceType<typeof AdminWorkspace>>();
const views = {
  requests: "표준 신청",
  words: "표준 조회",
  pending: "결재 대기",
};
const divisions = computed(() => session.divisions);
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
function display(v: unknown) {
  return v == null
    ? "–"
    : typeof v === "object"
      ? JSON.stringify(v)
      : String(v);
}
const states: Record<string, string> = {
  TEMP: "임시저장",
  STAGED: "신청대기",
  IN_REVIEW: "검토중",
  EXPIRED: "만료",
  APPLIED: "신청",
  APPROVED: "승인",
  REJECTED: "반려",
  WITHDRAWN: "철회",
};
const itemFilters = { SAVED: "임시저장", IN_PROGRESS: "신청중", REJECTED: "반려" };
function statusLabel(code: string) {
  if (view.value === "requests" && (code === "APPLIED" || code === "IN_REVIEW"))
    return itemFilters.IN_PROGRESS;
  return states[code];
}
const types: Record<string, string> = {
  NEW: "신규",
  UPDATE: "수정",
  DELETE: "삭제",
};
const view = ref<View>(props.page==="words"?"words":props.page==="pending"?"pending":"requests"),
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

const empty = (): Row => ({
  targetTypeCd: catalogKind.value,
  detail: attributes(catalogKind.value),
  wordNm: "",
  engNm: "",
  engAbbrNm: "",
  classYn: "N",
  stdDivCd: session.requestDivision,
  wordDesc: "",
  statusCd: "TEMP",
  applyType: "NEW",
});
const form = ref<Row>(empty());
const additional = ref<import("./catalog").InfoType[]>([]);
watch(form,()=>{additional.value=[];},{flush:"sync"});

const nameChecked = ref(false);
const writer = computed(() => session.canRequest);
watch(()=>session.accessVersion,()=>{
  if(!session.token||busy.value)return;
  if(home&&pageActive.value)dashboard.value?.refresh();
  if(props.page==="requests"||props.page==="pending")revision.value++;
});
const edit = computed(
  () => writer.value && view.value === "requests" && form.value.statusCd === "TEMP" && (!form.value.reqId||session.requestDivisions.includes(form.value.stdDivCd)),
);
const editable = computed(
  () => edit.value && form.value.applyType !== "DELETE",
);

const canApply = computed(
  () =>
    edit.value &&
    (form.value.applyType === "DELETE" ||
      (!alias.value
        ? entryFields.value?.available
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
const deleting=ref(false);
const deletionImpacts=ref<InstanceType<typeof DeletionImpacts>>();
const deletions=ref(new Map<string,Row>());
const canDeleteMany=computed(()=>view.value==="words" && writer.value &&
  ["WORD","TERM","DOMAIN","CODE"].includes(target.value) &&
  (!session.standard || session.requestDivisions.includes(session.standard)));
function stopDeletion(){
  deleting.value=false;
  deletions.value.clear();
  anchor=null;
}
watch([view,target,()=>session.standard,()=>session.token,canDeleteMany],stopDeletion);
function allowedDeletion(r:Row){
  return !!r.reqId && session.requestDivisions.includes(r.stdDivCd);
}
function marked(r:Row){return deletions.value.has(r.reqId!);}
function toggleDeletions(list:Row[]){
  if(!deleting.value||busy.value)return;
  const eligible=list.filter(allowedDeletion);
  const remove=eligible.every(marked);
  for(const row of eligible){
    if(remove)deletions.value.delete(row.reqId!);
    else deletions.value.set(row.reqId!,row);
  }
  error.value="";
  gridApi?.redrawRows();
}
const checkParams={
  pageRows:()=>rows.value,allowed:allowedDeletion,selected:marked,toggle:toggleDeletions
};
const deletionColumn:ColDef<Row>={
  colId:"deletion",headerName:"선택",pinned:"left",sortable:false,resizable:false,
  minWidth:44,maxWidth:44,cellClass:"deletionCheck",
  headerComponent:DeletionCheck,headerComponentParams:checkParams,
  cellRenderer:DeletionCheck,cellRendererParams:checkParams,
  suppressKeyboardEvent:e=>e.event.key===" " && e.event.target instanceof HTMLInputElement
};
function clearDeletions(){
  deletions.value.clear();
  gridApi?.redrawRows();
  error.value="";
}
function stageDeletions(){
  const ids=Array.from(deletions.value.keys());
  if(!canDeleteMany.value||!ids.length||!deleting.value||!deletionImpacts.value?.ready)return;
  const remaining=deletionImpacts.value.remaining.length;
  const hint=remaining?"선택하지 않은 참조 표준 "+remaining+"건이 있습니다. 제출 전 참조 해제 또는 함께 삭제 신청이 필요합니다.\n":"";
  if(!confirm(hint+"선택한 표준 "+ids.length+"건을 삭제 신청으로 신청대기에 추가할까요?\n신청서를 제출하고 최종 승인되면 표준 조회에서 제외됩니다."))return;
  run(async()=>{
    const result=await session.call("sheets/stage-deletions/mixed",ids);
    stopDeletion();
    notify("삭제 신청 "+result.count+"건을 신청대기에 추가했습니다. 표준 신청에서 신청서를 작성하세요.");
  });
}
const showSummary = computed(() => view.value === "words");
const expandedKinds = ref(new Set<Kind>());
const customColumns = computed<ColDef<Row>[]>(() =>
  active(session.schemas[catalogKind.value]).map(f => ({
    headerName: f.head, colId: "custom-" + f.id, minWidth: 130,
    valueGetter: p => p.data?.detail.custom?.[f.id] ?? "",
  })),
);
const showCustom = computed(() => view.value === "words" && customColumns.value.length > 0 &&
  expandedKinds.value.has(catalogKind.value));
function toggleCustomColumns() {
  if (!customColumns.value.length) return;
  anchor = null;
  const key = catalogKind.value;
  if (expandedKinds.value.has(key)) expandedKinds.value.delete(key);
  else expandedKinds.value.add(key);
}
const customToggle: ColDef<Row> = {
  colId:"customToggle", headerName:"", pinned:"right", lockPinned:true, lockPosition:"right",
  width:36, minWidth:36, maxWidth:36, sortable:false, resizable:false, suppressMovable:true,
  headerClass:"customToggleHeader", headerComponent:CustomColumnToggle,
  headerComponentParams:{ expanded:()=>showCustom.value, available:()=>!!customColumns.value.length, toggle:toggleCustomColumns },
  suppressHeaderKeyboardEvent:({event})=>{
    if(event.key!=="Enter" && event.key!==" ")return false;
    event.preventDefault();
    toggleCustomColumns();
    return true;
  },
};
function revealCustomColumns() {
  if (!showCustom.value) return;
  requestAnimationFrame(()=>{
    if (showCustom.value && gridApi && !gridApi.isDestroyed())
      gridApi.ensureColumnVisible(customColumns.value[0].colId!, "start");
  });
}
const domainList=computed(()=>view.value==="words"&&target.value==="DOMAIN");
const treeView=computed(()=>domainList.value&&!deleting.value);
const expandedDomains=ref(new Set<string>());
const collapsedBranches=ref(new Set<string>());
function domainType(r:Row){
  return session.domainGroups.find(g=>g.name===r.detail.groupNm&&session.domainLinks[r.stdDivCd]?.includes(g.id))?.type;
}
function toggleBranch(key:string){
  anchor=null;
  const branches=collapsedBranches.value;
  if(branches.has(key))branches.delete(key);
  else branches.add(key);
}
const renderHeading=(p:ICellRendererParams<DomainNode>)=>groupHeading(p,toggleBranch,divisions.value);
const gridRows=computed<DomainNode[]>(()=>treeView.value
  ? domainRows(rows.value,expandedDomains.value,selected.value,domainType,collapsedBranches.value) : rows.value);
const isHeading=({rowNode}:{rowNode:{data?:DomainNode}})=>{
  const level=rowNode.data?.tree?.level;
  return level==="type"||level==="group";
};
function pickedRow({data}:{data?:DomainNode}){
  if(!data)return false;
  if(deleting.value)return marked(data);
  if(data.tree?.level==="name")return !data.tree.expanded&&data.tree.source.reqId===selected.value;
  return data.reqId===selected.value;
}
const columns = computed<ColDef<Row>[]>(
  () =>
    [
      ...(deleting.value?[deletionColumn]:[]),
      ...(treeView.value ? [] : [{
        headerName: "표준구분",
        field: "stdDivCd",
        pinned: showCustom.value ? "left" : null,
        valueFormatter: (p:{value:string}) => divisions.value[p.value],
        minWidth: 112,
      }]),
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
        headerName: target.value === "CODE" && view.value === "words" ? "도메인명"
          : target.value && target.value !== "CODE" ? kinds[target.value] + "명" : "항목명",
        field: "wordNm",
        ...(view.value!=="words" ? {valueFormatter:({data}:{data?:Row})=>data?requestName(data):""} : {}),
        ...(treeView.value ? {minWidth:190,cellRenderer:(p:ICellRendererParams<DomainNode>)=>domainNameCell(p,renderer.value)} : {}),
        pinned: showCustom.value ? "left" : null,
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
                    minWidth:treeView.value?150:118,
                    ...(treeView.value ? {valueFormatter:({data,value}:{data?:DomainNode;value:string})=>
                      data?.tree?.level==="name" && data.tree.count>1 ? "인포타입 "+data.tree.count+"개" : value} : {}),
                  },
                ]),
            { headerName: "영문약어명", field: "engAbbrNm", minWidth: 103 },
            ...(catalogKind.value === "WORD" ? [{
              headerName: "분류어", field: "classYn", minWidth: 84,
              headerClass: "classifierHeader",
              cellClass: "classifierCell",
              valueFormatter: ({ value }: { value: string }) => value === "Y" ? "분류" : "",
              cellRenderer: ({ value }: { value: string }) =>
                value === "Y" ? '<span class="classifierBadge">분류</span>' : "",
            }] : []),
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
              valueFormatter: (p: any) => statusLabel(p.value),
              minWidth: 112,
              cellRenderer: (p: any) => {
                const el = document.createElement("span");
                el.className = "status " + p.value;
                el.textContent = statusLabel(p.value);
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
      ...(showCustom.value ? customColumns.value : []),
      ...(view.value === "words" ? [customToggle] : []),
    ] as ColDef<Row>[],
);
let timer: number;
let anchor: { row: number; col: number } | null = null;
let gridApi: GridApi<Row> | undefined;
function selectCell(e: CellClickedEvent<Row>) {
  if (busy.value || e.rowIndex === null || e.column.getColId()==="customToggle") return;
  if(deleting.value){
    if(e.data && !(e.event?.target instanceof HTMLInputElement))toggleDeletions([e.data]);
    return;
  }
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
  const tree=(e.data as DomainNode|undefined)?.tree;
  if(tree?.level==="name"){
    if(!leave())return;
    if(tree.expanded)expandedDomains.value.delete(tree.key);
    else expandedDomains.value.add(tree.key);
    choose(tree.source);
    return;
  }
  if (e.data?.reqId !== selected.value && leave()) {
    choose(tree?.source??e.data);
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
const generationOpen=props.page==="generation";
const generationPanel=ref<InstanceType<typeof GenerationDesk>>();
const checkOpen=props.page==="check";
const batchOpen=props.page==="batch";
const batchPanel=ref<InstanceType<typeof WordBatch>>();
function staged(id: string) {
  desk.value = { review: false, id };
}
function leave() {
  if(adminOpen)return adminPanel.value?.leave()??true;
  if(generationOpen)return generationPanel.value?.leave()??true;
  if(database)return dbDesk.value?.canLeave()??true;
  if(batchOpen)return batchPanel.value?.leave()??true;
  return !dirty.value || window.confirm("저장하지 않은 변경사항을 버릴까요?");
}
function choose(r?: Row) {
  mainArea.value?.querySelector(".detail .body")?.scrollTo(0, 0);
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
    keyword: view.value==="words" ? criteria.value.keyword : query.value.trim(),
    ...(view.value==="words" ? {
      searchField:criteria.value.field,
      conditions:criteria.value.rules.length ? JSON.stringify(criteria.value.rules) : "",
    } : {}),
    initial: initial.value,
    targetTypeCd: target.value.trim(),
    groupFilter: group.value,
    stdDivCd: session.standard,
    statusCd: view.value === "requests" ? filter.value || "ACTIVE_ITEMS" : "",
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
    endpoint + "?" + params() + "&page=" + page.value +
      (domainList.value ? "&domainTree=true"+(id?"&focus="+encodeURIComponent(id):"") : ""),
  );
  if (version !== listVersion) return;
  rows.value = data.content;
  if(domainList.value){
    collapsedBranches.value.clear();
    page.value=data.pageIndex;
    const focus=rows.value.find(r=>r.reqId===id);
    if(focus)expandedDomains.value.add(domainKey(focus));
  }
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
    if (!session.token || board.value || busy.value || desk.value || !["words","editor","pending"].includes(props.page)) return;
    if(target.value==="DOMAIN" && !session.groupsFor(session.standard).includes(group.value))group.value="";
    page.value = 0;
    const keep = dirty.value || (edit.value && !selected.value);
    if (keep && !dirty.value && !selected.value)
      form.value.stdDivCd = session.requestDivision;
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
const board = ref(props.page==="requests"||props.page==="pending"),
  revision = ref(0),
  preferred = ref<number | string | undefined>(props.initial?.preferred);
const editingDraft = ref<string>();
function showBoard(id?: number | string) {
  if(props.page==="editor"){
    emit("navigate","requests",id?{preferred:id}:undefined);
    return;
  }
  editingDraft.value = undefined;
  if (!leave()) return;
  dirty.value = false;
  preferred.value = id;
  board.value = true;
  revision.value++;
}
function work() {
  board.value = false;
  gridApi = undefined;
  reset(view.value);
  run(async () => {
    await load();
  });
}
function reset(v: View) {
  stopDeletion();
  resetCatalogSearch();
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
const desk = ref<{ review: boolean; id?: number | string; itemIds?:string[] }>();
function openDesk(id?: number | string,itemIds?:string[]) {
  if (!leave()) return;
  dirty.value = false;
  desk.value = {
    review: view.value === "pending",
    id: itemIds ? undefined : id ?? editingDraft.value,
    itemIds,
  };
}
function editLine(row: Row, draft?: string) {
  if(props.page!=="editor" && props.page!=="pending"){
    desk.value=undefined;
    emit("navigate","editor",{row,draft});
    return;
  }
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
  if(props.page==="words"){
    emit("navigate","editor",{row:{...form.value},operation:type,category:catalogKind.value});
    return;
  }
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
    if (session.token && ["words","editor","pending"].includes(props.page)) catalog().catch((e) => (error.value = e.message));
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
      (f.staged ? "신청대기 중인 ‘" : "임시저장한 ‘") +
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
    notify(f.staged ? "신청대기 항목을 삭제했습니다." : "임시저장 항목을 삭제했습니다.");
  });
}
function save(state: string) {
  const f = form.value;
  run(async () => {
    const extra=additional.value;
    if(extra.length){
      if(f.targetTypeCd!=="DOMAIN"||f.applyType!=="NEW"||f.reqId||f.baseId)
        throw Error("신규 그룹도메인에서만 인포타입을 추가할 수 있습니다.");
      extra.forEach((t,i)=>{
        if(!Number.isInteger(t.length)||t.length<1||!Number.isInteger(t.scale)||t.scale<0||t.scale>=t.length)
          throw Error((i+2)+"번째 인포타입의 데이터길이와 소수점길이를 확인하세요.");
      });
    }
    errors.value = f.applyType === "DELETE" ? {} : entryErrors(f,state === "APPLIED",items.value);
    if (Object.keys(errors.value).length)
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
    const result = extra.length
      ? (await session.call("sheets/domain-types",{domain:f,additional:extra,stage:state==="APPLIED"})).items[0]
      : await session.call(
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
    if (state === "APPLIED") {
      // The queue lives on the sheet board. Keep the just-added item editable in the detail pane.
      await load(undefined, true);
      choose({...result, staged: true});
    } else {
      await load(result.reqId);
    }
    await catalog();
    notify(
      (extra.length ? "인포타입 "+(extra.length+1)+"건을 " : "")+
      (state === "TEMP" ? "임시저장했습니다." : f.staged ? "신청서 항목을 수정했습니다." : "신청대기에 추가했습니다."),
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
    codeSources: "개별코드 연결",
    restrictClass: "분류어 제한",
  };
  const stringify = (v: any): string =>
    Array.isArray(v)
      ? v
          .map((x) =>
            typeof x === "string"
              ? items.value.find((w) => w.wordId === x)?.wordNm || "만료"
              : "codeId" in x ? [x.tableNm,x.columnNm,x.codeId].join(" / ")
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
function activate(destination?:Destination){
  if(home){dashboard.value?.refresh();return;}
  if(database&&destination?.system){dbDesk.value?.open(false,destination.system);return;}
  if(props.page==="editor"&&destination?.row){
    if(!destination.operation){editLine(destination.row,destination.draft);return;}
    target.value=destination.category??"";
    reset("requests");
    const original=destination.row,type=destination.operation;
    run(async()=>{
      await load();
      if(type==="NEW")choose();
      else choose({...original,applyType:type,reqId:undefined,statusCd:"TEMP",baseId:original.reqId,
        rejectReason:undefined,processedDtm:undefined,applyDtm:undefined});
      if(type==="DELETE"){await getImpact();tab.value="변경영향";}
    });
    return;
  }
  if(props.page==="words"&&destination?.category){changeTarget(destination.category);return;}
  if(board.value){
    if(destination?.status!==undefined)boardPanel.value?.filterStatus(destination.status);
    preferred.value=destination?.preferred;
    revision.value++;
  }
}
onMounted(()=>{
  const working=()=>Boolean(busy.value || dbDesk.value?.busy || adminPanel.value?.pending ||
    batchPanel.value?.busy || generationPanel.value?.busy);
  emit("register",{busy:working,leave:()=>!working()&&leave(),activate,
    databaseContext:database?()=>dbDesk.value?.context():undefined});
  if(props.page==="editor"&&props.initial?.row){activate(props.initial);return;}
  if(props.page==="words"||props.page==="editor")run(async()=>{
    await load();
    if(props.page==="editor")choose();
  });
});
onActivated(()=>{pageActive.value=true;});
onDeactivated(()=>{pageActive.value=false;});
onUnmounted(()=>clearTimeout(timer));
</script>

<template>
  <template v-if="session.token && session.role">
    <SheetDesk
      v-if="desk"
      :review="desk.review"
      :initial="desk.id"
      :item-ids="desk.itemIds"
      @close="desk = undefined"
      @changed="!batchOpen && showBoard($event)"
      @edit="editLine"
    />
    <AdminWorkspace v-if="adminOpen && session.canAdmin" ref="adminPanel" :initial-tab="props.page.slice(6)"
      @navigate="emit('navigate',`admin:${$event}`)" @back="emit('back')"/>
    <main v-else ref="mainArea" :aria-busy="busy" :inert="busy">
      <Dashboard v-if="home" ref="dashboard"
        @standard="emit('navigate','words',{category:$event})" @requests="emit('navigate','requests',{status:$event})"
        @pending="emit('navigate','pending')" @inbox="emit('inbox')"
        @schemas="emit('navigate','db',{system:$event})" @sync="emit('navigate','sync')" @batch="emit('navigate','batch')" />
      <DatabaseDesk v-else-if="database" embedded inventory ref="dbDesk" :key="session.canAdmin?'admin':session.accessVersion"
        @profiles="emit('navigate','admin:DB연결정보 관리')"
        :initial-system="props.initial?.system" :initial-history="props.page==='sync'" :initial-family="family"
        :initial-id="props.initial?.databaseId" :initial-scope="props.initial?.scope" />
      <GenerationDesk v-else-if="generationOpen" ref="generationPanel" />
      <StandardCheck v-else-if="checkOpen" :active="true" />
      <WordBatch v-else-if="batchOpen" ref="batchPanel" @staged="staged" />
      <SheetBoard
        v-else-if="board"
        :key="session.token + view"
        :review="view === 'pending'"
        :revision="revision"
        :initial="preferred"
        ref="boardPanel" :initial-status="props.initial?.status"
        @work="work()"
        @create="emit('navigate','editor')"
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
              <b :title="domainList ? '표준사전과 도메인그룹별 도메인명 기준' : undefined">{{ total.toLocaleString() }}건</b>
              <div v-if="deleting" class="end">
                <button @click="stopDeletion"><X/>취소</button>
                <button class="primary" :disabled="!deletions.size||busy||deletions.size>500||!deletionImpacts?.ready" @click="stageDeletions">
                  <Trash2/>삭제 신청추가 ({{deletions.size}}건)
                </button>
              </div>
              <div v-else class="end">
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
                <button v-if="canDeleteMany" class="multipleDelete" :disabled="!rows.length||busy" @click="deleting=true;anchor=null;msg=''">
                  <Trash2/>다중삭제
                </button>
              </div>
            </div>
            <div v-if="view==='words' && ['WORD','TERM'].includes(catalogKind)" class="initials" role="group" aria-label="첫 글자 검색">
              <div v-for="(letters, index) in initialGroups" :key="letters"
                v-show="index === 0 || initialsExpanded" :id="'initials-' + index" class="initialRow">
                <button v-if="index === 0" class="allInitials" :disabled="busy" :aria-pressed="!initial"
                  @click="initial=''; search()">전체</button>
                <button v-for="letter in letters" :key="letter" :disabled="busy" :aria-pressed="initial===letter"
                  @click="initial=initial===letter?'':letter; search()">{{ letter }}</button>
                <button v-if="index === 0" class="toggleInitials" :aria-expanded="initialsExpanded"
                  aria-controls="initials-1 initials-2" @click="initialsExpanded = !initialsExpanded">
                  <b v-if="!initialsExpanded && initial && !letters.includes(initial)">{{ initial }}</b>
                  {{ initialsExpanded ? "접기" : "펼치기" }}<ChevronDown />
                </button>
              </div>
            </div>
            <CatalogFilters v-if="view==='words'" :key="searchVersion" :kind="catalogKind" :applied="criteria"
              :initial="initial" :group="group" :groups="filters" @apply="applyCriteria"
              @reset="group=''; resetCatalogSearch(); search()">
              <select :value="session.standard" aria-label="목록 필터" :title="divisions[session.standard] || '전체 표준구분'" @change="changeListDivision">
                <option value="">전체 표준</option>
                <option v-for="(label,code) in divisions" :value="code" :key="code">{{label}}</option>
              </select>
              <select v-if="target==='DOMAIN'||target==='CODE'" v-model="group" aria-label="그룹 필터"
                :title="target==='DOMAIN'?'도메인그룹':'코드구분 및 유형'" @change="search()">
                <option value="">{{ target==='DOMAIN' ? '도메인그룹' : '전체 유형' }}</option>
                <option v-for="(label,key) in filters" :key="key" :value="key">{{label}}</option>
              </select>
            </CatalogFilters>
            <form v-else class="filters" @submit.prevent="search()">
              <select
                :value="session.standard"
                aria-label="신청 목록 표준구분"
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
                <option v-for="(label, code) in itemFilters" :key="code" :value="code">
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
                  :placeholder="target==='TERM'?'용어명, 영문명, 약어, 인포타입 검색':target==='WORD'?'단어명, 영문명, 약어 검색':'항목명, 영문명, 약어, 인포타입 검색'"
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
                  resetCatalogSearch();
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
              :rowData="gridRows"
              :isFullWidthRow="isHeading"
              :fullWidthCellRenderer="renderHeading"
              :defaultColDef="{
                cellRenderer: renderer,
                flex: 1,
                minWidth: 95,
                sortable: !treeView,
                resizable: true,
              }"
              :rowHeight="41"
              :headerHeight="39"
              :getRowId="(p) => p.data.reqId!"
              :rowClassRules="{ picked: pickedRow }"
              :enableCellTextSelection="true"
              :ensureDomOrder="true"
              :localeText="{ noRowsToShow: '조회된 데이터가 없습니다.' }"
              @grid-ready="gridApi = $event.api"
              @new-columns-loaded="revealCustomColumns"
              @sort-changed="anchor = null"
              @cell-clicked="selectCell"
            />
            <small class="copyHelp"
              >{{deleting?"행을 누르면 선택됩니다. 상단 체크박스로 현재 페이지를 전체 선택할 수 있습니다.":"첫 셀 클릭 후 Shift + 끝 셀 클릭으로 범위 복사"}}</small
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
          <article v-if="deleting" class="deletionPreview" aria-label="삭제 신청 대상">
            <div class="bar">
              <h2><Trash2/>삭제 신청 대상</h2><b aria-live="polite">{{deletions.size}}건</b>
              <button class="end" :disabled="!deletions.size" @click="clearDeletions">전체 해제</button>
            </div>
            <p>선택한 항목을 참조하는 표준도 함께 선택할 수 있습니다. 중복 항목은 한 번만 추가되며 최종 승인 후 삭제됩니다.</p>
            <p v-if="deletions.size>500" role="alert">한 번에 최대 500건까지 추가할 수 있습니다.</p>
            <div v-if="!deletions.size" class="empty"><ListChecks/>왼쪽 목록에서 삭제할 {{kinds[catalogKind]}} 항목을 선택하세요.</div>
            <DeletionImpacts v-else ref="deletionImpacts" :selection="deletions" @toggle="toggleDeletions"/>
          </article>
          <article v-else class="detail">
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
                >
                <button v-if="form.staged" class="primary" :disabled="busy || !canApply" @click="save('APPLIED')">
                  <Send />수정 저장
                </button>
                <StageButton v-else :disabled="busy || !canApply" @click="save('APPLIED')" />
              </div>
              <div
                class="end"
                v-else-if="view === 'words' && selected && writer && session.requestDivisions.includes(form.stdDivCd)"
              >
                <button @click="start('UPDATE')"><SquarePen />수정 신청</button
                ><button @click="start('DELETE')"><Trash2 />삭제 신청</button>
              </div>
              <button
                class="end"
                v-else-if="
                  view === 'requests' && writer && session.requestDivisions.includes(form.stdDivCd) && form.statusCd === 'APPLIED'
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
                  writer && session.requestDivisions.includes(form.stdDivCd) && ['REJECTED', 'WITHDRAWN'].includes(form.statusCd)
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
                <div v-if="!showSummary" class="meta">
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
                      :disabled="!editable || form.applyType !== 'NEW' || !!additional.length"
                    >
                      <option v-for="(d, k) in edit ? session.writableDivisions : divisions" :value="k">
                        {{ d }}
                      </option>
                    </select></label
                  ><label
                    >표준대상<select
                      aria-label="표준대상"
                      :value="kind"
                      :disabled="
                        !editable || !!selected || form.applyType !== 'NEW' || !!additional.length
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
                <template v-if="showSummary">
                  <CatalogSummary :form="form" :items="items" />
                  <CustomSection v-if="alias" :schema="session.schemas[kind]" :values="form.detail.custom" :editable="false" />
                  <AttributesForm v-else :form="form" :items="items" :editable="false" :errors="errors"
                    :physical-lookup="kind === 'CODE' || kind === 'DOMAIN'" @error="error=$event"/>
                </template>
                <EntryFields v-else ref="entryFields" :form="form" :items="items" :editable="editable" :errors="errors"
                  :additional="additional"
                  v-model:name-checked="nameChecked" :splitting="loadingCatalog || termSplit?.busy" @split="termSplit?.split()" @verify="verifyName()"
                  @changed="dirty=true" @error="error=$event">
                  <TermSplit v-if="editable && kind==='TERM'" ref="termSplit" :items="items" :form="form"
                    @changed="dirty=true; errors={}" @added="items.push($event)" />
                </EntryFields>
                <p class="hint" v-if="alias && edit && !canApply">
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
                      statusLabel(form.staged ? "STAGED" : form.statusCd)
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

  </template>
  <div v-if="session.token && (error || msg)" role="alert" class="toast" :class="{ error }">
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
