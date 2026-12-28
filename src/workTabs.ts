import type { Kind, Row } from "./catalog";
export const standardTitles = {
  words:"표준 조회", requests:"표준 신청", batch:"표준 일괄작업", check:"표준 점검",
  generation:"표준 자동생성", pending:"결재 대기", editor:"신청항목추가",
};
export const dbTitles={db:"데이터베이스",TABLE:"테이블",COLUMN:"컬럼",OTHER:"기타오브젝트",sync:"자동 동기화 이력"};
export type DbPage=keyof typeof dbTitles;
export type Page="home"|keyof typeof standardTitles|DbPage|`admin:${string}`;
export type Destination={
  category?:Kind; status?:string; preferred?:string|number;
  row?:Row; draft?:string; operation?:string;
  system?:string; databaseId?:string; scope?:"M"|"C";
};
export type PageControl={
  databaseContext?:()=>Destination|undefined;
  busy:()=>boolean;
  leave:()=>boolean;
  activate:(destination?:Destination)=>void;
};
export function title(key:Page){
  if(key==="home")return "대시보드";
  if(key.startsWith("admin:"))return "관리자 · "+key.slice(6);
  return {...standardTitles,...dbTitles}[key as keyof typeof standardTitles|DbPage];
}
