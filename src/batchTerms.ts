import { computed, shallowRef, type Ref } from "vue";
import type { Entry } from "./catalog";
import type { Line } from "./wordBatch";
import { dictionary, splitTerm, type Part, type Index } from "./termSplit";
import { useSession } from "./session";

export type TermResult = {paths:Part[][]; selected:number; suggested:string};
export type Missing = Part & {terms:Set<string>; classifier:boolean};

function domainFor(name:string, path:Part[], domains:Entry[]) {
  const end=path[path.length-1];
  if(end?.classYn!=="Y" || !end.wordId)return "";
  let score=0, best="";
  for(const domain of domains){
    const d=domain.detail;
    const mapped=d.classifiers.includes(end.wordId);
    if(d.restrictClass&&!mapped)continue;
    // Prefer the longest matching suffix, then explicit classifier and group mappings.
    const suffix=name.endsWith(domain.wordNm) && domain.wordNm.endsWith(end.wordNm);
    const linked=d.parts.at(-1)===end.wordId;
    const group=d.groupNm===end.wordNm;
    const weight=(suffix?1000+domain.wordNm.length*10:0)+(mapped&&d.restrictClass?4:0)+(linked?2:0)+(group?1:0);
    if(weight>score){score=weight;best=domain.wordNm;}
    else if(weight===score&&weight>0)best="";
  }
  return best;
}
export function useBatchTerms(division:Ref<string>,reset:(row:Line)=>void){
  const session=useSession();
  const words=shallowRef<Index>(new Map()), domains=shallowRef<Entry[]>([]);
  const domainNames=computed(()=>{
    const counts=new Map<string,number>();
    for(const d of domains.value)counts.set(d.wordNm,(counts.get(d.wordNm)||0)+1);
    return domains.value.map(d=>counts.get(d.wordNm)!>1?d.detail.infoType:d.wordNm);
  });
  function chooseTerm(row:Line, index:number){
    const result=row.split!;
    const path=result.paths[index];
    result.selected=index;
    const ready=path.every(p=>p.wordId);
    row.extra.구성단어=path.map(p=>p.wordId&&(words.value.get(p.wordNm)?.length??0)>1
      ? p.wordNm+"["+p.engAbbrNm+"]" : p.wordNm).join(",");
    row.engAbbrNm=ready?path.map(p=>p.engAbbrNm).join("_"):"";
    row.engNm=ready?path.map(p=>p.engNm).join(" "):"";
    const suggested=domainFor(row.wordNm,path,domains.value);
    if(!row.extra.도메인명 || row.extra.도메인명===result.suggested) row.extra.도메인명=suggested;
    result.suggested=suggested;
    reset(row);
  }

  async function splitRows(rows:Line[],keepChoices=false){
    const valid=rows.filter(r=>r.applyType!=="DELETE"&&r.wordNm.trim()&&r.wordNm.trim().length<=100);
    for(const row of rows)if(row.applyType!=="DELETE"&&(!row.wordNm.trim()||row.wordNm.trim().length>100)){
      row.error="용어명을 1~100자로 입력하세요.";
    }
    if(!valid.length)throw Error("분할할 용어명을 1~100자로 입력하세요.");
    const entries:Entry[]=await session.call("bulk-apply/terms/dictionary?stdDivCd="+encodeURIComponent(division.value));
    const index=dictionary(entries,division.value);
    const paths=new Map<string,Part[][]>();
    const missing:string[]=[];
    for(const name of new Set(valid.map(r=>r.wordNm.trim()))){
      const found=splitTerm(name,index);
      if(found.length)paths.set(name,found);
      else missing.push(name);
    }
    for(let i=0;i<missing.length;i+=25){
      const names=missing.slice(i,i+25);
      const refs:Part[]=await session.call("references/term-words/batch",names);
      for(const name of names)paths.set(name,splitTerm(name,index,refs));
    }
    words.value=index;
    domains.value=entries.filter(d=>d.targetTypeCd==="DOMAIN"||d.targetTypeCd==="CODE");
    for(const row of valid){
      const choices=paths.get(row.wordNm.trim())!;
      const old=row.split;
      const saved=old?.paths[old.selected];
      const selected=keepChoices&&saved ? choices.findIndex(p=>p.length===saved.length&&p.every((w,i)=>
        w.wordNm===saved[i].wordNm&&(!saved[i].wordId||saved[i].wordId===w.wordId))) : 0;
      row.split={paths:choices,selected:0,suggested:old?.suggested||""};
      chooseTerm(row,Math.max(selected,0));
    }
    return valid.length;
  }
  return {words,domainNames,chooseTerm,splitRows};
}
export function unregistered(rows:Line[]){
  const list=new Map<string,Missing>();
  for(const r of rows){
    if(!r.split||r.applyType==="DELETE")continue;
    const path=r.split.paths[r.split.selected];
    path.forEach((part,i)=>{
      if(part.wordId)return;
      const item=list.get(part.wordNm)??{...part,terms:new Set<string>(),classifier:false};
      item.terms.add(r.wordNm);
      item.classifier ||= i===path.length-1;
      list.set(part.wordNm,item);
    });
  }
  return [...list.values()];
}
