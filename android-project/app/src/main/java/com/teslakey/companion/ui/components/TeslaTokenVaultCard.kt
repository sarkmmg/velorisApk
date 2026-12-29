package com.teslakey.companion.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.R
import com.teslakey.companion.server.TeslaTokenVaultClient
import com.teslakey.companion.server.TeslaVaultStatus
import com.teslakey.companion.server.TeslaVaultStatusResult
import com.teslakey.companion.server.TeslaVaultTelemetryResult
import com.teslakey.companion.server.TeslaVaultTelemetrySummary
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import kotlinx.coroutines.launch

private val VAULT_PROVIDERS = listOf(
    "tesla_refresh" to "Tesla Refresh",
    "tesla_access" to "Tesla Access",
    "teslemetry" to "Teslemetry",
    "tessie" to "Tessie"
)

private val VAULT_REGIONS = listOf("eu" to "EU", "na" to "NA", "ap" to "AP")

/**
 * Encrypted Tesla API Token Vault card for ConnectionScreen.
 *
 * - Token input is strictly password-masked (no reveal toggle) and kept in transient RAM only
 *   (remember, never rememberSaveable) and wiped immediately after submission.
 * - Token is encrypted server-side with AES-256-GCM + HKDF-SHA256 and never returned back.
 */
@Composable
fun TeslaTokenVaultCard(
    vin: String,
    modifier: Modifier = Modifier,
    authRefreshKey: Any = Unit,
    onSignInWithGoogle: (() -> Unit)? = null
) {
    val client = remember { TeslaTokenVaultClient() }
    val scope = rememberCoroutineScope()

    var status by remember { mutableStateOf(TeslaVaultStatus()) }
    var selectedProvider by remember { mutableStateOf("tesla_refresh") }
    var selectedRegion by remember { mutableStateOf("eu") }
    var tokenInput by remember { mutableStateOf("") } // transient RAM only, never saved to Bundle
    var busy by remember { mutableStateOf(false) }
    var feedbackText by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }
    var needsGoogleAuth by remember { mutableStateOf(false) }
    var liveSummary by remember { mutableStateOf<TeslaVaultTelemetrySummary?>(null) }

    val errAuthRequired = stringResource(R.string.tesla_vault_err_auth)
    val errVaultNotCfg = stringResource(R.string.tesla_vault_err_server_cfg)
    val errBadToken = stringResource(R.string.tesla_vault_err_bad_token)
    val errNoVehicle = stringResource(R.string.tesla_vault_err_no_vehicle)
    val errAsleep = stringResource(R.string.tesla_vault_err_asleep)
    val errGeneric = stringResource(R.string.tesla_vault_err_generic)
    val msgSaved = stringResource(R.string.tesla_vault_saved_ok)
    val msgDeleted = stringResource(R.string.tesla_vault_deleted_ok)

    fun mapError(code: String): String = when (code) {
        "auth_required", "unauthorized" -> errAuthRequired
        "vault_not_configured" -> errVaultNotCfg
        "bad_token" -> errBadToken
        "no_vehicle" -> errNoVehicle
        "asleep" -> errAsleep
        else -> errGeneric
    }

    LaunchedEffect(authRefreshKey) {
        when (val res = client.getStatus()) {
            is TeslaVaultStatusResult.Success -> {
                status = res.status
                selectedProvider = res.status.provider
                selectedRegion = res.status.region
                needsGoogleAuth = false
                if (feedbackText == errAuthRequired) feedbackText = null
            }
            is TeslaVaultStatusResult.Error -> {
                if (res.code == "auth_required" || res.code == "unauthorized") {
                    needsGoogleAuth = true
                    feedbackText = errAuthRequired
                    feedbackIsError = true
                }
            }
        }
    }

    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            if (status.configured) EmeraldNominal.copy(alpha = 0.50f) else HairlineBorder
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = if (status.configured) EmeraldNominal else S3xyCyan,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.tesla_vault_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = if (status.configured) EmeraldNominal.copy(alpha = 0.16f) else SurfaceElevated,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = stringResource(
                            if (status.configured) R.string.tesla_vault_badge_encrypted else R.string.tesla_vault_badge_unset
                        ),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (status.configured) EmeraldNominal else TextSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = stringResource(R.string.tesla_vault_desc),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                lineHeight = 17.sp
            )

            if (status.configured) {
                val pLabel = VAULT_PROVIDERS.firstOrNull { it.first == status.provider }?.second ?: status.provider
                val vinSuffix = if (status.vin.length >= 6) " · VIN …${status.vin.takeLast(6)}" else ""
                Surface(
                    color = EmeraldNominal.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.42f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldNominal,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "AES-256-GCM · $pLabel$vinSuffix",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                        }
                        liveSummary?.let { s ->
                            val batt = s.batteryPct?.let { "$it%" } ?: "--"
                            val range = s.rangeKm?.let { "$it km" } ?: "--"
                            val lockStr = when (s.locked) {
                                true -> "🔒"
                                false -> "🔓"
                                null -> ""
                            }
                            Text(
                                text = "🔋 $batt · $range $lockStr ${s.chargingState}".trim(),
                                fontSize = 11.5.sp,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            // Provider selection chips (2x2 grid for compact mobile layout)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                VAULT_PROVIDERS.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        pair.forEach { (id, label) ->
                            val active = selectedProvider == id
                            OutlinedButton(
                                onClick = { selectedProvider = id },
                                enabled = !busy,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (active) EmeraldNominal else HairlineBorder
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (active) EmeraldNominal.copy(alpha = 0.16f) else SurfaceElevated
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) TextPrimary else TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (selectedProvider == "tesla_refresh" || selectedProvider == "tesla_access") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VAULT_REGIONS.forEach { (code, label) ->
                        val active = selectedRegion == code
                        OutlinedButton(
                            onClick = { selectedRegion = code },
                            enabled = !busy,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (active) S3xyCyan else HairlineBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (active) S3xyCyan.copy(alpha = 0.15f) else SurfaceElevated
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) S3xyCyan else TextSecondary
                            )
                        }
                    }
                }
            }

            // Password-masked Tesla token input (never visible, never persisted locally)
            OutlinedTextField(
                value = tokenInput,
                onValueChange = { tokenInput = it },
                enabled = !busy,
                singleLine = true,
                label = { Text(stringResource(R.string.tesla_vault_input_label)) },
                placeholder = { Text("••••••••••••••••") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    val toSave = tokenInput.trim()
                    if (toSave.length < 16) {
                        feedbackText = errBadToken
                        feedbackIsError = true
                        return@Button
                    }
                    busy = true
                    feedbackText = null
                    scope.launch {
                        try {
                            when (val res = client.saveToken(toSave, selectedProvider, selectedRegion, vin)) {
                                is TeslaVaultStatusResult.Success -> {
                                    status = res.status
                                    feedbackText = msgSaved
                                    feedbackIsError = false
                                }
                                is TeslaVaultStatusResult.Error -> {
                                    feedbackText = mapError(res.code)
                                    feedbackIsError = true
                                }
                            }
                        } finally {
                            tokenInput = "" // wipe immediately from RAM UI state
                            busy = false
                        }
                    }
                },
                enabled = !busy && tokenInput.trim().length >= 16,
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldNominal),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        color = ObsidianBackground,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Text(
                        text = stringResource(R.string.tesla_vault_save_button),
                        color = ObsidianBackground,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (status.configured) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            busy = true
                            feedbackText = null
                            scope.launch {
                                try {
                                    when (val res = client.fetchLiveTelemetry()) {
                                        is TeslaVaultTelemetryResult.Success -> {
                                            liveSummary = res.summary
                                            feedbackText = null
                                        }
                                        is TeslaVaultTelemetryResult.Error -> {
                                            feedbackText = mapError(res.code)
                                            feedbackIsError = res.code != "asleep"
                                        }
                                    }
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.tesla_vault_refresh_button),
                            color = S3xyCyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            busy = true
                            feedbackText = null
                            scope.launch {
                                try {
                                    when (val res = client.deleteToken()) {
                                        is TeslaVaultStatusResult.Success -> {
                                            status = res.status
                                            liveSummary = null
                                            tokenInput = ""
                                            feedbackText = msgDeleted
                                            feedbackIsError = false
                                        }
                                        is TeslaVaultStatusResult.Error -> {
                                            feedbackText = mapError(res.code)
                                            feedbackIsError = true
                                        }
                                    }
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.tesla_vault_delete_button),
                            color = TeslaCrimson,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (!feedbackText.isNullOrBlank()) {
                val accent = if (feedbackIsError) AmberWarning else EmeraldNominal
                Surface(
                    color = accent.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.48f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (feedbackIsError) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = feedbackText.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary,
                                lineHeight = 16.sp
                            )
                        }
                        if (needsGoogleAuth && onSignInWithGoogle != null) {
                            OutlinedButton(
                                onClick = onSignInWithGoogle,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(38.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.tesla_vault_google_reauth_button),
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
