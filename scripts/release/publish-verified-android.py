#!/usr/bin/env python3
"""Publish already validated Android release assets using the configured GitHub CLI.

Existing matching draft assets are reused. Never replace a released asset.
Run android-vps-release.py before this script.
"""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess

p=argparse.ArgumentParser(description=__doc__)
p.add_argument("--repo",required=True)
p.add_argument("--tag",required=True)
p.add_argument("--commit",required=True)
p.add_argument("--directory",type=Path,required=True)
p.add_argument("--title",required=True)
p.add_argument("--notes",type=Path,required=True)
p.add_argument("--gh",default="gh")
p.add_argument("--extra",type=Path,action="append",default=[])
a=p.parse_args()
def gh(*args):
    return subprocess.check_output([a.gh,*args],text=True)
def release():
    releases=json.loads(gh("api",f"repos/{a.repo}/releases?per_page=100"))
    matches=[r for r in releases if r["tag_name"]==a.tag]
    assert len(matches)<=1
    return matches[0] if matches else None
def sha(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f,"sha256").hexdigest()
files=[a.directory/"Hearth-Offline-Android-arm64.apk",a.directory/"SHA256SUMS-Android.txt",
       a.directory/"BUILD-PROVENANCE-Android.json",*a.extra]
verified=json.loads(files[2].read_text())
assert verified["sha256"]==sha(files[0])
assert verified["size"]==files[0].stat().st_size
assert verified["commit"]==a.commit or any(
    f.suffix==".json" and json.loads(f.read_text()).get("compiled_commit")==verified["commit"]
    and json.loads(f.read_text()).get("release_commit")==a.commit for f in a.extra)
assert files[1].read_text().split()[0]==verified["sha256"]
r=release()
if r is None:
    gh("release","create",a.tag,"-R",a.repo,"--target",a.commit,"--title",a.title,"--notes-file",str(a.notes),"--prerelease","--draft")
    r=release()
assert r["target_commitish"]==a.commit
def matches(asset,f):
    return asset["state"]=="uploaded" and asset["size"]==f.stat().st_size and asset.get("digest")=="sha256:"+sha(f)
for f in files:
    old=next((x for x in r["assets"] if x["name"]==f.name),None)
    if old:
        assert matches(old,f),f"Existing asset differs: {f.name}; use a separate tag."
        continue
    assert r["draft"]
    print("Uploading",f.name,flush=True)
    gh("release","upload",a.tag,str(f),"-R",a.repo)
    r=release()
for f in files:
    assert matches(next(x for x in r["assets"] if x["name"]==f.name),f)
if r["draft"]:
    gh("release","edit",a.tag,"-R",a.repo,"--draft=false")
r=release()
assert not r["draft"]
asset=next(x for x in r["assets"] if x["name"]==files[0].name)
result={"url":r["html_url"],"apk":asset["browser_download_url"],"sha256":sha(files[0]),
        "size":files[0].stat().st_size,"release_commit":a.commit,"compiled_commit":verified["commit"]}
(a.directory/"published.json").write_text(json.dumps(result,indent=2))
print("PUBLISHED AND VERIFIED",json.dumps(result),flush=True)
