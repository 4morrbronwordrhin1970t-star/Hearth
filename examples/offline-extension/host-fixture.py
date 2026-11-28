#!/usr/bin/python3
import argparse, json, pathlib
p=argparse.ArgumentParser()
for k in ("request","response","input","output"):p.add_argument("--"+k,required=True)
a=p.parse_args()
r=json.loads(pathlib.Path(a.request).read_text(encoding="utf-8"))
assert r["schemaVersion"]==1
kind=r["operation"]
if kind=="latin-glossary":
    result={"salve":"hello","aqua":"water","amicus":"friend","vita":"life"}.get(r["text"].strip().lower(), "Not in the example glossary")
    file=False
elif kind=="inspect-file":
    result=f"{pathlib.Path(a.input).stat().st_size} bytes";file=False
elif kind=="save-text":
    pathlib.Path(a.output).write_text(r["text"],encoding="utf-8");result="Text file written";file=True
else:raise ValueError("unknown operation")
pathlib.Path(a.response).write_text(json.dumps({"schemaVersion":1,"ok":True,"text":result,"file":file}),encoding="utf-8")
