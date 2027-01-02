package com.teslakey.companion.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.SilentShareActivity
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.data.TaxiNavForwardTarget
import com.teslakey.companion.ui.components.S3xyCyan
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary

val TaxiYellow = Color(0xFFFACC15)
val TaxiBlack = Color(0xFF111114)

/**
 * Custom classic yellow-and-black taxi checkerboard badge icon (კუბიკებიანი ტაქსის ლოგო).
 */
@Composable
fun TaxiCheckerboardIcon(
    modifier: Modifier = Modifier.size(24.dp)
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val corner = w * 0.22f

        // Yellow rounded pill background
        drawRoundRect(
            color = TaxiYellow,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(corner, corner)
        )

        // Classic 2-row x 4-column staggered black taxi checkerboard band across the center
        val padX = w * 0.12f
        val innerW = w - padX * 2f
        val cols = 4
        val cellW = innerW / cols
        val cellH = cellW
        val totalBandH = cellH * 2f
        val startY = (h - totalBandH) / 2f

        for (row in 0 until 2) {
            for (col in 0 until cols) {
                if ((row + col) % 2 == 0) {
                    drawRect(
                        color = TaxiBlack,
                        topLeft = Offset(padX + col * cellW, startY + row * cellH),
                        size = Size(cellW, cellH)
                    )
                }
            }
        }

        // Subtle crisp border
        drawRoundRect(
            color = TaxiBlack.copy(alpha = 0.35f),
            topLeft = Offset(0.5f, 0.5f),
            size = Size(w - 1f, h - 1f),
            cornerRadius = CornerRadius(corner, corner),
            style = Stroke(width = w * 0.06f)
        )
    }
}

@Composable
fun TaxiDriverScreen(
    config: BridgeConfig,
    onToggleAutoForwardNav: (Boolean) -> Unit,
    onSelectTaxiForwardTarget: (TaxiNavForwardTarget) -> Unit
) {
    val context = LocalContext.current
    val selectedTarget = remember(config.taxiNavForwardTarget) {
        TaxiNavForwardTarget.fromId(config.taxiNavForwardTarget)
    }

    val installedMap = remember(context) {
        mapOf(
            TaxiNavForwardTarget.YANDEX_NAVI to (
                isPackageInstalled(context, "ru.yandex.yandexnavi") ||
                    isPackageInstalled(context, "ru.yandex.yandexmaps")
                ),
            TaxiNavForwardTarget.GOOGLE_MAPS to isPackageInstalled(context, "com.google.android.apps.maps"),
            TaxiNavForwardTarget.WAZE to isPackageInstalled(context, "com.waze")
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Top Hero & Clear Georgian Description Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, TaxiYellow.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TaxiCheckerboardIcon(modifier = Modifier.size(34.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "ტაქსისტებისთვის",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Bolt Driver · Yandex Pro / Go · ფონური ნავიგაცია",
                            fontSize = 11.5.sp,
                            color = TaxiYellow,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                HorizontalDivider(color = HairlineBorder)

                Text(
                    text = "Yandex Pro და Bolt Driver პარამეტრების სიაში მხოლოდ საკუთარ დაშვებულ ნავიგატორებს აჩვენებენ, ამიტომ TeslaMedia შესაძლოა მათ ჩამოსაშლელ სიაში არ გამოჩნდეს. ამის ნაცვლად, შეკვეთაზე ან მისამართზე უბრალოდ დააჭირეთ „გაზიარება (Share) → TeslaMedia“ — მისამართი 100% ფონურად (აპის გახსნის გარეშე) გაიგზავნება მანქანის ეკრანზე, ხოლო ქვემოთ არჩეული პარამეტრის მიხედვით დარჩება იმავე აპში ან ავტომატურად გახსნის სასურველ ნავიგაციას.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary.copy(alpha = 0.92f),
                    lineHeight = 19.sp
                )
            }
        }

        // 2. Master Toggle for Silent Car Forwarding
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, if (config.autoForwardNavEnabled) EmeraldNominal.copy(alpha = 0.45f) else HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "ავტომატური გაგზავნა მანქანაში",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = if (config.autoForwardNavEnabled) {
                            "ჩართულია · შეკვეთის მისამართი 100% ფონურად მიდის მანქანაში"
                        } else {
                            "გამორთულია · მისამართები მანქანაში არ იგზავნება"
                        },
                        fontSize = 11.5.sp,
                        color = if (config.autoForwardNavEnabled) EmeraldNominal else TextSecondary
                    )
                }
                Switch(
                    checked = config.autoForwardNavEnabled,
                    onCheckedChange = onToggleAutoForwardNav,
                    colors = SwitchDefaults.colors(checkedTrackColor = EmeraldNominal)
                )
            }
        }

        // 3. Post-Send External Navigation Forwarding Choice
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "მანქანაში გაგზავნის შემდეგ გაიხსნას:",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = S3xyCyan,
                    modifier = Modifier.padding(bottom = 2.dp)
                )

                TaxiNavForwardTarget.entries.forEach { target ->
                    val isSelected = selectedTarget == target
                    val isInstalled = installedMap[target]
                    Surface(
                        color = if (isSelected) TaxiYellow.copy(alpha = 0.12f) else SurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isSelected) TaxiYellow.copy(alpha = 0.75f) else HairlineBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectTaxiForwardTarget(target) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (isSelected) TaxiYellow else TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = target.labelKa,
                                        fontSize = 13.5.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = TextPrimary
                                    )
                                    if (isInstalled != null) {
                                        Surface(
                                            color = if (isInstalled) EmeraldNominal.copy(alpha = 0.16f) else ObsidianBackground,
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = if (isInstalled) "დაყენებულია" else "არ აყენია",
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isInstalled) EmeraldNominal else TextSecondary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = target.subtitleKa,
                                    fontSize = 11.5.sp,
                                    color = TextSecondary,
                                    lineHeight = 15.5.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Quick Setup Steps & One-Tap Test
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "როგორ გამოვიყენოთ Bolt / Yandex-ში",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "• მისამართზე ან შეკვეთაზე დააჭირეთ „გაზიარება (Share) → TeslaMedia“ (100% ფონურად იგზავნება აპის გახსნის გარეშე)\n" +
                        "• თუ Android გთავაზობთ ნავიგატორის არჩევანს (geo:, google.navigation:, yandexnavi://, waze://), ასევე შეგიძლიათ აირჩიოთ „TeslaMedia“\n" +
                        "• ზემოთ არჩეული გადამისამართება (არაფერი / Yandex / Google Maps / Waze) მუშაობს როგორც Share-ზე, ისე ნავიგაციის ლინკებზე",
                    fontSize = 12.sp,
                    color = TextSecondary,
                    lineHeight = 18.sp
                )
                Text(
                    text = "ციკლის დაცვა აქტიურია: გადამისამართებისას პირდაპირ არჩეული აპის პაკეტი იძახება.",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = EmeraldNominal.copy(alpha = 0.9f)
                )

                OutlinedButton(
                    onClick = {
                        val testIntent = Intent(context, SilentShareActivity::class.java).apply {
                            action = Intent.ACTION_VIEW
                            data = Uri.parse("geo:41.715138,44.827096?q=41.715138,44.827096(Tbilisi+Test)")
                        }
                        runCatching {
                            context.startActivity(testIntent)
                        }.onFailure {
                            Toast.makeText(context, "ტესტი ვერ გაეშვა: ${it.message}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    border = BorderStroke(1.dp, TaxiYellow.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TaxiYellow),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Navigation,
                        contentDescription = null,
                        tint = TaxiYellow,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "სატესტო მისამართის ფონური გაგზავნა (თბილისი)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

private fun isPackageInstalled(context: Context, packageName: String): Boolean =
    runCatching {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    }.getOrDefault(false)
