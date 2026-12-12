package com.sal7one.transiber.platform.android.resources

import com.sal7one.hearth.core.resources.LanguageDatabaseReader
import com.sal7one.hearth.core.tasks.LexiconReader
import java.io.File

internal class SQLiteMorphology private constructor(private val reader:LanguageDatabaseReader):LexiconReader by reader {
    constructor(file:File):this(openLanguageDatabase(file,true))
    fun validate()=reader.validate()
}
internal typealias CombinedLanguageReader=com.sal7one.hearth.core.resources.CombinedLanguageReader
