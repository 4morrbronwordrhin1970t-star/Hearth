#!/usr/bin/env python3
"""Pin a trusted Windows extension folder. Never executes the provider."""
import argparse, hashlib, json, os, pathlib, re, stat, tempfile
p=argparse.ArgumentParser(description=__doc__)
p.add_argument("folder",type=pathlib.Path)
p.add_argument("descriptor",type=pathlib.Path)
p.add_argument("--entrypoint",required=True)
args=p.parse_args()
root=args.folder.resolve(strict=True)
assert root.is_dir() and not args.folder.is_symlink()
desc=json.loads(args.descriptor.read_text(encoding="utf-8"))
assert desc["schemaVersion"]==1 and 1<=len(desc["operations"])<=64
assert len(json.dumps(desc,ensure_ascii=False).encode())<=64*1024
manifest=root/"hearth-plugin.json"
assert not manifest.exists(), "Remove the old manifest yourself before explicitly repinning a trusted update"
entry=pathlib.PurePosixPath(args.entrypoint)
assert not entry.is_absolute() and ".." not in entry.parts and entry.suffix.lower()==".exe"
parts=[]
for f in sorted(root.rglob("*")):
    assert not f.is_symlink() and f.resolve().is_relative_to(root),f"Unsafe file: {f.name}"
    if f.is_dir():continue
    assert f.is_file()
    rel=f.relative_to(root).as_posix()
    reserved={"CON","PRN","AUX","NUL"}|{f"{prefix}{i}" for prefix in ("COM","LPT") for i in range(1,10)}
    assert all(1<=len(seg)<=180 and seg not in (".","..") and not seg.endswith((" ",".")) and not any(ord(c)<32 or 127<=ord(c)<=159 or c in '<>:"/\\|?*' for c in seg) and seg.split(".",1)[0].upper() not in reserved for seg in rel.split("/")),rel
    with f.open("rb") as stream:digest=hashlib.file_digest(stream,"sha256").hexdigest()
    parts.append({"path":rel,"bytes":f.stat().st_size,"sha256":digest})
assert len(parts)<=100000 and sum(x["bytes"] for x in parts)<=16*1024**3
assert all(x["bytes"]>=0 for x in parts)
assert len({x["path"].lower() for x in parts})==len(parts)
assert any(x["path"]==args.entrypoint and x["bytes"]>0 for x in parts)
raw=json.dumps({"descriptor":desc,"entrypoint":args.entrypoint,"files":parts},ensure_ascii=False,indent=2).encode()
assert len(raw)<=8*1024**2
fd=os.open(manifest,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600)
with os.fdopen(fd,"wb") as out:out.write(raw)
print(f"Pinned {len(parts)} files: {manifest}")
