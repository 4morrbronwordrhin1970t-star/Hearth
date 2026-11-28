#!/usr/bin/env python3
"""Recover the already verified native bundle from the exact successful Windows MSI.
Preserve manifest pins. Do not rebuild or modify a third-party native library.
"""
import argparse,hashlib,json,pathlib,shutil,zipfile
p=argparse.ArgumentParser();p.add_argument("installed",type=pathlib.Path);p.add_argument("target",type=pathlib.Path);a=p.parse_args()
jars=list(a.installed.rglob("*.jar"))
prefix="native/windows-x64/"
found=[]
for jar in jars:
 with zipfile.ZipFile(jar) as z:
  if prefix+"manifest.json" in z.namelist():found.append(jar)
assert len(found)==1,found
assert not a.target.exists() or not any(a.target.iterdir())
a.target.mkdir(parents=True,exist_ok=True)
with zipfile.ZipFile(found[0]) as z:
 manifest=json.loads(z.read(prefix+"manifest.json"));assert manifest["platform"]=="windows-x64"
 assert manifest["modelWeightsIncluded"] is False
 for name,sha in manifest["files"].items():
  assert pathlib.PurePosixPath(name).name==name and "\\" not in name
  member=prefix+name
  if member not in z.namelist():member+=".payload"
  with z.open(member) as src,(a.target/name).open("wb") as dst:shutil.copyfileobj(src,dst)
  with (a.target/name).open("rb") as f:assert hashlib.file_digest(f,"sha256").hexdigest()==sha,name
 (a.target/"manifest.json").write_bytes(z.read(prefix+"manifest.json"))
 print("Verified",len(manifest["files"]),"packaged native components")
