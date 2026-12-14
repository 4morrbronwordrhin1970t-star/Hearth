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
def replacement_args(r):
    replacements=r.get("replaces",[])
    assert isinstance(replacements,list) and all(isinstance(x,str) and x.startswith("udpipe-") and len(x)==71 for x in replacements)
    return ",replaces=setOf("+",".join(q(x) for x in replacements)+")" if replacements else ""
out.write_text("""package com.sal7one.hearth.core.registry

/** Generated from pinned upstream UD 2.5 model manifests. No model weights are bundled. */
object SyntaxResourceCatalog {
    data class Pack(val language:String,val treebank:String,val filename:String,val url:String,
        val revision:String,val bytes:Long,val sha256:String,val license:String,val licenseUrl:String,val replaces:Set<String> = emptySet()){
        val id get()="udpipe-"+sha256
        fun descriptor(runtimeAvailable:Boolean)=ModelDescriptor(id,"UDPipe · "+treebank,ModelCapability.TEXT_ANALYSIS,
            setOf(language),"udpipe-1.4",setOf(id),
            provenance=ModelProvenance(url,license,revision,listOf(ResourcePin(id,url,bytes,sha256,revision)),
                installation=ModelInstallContract("udpipe-1.4",files=listOf(ModelFileRequirement(sha256+".udpipe",bytes,sha256)))),
            runtimeAvailable=runtimeAvailable)
        fun descriptors(runtimeAvailable:Boolean)=descriptor(runtimeAvailable).let{
            listOf(it,it.copy(capability=ModelCapability.SYNTAX))
        }
    }
    val packs=listOf(
"""+",\n".join("        Pack("+",".join([q(r["language"]),q(r["name"]),q(r["filename"]),q(r["url"]),q(r["revision"]),str(r["bytes"])+"L",q(r["sha256"]),q(r["license"]),q(r["license_url"])])+replacement_args(r)+")" for r in rows)+"""
    )
    val supersedes:Map<ResourceIdentity,Set<ResourceIdentity>> get()=packs.filter{it.replaces.isNotEmpty()}
        .flatMap{pack->listOf(ModelCapability.TEXT_ANALYSIS,ModelCapability.SYNTAX).map{cap->
            ResourceIdentity(cap,pack.id) to pack.replaces.map{ResourceIdentity(cap,it)}.toSet()}}.toMap()
    fun find(id:String)=packs.firstOrNull{it.id==id}
}
""")
print("Generated",len(rows),"verified syntax resources")

