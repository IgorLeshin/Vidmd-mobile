package com.vidmd.mobile.player

sealed interface TapAction {
    data object TogglePlayPause : TapAction
    data object PrevFrame : TapAction
    data object NextFrame : TapAction
    data object ShowSeekBar : TapAction
    data object ResetZoom : TapAction
    data object JumpBack : TapAction
    data object JumpForward : TapAction
}

/**
 * Tap-zone decision table (video surface split into LEFT/CENTER/RIGHT thirds), ordered from
 * most to least specific so no case needs a separate fallback branch:
 *
 * 1. 3+ taps, CENTER, zoomed in -> reset zoom.
 * 2. 2+ taps, LEFT/RIGHT -> jump back/forward (regardless of play state — this is LEFT/RIGHT's
 *    entire multi-tap meaning now, so it also absorbs "3+ taps on the side" instead of that
 *    falling through to play/pause).
 * 3. 2+ taps, CENTER -> play/pause toggle (also catches "3+ taps, center, not zoomed").
 * 4. 1 tap, CENTER -> show the seek bar.
 * 5. 1 tap, LEFT/RIGHT, paused -> frame back/forward.
 * 6. 1 tap, LEFT/RIGHT, playing -> jump back/forward.
 */
fun interpretTap(zone: TapZone, tapCount: Int, isPlaying: Boolean, isZoomed: Boolean): TapAction {
    if (tapCount >= 3 && zone == TapZone.CENTER && isZoomed) return TapAction.ResetZoom
    if (tapCount >= 2 && zone != TapZone.CENTER) {
        return if (zone == TapZone.LEFT) TapAction.JumpBack else TapAction.JumpForward
    }
    if (tapCount >= 2) return TapAction.TogglePlayPause
    return when (zone) {
        TapZone.CENTER -> TapAction.ShowSeekBar
        TapZone.LEFT -> if (!isPlaying) TapAction.PrevFrame else TapAction.JumpBack
        TapZone.RIGHT -> if (!isPlaying) TapAction.NextFrame else TapAction.JumpForward
    }
}
