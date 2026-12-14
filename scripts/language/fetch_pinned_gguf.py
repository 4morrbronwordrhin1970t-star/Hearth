#!/usr/bin/env python3
"""Bounded, resumable fixed-version GGUF range transfer. Publish the local file
only after verifying exact size and SHA-256. No credentials or remote uploads."""
import argparse, hashlib, json, pathlib, re, shutil, subprocess, tempfile

def headers(path):
    blocks=path.read_text(errors="replace").split("\n\n")
    result=[]
    for block in blocks:
        lines=block.splitlines()
        if not lines or not lines[0].startswith("HTTP/"):continue
        result.append((int(lines[0].split()[1]),dict((k.lower(),v.strip()) for line in lines[1:] if ":" in line for k,v in [line.split(":",1)])))
    return result

def transfer(url, total, expected, target, seconds, chunk):
    part=target.with_name(target.name+".part")
    marker=target.with_name(target.name+".pin.json")
    identity={"url":url,"bytes":total,"sha256":expected}
    if target.exists():
        with target.open("rb") as f:assert target.stat().st_size==total and hashlib.file_digest(f,"sha256").hexdigest()==expected
        print("VERIFIED",target.name,total);return
    if marker.exists():assert json.loads(marker.read_text())==identity,"Partial source identity changed"
    elif part.exists():raise ValueError("Unidentified partial file")
    else:marker.write_text(json.dumps(identity)+"\n")
    offset=part.stat().st_size if part.exists() else 0
    if offset>total:raise ValueError("Partial size exceeds pin")
    if offset<total:
        end=min(total-1,offset+chunk-1)
        if shutil.disk_usage(target.parent).free < (end-offset+1)+64*1024*1024:raise OSError("Insufficient safe free space for next range")
        with tempfile.TemporaryDirectory(dir=target.parent,prefix=".gguf-range-") as tmp:
            hdr=pathlib.Path(tmp)/"headers"; data=pathlib.Path(tmp)/"data"
            result=subprocess.run(["curl","-fsSL","--connect-timeout","8","--max-time",str(seconds),"--range",f"{offset}-{end}","--dump-header",str(hdr),"--output",str(data),url],capture_output=True)
            if not hdr.exists() or not data.exists():raise IOError("No usable range response")
            response=headers(hdr)
            if not response:raise IOError("Missing HTTP response")
            status,final=response[-1]
            linked={v.get("x-linked-etag","").strip('"') for _,v in response if "x-linked-etag" in v}
            if linked!={expected}:raise ValueError("Upstream linked checksum differs from pin")
            if status!=206 or final.get("content-range")!=f"bytes {offset}-{end}/{total}":raise ValueError("Unexpected returned byte range")
            count=data.stat().st_size
            if not 0<count<=end-offset+1:raise ValueError("Invalid range body size")
            if result.returncode not in (0,18,28):raise IOError(f"Range transfer failed: {result.returncode}")
            with data.open("rb") as f,part.open("ab") as out:shutil.copyfileobj(f,out)
            offset+=count
            print("PARTIAL",offset,"/",total,flush=True)
    if offset==total:
        with part.open("rb") as f:
            if f.read(4)!=b"GGUF":raise ValueError("Not GGUF")
            f.seek(0)
            if hashlib.file_digest(f,"sha256").hexdigest()!=expected:raise ValueError("Complete GGUF checksum mismatch")
        part.rename(target)
        print("VERIFIED",target.name,total)

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("url");p.add_argument("bytes",type=int);p.add_argument("sha256");p.add_argument("output",type=pathlib.Path)
    p.add_argument("--seconds",type=int,default=15);p.add_argument("--chunk",type=int,default=8*1024*1024)
    a=p.parse_args()
    if not a.url.startswith("https://huggingface.co/") or not re.fullmatch("[0-9a-f]{64}",a.sha256) or a.bytes<=0 or not 1<=a.seconds<=120 or not 1<=a.chunk<=64*1024*1024:raise ValueError("Invalid fixed model pin or transfer bounds")
    transfer(a.url,a.bytes,a.sha256,a.output,a.seconds,a.chunk)
if __name__=="__main__":main()
