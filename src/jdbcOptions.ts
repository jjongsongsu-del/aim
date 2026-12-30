export type OptionPair = {key:string; value:string; fromUrl?:boolean};

// Only split the editable suffix. Placeholders and structural properties such as
// SQL Server's databaseName belong to the address and must stay in the prefix.
export function splitJdbcOptions(text:string, allowed:Set<string>) {
  const sqlServer=text.startsWith("jdbc:sqlserver:");
  const parts=sqlServer?/;([^;=]+)=([^;]*)/g:/[?&]([^&=]+)=([^&]*)/g;
  const items:OptionPair[]=[];
  let start=text.length;
  for(const match of text.matchAll(parts)){
    const [,key,value]=match;
    if(!allowed.has(key.toLowerCase())||value.includes("{")){
      if(items.length)return {base:text,items:[]};
      continue;
    }
    if(!items.length)start=match.index!;
    items.push({key,value,fromUrl:true});
  }
  return {base:text.slice(0,start),items};
}

export function joinJdbcOptions(base:string, items:OptionPair[]) {
  if(!items.length)return base;
  const sqlServer=base.startsWith("jdbc:sqlserver:");
  const first=sqlServer?";":base.includes("?")?"&":"?";
  return base+first+items.map(({key,value})=>key+"="+value).join(sqlServer?";":"&");
}

export function optionIssue(items:OptionPair[], allowed:Set<string>) {
  const names=new Set<string>();
  for(const {key,value} of items){
    const name=key.toLowerCase();
    if(!allowed.has(name))return "지원하는 URL 옵션명을 입력하세요. 일반 속성은 ‘속성 추가’를 이용하세요.";
    if(names.has(name))return "URL에 같은 이름의 옵션이 여러 번 입력되었습니다.";
    if(!/^[a-zA-Z0-9._+/-]{1,128}$/.test(value))return "URL 옵션값은 영문, 숫자 또는 . _ + / - 로 1~128자까지 입력하세요.";
    names.add(name);
  }
  return "";
}
