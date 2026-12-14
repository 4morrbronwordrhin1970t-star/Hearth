package com.sal7one.transiber.platform.android.tasks.translation

import android.content.Context
import com.sal7one.common_jni.translation.UnderstandingModelCatalog
import com.sal7one.hearth.core.workspace.*
import com.sal7one.transiber.platform.android.resources.ResourceManager
import kotlinx.coroutines.flow.mapNotNull

/** The existing resource manager supplies verified descriptors. The ports bind the
 * selected IDs, never choose product flow or own a second inventory. */
internal object AndroidWorkspaceAdapters {
    fun inventories(context:Context)=ResourceManager.get(context.applicationContext).state.mapNotNull{
        it.snapshot?.inventory?.takeIf{_->it.error==null}
    }
    suspend fun ports(context:Context,subject:WorkspaceSubject,owner:AndroidUnderstandingTasks.Owner):WorkspacePorts {
        val manager=ResourceManager.get(context.applicationContext)
        val plan=WorkspaceResourcePlan(manager.read().inventory,subject,UnderstandingModelCatalog.qwen.id)
        val lexical=plan.installedLexical.toList()
        val syntax=plan.installedSyntax.toList()
        val understanding=plan.understanding.firstOrNull{it.id in plan.installedUnderstanding}?.id
        return WorkspacePorts(
            openLexicon=if(lexical.isNotEmpty()){language->manager.openLexicon(language,lexical)}else null,
            syntax=if(syntax.isNotEmpty()){content->manager.analyzeSyntax(content,syntax)
                ?:error("Selected syntax resource is no longer available")}else null,
            explain=understanding?.let{id->{evidence->owner.explain(evidence,subject.target,id)}},
            openIndependent={kind,language->
                plan.installedFor(kind).takeIf{it.isNotEmpty()}?.let{manager.openLexicon(language,it.toList())}
            },
            independentSyntax=plan.installedFor(WorkspaceTaskKind.SYNTAX).takeIf{it.isNotEmpty()}?.let{ids->{content->manager.analyzeSyntax(content,ids.toList())}},
            resources=plan
        )
    }
}
