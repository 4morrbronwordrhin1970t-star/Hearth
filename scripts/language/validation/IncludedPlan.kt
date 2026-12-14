import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*
import java.util.zip.ZipFile

/** Exercise the language picker with actual packaged filenames and pinned sizes on a fresh install. */
fun main(args: Array<String>) {
    val included = ZipFile(args.single()).use { zip ->
        zip.entries().asSequence().filter { !it.isDirectory && it.name.startsWith("assets/hearth-language/") }
            .map { it.name.substringAfterLast('/') }.toSet()
    }
    val language = LanguageResourceCatalog.packs
    val syntax = SyntaxResourceCatalog.packs
    val inventory = ResourceInventory(CapabilityRegistry(
        language.flatMap { it.descriptors() } + syntax.flatMap { it.descriptors(true) }
    ), emptySet(), emptyMap())
    val ids = (language.filter { it.filename in included }.map { it.id } +
        syntax.filter { it.filename in included }.map { it.id }).toSet()
    check(ids.size == included.size)
    fun transfer(id: String): ResourceTransfer? =
        LanguageResourceCatalog.find(id)?.takeIf { it.downloadable }?.let { ResourceTransfer(id,it.bytes,it.installedBytes) }
            ?: SyntaxResourceCatalog.find(id)?.let { ResourceTransfer(id,it.bytes,it.bytes) }
    fun file(id: String) = LanguageResourceCatalog.find(id)?.filename ?: SyntaxResourceCatalog.find(id)!!.filename
    val caps = setOf(ModelCapability.DICTIONARY, ModelCapability.MORPHOLOGY, ModelCapability.SPELLING, ModelCapability.SYNTAX)
    for (code in listOf("en","zh","es","fr","it","pt","de","ro","ca","la")) {
        val req = LanguagePreparationRequest(code,if (code=="zh") "en" else "zh",caps)
        val preview = ResourceCoordinator.prepareLanguage(inventory,req,ids,::transfer)
        val missing = preview.choices.filter { it.status == PreparationStatus.UNAVAILABLE }.map { it.capability }.toSet()
        val selected = req.copy(capabilities=caps - missing)
        val plan = ResourceCoordinator.prepareLanguage(inventory,selected,ids,::transfer)
        check(plan.choices.map { it.capability }.toSet() == selected.capabilities)
        check(plan.choices.all { it.status == PreparationStatus.NEEDS_RESOURCES })
        val dictionary = plan.choices.single { it.capability==ModelCapability.DICTIONARY }.models.first()
        check(LanguageResourceCatalog.find(dictionary.id)?.glossLanguage == req.referenceLanguage)
        val dictChoice=plan.choices.single{it.capability==ModelCapability.DICTIONARY}
        if(code in setOf("es","ca","it","pt","la"))check(dictChoice.models.size>=2)
        val manual=req.copy(capabilities=setOf(ModelCapability.DICTIONARY),selectedModels=mapOf(ModelCapability.DICTIONARY to setOf(dictionary.id)))
        check(ResourceCoordinator.prepareLanguage(inventory,manual,ids,::transfer).models.map{it.id}==listOf(dictionary.id))
        val files = plan.models.map { it.id }.toSet()
        val remote = plan.batch.transfers.map { it.id }
        check(remote.distinct().size == remote.size && remote.toSet() == files - ids)
        check(plan.batch.remainingBytes == remote.sumOf { transfer(it)!!.bytes })
        if (code=="en") check(missing.isEmpty() && remote.isEmpty() && files.size==3)
        val local = inventory.copy(installed=(language.flatMap { it.descriptors() }+syntax.flatMap{it.descriptors(true)}).filter { it.id in files && it.id in ids }.map { it.capability to it.id }.toSet())
        val next = ResourceCoordinator.prepareLanguage(local,selected,ids,::transfer)
        check(next.models.none { it.id in ids } && next.models.all{it in plan.models} && next.missingAssets==plan.missingAssets)
        val ready = inventory.copy(installed=plan.models.map { it.capability to it.id }.toSet())
        val after = ResourceCoordinator.prepareLanguage(ready,selected,ids,::transfer)
        check(after.choices.all { it.status==PreparationStatus.READY } && after.batch.transfers.isEmpty())
        println(listOf(code,missing,(files intersect ids).map(::file),remote.map(::file),plan.batch.remainingBytes).joinToString(" | "))
    }
    println("PASS ten preparation plans and simulated installed states")
}
