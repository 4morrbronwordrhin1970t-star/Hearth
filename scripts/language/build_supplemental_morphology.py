"""Build source-attributed lexical morphology and frequency indexes."""
import csv,gzip,hashlib,json,pathlib,sqlite3,sys,unicodedata
from build_lexicon import normalize,dump,signatures
from build_morphology import build
ROOT=pathlib.Path(sys.argv[1])
def digest(p):
    with p.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()
def finish(p,source,raw):
    with sqlite3.connect(p) as db:
        count=db.execute("SELECT count(*) FROM morphology").fetchone()[0]
        assert db.execute("PRAGMA quick_check").fetchone()==("ok",)
    p.with_suffix(".manifest.json").write_text(json.dumps({**source,"file":p.name,"entries":count,"bytes":p.stat().st_size,"sha256":digest(p),"source_sha256":digest(raw)},indent=2)+"\n")
    print(p.name,count,flush=True)
raw=ROOT/"Lexique383.tsv"
source={"language":"fr","source":"https://www.lexique.org/databases/Lexique383/Lexique383.tsv","revision":"3.83","license":"CC BY-SA 4.0","blob_sha":digest(raw)}
p=ROOT/"fr-lexique383.sqlite"
if not p.exists():
    def records():
        with raw.open(encoding="utf-8-sig",newline="") as f:
            for r in csv.DictReader(f,delimiter="\t"):
                features=[r["cgram"]]+[k+"="+r[k] for k in ("genre","nombre","infover") if r[k]]
                yield "\t".join((r["lemme"],r["ortho"],";".join(features)))+"\n"
    build(records(),p,source)
    with sqlite3.connect(p) as db:
        db.executescript("CREATE TABLE spelling(normalized TEXT PRIMARY KEY,frequency INTEGER NOT NULL) WITHOUT ROWID; CREATE TABLE deletion(signature TEXT NOT NULL,word TEXT NOT NULL,PRIMARY KEY(signature,word)) WITHOUT ROWID;")
        with raw.open(encoding="utf-8-sig",newline="") as f:
            for r in csv.DictReader(f,delimiter="\t"):
                w=normalize(r["ortho"])
                freq=round(max(float(r["freqfilms2"] or 0),float(r["freqlivres"] or 0))*1000)
                db.execute("INSERT INTO spelling VALUES(?,?) ON CONFLICT(normalized) DO UPDATE SET frequency=max(frequency,excluded.frequency)",(w,freq))
        db.executemany("INSERT OR IGNORE INTO deletion VALUES(?,?)",((s,w) for (w,) in db.execute("SELECT normalized FROM spelling") for s in signatures(w)))
        assert db.execute("SELECT lemma FROM morphology WHERE surface='chevaux' AND lemma='cheval'").fetchone()
finish(p,source,raw)
raw=next(ROOT.glob("unimorph-lat-*.tsv.gz"))
source=next(r for r in json.loads((ROOT/"unimorph-sources.json").read_text()) if r["language"]=="la")
p=ROOT/"la-unimorph-unmarked-050924c9.sqlite"
def remove_macrons(s):return unicodedata.normalize("NFC","".join(c for c in unicodedata.normalize("NFD",s) if c!="\u0304"))
if not p.exists():
    def records():
        with gzip.open(raw,"rt",encoding="utf-8") as f:
            for line in f:
                a=line.rstrip("\r\n").split("\t")
                if len(a)!=3:continue
                lemma,surface,features=a
                unmarked=remove_macrons(surface)
                if unmarked!=surface:yield "\t".join((lemma,unmarked,features+";macron-omitted"))+"\n"
    build(records(),p,source)
finish(p,source,raw)
