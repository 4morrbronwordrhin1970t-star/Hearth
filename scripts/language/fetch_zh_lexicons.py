#!/usr/bin/env python3
"""Fetch versioned Chinese Wiktionary per-language sources with bounded range requests."""
import argparse, concurrent.futures, gzip, hashlib, json, os, pathlib, re, time, urllib.parse, urllib.request
from collections import Counter
from build_lexicon import build

LANGUAGES={"fr":"法语","es":"西班牙语","it":"意大利语","pt":"葡萄牙语","de":"德语","ro":"罗马尼亚语","ca":"加泰罗尼亚语","la":"拉丁语","zh":"汉语"}
def url_for(code):
    name=urllib.parse.quote(LANGUAGES[code])
    return f"https://kaikki.org/zhwiktionary/{name}/kaikki.org-dictionary-{name}.jsonl"

def fetch_gzip(url, path, budget, encoded=True, validate_gzip=True):
    part=path.with_suffix(".part")
    marker=path.with_suffix(".http.json")
    deadline=time.monotonic()+budget
    def publish():
        if validate_gzip:
            with gzip.open(part,"rb") as stream:
                while stream.read(1024*1024):pass
        part.replace(path)
        return path
    if path.exists():
        return path
    while time.monotonic()<deadline:
        offset=part.stat().st_size if part.exists() else 0
        previous=json.loads(marker.read_text()) if marker.exists() else {}
        if previous and previous.get("url") != url:
            raise ValueError("Different source URL for partial transfer")
        if offset and not previous.get("etag"):
            raise ValueError("Missing source identity; do not append unverified bytes")
        if offset:
            total=previous.get("total")
            if type(total) is not int or not offset<=total<=100*1024*1024:
                raise ValueError("Invalid saved transfer length")
            if offset==total:return publish()
        headers={"Accept-Encoding":"gzip" if encoded else "identity","Range":f"bytes={offset}-{offset+1048575}"}
        if offset:headers["If-Range"]=previous["etag"]
        with urllib.request.urlopen(urllib.request.Request(url,headers=headers),timeout=18) as response:
            etag=response.headers.get("ETag")
            if response.status!=206 or (encoded and response.headers.get("Content-Encoding")!="gzip") or not etag:
                raise ValueError("Server did not return a pinned gzip range")
            match=re.fullmatch(r"bytes (\d+)-(\d+)/(\d+)",response.headers.get("Content-Range",""))
            if not match:raise ValueError("Missing content range")
            first,last,total=map(int,match.groups())
            if first!=offset or not first<=last<total or last-first>=1048576 or total>100*1024*1024 or (previous and (previous["etag"]!=etag or previous["total"]!=total)):
                raise ValueError("Remote representation changed or size out of bounds")
            marker.write_text(json.dumps({"url":url,"etag":etag,"total":total}))
            with part.open("ab") as out:
                while time.monotonic()<deadline:
                    chunk=response.read1(min(65536,last+1-out.tell()))
                    if not chunk:raise OSError("Truncated source range")
                    out.write(chunk)
                    if out.tell()==last+1:break
            if part.stat().st_size==total:
                return publish()
    return None

def process(code, dest, budget):
    try:
        path=fetch_gzip(url_for(code),dest/f"{code}-zhwiktionary.jsonl.gz",budget)
        if path is None:
            print(code,"partial",flush=True);return False
        target=dest/f"{code}-zh-20261102.sqlite"
        if not target.exists():
            with gzip.open(path,"rt",encoding="utf-8") as lines:
                count=build(lines,target,code,url_for(code),"2026-11-02","CC BY-SA 4.0; GFDL","zh")
            print(code,count,"entries",target.stat().st_size,"bytes",flush=True)
        import sqlite3
        with sqlite3.connect(target) as db:
            assert db.execute("pragma quick_check").fetchone()==("ok",)
            entries=db.execute("select count(*) from entry").fetchone()[0]
            forms=db.execute("select count(*) from form").fetchone()[0]
        manifest={"schema":1,"language":code,"gloss_language":"zh","source":url_for(code),"revision":"2026-11-02","license":"CC BY-SA 4.0; GFDL","entries":entries,"forms":forms,"bytes":target.stat().st_size,"sha256":hashlib.file_digest(target.open("rb"),"sha256").hexdigest(),"source_sha256":hashlib.file_digest(path.open("rb"),"sha256").hexdigest()}
        target.with_suffix(".manifest.json").write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+"\n")
        print(code,"verified",entries,forms,flush=True)
        return True
    except Exception as exc:
        print(code,type(exc).__name__,str(exc),flush=True);return False

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("output",type=pathlib.Path);p.add_argument("languages",nargs="*",choices=list(LANGUAGES));p.add_argument("--seconds",type=int,default=20)
    a=p.parse_args();a.output.mkdir(parents=True,exist_ok=True)
    with concurrent.futures.ThreadPoolExecutor(max_workers=9) as pool:
        results=list(pool.map(lambda code:process(code,a.output,a.seconds),a.languages or LANGUAGES))
    print("verified",sum(results),"of",len(results),flush=True)
    raise SystemExit(0 if all(results) else 2)
if __name__=="__main__":main()

