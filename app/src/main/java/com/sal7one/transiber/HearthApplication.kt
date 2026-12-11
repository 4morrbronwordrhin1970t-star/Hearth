package com.sal7one.transiber

import android.app.Application
import com.sal7one.transiber.platform.android.storage.StartupModelAudit

/** All entry points share asynchronous preference migration and model availability checks. */
class HearthApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        com.sal7one.common_jni.translation.Ct2Catalog.restoreLocal(java.io.File(filesDir, "ct2-models")) {
            android.util.Log.w("HearthLocalModules", it)
        }
        com.sal7one.common_jni.translation.TranslationCatalog.restoreLocal(java.io.File(filesDir, "translation-models")) {
            android.util.Log.w("HearthLocalModules", it)
        }
        // A benchmark worker owns only a disposable native session. Starting migration,
        // DataStore or download/model audits here would race the main application's stores.
        if (com.sal7one.transiber.benchmark.BenchmarkWorkerService.isWorkerProcess(packageName)) return
        StartupModelAudit.start(this)
    }
}
