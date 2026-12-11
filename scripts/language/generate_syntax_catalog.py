#!/usr/bin/env python3
"""Generate Kotlin catalogue from locally hash-verified upstream model manifests."""
import json,pathlib,sys,hashlib
root=pathlib.Path(sys.argv[1]);out=pathlib.Path(sys.argv[2])
rows=[]
for p in sorted(root.glob("*.manifest.json")):
 r=json.loads(p.read_text())
 f=root/r["filename"]
 assert f.stat().st_size==r["bytes"]
 with f.open("rb") as stream:assert hashlib.file_digest(stream,"sha256").hexdigest()==r["sha256"]
 rows.append(r)
q=lambda x:json.dumps(x,ensure_ascii=False)
out.write_text("""package com.sal7one.transiber.platform.android.resources

/** Generated from pinned upstream UD 2.5 model manifests. No model weights are bundled. */
internal object SyntaxResourceCatalog {
    data class Pack(val language:String,val treebank:String,val filename:String,val url:String,
        val revision:String,val bytes:Long,val sha256:String,val license:String,val licenseUrl:String){
        val id get()="udpipe-"+sha256
    }
    val packs=listOf(
"""+",\n".join("        Pack("+",".join([q(r["language"]),q(r["name"]),q(r["filename"]),q(r["url"]),q(r["revision"]),str(r["bytes"])+"L",q(r["sha256"]),q(r["license"]),q(r["license_url"])])+")" for r in rows)+"""
    )
    fun find(id:String)=packs.firstOrNull{it.id==id}
}
""")
print("Generated",len(rows),"verified syntax resources")

