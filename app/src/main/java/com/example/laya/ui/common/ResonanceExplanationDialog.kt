package com.example.laya.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.laya.domain.model.Song
import com.example.laya.recommendation.ResonanceSignalBreakdown
import com.example.laya.ui.theme.LocalAccentColor
import kotlin.math.roundToInt

@Composable
fun ResonanceExplanationDialog(
    song: Song,
    breakdown: ResonanceSignalBreakdown?,
    onDismiss: () -> Unit,
    onNotInterested: (() -> Unit)? = null
) {
    val accent = LocalAccentColor.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Why this song?", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${song.title} • ${song.artist}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (breakdown == null) {
                    Text(
                        "Picked from your available library and current playback context.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    breakdown.reasons.forEach { reason ->
                        Text("• $reason", style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(4.dp))
                    SignalMeter("Long-term taste", breakdown.taste, accent)
                    SignalMeter("Current session", breakdown.session, accent)
                    SignalMeter("Music graph", breakdown.graph, accent)
                    SignalMeter("Context match", breakdown.context, accent)
                    SignalMeter("Discovery", breakdown.discovery, accent)
                    SignalMeter("Transitions", breakdown.transition, accent)
                    Text(
                        "Policy: ${breakdown.policyVersion} • Score ${(breakdown.finalScore * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        dismissButton = if (onNotInterested != null) {
            {
                TextButton(onClick = {
                    onNotInterested()
                    onDismiss()
                }) { Text("Not interested") }
            }
        } else null,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun SignalMeter(label: String, value: Float, color: androidx.compose.ui.graphics.Color) {
    val clamped = value.coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelSmall)
            Text("${(clamped * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
        }
        LinearProgressIndicator(
            progress = { clamped },
            modifier = Modifier.fillMaxWidth().height(4.dp),
            color = color
        )
    }
}
