package com.example.laya.ui.theme

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.laya.R

private val first = java.util.concurrent.atomic.AtomicBoolean(true)

@Composable
fun BrandHeader(modifier: Modifier, content: @Composable () -> Unit) {
    val cold = remember { first.getAndSet(false) }
    val reduced = LocalReducedMotion.current
    val progress = remember { Animatable(if (cold && !reduced) 0f else 1f) }
    LaunchedEffect(reduced) {
        if (reduced) progress.snapTo(1f) else progress.animateTo(1f, tween(900))
    }
    BoxWithConstraints(modifier) {
        val t = progress.value
        Column(Modifier.fillMaxSize().alpha(t)) {
            Spacer(Modifier.height(54.dp))
            content()
        }
        Row(Modifier.offset((maxWidth / 2 - 68.dp) * (1f - t) + 20.dp * t,
            (maxHeight / 2 - 40.dp) * (1f - t) + 12.dp * t),
            verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.laya_brand), null, Modifier.size(78.dp - 40.dp * t))
            Spacer(Modifier.width(8.dp))
            Text("Laya", fontSize = (27f - 7f * t).sp)
        }
        if (t < 1f) LinearProgressIndicator(modifier = Modifier.align(Alignment.Center).offset(y = 56.dp).width(84.dp).alpha(1f - t))
    }
}
