package com.sal7one.hearth.desktop.data

import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*

internal data class DesktopLanguageResourceBinding(val card:DesktopModelCard,
    val descriptors:(syntaxAvailable:Boolean,understandingAvailable:Boolean)->List<ModelDescriptor>)

/** The same format keys and pins as Android, using the existing desktop archive/raw-file installer. */
internal object DesktopLanguageResourceFormats {
    private val formats=ResourceFormatRegistry(listOf(
        ResourceFormatAdapter(LanguageResourceFormats.sqlite,LanguageResourceCatalog.packs.map{it.id}){id->
            LanguageResourceCatalog.find(id)?.let{pack->
                val adapter=if(pack.morphology)"sqlite-morphology" else "sqlite-lexicon"
                DesktopLanguageResourceBinding(
                    DesktopModelCard(pack.id,pack.label,"language-data",null,adapter,setOf(pack.language),pack.source,pack.license,
                        "Pinned language data · "+pack.revision,emptyMap(),
                        listOf(DesktopModelArtifact(pack.filename,pack.url,pack.bytes,pack.sha256)),
                        archive=DesktopModelArchive("gzip","",pack.installedBytes,
                            listOf(DesktopModelArchiveFile(pack.installedSha256+".sqlite",pack.installedBytes,pack.installedSha256)))),
                    {_,_->pack.descriptors().map{it.copy(runtimeAvailable=DesktopLanguageDatabase.available())}})
            }
        },
        ResourceFormatAdapter(LanguageResourceFormats.udpipe,SyntaxResourceCatalog.packs.map{it.id}){id->
            SyntaxResourceCatalog.find(id)?.let{pack->
                DesktopLanguageResourceBinding(
                    DesktopModelCard(pack.id,"UDPipe · "+pack.treebank,"language-syntax",null,"udpipe-1.4",
                        setOf(pack.language),pack.url,pack.license,"Pinned syntax model · "+pack.revision,emptyMap(),
                        listOf(DesktopModelArtifact(pack.sha256+".udpipe",pack.url,pack.bytes,pack.sha256))),
                    {syntax,_->pack.descriptors(syntax)})
            }
        },
        ResourceFormatAdapter(LanguageResourceFormats.gguf,listOf(UnderstandingResource.id)){key->
            with(UnderstandingResource){
                if(key!=id)null else DesktopLanguageResourceBinding(
                    DesktopModelCard(id,label,family,null,adapter,languages,modelCard,license,
                        "Pinned instruction model for language understanding only",emptyMap(),
                        listOf(DesktopModelArtifact(id+".gguf",url,bytes,sha256))),
                    {_,understanding->listOf(descriptor(understanding))})
            }
        }
    ))
    fun find(id:String)=formats.find(id)
    fun cards()=formats.all().map{it.card}
}
