package com.drkaushik.videocompressor.ui

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drkaushik.videocompressor.service.fmtTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Same moment from the original and the compressed video, one above the other. Pinch to zoom both together. */
@Composable
fun CompareScreen(vm: AppViewModel) {
    val c = vm.compare ?: run { vm.screen = Screen.HOME; return }
    val ctx = LocalContext.current
    val dur = if (c.durMs > 0) c.durMs else 10_000L
    var pos by remember { mutableFloatStateOf(0.3f) }
    var a by remember { mutableStateOf<Bitmap?>(null) }
    var b by remember { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val tState = rememberTransformableState { z, pan, _ ->
        scale = (scale * z).coerceIn(1f, 6f)
        offset = if (scale == 1f) Offset.Zero else offset + pan
    }
    val ra = remember { MediaMetadataRetriever() }
    val rb = remember { MediaMetadataRetriever() }
    DisposableEffect(c) {
        try { ra.setDataSource(ctx, c.original) } catch (_: Exception) {}
        try { rb.setDataSource(ctx, c.compressed) } catch (_: Exception) {}
        onDispose { try { ra.release(); rb.release() } catch (_: Exception) {} }
    }
    LaunchedEffect(pos) {
        delay(250) // wait until the slider stops
        loading = true
        val us = (pos * dur).toLong() * 1000
        withContext(Dispatchers.IO) {
            a = try { ra.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST) } catch (_: Exception) { null }
            b = try { rb.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST) } catch (_: Exception) { null }
        }
        loading = false
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Compare", { vm.screen = vm.compareBack })
        Column(Modifier.padding(horizontal = 16.dp).weight(1f)) {
            Text(c.title, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text("Pinch to zoom into slide text. Both pictures zoom together.", fontSize = 13.sp, color = Mute)
            Frame("Original", a, scale, offset, Modifier.weight(1f).transformable(tState))
            Frame("Compressed", b, scale, offset, Modifier.weight(1f).transformable(tState))
            Row { Text("${fmtTime((pos * dur / 1000).toLong())} of ${fmtTime(dur / 1000)}" + if (loading) "  • loading…" else "", color = Mute, modifier = Modifier.weight(1f).padding(top = 12.dp))
                if (scale > 1f) TextButton(onClick = { scale = 1f; offset = Offset.Zero }) { Text("Reset zoom") } }
            Slider(value = pos, onValueChange = { pos = it })
        }
    }
}

@Composable
private fun Frame(label: String, bmp: Bitmap?, scale: Float, offset: Offset, modifier: Modifier) {
    Column(modifier.padding(top = 8.dp)) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Blue)
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
            if (bmp != null) Image(bmp.asImageBitmap(), label, Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
            }, contentScale = ContentScale.Fit)
        }
    }
}

