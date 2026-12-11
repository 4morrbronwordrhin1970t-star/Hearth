package com.sal7one.transiber.ui.resources

import com.sal7one.transiber.ui.resources.ModelSearch

/** A missing current model remains repairable; browsing does not select a replacement. */
internal fun localTranslatorVisible(installed: Boolean, selected: Boolean, showUnavailable: Boolean,
    query: String, vararg searchTerms: String): Boolean =
    (installed || selected || showUnavailable) && ModelSearch.matches(query, *searchTerms)
