package com.example.laya.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AllInclusive
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.example.laya.ui.navigation.NavRoute
import com.example.laya.ui.theme.LocalAccentColor

internal fun NavGraphBuilder.addIconAuditDestination(navController: NavHostController) {
    composable(NavRoute.IconAudit.route) {
        IconAuditScreen(onBackClick = { navController.popBackStack() })
    }
}

data class IconEntry(val name: String, val icon: ImageVector, val isFilled: Boolean)

@Composable
fun IconAuditScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = LocalAccentColor.current

    val allAppIcons = listOf(
        IconEntry("Home (Filled)", Icons.Filled.Home, true),
        IconEntry("Home (Outlined)", Icons.Outlined.Home, false),
        IconEntry("Search (Filled)", Icons.Filled.Search, true),
        IconEntry("Search (Outlined)", Icons.Outlined.Search, false),
        IconEntry("Library (Filled)", Icons.Filled.LibraryMusic, true),
        IconEntry("Library (Outlined)", Icons.Outlined.LibraryMusic, false),
        IconEntry("Online (Filled)", Icons.Filled.Cloud, true),
        IconEntry("Online (Outlined)", Icons.Outlined.Cloud, false),
        IconEntry("Insights (Filled)", Icons.Filled.BarChart, true),
        IconEntry("Insights (Outlined)", Icons.Outlined.BarChart, false),
        IconEntry("Play", Icons.Filled.PlayArrow, true),
        IconEntry("Pause", Icons.Filled.Pause, true),
        IconEntry("Skip Next", Icons.Filled.SkipNext, true),
        IconEntry("Skip Previous", Icons.Filled.SkipPrevious, true),
        IconEntry("Shuffle", Icons.Filled.Shuffle, true),
        IconEntry("Repeat", Icons.Filled.Repeat, true),
        IconEntry("Repeat One", Icons.Filled.RepeatOne, true),
        IconEntry("Favorite (Filled)", Icons.Filled.Favorite, true),
        IconEntry("Favorite (Border)", Icons.Filled.FavoriteBorder, false),
        IconEntry("More Vert", Icons.Filled.MoreVert, true),
        IconEntry("Collapse Down", Icons.Filled.KeyboardArrowDown, true),
        IconEntry("Arrow Back", Icons.AutoMirrored.Filled.ArrowBack, true),
        IconEntry("Settings", Icons.Filled.Settings, true),
        IconEntry("Info", Icons.Filled.Info, true),
        IconEntry("Checkmark", Icons.Filled.Check, true),
        IconEntry("Add", Icons.Filled.Add, true),
        IconEntry("Delete", Icons.Filled.Delete, true),
        IconEntry("Edit", Icons.Filled.Edit, true),
        IconEntry("Download", Icons.Filled.Download, true),
        IconEntry("Share", Icons.Filled.Share, true),
        IconEntry("Subtitles / Lyrics", Icons.Outlined.Subtitles, false),
        IconEntry("Queue Music", Icons.AutoMirrored.Filled.QueueMusic, true),
        IconEntry("Speed", Icons.Filled.Speed, true),
        IconEntry("Timer", Icons.Filled.Timer, true),
        IconEntry("Autoplay (Infinity)", Icons.Filled.AllInclusive, true),
        IconEntry("Folder", Icons.Filled.Folder, true),
        IconEntry("Music Note", Icons.Filled.MusicNote, true),
        IconEntry("Equalizer", Icons.Filled.Equalizer, true)
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBackClick) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = "Icon Audit (${allAppIcons.size} Icons)",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Verifying all icons render with valid geometry and theme tint",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 100.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(allAppIcons) { entry ->
                Column(
                    modifier = Modifier
                        .background(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(8.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = entry.icon,
                            contentDescription = entry.name,
                            tint = if (entry.isFilled) accent else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}
