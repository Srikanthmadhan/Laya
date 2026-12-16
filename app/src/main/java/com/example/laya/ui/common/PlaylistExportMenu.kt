package com.example.laya.ui.common

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import com.example.laya.playlistmigration.InsightTrack
import com.example.laya.playlistmigration.PlaylistExportFormat
import com.example.laya.playlistmigration.PlaylistExports
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PlaylistExportMenu(name: String, tracks: List<InsightTrack>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var format by rememberSaveable { mutableStateOf(PlaylistExportFormat.CSV) }
    var menuOpen by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        val chosen = format
        if (uri != null) scope.launch {
            error = false
            try {
                withContext(Dispatchers.IO) {
                    val content = PlaylistExports.encode(name, tracks, chosen)
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(content) }
                        ?: error("Document is unavailable.")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = true
            }
        }
    }
    Column {
        Box {
            TextButton(onClick = { menuOpen = true }) { Text("Export playlist") }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                PlaylistExportFormat.entries.forEach { option ->
                    DropdownMenuItem(text = { Text(option.name) }, onClick = {
                        format = option
                        menuOpen = false
                        exporter.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = option.mime
                            putExtra(Intent.EXTRA_TITLE, "$name.${option.extension}")
                        })
                    })
                }
            }
        }
        if (error) Text("Laya could not write the playlist.", color = MaterialTheme.colorScheme.error)
    }
}
