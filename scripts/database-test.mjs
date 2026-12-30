import assert from "node:assert/strict";
import { setTimeout as delay } from "node:timers/promises";
export async function testDatabases(
  send,
  admin,
  writer,
  url,
  db,
  schema,
  password,
) {
  const call = (path, body) => send("databases" + path, body, admin);
  await send("databases/system",{name:"코드 누락"},admin,400);
  const system = await call("/system", { code:"DATA", name: "데이터 검증" });
  await send("databases/system",{code:" data ",name:"코드 중복"},admin,409);
  assert.equal((await call("?manage=true")).systems.find(s=>s.id===system).code,"DATA");
  await call("/environment", { code: "QA", label: "품질계", enabled: true });
  const a = schema + "_a",
    b = schema + "_b";
  assert.match(schema, /^delivery_test_[0-9a-f]{16}$/);
  try {
    await db.query(`create schema ${a}; create schema ${b};
   create table ${a}.customer(id int primary key, name varchar(30));
   create index by_name on ${a}.customer(name);
   create view ${b}.names as select id from ${a}.customer;
   create sequence ${b}.counter;`);
    const input = {
      system,
      revision: 0,
      environment: "QA",
      label: "수집 대상",
      family: "RDBMS",
      vendor: "PostgreSQL",
      description: "검증",
      database: "mdm",
      host: "127.0.0.1",
      port: 15438,
      account: "mdm",
      password,
      schemas: [a, b],
    };
    await send("databases/test", input, writer, 403);
    const denied = await fetch(url+"databases/test",{
      method:"POST", headers:admin, body:JSON.stringify({...input,host:"localhost"})
    });
    assert.equal(denied.status,400);
    assert.match((await denied.json()).message,/MDM_META_HOSTS/);
    console.log("PASS explicit DB endpoint restrictions and role check");
    const probe = await call("/test", input);
    await send("databases/save",input,admin,400);
    assert.ok(probe.schemas.includes(a) && probe.schemas.includes(b));
    for(const path of ["/drivers","/drivers/files","/connections"])await send("databases"+path,null,writer,403);
    const catalog=await call("/drivers");
    assert.ok(catalog.drivers.length>=136);
    const pg=catalog.drivers.find(d=>d.driver.id==="postgres-jdbc");
    assert.equal(pg.state,"내장");
    await send("databases/drivers/postgres-jdbc/properties",null,writer,403);
    await send("databases/drivers/aim-mongo/properties",null,admin,400);
    for(const [id,key] of [["postgres-jdbc","ApplicationName"],["mysql8","useSSL"],["mariaDB","tcpKeepAlive"],
      ["microsoft","encrypt"],["oracle_thin","oracle.net.CONNECT_TIMEOUT"]]){
      const info=await call("/drivers/"+id+"/properties");
      const field=info.properties.find(p=>p.key===key);
      assert.ok(field?.description&&field.defaultValue!=null,id+" properties: "+info.notice);
      assert.ok(!info.properties.some(p=>/password|secret|user|token|keystore|factory/i.test(p.key)));
      if(id==="postgres-jdbc"){
        assert.ok(info.properties.find(p=>p.key==="sslmode").choices.includes("prefer"));
        assert.ok(info.properties.some(p=>p.key==="socketTimeout"));
      }
    }
    console.log("PASS JDBC property metadata, values, descriptions, choices and permissions across five drivers");
    if(process.argv.includes("--download-jdbc")){
      const h2=catalog.drivers.find(d=>d.driver.id==="h2_server");
      assert.equal(await call("/drivers/download",{id:h2.driver.id}),"설치됨");
      const file=h2.libraries[0].file;
      const upload=(name,body,headers=admin)=>fetch(url+"databases/drivers/upload?name="+encodeURIComponent(name),{
        method:"POST",headers:{...headers,"Content-Type":"application/octet-stream"},body
      });
      const getFile=(headers)=>fetch(url+"databases/drivers/files/"+file,{headers});
      assert.equal((await getFile(writer)).status,403);
      const response=await getFile(admin);
      assert.equal(response.status,200);
      const bytes=await response.arrayBuffer();
      assert.equal((await upload(file,bytes,writer)).status,403);
      assert.equal((await upload("bogus.jar","not a jar")).status,400);
      assert.equal((await upload("../bad.jar","blocked")).status,400);
      const roundtrip=await upload(file,bytes);
      assert.equal(roundtrip.status,200);
      assert.equal((await roundtrip.json()).data.installed,true);
      const tibero=catalog.drivers.find(d=>d.driver.id==="aim-tibero");
      assert.equal(await call("/drivers/download",{id:tibero.driver.id}),"설치됨");
      const tbProps=await call("/drivers/"+tibero.driver.id+"/properties");
      assert.ok(tbProps.properties.some(p=>p.key==="read_timeout"&&p.defaultValue==="0"));
      assert.match(tbProps.notice,/참고용/);
      const tbFile=tibero.libraries[0].file;
      const otherBytes=await (await fetch(url+"databases/drivers/files/"+tbFile,{headers:admin})).arrayBuffer();
      assert.equal((await upload(file,otherBytes)).status,400);
      assert.deepEqual(await (await getFile(admin)).arrayBuffer(),bytes);
      assert.equal((await upload("bad-name.txt",bytes)).status,400);
      const classFiles=[file,tbFile];
      await send("databases/drivers/classes",{files:classFiles},writer,403);
      for(const files of [[],[file,file],["../"+file],["not-registered.jar"]]){
        await send("databases/drivers/classes",{files},admin,400);
      }
      const h2Classes=await call("/drivers/classes",{files:[file]});
      assert.ok(h2Classes.some(c=>c.className==="org.h2.Driver"&&c.file===file&&c.provider));
      assert.ok(h2Classes.every(c=>c.file===file));
      const candidates=await call("/drivers/classes",{files:classFiles});
      assert.ok(candidates.some(c=>c.className==="com.tmax.tibero.jdbc.TbDriver"&&c.file===tbFile));
      assert.equal(new Set(candidates.map(c=>c.className)).size,candidates.length);
      await send("databases/drivers/save",{...h2.driver,jars:file,className:"com.tmax.tibero.jdbc.TbDriver"},admin,400);
      console.log("PASS JDBC driver discovery, class origin, isolation and admin checks");
      const custom=await call("/drivers/save",{...h2.driver,id:"",name:"H2 검증",jars:h2.libraries[0].file});
      const h2Props=await call("/drivers/"+custom+"/properties");
      assert.ok(h2Props.properties.some(p=>p.key==="LOCK_TIMEOUT"&&p.defaultValue==="2000"));
      assert.match(h2Props.notice,/참고용/);
      const list=(await call("/drivers")).drivers;
      assert.deepEqual(list.find(r=>r.driver.id===custom).linked,[file]);
      assert.deepEqual(list.find(r=>r.driver.id===h2.driver.id).linked,[file]);
      assert.ok((await call("/drivers/files")).includes(file));
      await send("databases/drivers/save",{...h2.driver,id:custom,jars:file+","+file},admin,400);
      await call("/drivers/delete",{id:custom,revision:0});
      console.log("PASS Maven download and isolated driver class loading");
    }
    const driver=await call("/drivers/save",{...pg.driver,id:"",name:"검증 JDBC",vendor:"사내 PostgreSQL"});
    const profile={label:"검증 공유연결",family:"RDBMS",driver,host:input.host,port:input.port,database:"mdm",
      account:input.account,password,charset:"UTF-8",properties:{ApplicationName:"AiMTest"}};
    await send("databases/connections/save",{...profile,password:"wrong"},admin,400);
    assert.equal((await call("/connections")).length,0);
    assert.ok((await call("/connections/test",profile)).schemas.includes(a));
    const base="jdbc:postgresql://{host}:{port}/{database}";
    const parseInput={driver:"postgres-jdbc",port:15438,template:base,jdbcUrl:"jdbc:postgresql://db.example/analytics?sslmode=require"};
    await send("databases/connections/parse",parseInput,writer,403);
    assert.deepEqual(await call("/connections/parse",parseInput),
      {host:"db.example",port:15438,database:"analytics",parameters:{},options:{sslmode:"require"}});
    const overridden=await call("/connections/parse",{...parseInput,template:base+"?sslmode=disable",
      jdbcUrl:parseInput.jdbcUrl+"&currentSchema=public&connectTimeout=9"});
    assert.deepEqual(overridden.options,{sslmode:"require",currentschema:"public",connecttimeout:"9"});
    const sql=await call("/connections/parse",{driver:"microsoft",port:1433,
      jdbcUrl:"jdbc:sqlserver://db.example;databaseName=Sales;encrypt=true;trustServerCertificate=false;"});
    assert.equal(sql.database,"Sales");
    assert.deepEqual(sql.options,{encrypt:"true",trustservercertificate:"false"});
    for(const jdbcUrl of ["","jdbc:mysql://db.example:3306/test","jdbc:postgresql://db.example:0/test",
      "jdbc:postgresql://db.example:65536/test",parseInput.jdbcUrl+"&password=test",
      parseInput.jdbcUrl+"&sslMode=disable",parseInput.jdbcUrl+"&socketFactory=test"]){
      await send("databases/connections/parse",{...parseInput,jdbcUrl},admin,400);
    }
    assert.equal((await call("/connections")).length,0);
    console.log("PASS address-only URL parsing, role check, no credentials or target connection, invalid ports");
    for(const template of ["",base+"?password=bad",base+"?socketFactory=bad",base.replace("{host}","localhost"),
      base.replace("postgresql","mysql"),base.replace(":{port}",""),base.replace("{database}","{unknown}")]){
      await send("databases/connections/test",{...profile,template},admin,400);
    }
    await send("databases/connections/test",{...profile,vendor:""},admin,400);
    await send("databases/connections/test",{...profile,vendor:"MongoDB"},admin,400);
    assert.ok((await call("/connections/test",{...profile,jdbcUrl:"jdbc:postgresql://127.0.0.1/mdm"})).schemas.includes(a));
    const local={...profile,label:"개별 설정",vendor:"업무 DB",template:base+"?sslmode=disable"};
    const localId=await call("/connections/save",local);
    const updated={...local,id:localId,revision:0,template:base+"?sslmode=prefer",vendor:"수정 DB"};
    await send("databases/connections/save",{...updated,password:""},admin,400);
    await call("/connections/save",updated);
    const restored=(await call("/connections")).find(c=>c.id===localId);
    assert.equal(restored.template,updated.template);
    assert.equal(restored.vendor,updated.vendor);
    await call("/connections/delete",{id:localId,revision:1});
    console.log("PASS connection override validation, update, credential reuse guard and direct URL port fallback");
    const jdbcUrl="jdbc:postgresql://127.0.0.1:15438/mdm?sslmode=disable";
    for(const bad of [jdbcUrl+"&password=fake",jdbcUrl.replace("15438","15439"),"jdbc:mysql://127.0.0.1:15438/mdm",jdbcUrl+"&socketFactory=bad"]){
      await send("databases/connections/test",{...profile,jdbcUrl:bad},admin,400);
    }
    await send("databases/connections/test",{...profile,family:"FILE"},admin,400);
    profile.jdbcUrl=jdbcUrl;
    const connection=await call("/connections/save",{...profile,host:"ignored",port:1,database:"ignored"});
    await send("databases/drivers/delete",{id:driver},admin,400);
    const registration={system,connection,environment:"QA",label:input.label,schemas:[a,b]};
    await send("databases/save",{...registration,schemas:["missing_aim_schema"]},admin,400);
    const id=await call("/save",registration);
    await call("/save", { ...registration, label:"두번째 DB",schemas:[a] });
    const saved=(await call("/connections"))[0];
    assert.equal(saved.uses,2);
    assert.equal(saved.vendor,"사내 PostgreSQL");
    assert.equal(saved.template,pg.driver.template);
    await send("databases/connections/save",{...profile,id:connection,revision:0,vendor:"다른 종류"},admin,400);
    await send("databases/connections/save",{...profile,id:connection,revision:0,template:base+"?sslmode=disable"},admin,400);
    await send("databases/drivers/save",{...pg.driver,id:driver,vendor:"변경 불가"},admin,400);
    assert.equal(saved.jdbcUrl,jdbcUrl);
    assert.equal(saved.family,"SQL");
    assert.equal(saved.host,input.host);
    assert.equal(saved.database,"mdm");
    assert.ok(!("secret" in saved)&&!("password" in saved));
    assert.equal(saved.properties.ApplicationName,"AiMTest");
    assert.equal((await db.query("SELECT count(*)::int n FROM mdm_database WHERE connection_id=$1 AND secret IS NULL",[connection])).rows[0].n,2);
    await send("databases/connections/delete",{id:connection},admin,400);
    await send("databases/connections/save",{...profile,id:connection,revision:saved.revision,jdbcUrl:jdbcUrl.replace("127.0.0.1","localhost")},admin,400);
    await call("/connections/save",{...profile,id:connection,password:"",revision:0});
    console.log("PASS driver catalog, failed test rollback, shared connection, schema validation, secret handling and reference guards");
    const list = async () => (await call("?manage=true")).databases;
    assert.equal((await list()).length, 2);
    assert.ok(
      (await list()).every((d) => !("secret" in d) && !("password" in d)),
    );
    const current = async () => (await list()).find((d) => d.id === id);
    const rev = async () => ({ revision: (await current()).revision });
    const path = "/" + id + "/";
    const collect = async () => call(path + "collect", await rev());
    const objects = async (scope) => call(path + "objects?scope=" + scope);
    const user = async () => send("databases" + path + "objects?scope=M");
    assert.ok((await collect()) >= 8);
    assert.equal((await user()).rows.length, 0);
    await send("databases" + path + "objects?scope=C", null, writer, 403);
    await send("databases" + path + "apply", await rev(), writer, 403);
    await send("databases" + path + "apply", { revision: 0 }, admin, 409);
    const key = ({ schema_nm, kind, parent_nm, name, change }) => ({
      schema_nm,
      kind,
      parent_nm,
      name,
      change,
    });
    const selected = [
      key((await objects("C")).rows.find((x) => x.kind === "TABLE")),
    ];
    const before = await rev();
    assert.equal(await call(path + "apply", { ...before, selected }), 1);
    assert.equal((await user()).rows.length, 1);
    await send(
      "databases" + path + "apply",
      { ...before, selected },
      admin,
      409,
    );
    await send(
      "databases" + path + "apply",
      { ...(await rev()), selected: [] },
      admin,
      400,
    );
    assert.equal(
      (await objects("C")).rows.find((x) => x.kind === "TABLE").change,
      "SAME",
    );
    await call(path + "apply", await rev());
    const result = await user();
    for (const type of [
      "TABLE",
      "COLUMN",
      "VIEW",
      "SEQUENCE",
      "INDEX",
      "CONSTRAINT",
    ])
      assert.ok(
        result.rows.some((r) => r.kind === type),
        type,
      );
    assert.equal(await collect(), 0);
    await db.query(`alter table ${a}.customer alter column name type varchar(90);
    alter table ${a}.customer add column country text; drop sequence ${b}.counter`);
    await collect();
    const changes = await objects("C");
    const update = key(changes.rows.find((r) => r.change === "UPDATE"));
    assert.equal(
      await call(path + "apply", { ...(await rev()), selected: [update] }),
      1,
    );
    assert.ok((await objects("C")).rows.some((r) => r.change === "DELETE"));
    assert.ok((await objects("C")).rows.some((r) => r.change === "NEW"));
    for (const t of ["NEW", "UPDATE", "DELETE"])
      assert.ok(
        changes.rows.some((r) => r.change === t),
        t,
      );
    assert.ok(!(await user()).rows.some((r) => r.name === "country"));
    console.log(
      "PASS DB manual capture, object kinds, diffs, permissions and publication",
    );
    const schedule = async (auto) =>
      call(path + "schedule", {
        ...(await rev()),
        cron: "0 */5 * * * *",
        auto,
      });
    const tick = async () => {
      const before = (await current()).revision;
      await db.query(
        "update mdm_database set next_run=now()-interval '1 minute' where id=$1",
        [id],
      );
      for (let i = 0; i < 45; i++) {
        await delay(600);
        const item = await current();
        assert.equal(item.last_error, null);
        if (item.revision > before) return;
      }
      throw Error("Schedule did not run");
    };
    await schedule(false);
    await tick();
    assert.ok(!(await user()).rows.some((r) => r.name === "country"));
    await schedule(true);
    await tick();
    assert.ok((await user()).rows.some((r) => r.name === "country"));
    assert.equal((await call("/dashboard"))[0].removed, 1);
    const history = await objects("H");
    assert.ok(history.rows.every((r) => r.change !== "SAME"));
    assert.ok(history.rows.some((r) => r.action === "AUTO"));
    if (process.argv.includes("--db-ui"))
      await (await import("./db-ui.mjs")).testUI(url, a, password);
    const day = new Date(Date.now() + 9 * 3600000).toISOString().slice(0, 10);
    await call(path + "reset", { from: day, to: day, action: "AUTO" });
    assert.equal((await call("/dashboard")).length, 0);
    assert.ok((await objects("H")).rows.length);
    await call(path + "reset", { from: day, to: day, action: "" });
    assert.equal((await objects("H")).rows.length, 0);
    assert.ok((await user()).rows.length);
    const published = (await user()).rows;
    const prior = await current();
    await call("/save", {
      ...registration,
      id,
      revision: prior.revision,
      password: "",
      description: "설명만 변경",
    });
    assert.equal((await current()).cron, prior.cron);
    assert.equal((await current()).collected_at, prior.collected_at);
    await db.query(`alter schema ${b} rename to ${b}_hidden`);
    try {
      await send("databases" + path + "collect", await rev(), admin, 400);
      assert.deepEqual((await user()).rows, published);
      assert.equal((await current()).collected_at, prior.collected_at);
    } finally {
      await db.query(`alter schema ${b}_hidden rename to ${b}`);
    }
    const access = "settings/access";
    const version = async () => (await send(access, null, admin)).revision;
    const collectRole = await send(
      access,
      {
        type: "ROLE",
        name: "수집팀",
        rules: [{ code: "SCHEMA_COLLECT", scope: "SYSTEM", target: system }],
        revision: await version(),
      },
      admin,
    );
    await send(
      access,
      {
        type: "USER",
        id: "writer",
        rules: [{ code: collectRole.id, scope: "DB", target: id }],
        revision: await version(),
      },
      admin,
    );
    const inventory = (await send("databases?inventory=true")).databases;
    assert.deepEqual(
      inventory.filter((d) => d.can_collect).map((d) => d.id),
      [id],
    );
    assert.ok(inventory.every((d) => !("host" in d) && !("account" in d)));
    const outside = inventory.find((d) => d.id !== id);
    await send(
      "databases/" + outside.id + "/collect",
      { revision: outside.revision },
      writer,
      403,
    );
    await send("databases" + path + "collect", await rev(), writer);
    await send("databases" + path + "retire", await rev(), writer, 403);
    await send("databases" + path + "apply", await rev(), writer, 403);
    await call(path + "retire", await rev());
    assert.ok(!(await current()));
    const retired = (
      await db.query(
        "select next_run,retired_by from mdm_database where id=$1",
        [id],
      )
    ).rows[0];
    assert.deepEqual(retired, { next_run: null, retired_by: "admin" });
    console.log("PASS selected changes, collector scope, database retirement");
    console.log(
      "PASS DB unchanged target retains schedule and failed scan preserves snapshots",
    );
    console.log(
      "PASS DB scheduled collection, automatic publishing, dashboard and date-scoped reset",
    );
  } finally {
    await db.query(
      `drop schema if exists ${b} cascade; drop schema if exists ${a} cascade`,
    );
  }
}
