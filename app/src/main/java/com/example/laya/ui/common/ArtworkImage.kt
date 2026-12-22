package com.example.laya.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.example.laya.R
import com.example.laya.ui.theme.LocalReducedMotion

@Composable
fun ArtworkImage(
    artworkUri: String?,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    shape: Shape = RoundedCornerShape(8.dp),
    playerArtwork: Boolean = false,
    contentScale: ContentScale = ContentScale.Crop,
    showPlaceholder: Boolean = false
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val reducedMotion = LocalReducedMotion.current
    val sizePx = with(density) { (if (playerArtwork) 420.dp else size).roundToPx().coerceAtLeast(1) }
    val useCrossfade = !playerArtwork && !reducedMotion && size > 72.dp
    val data: Any = if (!artworkUri.isNullOrBlank()) artworkUri else R.drawable.logo
    val request = remember(context, data, sizePx, useCrossfade, showPlaceholder) {
        ImageRequest.Builder(context)
            .data(data)
            .size(sizePx)
            .precision(Precision.INEXACT)
            .crossfade(if (useCrossfade) 150 else 0)
            .apply { if (showPlaceholder) placeholder(R.drawable.logo) }
            .error(R.drawable.logo)
            .fallback(R.drawable.logo)
            .build()
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(Color(0xFF1E1E1E)),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = request,
            contentDescription = if (!artworkUri.isNullOrBlank()) "Artwork" else "Logo Artwork",
            contentScale = contentScale,
            modifier = Modifier.fillMaxSize()
        )
    }
}
