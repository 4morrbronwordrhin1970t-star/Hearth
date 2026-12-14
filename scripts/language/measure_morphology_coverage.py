#!/usr/bin/env python3
"""Measure distinct lemma coverage from the pinned morphology archives, not row counts.
Read all existing morphology declarations. Never download or change a resource."""
import argparse,gzip,hashlib,pathlib,re,sqlite3,tempfile,shutil

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("output",type=pathlib.Path)
    p.add_argument("archives",nargs="+",type=pathlib.Path)
    p.add_argument("--check",action="store_true")
    args=p.parse_args()
    registry=args.output.parent
    rows=[]
    for name in ("LanguageResourceCatalog.kt","LocalLanguageResourceCatalog.kt"):
        for line in (registry/name).read_text().splitlines():
            m=re.search(r'Pack\("(lexicon-[0-9a-f]{64})","([^"]+)","([^"]+)","hearth.morphology","und",',line)
            if not m:continue
            id,filename,lang=m.groups()
            path=next(d/filename for d in args.archives if (d/filename).is_file())
            hashes=re.findall(r'"([0-9a-f]{64})"',line)
            assert len(hashes)>=2 and hashes[-1]==id.removeprefix("lexicon-"),filename
            with path.open("rb") as f:assert hashlib.file_digest(f,"sha256").hexdigest()==hashes[-2],filename
            with tempfile.TemporaryDirectory(prefix="morphology-coverage-") as tmp:
                dbpath=pathlib.Path(tmp)/"data.sqlite"
                with gzip.open(path,"rb") as src,dbpath.open("wb") as out:shutil.copyfileobj(src,out)
                with dbpath.open("rb") as f:assert hashlib.file_digest(f,"sha256").hexdigest()==hashes[-1],filename
                with sqlite3.connect(dbpath) as db:
                    db.execute("PRAGMA temp_store=MEMORY")
                    assert db.execute("SELECT value FROM metadata WHERE key='language'").fetchone()==(lang,)
                    count=db.execute("SELECT count(DISTINCT lemma) FROM morphology").fetchone()[0]
                    assert count>0
            rows.append((id,count,filename))
            print(filename,count)
    assert rows and len({r[0] for r in rows})==len(rows)
    body="package com.sal7one.hearth.core.registry\n\n/** Distinct source lemmas measured from hash-verified morphology archives. */\ninternal object MorphologyCoverage {\n    val lemmaCounts=mapOf(\n"
    body+=",\n".join('        "%s" to %d'%(id,n) for id,n,_ in sorted(rows))
    body+="\n    )\n}\n"
    if args.check:assert args.output.read_text()==body,"Coverage manifest differs from measured data"
    else:args.output.write_text(body)
    print("Verified",len(rows),"morphology sources")
if __name__=="__main__":main()
