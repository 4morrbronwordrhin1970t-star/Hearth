#!/usr/bin/env python3
"""Generate declarations for local import only, from verified resource archives."""
import argparse,json,pathlib,hashlib,gzip,sqlite3
def digest(p):
    with p.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()
def generate(manifests,target):
    rows=[]
    pronunciation=[]
    for manifest in manifests:
        for r in json.loads(manifest.read_text())["resources"]:
            p=manifest.parent/r["file"]
            assert p.stat().st_size==r["bytes"] and digest(p)==r["sha256"]
            with gzip.open(p,"rb") as stream:
                assert hashlib.file_digest(stream,"sha256").hexdigest()==r["installed_sha256"]
            assert r["id"]=="lexicon-"+r["installed_sha256"]
            rows.append(r)
            # Additional local editions with genuine IPA can accompany a preferred gloss.
            if r["format"]=="hearth.lexicon" and r.get("supplemental_readings","-dictionary-" in r["file"]):
                db=sqlite3.connect(":memory:")
                try:
                    db.deserialize(gzip.decompress(p.read_bytes()))
                    if any(isinstance(sound,dict) and str(sound.get("ipa") or "").strip() not in ("","-","/")
                           for payload, in db.execute("SELECT payload FROM entry WHERE payload LIKE '%ipa%'")
                           for sound in json.loads(payload).get("sounds",[])):
                        pronunciation.append(r["id"])
                finally:db.close()
    assert len({r["id"] for r in rows})==len(rows)
    q=lambda s:json.dumps(s,ensure_ascii=False)
    items=[]
    for r in rows:
        fields=[q(r[k]) for k in ("id","file","language","format","gloss_language","source","revision","license")]+[str(r["entries"]),str(r["bytes"])+"L",q(r["sha256"]),str(r["installed_bytes"])+"L",q(r["installed_sha256"])]
        items.append("        LanguageResourceCatalog.Pack("+",".join(fields)+',baseUrl=""'+(",hasSpellingIndex=true" if r.get("spelling_index") else "")+")")
    extra="    val readingEditions=setOf<String>("+",".join(map(q,pronunciation))+")"
    target.write_text("package com.sal7one.hearth.core.registry\n\n/** Generated pinned local-only archives. Never advertised as downloadable. */\ninternal object LocalLanguageResourceCatalog {\n    val packs=listOf(\n"+",\n".join(items)+"\n    )\n"+extra+"\n}\n")
    print(len(rows),"verified local archives",sum(r["bytes"] for r in rows),"bytes")
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("output",type=pathlib.Path);p.add_argument("manifests",nargs="+",type=pathlib.Path);a=p.parse_args();generate(a.manifests,a.output)
