package com.teslakey.companion.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.teslakey.companion.BuildConfig
import com.teslakey.companion.R
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import com.teslakey.companion.update.AppUpdateUiState
import com.teslakey.companion.update.AppUpdater

/**
 * Compact, single-view OTA update dialog:
 * - Strict Georgian bullet points (strips raw Markdown & English commit syntax).
 * - Single horizontal progress bar during download.
 * - "ჩაკეცვა" (Minimize) button so downloads continue in background without blocking the UI.
 * - Detects already-downloaded cached APKs and switches directly to "ინსტალაცია".
 */
@Composable
fun AppUpdateDialog(
    state: AppUpdateUiState,
    onStartUpdate: () -> Unit,
    onMinimize: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val update = state.availableUpdate ?: return
    val installedVersionClean = BuildConfig.VERSION_NAME.removePrefix("v").removePrefix("V")
    val targetVersionClean = update.versionName.removePrefix("v").removePrefix("V")
    val hasDownloadedApk = state.downloadedApkFile?.exists() == true && (state.downloadedApkFile.length() > 0L)
    val georgianBullets = remember(update.releaseNotes, update.versionName) {
        AppUpdater.formatGeorgianReleaseNotes(update.releaseNotes, update.versionName)
    }

    Dialog(
        onDismissRequest = {
            if (state.isDownloading) {
                onMinimize()
            } else {
                onDismiss()
            }
        },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = true
        )
    ) {
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                // Compact single-row header: icon + title + version badge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = (if (hasDownloadedApk) EmeraldNominal else TeslaCrimson).copy(alpha = 0.16f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (hasDownloadedApk) Icons.Rounded.CheckCircle else Icons.Rounded.SystemUpdateAlt,
                                contentDescription = null,
                                tint = if (hasDownloadedApk) EmeraldNominal else TeslaCrimson,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "განახლება v$targetVersionClean",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "v$installedVersionClean  →  v$targetVersionClean",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = S3xyCyan
                        )
                    }
                }

                // Clean Georgian bullet list (compact height, scrollable only if long)
                Surface(
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 148.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        georgianBullets.forEach { bullet ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 6.dp)
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(S3xyCyan)
                                )
                                Text(
                                    text = bullet,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary,
                                    lineHeight = 17.sp,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Single horizontal progress bar during download
                if (state.isDownloading) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "მიმდინარეობს გადმოწერა...",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                            Text(
                                text = if (state.downloadProgress >= 0) "${state.downloadProgress}%" else "...",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldNominal
                            )
                        }
                        if (state.downloadProgress >= 0) {
                            LinearProgressIndicator(
                                progress = { state.downloadProgress.coerceIn(0, 100) / 100f },
                                color = TeslaCrimson,
                                trackColor = SurfaceElevated,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        } else {
                            LinearProgressIndicator(
                                color = TeslaCrimson,
                                trackColor = SurfaceElevated,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }
                    }
                } else if (hasDownloadedApk) {
                    Surface(
                        color = EmeraldNominal.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldNominal,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "გადმოწერილია — მზადაა ინსტალაციისთვის",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = EmeraldNominal
                            )
                        }
                    }
                }

                // Unknown app sources permission notice
                if (state.awaitingInstallPermission) {
                    Surface(
                        color = AmberWarning.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.update_permission_needed),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                // Download or install error notice
                if (!state.downloadError.isNullOrBlank()) {
                    Surface(
                        color = TeslaCrimson.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.downloadError,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                // Compact action row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.isDownloading) {
                        Button(
                            onClick = onMinimize,
                            colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated),
                            border = BorderStroke(1.dp, HairlineBorder),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "ჩაკეცვა (ფონურად გადმოწერა)",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = TextPrimary
                            )
                        }
                    } else {
                        TextButton(onClick = onDismiss) {
                            Text(
                                text = "მოგვიანებით",
                                color = TextSecondary,
                                fontSize = 13.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Button(
                            onClick = onStartUpdate,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (hasDownloadedApk) EmeraldNominal else TeslaCrimson
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = if (hasDownloadedApk) "ინსტალაცია" else "განახლება",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact, non-blocking floating progress pill shown when the update dialog is minimized
 * during background download or once the background download finishes and awaits installation.
 */
@Composable
fun AppUpdateFloatingBanner(
    state: AppUpdateUiState,
    onReopenDialog: () -> Unit,
    onInstallNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val update = state.availableUpdate ?: return
    val hasDownloadedApk = state.downloadedApkFile?.exists() == true && (state.downloadedApkFile.length() > 0L)
    val shouldShow = !state.showDialog && (state.isDownloading || (state.isMinimized && hasDownloadedApk))
    if (!shouldShow) return

    val targetVersionClean = update.versionName.removePrefix("v").removePrefix("V")
    val accent = if (!state.isDownloading && hasDownloadedApk) EmeraldNominal else S3xyCyan

    Surface(
        color = SurfaceCard.copy(alpha = 0.96f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
        shadowElevation = 6.dp,
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable {
                if (!state.isDownloading && hasDownloadedApk) {
                    onInstallNow()
                } else {
                    onReopenDialog()
                }
            }
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (!state.isDownloading && hasDownloadedApk) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (state.isDownloading) {
                        val pct = if (state.downloadProgress >= 0) "${state.downloadProgress}%" else "..."
                        "განახლება $pct"
                    } else {
                        "v$targetVersionClean მზადაა · ინსტალაცია"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (state.isDownloading) {
                if (state.downloadProgress >= 0) {
                    LinearProgressIndicator(
                        progress = { state.downloadProgress.coerceIn(0, 100) / 100f },
                        color = TeslaCrimson,
                        trackColor = SurfaceElevated,
                        modifier = Modifier
                            .width(156.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        color = TeslaCrimson,
                        trackColor = SurfaceElevated,
                        modifier = Modifier
                            .width(156.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                    )
                }
            }
        }
    }
}

