package com.vidmd.mobile

import java.util.Base64

/**
 * Encodes a filesystem path into a nav-route segment and back.
 *
 * URL-safe Base64 without padding (`A–Z a–z 0–9 - _` only), not URL encoding: Navigation
 * itself `Uri.decode`s route arguments, so URL-encoding the path and decoding it again on
 * the receiving side decoded twice — a `+` in a file name became a space, and a `%` crashed
 * `URLDecoder`. Base64url characters survive any amount of URL decoding unchanged.
 */
object NavPathCodec {
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun encode(path: String): String = encoder.encodeToString(path.toByteArray(Charsets.UTF_8))

    /** The original path, or null if [segment] isn't valid Base64url. */
    fun decode(segment: String): String? = try {
        String(decoder.decode(segment), Charsets.UTF_8)
    } catch (_: IllegalArgumentException) {
        null
    }
}
