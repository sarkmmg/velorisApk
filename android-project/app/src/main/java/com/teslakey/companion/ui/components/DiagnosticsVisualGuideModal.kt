package com.teslakey.companion.ui.components

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OfflineBolt
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.teslakey.companion.diagnostics.VisualGuideEntry
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private sealed interface VisualGuideLoadState {
    data object Loading : VisualGuideLoadState
    data class Loaded(val bitmap: ImageBitmap) : VisualGuideLoadState
    data object Failed : VisualGuideLoadState
}

/**
 * Fullscreen offline Service Mode visual guide viewer supporting pinch-to-zoom (1x–5x),
 * double-tap zoom, pan, and +/-/reset buttons, using `driveUrl` only as fallback.
 */
@Composable
fun DiagnosticsVisualGuideModal(
    guide: VisualGuideEntry,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val assetPath = guide.localAssetPath.orEmpty()

    val loadState by produceState<VisualGuideLoadState>(
        initialValue = VisualGuideLoadState.Loading,
        key1 = assetPath
    ) {
        if (assetPath.isBlank()) {
            value = VisualGuideLoadState.Failed
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open(assetPath).use { stream ->
                    val decoded = BitmapFactory.decodeStream(stream)
                    if (decoded != null) VisualGuideLoadState.Loaded(decoded.asImageBitmap())
                    else VisualGuideLoadState.Failed
                }
            }.getOrDefault(VisualGuideLoadState.Failed)
        }
    }

    var scale by remember(assetPath) { mutableFloatStateOf(1f) }
    var offset by remember(assetPath) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    fun clampOffset(candidate: Offset, currentScale: Float): Offset {
        if (currentScale <= 1f || containerSize.width == 0 || containerSize.height == 0) {
            return Offset.Zero
        }
        val maxX = ((currentScale - 1f) * containerSize.width) / 2f
        val maxY = ((currentScale - 1f) * containerSize.height) / 2f
        return Offset(
            x = candidate.x.coerceIn(-maxX, maxX),
            y = candidate.y.coerceIn(-maxY, maxY)
        )
    }

    fun openDriveFallback() {
        val url = guide.driveUrl.trim()
        if (url.isNotBlank()) {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = ObsidianBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = SurfaceCard
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = guide.titleKa.ifBlank { "სერვისის სქემა" },
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = S3xyCyan.copy(alpha = 0.14f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.OfflineBolt,
                                        contentDescription = null,
                                        tint = S3xyCyan,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "ოფლაინ სქემა · გადიდება 2 თითით ან ორმაგი შეხებით",
                                        fontSize = 10.5.sp,
                                        color = S3xyCyan,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "დახურვა",
                                tint = TextPrimary
                            )
                        }
                    }
                }
                HorizontalDivider(color = HairlineBorder)

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(ObsidianBackground)
                        .onSizeChanged { containerSize = it },
                    contentAlignment = Alignment.Center
                ) {
                    when (val state = loadState) {
                        VisualGuideLoadState.Loading -> {
                            CircularProgressIndicator(color = S3xyCyan)
                        }
                        is VisualGuideLoadState.Loaded -> {
                            Image(
                                bitmap = state.bitmap,
                                contentDescription = guide.titleKa,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(assetPath) {
                                        detectTapGestures(
                                            onDoubleTap = {
                                                if (scale > 1.2f) {
                                                    scale = 1f
                                                    offset = Offset.Zero
                                                } else {
                                                    scale = 2.5f
                                                    offset = Offset.Zero
                                                }
                                            }
                                        )
                                    }
                                    .pointerInput(assetPath) {
                                        detectTransformGestures { _, pan, zoom, _ ->
                                            val next = (scale * zoom).coerceIn(1f, 5f)
                                            scale = next
                                            offset = clampOffset(offset + pan, next)
                                        }
                                    }
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                        translationX = offset.x
                                        translationY = offset.y
                                    }
                            )
                        }
                        VisualGuideLoadState.Failed -> {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "ლოკალური სქემა ვერ ჩაიტვირთა.",
                                    color = TextSecondary,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                if (guide.driveUrl.isNotBlank()) {
                                    Button(
                                        onClick = { openDriveFallback() },
                                        colors = ButtonDefaults.buttonColors(containerColor = S3xyCyan),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.OpenInNew,
                                            contentDescription = null,
                                            tint = ObsidianBackground,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "ონლაინ გახსნა (Fallback)",
                                            color = ObsidianBackground,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(start = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = HairlineBorder)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = SurfaceCard
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val next = (scale - 0.5f).coerceAtLeast(1f)
                                    scale = next
                                    offset = clampOffset(offset, next)
                                },
                                border = BorderStroke(1.dp, HairlineBorder),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.ZoomOut, contentDescription = "შემცირება", tint = TextPrimary, modifier = Modifier.size(18.dp))
                            }
                            Surface(
                                color = SurfaceElevated,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, HairlineBorder)
                            ) {
                                Text(
                                    text = "${(scale * 100f).roundToInt()}%",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = S3xyCyan,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    val next = (scale + 0.5f).coerceAtMost(5f)
                                    scale = next
                                    offset = clampOffset(offset, next)
                                },
                                border = BorderStroke(1.dp, HairlineBorder),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.ZoomIn, contentDescription = "გადიდება", tint = TextPrimary, modifier = Modifier.size(18.dp))
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                scale = 1f
                                offset = Offset.Zero
                            },
                            border = BorderStroke(1.dp, HairlineBorder),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Reset", tint = TextSecondary, modifier = Modifier.size(16.dp))
                            Text("100%", color = TextPrimary, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
            }
        }
    }
}
