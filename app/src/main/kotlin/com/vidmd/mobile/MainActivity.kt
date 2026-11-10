package com.vidmd.mobile

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.vidmd.mobile.ui.theme.VidmdTheme
import com.vidmd.mobile.vmde.VmdeSession

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            VidmdTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    StorageAccessGate { VidmdNavHost() }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Protected files: PINs and keys live only while the app is in the foreground — leaving
        // it (Home, app switch, screen lock) forgets them, wherever in the app the user was
        // (browser, Settings, player). A player with a protected file loaded unloads it first:
        // VmdeSession.lock() runs its lock listeners before wiping anything. If PlayerScreen is
        // showing, its ON_STOP observer (dispatched before this body, via the pre-stop activity
        // callbacks) has already locked — locking again is a no-op. A config change recreates
        // the activity — not "leaving".
        if (!isChangingConfigurations) VmdeSession.lock()
    }
}

/**
 * Not published on Google Play, so "all files access" (Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
 * is used instead of Storage Access Framework — plain java.io.File access, matching desktop's
 * direct filesystem walk. See plan's "Файловый доступ" section.
 */
@Composable
private fun StorageAccessGate(content: @Composable () -> Unit) {
    var granted by remember { mutableStateOf(hasAllFilesAccess()) }
    val lifecycleOwner = LocalLifecycleOwner.current

    // The "all files access" permission has no runtime callback — recheck when the user
    // comes back from the Settings screen (ON_RESUME), rather than mutating state directly
    // in the composable body on every recomposition.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = hasAllFilesAccess()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (granted) {
        content()
        return
    }

    val context = LocalContext.current
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Vidmd needs full storage access to browse video files by content, not just by extension.")
        Button(
            onClick = {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                context.startActivity(intent)
            },
            modifier = Modifier.padding(top = 16.dp),
        ) {
            Text("Grant access")
        }
    }
}

private fun hasAllFilesAccess(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
