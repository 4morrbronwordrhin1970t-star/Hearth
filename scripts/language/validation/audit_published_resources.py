"""Audit release pins, actual download responses, and existing local database archives.
No large remote downloads or production modifications."""
import concurrent.futures as cf
import gzip,hashlib,json,pathlib,re,sqlite3,sys,tempfile,urllib.request,shutil
source=pathlib.Path(sys.argv[1]).resolve()
parent=source.parent
out=pathlib.Path(sys.argv[2])
def request(url,range_header=None):
    headers={"User-Agent":"Hearth-resource-audit"}
    if range_header: headers["Range"]=range_header
    return urllib.request.urlopen(urllib.request.Request(url,headers=headers),timeout=15)
def pin(path):
    with path.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()
rows=[]
for directory,tag in [("language-delivery","language-resources-20261211-v1"),("language-delivery-v2","language-resources-20261211-v2")]:
    base=parent/directory
    release="https://api.github.com/repos/4morrbronwordrhin1970t-star/Hearth/releases/tags/"+tag
    with request(release) as r: assets={x["name"]:x for x in json.load(r)["assets"]}
    for row in json.loads((base/"language-resources.json").read_text())["resources"]:
        asset=assets[row["file"]]
        assert asset["size"]==row["bytes"] and asset["digest"]=="sha256:"+row["sha256"],row["file"]
        rows.append(dict(row,local=str(base/row["file"]),url=asset["browser_download_url"],release=tag))
syntax=source/"hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core/registry/SyntaxResourceCatalog.kt"
syntax_rows=[]
for line in syntax.read_text().splitlines():
    if line.strip().startswith('Pack("'):
        q=re.findall(r'"([^"]*)"',line)
        n=int(re.search(r',(\d+)L,',line)[1])
        syntax_rows.append(dict(language=q[0],filename=q[2],url=q[3],bytes=n,sha256=q[5],local=str(parent/"syntax-data"/q[2])))
def reach(row):
    try:
        with request(row["url"],"bytes=0-0") as r:
            status=r.status;data=r.read(1)
            return {"status":status,"first_byte":data.hex(),"content_range":r.headers.get("Content-Range"),"content_length":r.headers.get("Content-Length"),"reachable":bool(data) and status in (200,206)}
    except Exception as e:return {"reachable":False,"error":str(e)}
with cf.ThreadPoolExecutor(max_workers=5) as pool:
    result=list(pool.map(reach,rows+syntax_rows))
for row,network in zip(rows+syntax_rows,result):
    row["network"]=network
    p=pathlib.Path(row["local"])
    row["local_pin"]=p.stat().st_size==row["bytes"] and pin(p)==row["sha256"]
# One expanded database at a time: real SQLite contents, not just manifest counts.
for row in rows:
    with tempfile.TemporaryDirectory(dir="/dev/shm",prefix="hearth-resource-audit-") as tmp:
        db=pathlib.Path(tmp)/"data.sqlite"
        with gzip.open(row["local"],"rb") as src,db.open("wb") as dst:shutil.copyfileobj(src,dst,1024*1024)
        assert db.stat().st_size==row["installed_bytes"] and pin(db)==row["installed_sha256"],row["file"]
        with sqlite3.connect("file:"+str(db)+"?mode=ro",uri=True) as conn:
            meta=dict(conn.execute("select key,value from metadata"))
            assert conn.execute("pragma quick_check(1)").fetchone()==("ok",),row["file"]
            assert all(meta[k]==row[k] for k in ["language","source","revision","license","format","gloss_language"]),row["file"]
            table="morphology" if row["format"]=="hearth.morphology" else "entry"
            row["actual_rows"]=conn.execute("select count(*) from "+table).fetchone()[0]
            assert row["actual_rows"]>0
            tables={t[0] for t in conn.execute("select name from sqlite_master where type='table'")}
            row["spelling_rows"]=conn.execute("select count(*) from spelling").fetchone()[0] if "spelling" in tables else 0
            row["form_rows"]=conn.execute("select count(*) from form").fetchone()[0] if "form" in tables else 0
            row["sqlite_verified"]=True
    print(row["file"],row["actual_rows"],"spelling",row["spelling_rows"],"remote",row["network"],flush=True)
out.write_text(json.dumps({"sqlite":rows,"syntax":syntax_rows},ensure_ascii=False,indent=2))
print("SQLite verified",sum(r["sqlite_verified"] for r in rows),"/",len(rows),"local pins",sum(r["local_pin"] for r in rows+syntax_rows),"/",len(rows+syntax_rows),"reachable",sum(r["network"]["reachable"] for r in rows+syntax_rows),"/",len(rows+syntax_rows))
