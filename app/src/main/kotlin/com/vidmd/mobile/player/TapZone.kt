package com.vidmd.mobile.player

/** Horizontal third of the video surface a tap landed in. */
enum class TapZone { LEFT, CENTER, RIGHT }

fun zoneOf(x: Float, width: Int): TapZone {
    val third = width / 3f
    return when {
        x < third -> TapZone.LEFT
        x < 2 * third -> TapZone.CENTER
        else -> TapZone.RIGHT
    }
}
