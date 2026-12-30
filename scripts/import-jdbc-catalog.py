"""Extract driver metadata only. No connection settings or driver binaries are copied."""
from pathlib import Path
import sys, re, zipfile
import xml.etree.ElementTree as ET

plugins = Path(sys.argv[1]) / "plugins"
rows = []
ids = set()
for bundle in sorted(plugins.glob("org.jkiss.dbeaver*.jar")):
    with zipfile.ZipFile(bundle) as z:
        if "plugin.xml" not in z.namelist():
            continue
        for driver in ET.fromstring(z.read("plugin.xml")).iter("driver"):
            if not driver.get("class"):
                continue
            key = driver.get("id")
            if key in ids:
                key += "-" + bundle.name.split("_")[0].split(".")[-1]
            assert key not in ids
            ids.add(key)
            label = driver.get("label").replace("%driver.exasol.label","Exasol")
            vendor = "MSSQL" if key == "microsoft" else label
            url = driver.get("sampleURL","")
            port = driver.get("defaultPort","")
            coords = []
            for f in driver.findall("file"):
                path = f.get("path","")
                if f.get("type")!="jar" or f.get("optional")=="true" or not path.startswith("maven:/"):
                    continue
                coord = re.sub(r"(?:RELEASE|LATEST)\[([^\]]+)\]",r"\1",path[7:])
                if coord not in coords:
                    coords.append(coord)
            site = driver.get("webURL","")
            rows.append((key,label,vendor,driver.get("class"),url,int(port) if port.isdigit() else 0,
                         ",".join(coords),site if site.startswith("https://") else ""))
assert rows
print(len(rows),"driver definitions,",sum(bool(r[6]) for r in rows),"with Maven libraries")
rows.extend([
    ("aim-tibero","Tibero","Tibero","com.tmax.tibero.jdbc.TbDriver","jdbc:tibero:thin:@{host}:{port}:{database}",8629,"",""),
    ("aim-mongo","MongoDB (Native)","MongoDB","","mongodb://{host}:{port}/{database}",27017,"","")
])
def literal(x):
    return str(x) if isinstance(x,int) else "'"+x.replace("'","''")+"'"
print([r[:2] for r in rows if r[1].startswith("%") or "${" in str(r)])
out = Path(__file__).parents[1]/"backend/src/main/resources/db/migration/V32__jdbc_catalog.sql"
out.write_text("""-- Driver identifiers and connection metadata from DBeaver Community 26.1.0, plugin.xml (Apache-2.0).
-- https://github.com/dbeaver/dbeaver/tree/26.1.0/plugins
CREATE TABLE mdm_jdbc_driver (
 id text PRIMARY KEY, name text NOT NULL, vendor text NOT NULL, class_name text NOT NULL,
 template text NOT NULL, port integer NOT NULL, artifacts text NOT NULL DEFAULT '', site text NOT NULL DEFAULT '',
 jars text NOT NULL DEFAULT '', preset boolean NOT NULL DEFAULT true, revision bigint NOT NULL DEFAULT 0
);
INSERT INTO mdm_jdbc_driver(id,name,vendor,class_name,template,port,artifacts,site) VALUES
"""+",\n".join("("+",".join(map(literal,row))+")" for row in rows)+";\n",encoding="utf8")
