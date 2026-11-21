package com.vidmd.mobile.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vidmd.mobile.R
import com.vidmd.mobile.diag.DiagLog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = viewModel(),
) {
    val jumpSeconds by viewModel.jumpSeconds.collectAsState()
    val diagLogEnabled by viewModel.diagLogEnabled.collectAsState()
    val diagLogFile by viewModel.diagLogFile.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            LanguageRow()

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
            Text(stringResource(R.string.settings_jump))
            Row(
                modifier = Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                IconButton(onClick = { viewModel.setJumpSeconds(jumpSeconds - 1) }) {
                    Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.cd_decrease))
                }
                Text(stringResource(R.string.settings_jump_value, jumpSeconds))
                IconButton(onClick = { viewModel.setJumpSeconds(jumpSeconds + 1) }) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.cd_increase))
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
            Text(stringResource(R.string.settings_debug), style = MaterialTheme.typography.titleMedium)

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.settings_diag_log), modifier = Modifier.weight(1f))
                Switch(checked = diagLogEnabled, onCheckedChange = viewModel::setDiagLogEnabled)
            }
            Text(
                if (diagLogEnabled && diagLogFile != null) {
                    stringResource(R.string.settings_diag_log_writing, "${DiagLog.directory.path}/$diagLogFile")
                } else {
                    stringResource(R.string.settings_diag_log_hint, DiagLog.directory.path)
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** UI language: "system" or one of [AppLanguage.SUPPORTED]; picking one recreates the activity. */
@Composable
private fun LanguageRow() {
    val context = LocalContext.current
    // Read once: a change recreates the activity, which composes this afresh.
    val current = remember { AppLanguage.current(context) }
    var picking by remember { mutableStateOf(false) }
    val systemLabel = stringResource(R.string.settings_language_system)
    val currentLabel = AppLanguage.SUPPORTED.firstOrNull { it.first == current }?.second ?: systemLabel

    Row(
        modifier = Modifier.fillMaxWidth().clickable { picking = true }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.settings_language), modifier = Modifier.weight(1f))
        Text(currentLabel, color = MaterialTheme.colorScheme.primary)
    }

    if (picking) {
        val options = listOf<Pair<String?, String>>(null to systemLabel) + AppLanguage.SUPPORTED
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text(stringResource(R.string.settings_language)) },
            text = {
                Column {
                    options.forEach { (tag, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    picking = false
                                    if (tag != current) AppLanguage.set(context, tag)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = tag == current, onClick = null)
                            Text(label, modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp))
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
