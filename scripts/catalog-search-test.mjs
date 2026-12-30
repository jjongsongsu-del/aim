import {chromium} from "playwright-core";
import assert from "node:assert/strict";
import {execFileSync} from "node:child_process";

export async function testSearch(send,writer,admin,url,db){
  const schema=await send("custom-fields/STANDARD/WORD",{revision:0,fields:[
    {id:"",head:"관리채널",type:"CHECKBOX",options:["온라인","모바일"],multi:true,maxLength:30,required:false,enabled:true,hint:""}
  ]},admin);
  const custom=schema.fields[0].id;
  async function add(kind,name,abbr,detail={},desc="검색용 설명",yn="N"){
    if(kind==="CODE")detail={groupNm:"코드",dataType:"CHAR",length:3,scale:0,infoType:name+" C3",...detail};
    const res=await db.query(`insert into tbed_word_request(req_id,word_id,std_div_cd,apply_type,status_cd,word_nm,eng_nm,eng_abbr_nm,class_yn,word_desc,applicant,target_cd,current_yn,detail)
      values(gen_random_uuid(),gen_random_uuid(),'INST','NEW','APPROVED',$1,'Search Test',$2,$3,$4,'writer',$5,true,$6::jsonb) returning word_id`,[name,abbr,yn,desc,kind,JSON.stringify(detail)]);
    return res.rows[0].word_id;
  }
  const word=await add("WORD","검색검증","SRCH",{custom:{[custom]:"온라인|모바일"}},"전용 설명","Y");
  await add("FORBIDDEN","금지표현","FHBT",{parentId:word});
  await add("SYNONYM","유사표현","SYNM",{parentId:word});
  const domain=await add("DOMAIN","검색검증도메인","TSDM",{parts:[word],groupNm:"금액",infoType:"검색형식 N18,2",length:18,scale:2,dataType:"NUMBER"});
  await add("TERM","검증용어","A_B",{parts:[word],domainId:domain,infoType:"검색형식 N18,2"});
  const code=await add("CODE","검색공통코드","ZCM",{category:"COMMON",parts:[word],codeType:"SINGLE",values:[{value:"ZX9",name:"검색값",description:"검증대상",position:1,parent:"",start:"2020-01-01",end:"9999-12-31"}]});
  await add("CODE","검색참조코드","ZRF",{category:"COMMON",codeType:"REFERENCE",sources:[code]});
  await add("CODE","검색개별코드","ZIN",{category:"INDIVIDUAL",codeSources:[{tableNm:"T_TEST",columnNm:"COL_TEST",codeId:"TEST99"}]});
  const resources={WORD:"words",TERM:"terms",DOMAIN:"domains",CODE:"codes",FORBIDDEN:"aliases",SYNONYM:"aliases"};
  const params=(targetTypeCd,searchField,keyword,rules=[],extra={})=>new URLSearchParams({
    targetTypeCd,searchField,keyword,conditions:JSON.stringify(rules),...extra
  });
  function query(kind,field,value,rules,extra,status){
    return send("standard/"+resources[kind]+"?"+params(kind,field,value,rules,extra),null,writer,status);
  }
  const rule=(field,op,value,upper)=>({field,op,value,upper});
  for(const [kind,field,value,count] of [
    ["WORD","synonym","유사표현",1],["WORD","forbidden","금지표현",1],["WORD","custom."+custom,"모바일",1],
    ["TERM","domainNm","검색검증도메인",1],["TERM","parts","검색검증",1],["TERM","infoType","검색형식",1],
    ["TERM","wordNm","검색형식",0],["TERM","engAbbrNm","a_b",1],["TERM","engAbbrNm","a__",0],
    ["DOMAIN","parts","검색검증",1],["DOMAIN","groupNm","검색검증",0],
    ["CODE","value","ZX9",2],["CODE","valueName","검색값",2],["CODE","valueDesc","검증대상",2],
    ["CODE","codeId","test99",1],["CODE","tableNm","t_test",1],["CODE","columnNm","col_test",1],
    ["FORBIDDEN","parentNm","검색검증",1],["SYNONYM","parentAbbr","srch",1],
    ...Object.keys(resources).map(k=>[k,"all",k==="CODE"?"검색값":k==="TERM"?"검색형식":"검색검증",k==="CODE"?2:1])
  ]){
    const res=await query(kind,field,value);
    assert.equal(res.totalElements,count,kind+" "+field+" "+value);
  }
  await add("DOMAIN","문자검증","ZVCH",{groupNm:"명",infoType:"문자검증 VC10",length:10,scale:0,dataType:"VARCHAR"});
  assert.equal((await query("DOMAIN","dataType","CHAR",[rule("wordNm","eq","문자검증")])).totalElements,0);
  const domainRules=[rule("dataType","eq","NUMBER"),rule("length","between","17","19"),rule("scale","gte","2")];
  assert.equal((await query("DOMAIN","wordNm","검색",domainRules,{groupFilter:"금액"})).totalElements,1);
  assert.equal((await query("DOMAIN","wordNm","검색",domainRules,{groupFilter:"번호"})).totalElements,0);
  const filters=[rule("wordNm","starts","검색"),rule("wordDesc","ends","설명"),rule("classYn","eq","예"),rule("custom."+custom,"eq","온라인")];
  assert.equal((await query("WORD","all","",filters,{initial:"ㄱ"})).totalElements,1);
  assert.equal((await query("CODE","all","ZX9",[rule("codeType","exclude","참조코드")])).totalElements,1);
  assert.equal((await query("CODE","all","ZX9",[rule("wordNm","exclude","참조")])).totalElements,1);
  assert.equal((await query("TERM","all","",[rule("engAbbrNm","pattern","a__"),rule("wordNm","contains","검증")])).totalElements,1);
  assert.equal((await query("CODE","all","ZX9",[],{size:1,page:1})).content.length,1);
  await query("WORD","domainNm","검색",[],{},400);
  await query("TERM","custom."+custom,"검색",[],{},400);
  await query("DOMAIN","all","",[rule("length","between","30","15")],{},400);
  for(const [kind,keyword,rules,name] of [["DOMAIN","검색",domainRules,"검색검증도메인"],["CODE","검색공통코드",[],"검색공통코드"]]){
  const xlsx=await fetch(url+"export/words?"+params(kind,"wordNm",keyword,rules),{headers:writer});
  assert.ok(xlsx.ok);
  const names=execFileSync("python",["-c",`import zipfile,io,sys,xml.etree.ElementTree as ET,json
z=zipfile.ZipFile(io.BytesIO(sys.stdin.buffer.read()))
shared=[''.join(n.itertext()) for n in ET.fromstring(z.read('xl/sharedStrings.xml'))]
rows=ET.fromstring(z.read('xl/worksheets/sheet1.xml')).findall('.//{*}row')
print(json.dumps([shared[int(row.findall('{*}c')[2].find('{*}v').text)] for row in rows]))`],{input:Buffer.from(await xlsx.arrayBuffer())});
  assert.deepEqual(JSON.parse(names.toString()),["도메인명",name]);
  }
  console.log("PASS six catalog filters, linked data, custom fields, operators, paging, validation and exported rows");
  const browser=await chromium.launch({channel:"chrome"});
  const p=await browser.newPage({viewport:{width:1280,height:720}});
  p.setDefaultTimeout(8000);
  const errors=[];
  p.on("pageerror",e=>errors.push(e.message));
  const label=name=>p.getByLabel(name,{exact:true});
  const idle=()=>p.locator("main[aria-busy=false]").waitFor();
  const click=async name=>{await p.getByRole("button",{name,exact:true}).click();await idle()};
  const count=async n=>assert.equal(await p.locator(".list .bar > b").innerText(),n+"건");
  try{
    await p.goto(new URL("/",url).href);
    await click("표준 조회");
    await label("검색항목").selectOption("wordNm");
    await label("검색어").fill("검색검증");
    const result=p.waitForResponse(r=>r.url().includes("/standard/words?")&&new URL(r.url()).searchParams.get("keyword")==="검색검증");
    await label("검색어").press("Enter");
    assert.ok((await result).ok());
    await idle();
    await p.locator('.grid [col-id="wordNm"] mark').first().waitFor();
    await count(1);
    await click("상세검색");
    await label("조건 항목 1").selectOption("classYn");
    await label("조건 값 1").selectOption("예");
    await click("조건 추가");
    await label("조건 항목 2").selectOption("custom."+custom);
    await label("조건 값 2").selectOption("온라인");
    await click("조건 적용");
    await count(1);
    assert.equal(await p.locator(".applied button").count(),2);
    await click("검색 기록");
    await p.getByTitle("검색 조건 저장").first().click();
    await p.getByTitle("검색 초기화").click();
    await idle();
    await click("검색 기록");
    await p.locator(".preset button").first().click();
    await idle();
    await count(1);
    await p.locator(".applied button").first().click();
    await idle();
    assert.equal(await p.locator(".applied button").count(),1);
    for(const [tab,field,value,n] of [["금칙어","parentNm","검색검증",1],["이음동의어","parentAbbr","srch",1],["용어","parts","검색검증",1],["코드","valueName","검색값",2],["도메인","wordNm","검색검증",1]]){
      await click(tab);
      await label("검색항목").selectOption(field);
      await label("검색어").fill(value);
      await click("조회");
      await count(n);
      if(tab==="금칙어"||tab==="이음동의어"){
        const summary=p.locator(".catalogSummary");
        const forbidden=tab==="금칙어";
        await p.waitForFunction(()=>document.querySelector("#parentEngAbbrNm")?.value==="SRCH");
        assert.equal(await summary.getByLabel(tab+"명",{exact:true}).inputValue(),forbidden?"금지표현":"유사표현");
        assert.equal(await summary.locator("#engAbbrNm").inputValue(),forbidden?"FHBT":"SYNM");
        assert.equal(await summary.locator("#parentWordNm").inputValue(),"검색검증");
        assert.equal(await p.locator(".detail .meta, .detail input[placeholder='표준단어 선택']").count(),0);
        for(const width of [1080,1440]){
          await p.setViewportSize({width,height:900});
          const top=async id=>(await summary.locator("#"+id).boundingBox()).y;
          assert.equal(await top("standardDivision"),await top("wordNm"));
          assert.equal(await top("engAbbrNm"),await top("engNm"));
          assert.ok(await top("wordNm")<await top("engNm")&&await top("engNm")<await top("description"));
          assert.ok(await top("description")<await top("parentWordNm"));
          assert.equal(await top("parentWordNm"),await top("parentEngAbbrNm"));
          assert.ok(await summary.evaluate(el=>el.scrollWidth<=el.clientWidth+1));
        }
        await p.screenshot({path:forbidden?".local/summary-FORBIDDEN.png":".local/summary-SYNONYM.png"});
        console.log("PASS",tab,"layout and linked word abbreviation");
      }
    }
    await click("상세검색");
    await label("조건 항목 1").selectOption("length");
    await label("검색 방식 1").selectOption("between");
    await label("조건 값 1").fill("17");
    await label("최댓값 1").fill("19");
    for(const [width,height] of [[1080,600],[1440,900]]){
      await p.setViewportSize({width,height});
      await p.screenshot({path:".local/search-"+width+".png"});
      assert.ok(await p.locator(".searchLine").evaluate(e=>e.scrollWidth<=e.clientWidth+1&&e.querySelector(".keyword").clientWidth>50));
    }
    await click("조건 적용");
    await count(1);
    assert.equal(await p.locator("#wordNm").inputValue(),"검색검증도메인");
    await p.locator(".extra .chips").getByText(/검색검증/).waitFor();
    await click("코드");
    await label("검색항목").selectOption("wordNm");
    for(const [name,type] of [["검색공통코드","단일코드"],["검색참조코드","참조코드"],["검색개별코드","해당 없음"]]){
      await label("검색어").fill(name);
      await click("조회");
      await count(1);
      assert.equal(await p.locator("#wordNm").inputValue(),name);
      const definition=p.locator(".codeDefinition");
      const details=p.locator(".codeDefinition + .related");
      const individual=type==="해당 없음";
      assert.equal(await definition.getByLabel("코드구분").inputValue(),individual?"개별코드":"공통코드");
      assert.equal(await definition.getByLabel("코드유형").inputValue(),type);
      assert.equal(await details.locator("strong").innerText(),individual?"개별코드 연결":"유효값 상세");
      await details.getByText(individual?"TEST99":"ZX9",{exact:true}).waitFor();
      if(type==="단일코드"){
        const parts=p.locator(".extra .related").filter({hasText:"구성 단어 상세"});
        assert.ok((await parts.boundingBox()).y < (await definition.boundingBox()).y);
        await details.scrollIntoViewIfNeeded();
        await p.screenshot({path:".local/code-details.png"});
      }
    }
    console.log("PASS code definition after component words, valid values, references and individual code links");
    assert.deepEqual(errors,[]);
    console.log("PASS six search UIs, Enter, highlighting, multiple filters, favorites and range");
  }catch(e){
    await p.screenshot({path:".local/search-error.png"});
    console.error(errors);
    throw e;
  }finally{await browser.close()}
}
