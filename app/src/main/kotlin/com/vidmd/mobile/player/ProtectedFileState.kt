package com.vidmd.mobile.player

/** What the player screen must show for a protected (`.vmde`) file, on top of the video. */
sealed interface ProtectedFileState {
    /** Plain file, or a protected one that's unlocked and loaded — nothing to show. */
    data object None : ProtectedFileState

    /** No known PIN unlocks the file: ask for one ([checking] = PBKDF2 running). */
    data class PinRequired(
        val fileName: String,
        val wrongPin: Boolean = false,
        val checking: Boolean = false,
    ) : ProtectedFileState

    /** Corrupt / unsupported / unreadable file — can't be played. */
    data class Error(val fileName: String, val reason: ProtectedFileError) : ProtectedFileState
}

/** Why a protected file can't be opened — turned into localized text by the UI. */
sealed interface ProtectedFileError {
    /** Bad header: corrupt, or written by an unsupported version of the desktop app. */
    data object Corrupt : ProtectedFileError

    data object ReadError : ProtectedFileError

    /** Anything else, shown by its exception class name. */
    data class Other(val name: String) : ProtectedFileError
}
