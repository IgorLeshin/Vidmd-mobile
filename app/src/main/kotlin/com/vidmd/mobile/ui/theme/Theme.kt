package com.vidmd.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val VidmdColorScheme = darkColorScheme()

@Composable
fun VidmdTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = VidmdColorScheme, content = content)
}
