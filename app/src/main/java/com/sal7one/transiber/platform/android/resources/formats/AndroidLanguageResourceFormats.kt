package com.sal7one.transiber.platform.android.resources.formats

import android.content.Context
import android.net.Uri
import com.sal7one.common_jni.model.ModelIntegrity
import com.sal7one.hearth.core.registry.ModelDescriptor
import com.sal7one.hearth.core.resources.LanguageResourceFormats
import com.sal7one.hearth.core.resources.ResourceFormatAdapter
import com.sal7one.hearth.core.resources.ResourceFormatRegistry
import com.sal7one.transiber.platform.android.registry.UnderstandingModelRegistry
import com.sal7one.common_jni.translation.LocalTranslationSession
import com.sal7one.common_jni.translation.TranslationModelSpec
import com.sal7one.common_jni.translation.UnderstandingModelCatalog
import com.sal7one.transiber.platform.android.resources.*
import com.sal7one.transiber.platform.android.resources.downloads.DownloadAsset
import com.sal7one.transiber.platform.android.resources.translation.LocalTranslationModels
import com.sal7one.transiber.platform.android.runtime.ByokPolicy
import com.sal7one.transiber.platform.android.runtime.LocalModelPolicy
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class ResourceLicenseReview(val id:String,val label:String,val license:String,val url:String)

/** A resolved binding for a catalog resource. No transfer queue or installation state lives here. */
internal data class PinnedLanguageResource(
    val asset:DownloadAsset?,
    val filename:String,
    val requireLicense:(Context)->Unit = {},
    val requireDownload:(Context)->Unit = {},
    val pendingLicense:(Context)->ResourceLicenseReview? = {null},
    val acceptLicense:((Context)->Unit)? = null,
    val inspectInstalled:(Context,String)->Unit,
    val install:suspend (Context,Uri)->String,
    val remove:(Context)->Boolean,
    val descriptors:(Context)->List<ModelDescriptor>,
    val installed:(Context,SetupModelVerifier,Set<String>)->Boolean,

)

/** Composition root for the new language resource formats; identities/pins remain in their shared catalogs.
 * Existing FileDownloads and ResourceManager own all authoritative queue/inventory state. */
internal object AndroidLanguageResourceFormats {
    private val formats=ResourceFormatRegistry(listOf(
        ResourceFormatAdapter(LanguageResourceFormats.udpipe,SyntaxResourceCatalog.packs.map{it.id}) { id->
            SyntaxResourceCatalog.find(id)?.let{pack->
                PinnedLanguageResource(pack.asset(),pack.filename,
                    requireLicense={context->SyntaxModelStore(context).requireAccepted(pack)},
                    requireDownload={context->
                        SyntaxModelStore(context).requireAccepted(pack)
                        check(ByokPolicy.MODEL_DOWNLOADS){"Model downloads unavailable"}
                        check(SyntaxModelStore(context).available()){"UDPipe runtime unavailable"}
                    },
                    pendingLicense={context->
                        if(SyntaxModelStore(context).accepted(pack))null else
                            ResourceLicenseReview(pack.id,"UDPipe · "+pack.treebank,pack.license,pack.licenseUrl)
                    },
                    acceptLicense={context->SyntaxModelStore(context).accept(pack)},
                    inspectInstalled={context,installedId->
                        require(installedId==pack.id)
                        ModelIntegrity.inspect(SyntaxModelStore(context).file(pack),pack.sha256)
                    },
                    install={context,uri->SyntaxModelStore(context).install(pack,uri)},
                    remove={context->SyntaxModelStore(context).remove(pack)},
                    descriptors={context->pack.descriptors(SyntaxModelStore(context).available())},
                    installed={context,verifier,_->SyntaxModelStore(context).installed(pack,verifier)})
            }
        },
        ResourceFormatAdapter(LanguageResourceFormats.sqlite,LanguageResourceCatalog.packs.map{it.id}) { id->
            LanguageResourceCatalog.find(id)?.let{pack->
                PinnedLanguageResource(pack.asset,pack.filename,
                    inspectInstalled={context,installedId->
                        require(installedId==pack.id)
                        ModelIntegrity.inspect(File(context.filesDir,"language-lexicons/"+pack.installedSha256+".sqlite"),pack.installedSha256)
                    },
                    install={context,uri->
                        val job=currentCoroutineContext()
                        LexiconStore(context).install(uri,pack){job.ensureActive()}.id
                    },
                    remove={context->LexiconStore(context).remove("lexicon-"+pack.installedSha256)},
                    descriptors={_->pack.descriptors()},
                    installed={_,_,installedIds->pack.id in installedIds})
            }
        },
        ResourceFormatAdapter(LanguageResourceFormats.gguf,listOf(UnderstandingModelCatalog.qwen.id)) { id->
            UnderstandingModelCatalog.find(id)?.let{spec->
                PinnedLanguageResource(DownloadAsset(id,spec.url,spec.bytes,spec.sha256,spec.bytes),spec.fileName,
                    inspectInstalled={context,installedId->
                        require(installedId==spec.id)
                        ModelIntegrity.inspect(ggufStore(context).file(spec),spec.sha256)
                    },
                    install={context,uri->
                        check(LocalTranslationSession.qwenUnderstandingAvailable()){"Qwen understanding runtime unavailable"}
                        importPinnedGguf(context,uri,spec)
                        spec.id
                    },
                    remove={context->java.nio.file.Files.deleteIfExists(ggufStore(context).file(spec).toPath())},
                    descriptors={context->listOf(UnderstandingModelRegistry.qwenDescriptor(context))},
                    installed={context,verifier,_->runCatching{
                        val file=ggufStore(context).file(spec)
                        file.length()==spec.bytes && verifier.inspect(file,spec.sha256).sizeBytes==spec.bytes
                    }.getOrDefault(false)})
            }
        }
    ))
    fun find(id:String):PinnedLanguageResource?=formats.find(id)
    fun all():List<PinnedLanguageResource> = formats.all()
}

private fun ggufStore(context:Context)=LocalTranslationModels(File(context.filesDir,"translation-models"))

/** Shared existing GGUF import path, preserving the store's pinned streaming validation. */
internal suspend fun importPinnedGguf(context:Context,uri:Uri,spec:TranslationModelSpec):File=withContext(Dispatchers.IO){
    check(ByokPolicy.MODEL_DOWNLOADS){"Downloads are unavailable in the offline build"}
    LocalModelPolicy.requireAllowed(context,"model installation")
    val job=currentCoroutineContext()
    context.contentResolver.openInputStream(uri)?.use{
        ggufStore(context).import(it,spec){job.ensureActive()}
    }?:error("Cannot open downloaded translation model")
}
