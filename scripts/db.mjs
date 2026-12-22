import {
  existsSync,
  readFileSync,
  writeFileSync,
  mkdirSync,
  cpSync,
} from "node:fs";
import { join, resolve } from "node:path";
import { randomBytes } from "node:crypto";
import { execFileSync } from "node:child_process";
import pg from "pg";

const home = join(process.env.LOCALAPPDATA, "AOD-MDM-dev", "pg18");
const bin = join(home, "native", "bin") + "/";
const data = join(home, "data");
if (!existsSync(bin))
  cpSync(
    "node_modules/@embedded-postgres/windows-x64/native",
    join(home, "native"),
    { recursive: true },
  );
const file = ".local/pg-admin";
const port = 15438;
mkdirSync(".local", { recursive: true });
function run(tool, ...args) {
  execFileSync(bin + tool + ".exe", ["-D", data, ...args], {
    stdio: "inherit",
    cwd: home,
  });
}
if (process.argv[2] === "stop") run("pg_ctl", "-w", "stop");
else {
  for (const key of [file, ".local/pg-app"]) {
    if (!existsSync(key))
      writeFileSync(key, randomBytes(32).toString("hex"), { flag: "wx" });
  }
  if (!existsSync(data + "/PG_VERSION"))
    run(
      "initdb",
      "-U",
      "postgres",
      "-A",
      "scram-sha-256",
      "--pwfile=" + resolve(file),
      "--locale=C",
      "-E",
      "UTF8",
    );
  if (!existsSync(data + "/postmaster.pid"))
    run(
      "pg_ctl",
      "-w",
      "-l",
      "postgres.log",
      "-o",
      "-p " + port + " -h 127.0.0.1",
      "start",
    );
  const client = new pg.Client({
    host: "127.0.0.1",
    port,
    user: "postgres",
    database: "postgres",
    password: readFileSync(file, "utf8"),
  });
  await client.connect();
  try {
    if (
      !(await client.query("select 1 from pg_roles where rolname='mdm'"))
        .rowCount
    ) {
      const pw = readFileSync(".local/pg-app", "utf8");
      if (!/^[a-f0-9]{64}$/.test(pw)) throw Error("Invalid local key");
      await client.query("CREATE ROLE mdm LOGIN PASSWORD '" + pw + "'");
    }
    if (
      !(await client.query("select 1 from pg_database where datname='mdm'"))
        .rowCount
    )
      await client.query("CREATE DATABASE mdm OWNER mdm");
    console.log(
      "Local MDM database ready",
      (await client.query("show server_version")).rows,
    );
  } finally {
    await client.end();
  }
}
