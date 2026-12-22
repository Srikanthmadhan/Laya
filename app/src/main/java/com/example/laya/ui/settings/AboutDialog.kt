package com.example.laya.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.laya.installedAppVersion
import com.example.laya.R

@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val version = remember(context) { installedAppVersion(context) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = null,
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(8.dp))
                Image(
                    painter = painterResource(id = R.drawable.logo),
                    contentDescription = "LAYA Logo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(110.dp)
                        .clip(RoundedCornerShape(20.dp))
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "LAYA",
                    style = MaterialTheme.typography.displayMedium.copy(fontSize = 24.sp),
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp
                )
                Text(
                    text = "Version ${version.name} (${version.code})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Native Android music player crafted with Jetpack Compose, Media3, and Room.",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Unicode & Indic script support, synced LRC lyrics, Resonance discovery, and Sound Studio DSP.",
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )
                Spacer(Modifier.height(20.dp))
                Text("What's New in ${version.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                listOf(
                    "Immersive online and offline playlist layouts with artwork and collapsing headers.",
                    "Synced LRCLIB priority, alternative lyric previews and protected manual selections.",
                    "Software Update checks public GitHub releases and verifies APK integrity before Android installation.",
                    "Unified Insights with source-stacked activity, expandable rankings and analytics exports.",
                    "Laya Memories calendar and Rewind cards with PNG export.",
                    "Measured Focus lyric anchoring and individual opacity and blur preferences.",
                    "Classic lyrics with a clear relative opacity hierarchy.",
                    "Refined wavy progress with independent played, buffered and remaining segments.",
                    "Categorized Settings with individual control search.",
                    "Improved artist profile navigation and player expansion and collapse transitions.",
                    "Swipe actions for Play Next and Add to Queue, and the alphabetical fast-scroll rail.",
                    "Consistent player foreground colors and corrected screen top spacing.",
                    "Playback analytics accuracy and preserving database migration improvements."
                ).forEach { note ->
                    Text("\u2022 $note", style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(5.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
