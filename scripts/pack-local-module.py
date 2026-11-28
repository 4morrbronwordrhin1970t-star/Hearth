#!/usr/bin/env python3
"""Create an offline, data-only Hearth CT2 Marian module (no model downloads)."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import zipfile
import tempfile
import os
from urllib.parse import urlsplit

MANIFEST = "hearth-translation.json"
MAX_FILE_BYTES = 8 * 1024**3
MAX_BYTES = 16 * 1024**3
MAX_ENTRIES = 16
REQUIRED = {"model.bin", "config.json", "src.spm.model", "tgt.spm.model"}
VOCAB = {f"{prefix}_vocabulary.{suffix}" for prefix in ("source", "target", "shared") for suffix in ("json", "txt")}
META = {"LICENSE", "LICENSE.txt", "NOTICE", "README.md", "tokenizer_config.json", "special_tokens_map.json", "vmap.txt"}
ALLOWED = REQUIRED | VOCAB | META
ALIASES = {"src.spm.model": "source.spm", "tgt.spm.model": "target.spm"}
CT2 = "ct2-marian-v1"
CT2_LATIN = "ct2-marian-latin-v1"
GGUF = {"gguf-hy-mt-v1", "gguf-hy-mt2-v1", "gguf-translategemma-v1", "gguf-eurollm-v1", "gguf-riva-v1"}

def check_metadata(m):
    assert set(m) == {"schemaVersion", "modelId", "label", "kind", "adapter", "sources", "targets", "files", "license", "origin"}, "Unexpected manifest fields"
    assert type(m["schemaVersion"]) is int and m["schemaVersion"] == 2
    assert m["kind"] == "translation" and m["adapter"] in GGUF|{CT2,CT2_LATIN}
    gguf=m["adapter"] in GGUF
    assert re.fullmatch(r"(gguf-local-|ct2-local-)[a-z0-9_-]+", m["modelId"]) and len(m["modelId"]) <= 80
    assert m["modelId"].startswith("gguf-local-" if gguf else "ct2-local-")
    for k, limit in (("label",120),("license",160),("origin",512)):
        assert isinstance(m[k],str) and 0<len(m[k])<=limit and m[k].strip() and not any(ord(c)<32 or 127<=ord(c)<=159 for c in m[k]), f"Invalid {k}"
    origin=urlsplit(m["origin"])
    assert m["origin"]=="local" or (origin.scheme=="https" and origin.hostname and origin.username is None)
    for key in ("sources","targets"):
        langs=m[key]
        assert isinstance(langs,list) and 1<=len(langs)<=500 and len(set(langs))==len(langs)
        assert all(re.fullmatch(r"(?:[a-z]{2,8}(?:-[a-z0-9]{1,8}){0,6}|x(?:-[a-z0-9]{1,8}){1,6})",lang) and lang not in {"und","mul","zxx","auto","model"} for lang in langs)
    if m["adapter"] == CT2_LATIN: assert m["sources"] == ["en"] and m["targets"] == ["la"]
    if not gguf:
        assert len(m["targets"])==1 and not set(m["sources"])&set(m["targets"])
    else:
        assert any(a!=b for a in m["sources"] for b in m["targets"])
        if m["adapter"]=="gguf-riva-v1":assert m["sources"]==["en"] or m["targets"]==["en"]
    assert 1<=len(m["files"])<MAX_ENTRIES
    names=[f["name"] for f in m["files"]]
    assert len(set(names))==len(names)
    if gguf:assert names==["model.gguf"]
    else:
        assert REQUIRED<=set(names)<=ALLOWED
        assert any(n.startswith("shared_vocabulary.") for n in names) or (any(n.startswith("source_vocabulary.") for n in names) and any(n.startswith("target_vocabulary.") for n in names)), "Missing vocabulary"
    for part in m["files"]:
        assert set(part)=={"name","bytes","sha256"} and type(part["bytes"]) is int and 0<part["bytes"]<=MAX_FILE_BYTES
        assert re.fullmatch(r"[a-f0-9]{64}",part["sha256"])
    assert sum(part["bytes"] for part in m["files"])<=MAX_BYTES

def digest(stream, limit=MAX_FILE_BYTES):
    h=hashlib.sha256()
    size=0
    while chunk:=stream.read(1024*1024):
        size+=len(chunk)
        assert size<=limit, "Data exceeds package size limit"
        h.update(chunk)
    return size,h.hexdigest()

def verify(path):
    with zipfile.ZipFile(path) as archive:
        infos=archive.infolist()
        names=[f.filename for f in infos]
        assert 1<=len(names)<=MAX_ENTRIES and len({n.lower() for n in names})==len(names)
        assert all(not f.is_dir() and f.filename in ALLOWED|{MANIFEST,"model.gguf"} for f in infos)
        assert sum(f.file_size for f in infos)<=MAX_BYTES
        assert 0<archive.getinfo(MANIFEST).file_size<=16384
        raw=archive.read(MANIFEST)
        m=json.loads(raw)
        check_metadata(m)
        assert set(names)=={f["name"] for f in m["files"]}|{MANIFEST}
        for part in m["files"]:
            with archive.open(part["name"]) as stream:
                size,sha=digest(stream,part["bytes"])
            assert (size,sha)==(part["bytes"],part["sha256"]), f"Integrity check failed: {part['name']}"
        if m["adapter"] in GGUF:
            with archive.open("model.gguf") as stream:
                h=stream.read(8)
                assert len(h)==8 and h[:4]==b"GGUF" and int.from_bytes(h[4:],"little") in (2,3),"Invalid GGUF header"
        return m

def create(args):
    root=args.model.resolve()
    components={}
    if args.adapter in GGUF:
        assert root.is_file() and not args.model.is_symlink(), "Pass the GGUF weight file directly"
        components["model.gguf"]=root
    for name in sorted(ALLOWED if args.adapter in {CT2,CT2_LATIN} else []):
        p=root/name
        if not p.exists() and name in ALIASES:
            p=root/ALIASES[name]
        if p.exists():
            assert p.is_file() and not p.is_symlink(),f"Unsafe file: {p}"
            components[name]=p
    parts=[]
    for name,p in components.items():
        with p.open("rb") as stream:
            size,sha=digest(stream)
        parts.append(dict(name=name,bytes=size,sha256=sha))
    manifest=dict(schemaVersion=2,modelId=args.id,label=args.label,kind="translation",adapter=args.adapter,
                  sources=sorted(set(args.source)),targets=sorted(set(args.target)),files=parts,license=args.license,origin=args.origin)
    check_metadata(manifest)
    raw=json.dumps(manifest,ensure_ascii=False,indent=2).encode()
    assert len(raw)<=16384 and len(raw)+sum(f["bytes"] for f in parts)<=MAX_BYTES
    out=args.output.resolve()
    assert not out.exists(),f"Will not overwrite {out}"
    out.parent.mkdir(parents=True,exist_ok=True)
    fd,tmp=tempfile.mkstemp(prefix=".module-",suffix=".zip",dir=out.parent)
    os.close(fd)
    try:
        with zipfile.ZipFile(tmp,"w",compression=zipfile.ZIP_DEFLATED,compresslevel=3) as z:
            z.writestr(MANIFEST,raw)
            for name,p in components.items():
                z.write(p,name)
        verify(tmp)
        # Atomic publish without overwrite, on the same filesystem.
        os.link(tmp,out)
        print(f"Verified module: {out} ({out.stat().st_size:,} bytes)")
    finally:
        Path(tmp).unlink(missing_ok=True)

def main():
    if not __debug__:
        raise SystemExit("Do not disable validation with python -O")
    parser=argparse.ArgumentParser(description=__doc__)
    sub=parser.add_subparsers(dest="command",required=True)
    p=sub.add_parser("create")
    p.add_argument("model",type=Path)
    p.add_argument("output",type=Path)
    p.add_argument("--id",required=True)
    p.add_argument("--label",required=True)
    p.add_argument("--source",nargs="+",required=True)
    p.add_argument("--target",nargs="+",required=True)
    p.add_argument("--adapter",choices=sorted(GGUF|{CT2,CT2_LATIN}),default=CT2)
    p.add_argument("--license",required=True)
    p.add_argument("--origin",required=True)
    v=sub.add_parser("verify")
    v.add_argument("package",type=Path)
    args=parser.parse_args()
    if args.command=="create":
        create(args)
    else:
        m=verify(args.package)
        print(json.dumps({"verified":True,"id":m["modelId"],"sources":m["sources"],"targets":m["targets"],"adapter":m["adapter"]},ensure_ascii=False))
if __name__=="__main__":
    main()
