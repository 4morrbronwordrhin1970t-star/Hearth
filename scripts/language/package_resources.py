#!/usr/bin/env python3
"""Produce deterministic compressed SQLite resources and an immutable catalog."""
import argparse, gzip, hashlib, json, pathlib, shutil, sqlite3

def digest(path):
    with path.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()

def package(data, output):
    output.mkdir(parents=True,exist_ok=True)
    rows=[]
    for p in sorted(data.glob("*.sqlite")):
        manifest=p.with_suffix(".manifest.json")
        if not manifest.is_file():continue
        m=json.loads(manifest.read_text())
        expected=m.get("sha256")
        assert expected==digest(p),p
        with sqlite3.connect(p) as db:
            assert db.execute("PRAGMA quick_check").fetchone()==("ok",),p
            meta=dict(db.execute("SELECT key,value FROM metadata"))
            assert meta["format"] in ("hearth.lexicon","hearth.morphology")
            spelling_index=db.execute("SELECT count(*) FROM sqlite_master WHERE type='table' AND name IN ('spelling','deletion')").fetchone()[0]==2
        name=p.name+".gz";out=output/name
        if not out.exists():
            tmp=out.with_suffix(".part")
            with p.open("rb") as src,tmp.open("wb") as raw,gzip.GzipFile(filename="",mode="wb",fileobj=raw,compresslevel=6,mtime=0) as gz:shutil.copyfileobj(src,gz,1024*1024)
            tmp.rename(out)
        with gzip.open(out,"rb") as f:assert hashlib.file_digest(f,"sha256").hexdigest()==expected,out
        rows.append({"id":"lexicon-"+expected,"file":name,"language":meta["language"],
            "format":meta["format"],"spelling_index":spelling_index,"gloss_language":meta["gloss_language"],"revision":meta["revision"],
            "source":meta["source"],"license":meta["license"],"entries":int(meta.get("entries","0")),
            "bytes":out.stat().st_size,"sha256":digest(out),"installed_bytes":p.stat().st_size,
            "installed_sha256":expected,"replaces":m.get("replaces",[]),"original_source_sha256":m.get("source_sha256") or m.get("blob_sha")})
    (output/"language-resources.json").write_text(json.dumps({"schema":1,"resources":rows},ensure_ascii=False,indent=2)+"\n")
    print(len(rows),"resources",sum(r["bytes"] for r in rows),"compressed bytes",flush=True)
    return rows

def kotlin(rows, url, target):
    q=lambda value:json.dumps(value,ensure_ascii=False)
    items=[]
    for r in rows:
        replaces=r.get("replaces",[])
        assert isinstance(replaces,list) and all(isinstance(x,str) and x.startswith("lexicon-") and len(x)==72 for x in replaces)
        upgrade=(",replaces=setOf("+",".join(q(x) for x in replaces)+")") if replaces else ""
        items.append("        Pack("+",".join([q(r["id"]),q(r["file"]),q(r["language"]),q(r["format"]),q(r["gloss_language"]),q(r["source"]),q(r["revision"]),q(r["license"]),str(r["entries"]),str(r["bytes"])+"L",q(r["sha256"]),str(r["installed_bytes"])+"L",q(r["installed_sha256"])])+(",hasSpellingIndex=true" if r.get("spelling_index") else "")+upgrade+")")
    template="""package com.sal7one.hearth.core.registry


/** Generated from verified language resource assets; never infer pins from a mutable URL. */
object LanguageResourceCatalog {
    private const val BASE=URL
    data class Pack(val id:String,val filename:String,val language:String,val format:String,val glossLanguage:String,
        val source:String,val revision:String,val license:String,val entries:Int,val bytes:Long,val sha256:String,
        val installedBytes:Long,val installedSha256:String,val baseUrl:String=BASE,val hasSpellingIndex:Boolean=false,val requires:List<ResourceRequirement> = emptyList(),val replaces:Set<String> = emptySet()){
        val morphology get()=format=="hearth.morphology"
        val downloadable get()=baseUrl.isNotBlank()
        val url get()=if(downloadable)"$baseUrl/$filename" else ""
        val pin get()=ResourcePin(id,url,bytes,sha256,revision)
        val capabilities get()=languageDataCapabilities(morphology) + if(morphology && hasSpellingIndex) listOf(ModelCapability.SPELLING) else emptyList()
        val spellingIndex get()=hasSpellingIndex
        val label get()=language+" · "+(if(morphology)"Morphology" else "Dictionary ($glossLanguage)")+" · "+entries
        fun descriptors()=capabilities.map{cap->ModelDescriptor(id,label,cap,setOf(language),
            if(morphology)"sqlite-morphology" else "sqlite-lexicon",if(downloadable)setOf(id)else emptySet(),
            provenance=ModelProvenance(source,license,revision,if(downloadable)listOf(pin)else emptyList(),installation=ModelInstallContract(
                if(morphology)"sqlite-morphology" else "sqlite-lexicon",
                files=listOf(ModelFileRequirement("$installedSha256.sqlite",installedBytes,installedSha256)))))}
    }
    val packs=listOf(
ITEMS
    )
    val requirements:Map<ResourceIdentity,List<ResourceRequirement>> get()=packs.filter{it.requires.isNotEmpty()}
        .flatMap{pack->pack.capabilities.map{ResourceIdentity(it,pack.id) to pack.requires}}.toMap()
    val supersedes:Map<ResourceIdentity,Set<ResourceIdentity>> get()=packs.filter{it.replaces.isNotEmpty()}
        .flatMap{pack->pack.capabilities.map{cap->ResourceIdentity(cap,pack.id) to pack.replaces.map{ResourceIdentity(cap,it)}.toSet()}}.toMap()
    fun find(id:String)=packs.firstOrNull{it.id==id}
}
"""
    if target.with_name("LocalLanguageResourceCatalog.kt").is_file():
        template=template.replace("    )\n    val requirements:", "    ) + LocalLanguageResourceCatalog.packs\n    val requirements:", 1)
    target.write_text(template.replace("BASE=URL","BASE="+q(url)).replace("ITEMS",",\n".join(items)))

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("data",type=pathlib.Path);p.add_argument("output",type=pathlib.Path)
    p.add_argument("--catalog",type=pathlib.Path);p.add_argument("--base-url");a=p.parse_args()
    rows=package(a.data,a.output)
    if a.catalog:
        assert a.base_url and a.base_url.startswith("https://")
        kotlin(rows,a.base_url.rstrip("/"),a.catalog)
if __name__=="__main__":main()

