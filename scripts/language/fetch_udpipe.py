#!/usr/bin/env python3
"""Retrieve individual pinned model files, never repackage the noncommercial models."""
import concurrent.futures, hashlib, json, pathlib, sys, time, urllib.request
from fetch_zh_lexicons import fetch_gzip
dest=pathlib.Path(sys.argv[1])
rev="17d6bbfb7f138f9ba2cf04692f15d892becf0246"
repo="jwijffels/udpipe.models.ud.2.5"
names={"en":"english-ewt","zh":"chinese-gsd","es":"spanish-ancora","fr":"french-gsd","it":"italian-isdt","pt":"portuguese-bosque","de":"german-gsd","ro":"romanian-rrt","ca":"catalan-ancora","la":"latin-ittb"}
tree=json.loads((dest/"upstream-ud25-tree.json").read_text())["tree"]
def fetch(row):
    code,name=row
    filename=name+"-ud-2.5-191206.udpipe"
    item=next(x for x in tree if x["path"].endswith("/"+filename))
    url=f"https://raw.githubusercontent.com/{repo}/{rev}/{item['path']}"
    target=dest/filename
    for i in range(30):
        try:
            p=fetch_gzip(url,target,20,encoded=False,validate_gzip=False)
            if p:
                b=p.read_bytes()
                assert len(b)==item["size"] and hashlib.sha1(f"blob {len(b)}\0".encode()+b).hexdigest()==item["sha"]
                result={"language":code,"name":name,"filename":filename,"url":url,"revision":rev,"bytes":len(b),"sha256":hashlib.sha256(b).hexdigest(),"blob_sha":item["sha"],"license":"CC BY-NC-SA 4.0 (additional treebank conditions may apply)","license_url":"https://ufal.mff.cuni.cz/udpipe/1/models"}
                target.with_suffix(".manifest.json").write_text(json.dumps(result,indent=2)+"\n")
                print("VERIFIED",code,len(b),flush=True);return True
        except Exception as e:
            print(code,type(e).__name__,str(e),flush=True)
        time.sleep(0.5)
    return False
with concurrent.futures.ThreadPoolExecutor(max_workers=5) as pool:results=list(pool.map(fetch,names.items()))
raise SystemExit(0 if all(results) else 1)
