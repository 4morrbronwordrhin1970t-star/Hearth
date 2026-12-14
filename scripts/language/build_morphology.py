#!/usr/bin/env python3
"""Build separately attributable, indexed UniMorph data. No dictionary meanings are invented."""
import argparse, concurrent.futures, gzip, hashlib, io, json, os, pathlib, sqlite3, tarfile, time, urllib.request
from build_lexicon import normalize,dump

def build(stream,output,source):
    output=pathlib.Path(output);temp=output.with_suffix(".partial")
    if output.exists() or temp.exists():raise FileExistsError(output)
    db=sqlite3.connect(temp)
    try:
        db.executescript("""
            PRAGMA user_version=1;
            CREATE TABLE metadata(key TEXT PRIMARY KEY,value TEXT NOT NULL);
            CREATE TABLE morphology(surface TEXT NOT NULL,lemma TEXT NOT NULL,features TEXT NOT NULL,
                PRIMARY KEY(surface,lemma,features)) WITHOUT ROWID;
        """)
        db.executemany("INSERT INTO metadata VALUES(?,?)",{
            "schema":"1","format":"hearth.morphology","language":source["language"],"source":source["source"],
            "revision":source["revision"],"license":source["license"],"gloss_language":"und",
            "source_blob_sha":source["blob_sha"]
        }.items())
        batch=[]
        for line in stream:
            parts=line.rstrip("\r\n").split("\t")
            if len(parts)!=3:continue
            lemma,surface,features=parts
            lemma=lemma.strip(); surface=normalize(surface)
            if not lemma or not surface or not features or len(surface)>160 or len(lemma)>160:continue
            batch.append((surface,lemma,dump(features.split(";"))))
            if len(batch)>=5000:
                db.executemany("INSERT OR IGNORE INTO morphology VALUES(?,?,?)",batch);batch.clear()
        db.executemany("INSERT OR IGNORE INTO morphology VALUES(?,?,?)",batch)
        count=db.execute("SELECT count(*) FROM morphology").fetchone()[0]
        if not count:raise ValueError("No inflection rows")
        db.execute("CREATE INDEX morphology_lemma ON morphology(lemma)")
        db.execute("INSERT INTO metadata VALUES('entries',?)",(str(count),))
        db.commit()
        if db.execute("PRAGMA quick_check").fetchone()!=("ok",):raise ValueError("Invalid morphology database")
        db.close();temp.rename(output)
        return count
    except BaseException:
        db.close();temp.unlink(missing_ok=True);raise

def get_source(row,dest,budget):
    iso=row["iso"];rev=row["revision"]
    from fetch_zh_lexicons import fetch_gzip
    path=fetch_gzip(row["url"],dest/f"unimorph-{iso}-{rev[:8]}.tsv.gz",budget)
    if path is None:raise TimeoutError("Partial pinned gzip transfer; resumable")
    sha=hashlib.sha1(f"blob {row['size']}\0".encode());total=0
    with gzip.open(path,"rb") as stream:
        while data:=stream.read(1048576):
            total+=len(data);sha.update(data)
    if sha.hexdigest()!=row["blob_sha"] or total!=row["size"]:raise ValueError("Pinned Git blob mismatch")
    output=dest/f"{row['language']}-unimorph-{rev[:8]}.sqlite"
    if not output.exists():
        with gzip.open(path,"rt",encoding="utf-8") as stream:count=build(stream,output,row)
    else:
        with sqlite3.connect(output) as db:count=db.execute("SELECT count(*) FROM morphology").fetchone()[0]
    manifest={"schema":1,**row,"file":output.name,"entries":count,"bytes":output.stat().st_size,
        "sha256":hashlib.file_digest(output.open("rb"),"sha256").hexdigest()}
    output.with_suffix(".manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
    print(row["language"],"verified",count,output.stat().st_size,flush=True)

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("output",type=pathlib.Path);p.add_argument("languages",nargs="*");p.add_argument("--seconds",type=int,default=20)
    a=p.parse_args()
    rows=[row for row in json.loads((a.output/"unimorph-sources.json").read_text()) if not a.languages or row["language"] in a.languages]
    def worker(row):
        try:get_source(row,a.output,a.seconds);return True
        except Exception as e:print(row["language"],type(e).__name__,str(e),flush=True);return False
    with concurrent.futures.ThreadPoolExecutor(max_workers=5) as pool:results=list(pool.map(worker,rows))
    print("verified",sum(results),"of",len(rows),flush=True)
    raise SystemExit(0 if all(results) else 2)
if __name__=="__main__":main()

