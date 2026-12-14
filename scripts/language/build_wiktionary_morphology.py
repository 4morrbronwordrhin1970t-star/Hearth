#!/usr/bin/env python3
"""Extract explicit Wiktextract inflection evidence into the existing morphology schema.
Original tags and form-of glosses remain attributable; no conjugation is synthesized."""
import argparse, gzip, hashlib, json, pathlib
from build_lexicon import normalize
from build_morphology import build

# Exclude spelling alternatives, table metadata and non-inflection relationships.
INFLECTION = {"singular", "plural", "dual", "present", "past", "future", "participle", "infinitive", "gerund", "imperative", "indicative", "subjunctive", "conditional", "first-person", "second-person", "third-person", "nominative", "accusative", "genitive", "dative", "ablative", "vocative", "locative", "instrumental", "comparative", "superlative", "masculine", "feminine", "neuter"}
EXCLUDE = {"canonical", "alternative", "romanization", "table-tags", "class", "inflection-template", "transliteration"}

def rows(records, language):
    for r in records:
        word = r.get("word")
        if r.get("lang_code") != language or not isinstance(word, str) or not word.strip(): continue
        pos = r.get("pos") or "unknown"
        if not isinstance(pos, str): continue
        forms = r.get("forms") or []
        canonical = {normalize(f["form"]) for f in forms if isinstance(f.get("form"), str) and "canonical" in (f.get("tags") or [])}
        if not canonical or normalize(word) in canonical:
            for form in forms:
                surface = form.get("form")
                tags = form.get("tags") or []
                if not isinstance(surface, str) or not tags or not INFLECTION.intersection(tags) or EXCLUDE.intersection(tags): continue
                yield word, surface, ["POS="+pos, *tags, *("raw-tag="+t for t in form.get("raw_tags", []) if isinstance(t,str))]
        for sense in r.get("senses") or []:
            tags = sense.get("tags") or []
            if "form-of" not in tags: continue
            for link in sense.get("form_of") or []:
                lemma = link.get("word")
                if not isinstance(lemma,str) or normalize(lemma)==normalize(word): continue
                # A source may encode inflection details only in a natural-language gloss.
                # Keep that original gloss labelled; never guess a normalized feature from it.
                yield lemma, word, ["POS="+pos, *tags, *("source-gloss="+g for g in sense.get("glosses",[]) if isinstance(g,str)), *("raw-tag="+t for t in sense.get("raw_tags",[]) if isinstance(t,str))]

def clean(value):
    return " ".join(value.split()).replace(";", "；")

def tsv(records, language):
    for lemma, surface, features in rows(records, language):
        if any(c in lemma+surface for c in "\t\r\n") or not lemma.strip() or not surface.strip(): continue
        yield "\t".join((lemma, surface, ";".join(clean(f) for f in features if isinstance(f,str) and f.strip())))+"\n"

def digest(path):
    with path.open("rb") as f: return hashlib.file_digest(f,"sha256").hexdigest()

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("input",type=pathlib.Path); p.add_argument("manifest",type=pathlib.Path); p.add_argument("output",type=pathlib.Path)
    a=p.parse_args(); m=json.loads(a.manifest.read_text()); sha=digest(a.input)
    if sha!=m["source_sha256"]: raise ValueError("Pinned source checksum mismatch")
    source={k:m[k] for k in ("language","source","revision","license")}
    source["blob_sha"]=sha
    with gzip.open(a.input,"rt",encoding="utf-8") as f: count=build(tsv((json.loads(line) for line in f if line.strip()),m["language"]),a.output,source)
    a.output.with_suffix(".manifest.json").write_text(json.dumps({**source,"schema":1,"file":a.output.name,"entries":count,"bytes":a.output.stat().st_size,"sha256":digest(a.output),"source_sha256":sha},ensure_ascii=False,indent=2)+"\n")
    print(a.output.name,count,flush=True)
if __name__=="__main__": main()
