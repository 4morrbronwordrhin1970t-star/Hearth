import java.io.File
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.com.intellij.psi.PsiErrorElement
import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.psi.*

/** Syntax-tree inventory only. Does not pretend overloads, virtual dispatch or imports are resolved. */
fun main(args: Array<String>) {
    require(args.size == 2) { "manifest TSV (path, exact root), output directory" }
    val out = File(args[1]).apply { mkdirs() }
    val disposable = Disposer.newDisposable()
    try {
        val env = KotlinCoreEnvironment.createForProduction(disposable, CompilerConfiguration(),
            EnvironmentConfigFiles.JVM_CONFIG_FILES)
        val factory = KtPsiFactory(env.project, false)
        fun clean(s: String?) = s.orEmpty().replace("\t", " ").replace("\r", " ").replace("\n", " ").take(1000)
        fun parentDeclaration(e: PsiElement): String = generateSequence(e.parent) { it.parent }
            .filterIsInstance<KtNamedDeclaration>().firstOrNull()?.name.orEmpty()
        fun scope(e: PsiElement) = generateSequence(e.parent) { it.parent }
            .filterIsInstance<KtNamedDeclaration>().mapNotNull { it.name }.toList().asReversed().joinToString(".")
        var files = 0; var declarations = 0; var calls = 0; var errors = 0
        File(out, "kotlin-declarations.tsv").bufferedWriter().use { decl ->
            File(out, "kotlin-calls.tsv").bufferedWriter().use { call ->
                File(out, "kotlin-parse-errors.tsv").bufferedWriter().use { err ->
                    decl.appendLine("path\tline\tpackage\tscope\tkind\tname\tmodifiers\tcontract\treview")
                    call.appendLine("path\tline\tpackage\tcaller_scope\tcallee\treceiver\tnamed_args\tresolution")
                    err.appendLine("path\tline\tdescription")
                    for (entry in File(args[0]).readLines().filter { it.isNotBlank() }) {
                        val (path, root) = entry.split('\t', limit = 2)
                        val source = File(root, path).readText()
                        val file = factory.createFile(File(path).name, source)
                        val offsets = mutableListOf(0)
                        source.forEachIndexed { i, c -> if (c == '\n') offsets.add(i + 1) }
                        fun line(e: PsiElement): Int {
                            val pos = offsets.binarySearch(e.textOffset.coerceAtLeast(0))
                            return if (pos >= 0) pos + 1 else -pos - 1
                        }
                        val pkg = file.packageFqName.asString()
                        for (d in PsiTreeUtil.collectElementsOfType(file, KtDeclaration::class.java)) {
                            val contract = when (d) {
                                is KtNamedFunction -> d.valueParameters.joinToString(", ", "(", ")") { "${it.name}:${it.typeReference?.text.orEmpty()}" } + ":" + d.typeReference?.text.orEmpty()
                                is KtProperty -> d.typeReference?.text.orEmpty()
                                is KtClassOrObject -> d.superTypeListEntries.joinToString(", ") { it.text }
                                is KtParameter -> d.typeReference?.text.orEmpty()
                                is KtTypeAlias -> d.getTypeReference()?.text.orEmpty()
                                else -> ""
                            }
                            decl.appendLine(listOf(path,line(d).toString(),pkg,scope(d),d.javaClass.simpleName,
                                (d as? KtNamedDeclaration)?.name.orEmpty(),
                                d.modifierList?.text.orEmpty(),contract,"unreviewed").joinToString("\t", transform=::clean))
                            declarations++
                        }
                        for (c in PsiTreeUtil.collectElementsOfType(file, KtCallExpression::class.java)) {
                            val parent = c.parent as? KtQualifiedExpression
                            val receiver = parent?.takeIf { it.selectorExpression == c }?.receiverExpression?.text.orEmpty()
                            val named = c.valueArguments.mapNotNull { it.getArgumentName()?.asName?.asString() }.joinToString(",")
                            call.appendLine(listOf(path,line(c).toString(),pkg,scope(c),c.calleeExpression?.text.orEmpty(),
                                receiver,named,"unresolved").joinToString("\t", transform=::clean))
                            calls++
                        }
                        for (e in PsiTreeUtil.collectElementsOfType(file, PsiErrorElement::class.java)) {
                            err.appendLine(listOf(path,line(e).toString(),e.errorDescription).joinToString("\t", transform=::clean)); errors++
                        }
                        files++
                    }
                }
            }
        }
        println("Kotlin PSI files=$files declarations=$declarations calls=$calls parse_errors=$errors")
    } finally { Disposer.dispose(disposable) }
}
