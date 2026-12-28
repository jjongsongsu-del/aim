import { ListChecks, Network, UserRoundCog, Tags, Server, ShieldCheck, Send, BookOpen,
  Library, Columns3, Layers, Database } from "lucide-vue-next";

export const tabs = [
  "결재선",
  "담당자 변경",
  "표준구분",
  "코드 원본",
  "계정·권한 관리",
  "발송 관리",
  "단어사전 기준",
  "참조사전",
  "사용자정의속성관리",
  "메타데이터",
  "데이터베이스",
  "역할 관리","사용자별 역할","권한 관리","권한 변경 이력","표준 점검 기준","신청유형 관리",
];
export const groups = [
  { label: "표준 관리", items: [2, 6, 15, 7, 8, 3] },
  { label: "신청 및 결재", items: [16, 0, 1, 5] },
  { label: "데이터 관리", items: [9, 10] },
  { label: "사용자 관리", items: [4,11,12,13,14] },
];
export const icons = [
  Network,
  UserRoundCog,
  Tags,
  Server,
  ShieldCheck,
  Send,
  BookOpen,
  Library,
  Columns3,
  Layers,
  Database, Network,UserRoundCog,ShieldCheck,BookOpen,ListChecks,Tags,
];
