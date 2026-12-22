package com.example.laya.update

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.laya.installedAppVersion
import com.example.laya.ui.settings.SettingsSwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SoftwareUpdatePanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { UpdateStore(context) }
    val repository = remember(context) { UpdateRepository(context) }
    val manager = remember(context) { WorkManager.getInstance(context) }
    val state by store.state.collectAsState(initial = UpdateSettings())
    val checks by remember(manager) { manager.getWorkInfosForUniqueWorkFlow(UpdateScheduler.CHECK) }.collectAsState(initial = emptyList())
    val downloads by remember(manager) { manager.getWorkInfosForUniqueWorkFlow(UpdateScheduler.DOWNLOAD) }.collectAsState(initial = emptyList())
    val checking = checks.any { !it.state.isFinished }
    val download = downloads.firstOrNull { !it.state.isFinished }
    val version = remember(context) { installedAppVersion(context) }
    val update = state.release?.takeIf { isNewerVersion(it, version.name, version.code) }
    val file = update?.let(repository::fileFor)
    var message by remember { mutableStateOf<String?>(null) }
    var verifying by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Software Update", style = MaterialTheme.typography.titleLarge)
        Text("Installed ${version.name} (${version.code})")
        SettingsSwitchRow("Automatically check for updates", "Check GitHub about once per day", state.autoCheck, {
            scope.launch { store.setAutoCheck(it); UpdateScheduler.schedule(context) }
        })
        SettingsSwitchRow("Automatically download updates", "Installation always requires your approval", state.autoDownload, {
            scope.launch { store.setAutoDownload(it) }
        })
        SettingsSwitchRow("Wi-Fi only", "Restrict APK downloads to Wi-Fi", state.wifiOnly, {
            scope.launch {
                manager.cancelUniqueWork(UpdateScheduler.DOWNLOAD)
                store.setWifiOnly(it)
            }
        })
        Button(enabled = !checking, onClick = { message = null; UpdateScheduler.check(context) }) { Text(if (checking) "Checking..." else "Check for Updates") }
        if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (update == null && !checking && state.checkedAt > 0) Text("You are up to date.")
        if (update != null) {
            Text("Laya ${update.versionName}", style = MaterialTheme.typography.titleLarge)
            Text("${update.size / 1_048_576} MB  /  ${update.publishedAt.substringBefore('T')}")
            if (update.notes.isNotBlank()) Text(update.notes.take(6000), style = MaterialTheme.typography.bodySmall)
            if (update.sha256 == null) Text("The release lacks verifiable SHA-256 metadata.")
            if (download != null) {
                val progress = download.progress.getInt(UpdateScheduler.PROGRESS, 0)
                LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                Text(if (download.state == WorkInfo.State.RUNNING) "Downloading $progress%" else "Waiting for network")
                OutlinedButton(onClick = { manager.cancelUniqueWork(UpdateScheduler.DOWNLOAD) }) { Text("Cancel download") }
            } else if (file?.isFile == true) {
                Button(enabled = !verifying, onClick = {
                    verifying = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { repository.verify(file, update) }
                            if (!context.packageManager.canRequestPackageInstalls()) {
                                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                                message = "Allow installation for Laya, then return and tap Install."
                            } else {
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                            }
                        } catch (error: Exception) {
                            message = error.message ?: "Cannot install this update"
                        } finally { verifying = false }
                    }
                }) { Text(if (verifying) "Verifying APK..." else "Install verified update") }
            } else Button(enabled = update.sha256 != null, onClick = {
                message = null
                UpdateScheduler.download(context, state.wifiOnly)
            }) { Text("Download update") }
        }
        (message ?: state.error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
