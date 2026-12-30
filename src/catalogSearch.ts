import { codeTypes, dataTypes, kinds, type Kind } from "./catalog";
import { active, type Schema } from "./customFields";
import type { ICellRendererParams } from "ag-grid-community";

export type Condition = {field:string; op:string; value:string; upper?:string};
export type Criteria = {field:string; keyword:string; rules:Condition[]};
export const emptySearch = ():Criteria => ({field:"all", keyword:"", rules:[]});
type Field = {key:string; label:string; options?:string[]; number?:boolean};

export function searchFields(kind:Kind, schema:Schema|undefined, groups:string[]) {
  const result:Field[] = [{key:"all",label:"전체 항목"}];
  function add(key:string,label:string,options?:string[],number=false) {
    result.push({key,label,options,number});
  }
  add("wordNm",kind==="DOMAIN"||kind==="CODE"?"도메인명":kinds[kind]+"명");
  if(kind!=="CODE") add("engNm","영문명");
  add("engAbbrNm","영문약어명");
  if(kind==="WORD"){
    add("classYn","분류어 여부",["예","아니오"]);
    add("synonym","이음동의어");
    add("forbidden","금칙어");
  }else if(kind==="FORBIDDEN"||kind==="SYNONYM"){
    add("parentNm","대응 표준단어명");
    add("parentAbbr","대응 표준단어 영문약어명");
  }else{
    add("infoType","인포타입명");
    if(kind==="TERM") add("domainNm","도메인명");
    add("groupNm","도메인그룹",groups);
    add("parts","구성단어");
    add("dataType","데이터타입",Object.keys(dataTypes));
    if(kind==="DOMAIN"||kind==="CODE"){
      add("length","데이터길이",undefined,true);
      add("scale","소수점길이",undefined,true);
      add("unit","단위");
      add("storage","저장형식");
      add("display","표현형식");
    }
    if(kind==="CODE"){
      add("category","코드구분",["공통코드","개별코드"]);
      add("codeType","코드유형",Object.values(codeTypes));
      add("value","유효값");
      add("valueName","유효값명");
      add("valueDesc","유효값 설명");
      add("tableNm","코드테이블");
      add("columnNm","코드컬럼");
      add("codeId","코드ID");
    }
  }
  add("wordDesc","설명");
  for(const f of active(schema))add("custom."+f.id,f.head,f.options?.length?f.options:undefined);
  return result;
}

export const operators:Record<string,string> = {
  contains:"포함",eq:"일치",starts:"시작",ends:"끝",exclude:"제외",pattern:"패턴",
  gte:"이상",lte:"이하",between:"범위",
};

// Preserve the grid's text formatting and never interpret stored values as HTML.
export function highlightCells(search:Criteria) {
  const terms = [{field:search.field,value:search.keyword,op:"contains"},...search.rules]
    .filter(r=>r.value && !["exclude","pattern","gte","lte","between"].includes(r.op));
  if(!terms.length)return undefined;
  return (cell:ICellRendererParams) => {
    const text=String(cell.valueFormatted??cell.value??"");
    const id=cell.column?.getColId().replace(/^detail\./,"").replace(/^custom-/,"custom.");
    const el=document.createElement("span");
    const words=terms.filter(t=>t.field===id||t.field==="all").map(t=>t.value)
      .sort((a,b)=>b.length-a.length).map(s=>s.replace(/[.*+?^\x24{}()|[\]\\]/g,"\\$&"));
    if(!words.length||!id||["stdDivCd","applyDtm","customToggle"].includes(id)){
      el.textContent=text;
      return el;
    }
    const re=new RegExp(words.join("|"),"giu");
    let start=0;
    for(const m of text.matchAll(re)){
      const mark=document.createElement("mark");
      mark.textContent=m[0];
      el.append(text.slice(start,m.index),mark);
      start=m.index!+m[0].length;
    }
    el.append(text.slice(start));
    return el;
  };
}
