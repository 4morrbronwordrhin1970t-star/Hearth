#!/usr/bin/env python3
"""Download and construct supplemental lexical sources; preserve each source's provenance."""
import concurrent.futures, gzip, hashlib, json, pathlib, re, sqlite3, time, urllib.parse, urllib.request
from fetch_zh_lexicons import fetch_gzip
from build_lexicon import build, dump
ROOT=pathlib.Path(__file__).resolve().parents[3]/"language-data"
NAMES={"it":"意大利語","ro":"羅馬尼亞語","en":"英語","fr":"法語","es":"西班牙語","ca":"加泰羅尼亞語","de":"德語","pt":"葡萄牙語","la":"拉丁語"}
def fetch_retry(url,path,encoded=True,validate_gzip=True):
    for i in range(5):
        try:
            result=fetch_gzip(url,path,90,encoded=encoded,validate_gzip=validate_gzip)
            if result:return result
            print(path.name,"partial",flush=True)
        except OSError as e:
            print(path.name,str(e),flush=True)
            time.sleep(2)
    raise TimeoutError(path)
def manifest(path,src,metadata):
    with sqlite3.connect(path) as db:
        assert db.execute("pragma quick_check").fetchone()==("ok",)
        entries=db.execute("select count(*) from entry").fetchone()[0]
        forms=db.execute("select count(*) from form").fetchone()[0]
    row={**metadata,"entries":entries,"forms":forms,"bytes":path.stat().st_size,
        "sha256":hashlib.file_digest(path.open("rb"),"sha256").hexdigest(),
        "source_sha256":hashlib.file_digest(src.open("rb"),"sha256").hexdigest()}
    path.with_suffix(".manifest.json").write_text(json.dumps(row,ensure_ascii=False,indent=2)+"\n")
    print(path.name,"VERIFIED",entries,forms,flush=True)
def wiktionary(code):
    q=urllib.parse.quote(NAMES[code]);base=f"https://kaikki.org/zhwiktionary/{q}"
    for attempt in range(3):
        try:
            with urllib.request.urlopen(base+"/index.html",timeout=12) as res:
                match=re.search(r"data extracted on ([0-9-]+)",res.read().decode())
            break
        except (OSError, TimeoutError):
            if attempt==2: raise
    assert match
    rev=match[1];url=base+f"/kaikki.org-dictionary-{q}.jsonl"
    src=fetch_retry(url,ROOT/f"{code}-zh-traditional-{rev}.jsonl.gz")
    dest=ROOT/f"{code}-zh-traditional-{rev.replace('-','')}.sqlite"
    if not dest.exists():
        with gzip.open(src,"rt",encoding="utf-8") as lines:build(lines,dest,code,url,rev,"CC BY-SA 4.0; GFDL","zh")
    manifest(dest,src,{"language":code,"source":url,"revision":rev,"license":"CC BY-SA 4.0; GFDL","gloss_language":"zh"})
def cedict():
    url="https://www.mdbg.net/chinese/export/cedict/cedict_1_0_ts_utf-8_mdbg.txt.gz"
    src=fetch_retry(url,ROOT/"cedict.gz",False)
    with gzip.open(src,"rt",encoding="utf-8") as f:
        head=[next(f) for _ in range(30)]
    header=dict((line[2:].strip().split("=",1)) for line in head if line.startswith("#!") and "=" in line)
    print("CEDICT header",header,flush=True)
    assert header.get("date") and header.get("license")
    rev=header["date"].split("T")[0]
    license="CC BY-SA 4.0"
    assert "by-sa/4.0" in header["license"].lower(),header
    dest=ROOT/f"zh-cedict-{rev.replace('-','')}.sqlite"
    def records():
        with gzip.open(src,"rt",encoding="utf-8") as f:
            for line in f:
                if line.startswith("#") or not line.strip():continue
                m=re.fullmatch(r"(\S+) (\S+) \[([^\]]+)\] /(.+)/\s*",line)
                if not m:continue
                trad,simp,pinyin,defs=m.groups()
                record={"word":trad,"lang_code":"zh","pos":"unknown","sounds":[{"pinyin":pinyin,"tags":["pinyin"]}],"senses":[{"glosses":[v]} for v in defs.split("/") if v],"forms":[{"form":simp,"tags":["simplified"]}] if simp!=trad else []}
                yield dump(record)
    if not dest.exists():build(records(),dest,"zh",url,rev,license,"en")
    manifest(dest,src,{"language":"zh","source":url,"revision":rev,"license":license,"gloss_language":"en"})
def lexique():
    row=json.loads((ROOT/"lexique-source.json").read_text());p=fetch_retry(row["url"],ROOT/"lexique-source.db",False,False)
    b=p.read_bytes();assert len(b)==row["size"] and hashlib.sha1(f"blob {len(b)}\0".encode()+b).hexdigest()==row["blob_sha"]
    with sqlite3.connect(p) as db:print("Lexique schema",db.execute("SELECT name,sql FROM sqlite_master WHERE type='table'").fetchall(),flush=True)
def run(name):
    try:
        if name=="cedict":cedict()
        elif name=="lexique":lexique()
        else:wiktionary(name)
    except Exception as e:print(name,"FAILED",repr(e),flush=True);return False
    return True
if __name__=="__main__":
    import sys
    with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:results=list(pool.map(run,sys.argv[1:] or ["cedict","lexique","it","ro","en","fr"]))
    raise SystemExit(0 if all(results) else 1)

