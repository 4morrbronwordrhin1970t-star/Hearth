package com.sal7one.common_jni.translation
import com.sal7one.hearth.core.modules.LocalModuleArchive
import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

fun main(args: Array<String>) {
    val work=File(args[0]); val packages=File(args[1])
    val models=mutableListOf<Routes.Model>()
    for (name in listOf("opus-latin-en.zip","opus-english-latin.zip")) {
        val archive=File(packages,name)
        val (manifest, staged)=archive.inputStream().use { LocalModuleArchive.stage(work,it) }
        val installed=LocalModuleArchive.publish(work,staged,manifest)
        val spec=Ct2Catalog.fromLocalModule(manifest)
        spec.verify(installed)
        Ct2Catalog.registerLocal(spec)
        val model=Routes.Model(spec.id,spec.sources,spec.targets,spec.directions.map{Routes.Direction(it.source,it.target)}.toSet())
        models += model
        var temporary: File?=null
        Ct2RuntimeInput.prepare(installed,spec).use { input ->
            check(input.nativeMode==0)
            if(spec.tokenizerMode==6) {
                check(input.encode("Rome is in Italy.")==">>lat_Latn<< Rome is in Italy.")
                check(Files.isSameFile(File(installed,"model.bin").toPath(),File(input.directory,"model.bin").toPath()))
                File(input.directory,"src.spm.model").copyTo(File(work,"derived-source.spm"),overwrite=true)
                temporary=input.directory
            } else check(input.encode("Roma in Italia est.")=="Roma in Italia est.")
            println("PASS archive stage/publish/hash/register/runtime-input: ${spec.id}; nativeMode=${input.nativeMode}")
        }
        check(temporary?.exists()!=true)
        spec.verify(installed)
    }
    Ct2Catalog.restoreLocal(work){error(it)}
    check(models.all{Ct2Catalog.find(it.id)!=null})
    val graph=Routes.Graph(models)
    check(graph.find("en","la")!!.single().modelId=="ct2-local-opus-en-latin-int8")
    check(graph.find("la","en")!!.single().modelId=="ct2-local-opus-latin-en-int8")
    println("PASS catalogue restore and both exact routes")
    println("No JNI/native Android invocation in this test")
}
