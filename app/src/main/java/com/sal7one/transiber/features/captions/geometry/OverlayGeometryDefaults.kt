package com.sal7one.transiber.features.captions.geometry


import android.content.res.Configuration

internal enum class OverlayOrientation { PORTRAIT, LANDSCAPE;

    companion object {
        fun from(configurationOrientation: Int): OverlayOrientation =
            if (configurationOrientation == Configuration.ORIENTATION_LANDSCAPE) LANDSCAPE else PORTRAIT
    }
}

/** Orientation-specific bubble defaults; legacy installs keep their stored portrait values. */
internal object OverlayGeometryDefaults {
    val PORTRAIT = OverlayGeometry(85, 40)
    val LANDSCAPE = OverlayGeometry(80, 30)

    data class OverlayGeometry internal constructor(val widthPercent: Int, val maxHeightPercent: Int)
    fun defaultsFor(orientation: OverlayOrientation) = if (orientation == OverlayOrientation.LANDSCAPE) LANDSCAPE else PORTRAIT
}

/** Physical display coordinates; every edge includes bars/cutouts and a grab margin. */

/** TV has no inline controls, so one caption line can use a much smaller viewport. */
internal fun minimumOverlayHeightDp(television: Boolean) = if (television) 32 else 144
internal const val TV_OVERLAY_DEFAULT_HEIGHT_DP = 64
internal const val MINIMAL_OVERLAY_DEFAULT_HEIGHT_DP = 64
internal const val MINIMAL_OVERLAY_MIN_HEIGHT_DP = 48
internal const val MINIMAL_OVERLAY_CHROME_HEIGHT_DP = 96

