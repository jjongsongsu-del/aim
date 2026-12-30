import type { ICellRendererParams } from "ag-grid-community";
import type { Row } from "./catalog";
import {domainTypes, type DomainGroup} from "./session";

export type DomainNode = Row & {
  tree?: { level:"type"|"group"|"name"|"info"; key:string; source:Row; count:number; expanded:boolean; label?:string };
};

export const domainKey=(r:Row)=>JSON.stringify([r.stdDivCd,r.detail.groupNm,r.wordNm]);

// The server orders names by type, dictionary and group. Only render this page's visible branches.
export function domainRows(rows:Row[], expanded:Set<string>, selected:string,
  typeOf:(r:Row)=>DomainGroup["type"]|undefined, collapsed:Set<string>):DomainNode[] {
  const result:DomainNode[]=[];
  let lastType="", lastGroup="";
  function heading(level:"type"|"group",key:string,label:string,source:Row){
    const open=!collapsed.has(key);
    result.push({...source,reqId:key+":"+open,tree:{level,key,source,label,count:0,expanded:open}});
  }
  for(let i=0;i<rows.length;){
    const first=rows[i], key=domainKey(first);
    const type=typeOf(first);
    const typeKey="type:"+(type??"unknown");
    const groupKey="group:"+JSON.stringify([type,first.stdDivCd,first.detail.groupNm]);
    if(lastType!==typeKey){
      heading("type",typeKey,type?domainTypes[type]:"유형 미지정",first);
      lastType=typeKey;
    }
    if(!collapsed.has(typeKey)&&lastGroup!==groupKey){
      heading("group",groupKey,first.detail.groupNm||"미지정",first);
      lastGroup=groupKey;
    }
    let end=i+1;
    while(end<rows.length && domainKey(rows[end])===key)end++;
    if(collapsed.has(typeKey)||collapsed.has(groupKey)){
      i=end;
      continue;
    }
    if(type==="GROUP"||end-i>1){
      const children=rows.slice(i,end);
      const source=children.find(r=>r.reqId===selected)??first;
      const node={source,key,count:children.length,expanded:expanded.has(key)};
      result.push({...source,reqId:"name:"+key+":"+node.expanded,tree:{...node,level:"name"}});
      if(node.expanded)for(const child of children)
        result.push({...child,tree:{...node,source:child,level:"info"}});
    }else result.push(first);
    i=end;
  }
  return result;
}

export function groupHeading({data}:ICellRendererParams<DomainNode>, toggle:(key:string)=>void, divisions:Record<string,string>){
  const node=data!.tree!;
  const isType=node.level==="type";
  const el=document.createElement("button");
  el.type="button";
  el.className=isType ? "domainTypeHeading" : "domainHeading";
  el.textContent=node.label!;
  el.setAttribute("aria-expanded",String(node.expanded));
  el.setAttribute("aria-label",node.label+(isType?" 유형 ":" 도메인그룹 ")+(node.expanded?"접기":"펼치기"));
  const meta=document.createElement("span");
  meta.textContent=isType?"도메인유형":"도메인그룹";
  el.append(meta);
  if(!isType){
    const dictionary=document.createElement("small");
    dictionary.textContent=divisions[data!.stdDivCd]||data!.stdDivCd;
    el.append(dictionary);
  }
  el.onclick=ev=>{ev.stopPropagation();toggle(node.key)};
  return el;
}

export function domainNameCell(p:ICellRendererParams<DomainNode>,
  highlight:((p:ICellRendererParams)=>HTMLElement)|undefined){
  const tree=p.data?.tree;
  if(tree?.level==="info"){
    const el=document.createElement("span");
    el.className="domainChild";
    el.textContent="↳  "+tree.source.detail.dataType;
    return el;
  }
  const el=document.createElement(tree ? "button":"span");
  if(!tree)el.className="domainSingle";
  if(tree){
    el.className="domainExpand";
    el.setAttribute("type","button");
    el.setAttribute("aria-expanded",String(tree.expanded));
    el.setAttribute("aria-label",p.value+" 인포타입 "+(tree.expanded?"접기":"펼치기"));
    el.title=el.getAttribute("aria-label")!;
  }
  el.append(highlight?.(p)??String(p.value));
  return el;
}
