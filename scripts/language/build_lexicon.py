#!/usr/bin/env python3
"""Build a versioned, single-language SQLite lexicon from Wiktextract JSONL(.gz).
Use '-' for a streamed JSONL source. Original records remain attributable."""
import argparse, gzip, hashlib, json, pathlib, sqlite3, sys, unicodedata

SCHEMA = """
PRAGMA user_version=1;
CREATE TABLE metadata(key TEXT PRIMARY KEY,value TEXT NOT NULL);
CREATE TABLE entry(id TEXT PRIMARY KEY, language TEXT NOT NULL, word TEXT NOT NULL,
 normalized TEXT NOT NULL, pos TEXT NOT NULL, payload TEXT NOT NULL);
CREATE INDEX entry_word ON entry(language,normalized);
CREATE TABLE form(normalized TEXT NOT NULL,entry_id TEXT NOT NULL REFERENCES entry(id),
 surface TEXT NOT NULL,tags TEXT NOT NULL,PRIMARY KEY(normalized,entry_id,surface,tags)) WITHOUT ROWID;
CREATE INDEX form_entry ON form(entry_id);
CREATE TABLE spelling(normalized TEXT PRIMARY KEY, frequency INTEGER NOT NULL DEFAULT 0) WITHOUT ROWID;
CREATE TABLE deletion(signature TEXT NOT NULL,word TEXT NOT NULL REFERENCES spelling(normalized),
 PRIMARY KEY(signature,word)) WITHOUT ROWID;
"""
def normalize(s):
    return unicodedata.normalize("NFC",s).strip().lower().replace("’","'")
def dump(v):
    return json.dumps(v,ensure_ascii=False,sort_keys=True,separators=(",",":"))
def signatures(s):
    if 2<=len(s)<=40 and not any(c.isspace() for c in s):
        return {s,*(s[:i]+s[i+1:] for i in range(len(s)))}
    return set()
def build(lines, output, language, source, revision, license, gloss_language):
    output=pathlib.Path(output)
    if output.exists(): raise FileExistsError(output)
    tmp=output.with_name(output.name+".partial")
    if tmp.exists(): raise FileExistsError(tmp)
    db=sqlite3.connect(tmp)
    count=0
    try:
        db.executescript(SCHEMA)
        db.execute("PRAGMA foreign_keys=ON")
        db.executemany("INSERT INTO metadata VALUES (?,?)", {
            "schema":"1","language":language,"source":source,"revision":revision,
            "license":license,"gloss_language":gloss_language,"format":"hearth.lexicon"
        }.items())
        for n,line in enumerate(lines,1):
            if not line.strip(): continue
            try: record=json.loads(line)
            except ValueError as e: raise ValueError(f"Invalid JSON at line {n}") from e
            if record.get("lang_code")!=language: continue
            word=record.get("word")
            if not isinstance(word,str) or not normalize(word): continue
            pos=record.get("pos") or ""
            senses=record.get("senses") or []
            if not senses: continue
            payload={k:record[k] for k in ("word","lang_code","pos","etymology_number","etymology_text","senses","sounds","forms","translations","synonyms","antonyms","related","derived","proverbs","original_title") if k in record}
            # Wiktextract editions can supply one etymology or an ordered list.
            parts=record.get("etymology_texts")
            if isinstance(parts,list):
                texts=[record.get("etymology_text"),*parts]
                texts=list(dict.fromkeys(x.strip() for x in texts if isinstance(x,str) and x.strip()))
                if texts: payload["etymology_text"]="\n".join(texts)
            # Keep entry-level translations separate; do not assign an ambiguous translation to a sense.
            encoded=dump(payload)
            key=hashlib.sha256(encoded.encode()).hexdigest()
            norm=normalize(word)
            cursor=db.execute("INSERT OR IGNORE INTO entry VALUES(?,?,?,?,?,?)",(key,language,word,norm,pos,encoded))
            if cursor.rowcount==0: continue
            count+=1
            db.execute("INSERT OR IGNORE INTO spelling(normalized) VALUES(?)",(norm,))
            db.executemany("INSERT OR IGNORE INTO deletion VALUES(?,?)",((d,norm) for d in sorted(signatures(norm))))
            forms=record.get("forms") or []
            # Some extractors attach the entire conjugation table to every inflected
            # entry. Only its canonical owner may contribute reverse form links.
            canonical={normalize(f["form"]) for f in forms if isinstance(f.get("form"),str) and "canonical" in (f.get("tags") or [])}
            if canonical and norm not in canonical: continue
            for f in forms:
                surface=f.get("form")
                if not isinstance(surface,str) or not normalize(surface) or surface=="-": continue
                tags=f.get("tags") or f.get("raw_tags") or []
                if any(t in tags for t in ("table-tags","class","inflection-template")): continue
                db.execute("INSERT OR IGNORE INTO form VALUES(?,?,?,?)",(normalize(surface),key,surface,dump(tags)))
            if count%10000==0: db.commit()
        if not count: raise ValueError("No matching dictionary entries")
        db.execute("INSERT INTO metadata VALUES('entries',?)",(str(count),))
        db.commit()
        if db.execute("PRAGMA quick_check").fetchone()!=("ok",): raise ValueError("SQLite integrity failure")
        db.close()
        tmp.rename(output)
        return count
    except BaseException:
        db.close()
        tmp.unlink(missing_ok=True)
        raise
def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("input");p.add_argument("output")
    for k in ("language","source","revision","license","gloss-language"):p.add_argument("--"+k,required=True)
    a=p.parse_args()
    stream=sys.stdin if a.input=="-" else (gzip.open(a.input,"rt",encoding="utf-8") if a.input.endswith(".gz") else open(a.input,encoding="utf-8"))
    with stream:
        print(build(stream,a.output,a.language,a.source,a.revision,a.license,a.gloss_language))
if __name__=="__main__":main()

