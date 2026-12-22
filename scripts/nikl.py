"""Convert the three NIKL XML formats to one JSONL record per sense, offline."""
import json
import io
import re
import sys
from pathlib import Path
import xml.etree.ElementTree as ET

def feat(node, key):
    return next((f.get("val", "") for f in node.findall("feat") if f.get("att")==key), "")

def senses(item, source):
    if source == "krdict":
        word = feat(item.find("Lemma"), "writtenForm")
        for i, s in enumerate(item.findall("Sense") or [item]):
            eng = next((feat(e,"lemma") for e in s.findall("Equivalent") if feat(e,"language")=="영어"), "")
            yield [item.get("val"), i, word, eng, feat(s,"definition"), feat(item,"partOfSpeech")]
        return
    info = item.find("wordInfo" if source=="opendict" else "word_info")
    word = info.findtext("word","")
    origins = info.findall("original_language_info")
    english = " ".join(o.findtext("original_language","") for o in origins if o.findtext("language_type")=="영어") if all(o.findtext("language_type")=="영어" for o in origins) else ""
    groups = info.findall("pos_info") if source=="stdict" else [item]
    i = 0
    for group in groups or [info]:
        for s in group.findall(".//sense_info" if source=="stdict" else "senseInfo") or [group]:
            eng = next((t.findtext("translation","") for t in s.findall("translation_info") if t.findtext("language_type")=="영어"), "") or english
            yield [item.findtext("target_code"), i, word, eng, s.findtext("definition",""), s.findtext("pos") or group.findtext("pos","")]
            i += 1

def convert(root, source):
    files = sorted(root.glob("*("+source+")/*.xml"))
    if not files: raise ValueError(source)
    dest = Path(".local") / (source+".jsonl")
    temp = dest.with_suffix(".partial")
    items = count = 0
    with temp.open("w", encoding="utf-8") as out:
        for path in files:
            stack = []
            xml = path
            if source=="krdict":
                xml=io.BytesIO(re.sub(rb'&(?!(?:amp|lt|gt|quot|apos|#[0-9]+|#x[0-9a-fA-F]+);)',b'&amp;',path.read_bytes()))
            for event,node in ET.iterparse(xml, events=("start","end")):
                if event=="start":
                    stack.append(node)
                    continue
                stack.pop()
                if node.tag not in ("LexicalEntry","item"): continue
                items += 1
                for row in senses(node, source):
                    if not row[0] or not row[2]: raise ValueError((path,row))
                    out.write(json.dumps(row,ensure_ascii=False)+"\n")
                    count += 1
                stack[-1].remove(node)
            print(source,path.name,items,count,flush=True)
    temp.replace(dest)

if __name__=="__main__":
    Path(".local").mkdir(exist_ok=True)
    for source in sys.argv[2:] or ["krdict","stdict","opendict"]:
        convert(Path(sys.argv[1]),source)
