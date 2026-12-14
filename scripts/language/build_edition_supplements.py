#!/usr/bin/env python3
"""Rebuild local, independently attributable dictionaries and inflections from pinned Wiktionary editions."""
import argparse, gzip, json, pathlib
import build_lexicon, build_morphology
from build_wiktionary_morphology import tsv, digest
from package_resources import package

def build(root, target, output):
    target.mkdir(parents=True, exist_ok=True)
    inputs = json.loads(pathlib.Path(__file__).with_name("edition_sources.json").read_text())
    for item in inputs:
        path = root / item["file"]
        if digest(path) != item["sha256"]:
            raise ValueError(f"Source SHA-256 mismatch: {path}")
        language, edition, revision = item["language"], item["edition"], item["revision"]
        metadata = dict(language=language, source=item["url"], revision=revision, license="CC BY-SA 4.0; GFDL")
        for kind in item["formats"]:
            name = language+"-"+edition+"-"+kind+"-"+revision.replace("-","")+".sqlite"
            dest = target / name
            with gzip.open(path,"rt",encoding="utf-8") as lines:
                if kind == "dictionary":
                    count = build_lexicon.build(lines,dest,gloss_language=edition,**metadata)
                elif kind == "forms":
                    records = (json.loads(line) for line in lines if line.strip())
                    count = build_morphology.build(tsv(records,language),dest,dict(metadata,blob_sha=item["sha256"]))
                else:
                    raise ValueError(kind)
            receipt = dict(metadata,source_sha256=item["sha256"],entries=count,sha256=digest(dest))
            dest.with_suffix(".manifest.json").write_text(json.dumps(receipt,indent=2)+"\n")
            print(name,count,flush=True)
    package(target,output)

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    for arg in ["root","target","output"]: p.add_argument(arg,type=pathlib.Path)
    build(**vars(p.parse_args()))
