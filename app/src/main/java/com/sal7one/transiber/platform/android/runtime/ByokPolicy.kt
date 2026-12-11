package com.sal7one.transiber.platform.android.runtime

import com.sal7one.transiber.BuildConfig

/** Cloud inference capability gate. FOSS permits only explicit model downloads.
 * Cloud clients use user-supplied keys. Downloads never receive provider keys.
 * A failed cloud request surfaces its error without silently switching engines.
 */
object ByokPolicy {

    /** True only in the `play` distribution; FOSS does not enable cloud providers. */
    const val FEATURE_BYOK: Boolean = BuildConfig.FEATURE_BYOK

    /** Model download is explicitly user-initiated, independently of cloud inference. */
    const val MODEL_DOWNLOADS: Boolean = true

    /** Whether the cloud caption engine may be offered in the UI. */
    fun cloudEngineAvailable(): Boolean = FEATURE_BYOK
}
