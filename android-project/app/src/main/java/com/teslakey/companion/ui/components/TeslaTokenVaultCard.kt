package com.teslakey.companion.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.R
import com.teslakey.companion.server.TeslaFleetOAuthHolder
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
import java.util.UUID

private val VAULT_PROVIDERS = listOf(
    "teslemetry" to "Teslemetry",
    "tessie" to "Tessie",
    "tesla_access" to "Tesla Access",
    "tesla_refresh" to "Tesla Refresh"
)

private val VAULT_PROVIDER_LABELS = mapOf(
    "tesla_fleet" to "Tesla Fleet OAuth",
    "teslemetry" to "Teslemetry",
    "tessie" to "Tessie",
    "tesla_access" to "Tesla Access",
    "tesla_refresh" to "Tesla Refresh"
)

private val VAULT_REGIONS = listOf("eu" to "EU", "na" to "NA", "ap" to "AP")

/**
 * Direct-on-device encrypted Tesla API Token card.
 *
 * - Primary flow: official "Sign in with Tesla (Fleet API)" OAuth 2.0 via t-you-8ea41.web.app callback.
 * - Fallback flow: password-masked manual token input (Teslemetry / Tessie / advanced).
 * - User tokens are stored strictly inside hardware-backed Android Keystore AES-256-GCM
 *   EncryptedSharedPreferences (`allowBackup=false`) and NEVER stored on Render or Firebase.
 */
@Composable
fun TeslaTokenVaultCard(
    vin: String,
    modifier: Modifier = Modifier,
    authRefreshKey: Any = Unit,
    onSignInWithGoogle: (() -> Unit)? = null,
    onSelectFleetVehicle: ((vin: String, displayName: String) -> Unit)? = null
) {
    val context = LocalContext.current
    val client = remember(context) { TeslaTokenVaultClient(context) }
    val scope = rememberCoroutineScope()

    var status by remember { mutableStateOf(TeslaVaultStatus()) }
    var selectedProvider by remember { mutableStateOf("teslemetry") }
    var selectedRegion by remember { mutableStateOf("eu") }
    var tokenInput by remember { mutableStateOf("") } // transient RAM only, never saved to Bundle
    var showManualSection by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var feedbackText by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }
    var liveSummary by remember { mutableStateOf<TeslaVaultTelemetrySummary?>(null) }

    val pendingOAuth by TeslaFleetOAuthHolder.pending.collectAsState()

    val errBadToken = stringResource(R.string.tesla_vault_err_bad_token)
    val errNoVehicle = stringResource(R.string.tesla_vault_err_no_vehicle)
    val errAsleep = stringResource(R.string.tesla_vault_err_asleep)
    val errGeneric = stringResource(R.string.tesla_vault_err_generic)
    val errOwnerBlocked = stringResource(R.string.tesla_vault_err_owner_blocked)
    val errFleetUnconfigured = stringResource(R.string.tesla_vault_err_fleet_unconfigured)
    val errOAuthCancelled = stringResource(R.string.tesla_vault_err_oauth_cancelled)
    val errOAuthState = stringResource(R.string.tesla_vault_err_oauth_state)
    val msgSaved = stringResource(R.string.tesla_vault_saved_ok)
    val msgDeleted = stringResource(R.string.tesla_vault_deleted_ok)
    val msgSynced = stringResource(R.string.tesla_vault_synced_site)

    fun mapError(code: String, detail: String = ""): String {
        val base = when (code) {
            "fleet_not_configured" -> errFleetUnconfigured
            "owner_api_blocked" -> errOwnerBlocked
            "bad_token", "exchange_failed", "refresh_failed" -> errBadToken
            "no_vehicle" -> errNoVehicle
            "asleep" -> errAsleep
            else -> errGeneric
        }
        return if (detail.isNotBlank()) "$base\n($detail)" else base
    }

    LaunchedEffect(authRefreshKey) {
        when (val res = client.getStatus()) {
            is TeslaVaultStatusResult.Success -> {
                status = res.status
                if (res.status.provider in VAULT_PROVIDERS.map { it.first }) {
                    selectedProvider = res.status.provider
                }
                selectedRegion = res.status.region
            }
            is TeslaVaultStatusResult.Error -> Unit
        }
    }

    LaunchedEffect(pendingOAuth) {
        val cb = pendingOAuth ?: return@LaunchedEffect
        TeslaFleetOAuthHolder.consume()
        if (cb.error.isNotBlank() || cb.code.isBlank()) {
            feedbackText = if (cb.error.isNotBlank()) "$errOAuthCancelled (${cb.error})" else errOAuthCancelled
            feedbackIsError = true
            return@LaunchedEffect
        }
        val expected = TeslaFleetOAuthHolder.expectedState
        if (expected.isNotBlank() && cb.state != expected) {
            feedbackText = errOAuthState
            feedbackIsError = true
            return@LaunchedEffect
        }
        TeslaFleetOAuthHolder.expectedState = ""
        busy = true
        feedbackText = null
        try {
            when (val res = client.exchangeFleetOAuthCode(cb.code, selectedRegion, vin)) {
                is TeslaVaultStatusResult.Success -> {
                    status = res.status
                    selectedRegion = res.status.region
                    feedbackText = msgSaved
                    feedbackIsError = false
                    when (val tRes = client.fetchLiveTelemetry()) {
                        is TeslaVaultTelemetryResult.Success -> liveSummary = tRes.summary
                        is TeslaVaultTelemetryResult.Error -> Unit
                    }
                }
                is TeslaVaultStatusResult.Error -> {
                    feedbackText = mapError(res.code, res.detail)
                    feedbackIsError = true
                }
            }
        } finally {
            busy = false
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
            val showFleetDot = rememberFeatureUnseen(FeatureHighlightStore.FEATURE_FLEET_OAUTH)
            LaunchedEffect(Unit) {
                if (showFleetDot) {
                    kotlinx.coroutines.delay(2500L)
                    FeatureHighlightStore.markSeen(FeatureHighlightStore.FEATURE_FLEET_OAUTH)
                }
            }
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
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.tesla_vault_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    TeslaBlueDot(visible = showFleetDot, size = 7.dp)
                }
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
                val pLabel = VAULT_PROVIDER_LABELS[status.provider] ?: status.provider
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
                                text = "Keystore AES-256 · $pLabel$vinSuffix",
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
                            val syncTag = if (s.syncedToSite) " · $msgSynced" else ""
                            Text(
                                text = "🔋 $batt · $range $lockStr ${s.chargingState}$syncTag".trim(),
                                fontSize = 11.5.sp,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            // Primary: Official Sign in with Tesla (Fleet API OAuth 2.0)
            Button(
                onClick = {
                    busy = true
                    feedbackText = null
                    scope.launch {
                        try {
                            val cfgRes = client.fetchFleetOAuthConfig()
                            cfgRes.fold(
                                onSuccess = { cfg ->
                                    if (!cfg.configured || cfg.clientId.isBlank() || cfg.redirectUri.isBlank()) {
                                        feedbackText = errFleetUnconfigured
                                        feedbackIsError = true
                                    } else {
                                        val state = UUID.randomUUID().toString()
                                        TeslaFleetOAuthHolder.expectedState = state
                                        val authUri = Uri.parse(cfg.authorizeUrl).buildUpon()
                                            .appendQueryParameter("response_type", "code")
                                            .appendQueryParameter("client_id", cfg.clientId)
                                            .appendQueryParameter("redirect_uri", cfg.redirectUri)
                                            .appendQueryParameter("scope", cfg.scopes)
                                            .appendQueryParameter("state", state)
                                            .appendQueryParameter("prompt_missing_scopes", "true")
                                            .build()
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, authUri))
                                        }.onFailure { err ->
                                            feedbackText = err.message ?: errGeneric
                                            feedbackIsError = true
                                        }
                                    }
                                },
                                onFailure = { err ->
                                    feedbackText = mapError("network", err.message.orEmpty())
                                    feedbackIsError = true
                                }
                            )
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        color = TextPrimary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.DirectionsCar,
                        contentDescription = null,
                        tint = TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.tesla_vault_fleet_signin_button),
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }

            Text(
                text = stringResource(R.string.tesla_vault_fleet_signin_hint),
                style = MaterialTheme.typography.bodySmall,
                fontSize = 11.sp,
                color = TextSecondary
            )

            // Collapsible manual token entry (Teslemetry / Tessie / Advanced)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showManualSection = !showManualSection }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.tesla_vault_manual_section_toggle),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary
                )
                Icon(
                    imageVector = if (showManualSection) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = showManualSection) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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

                    // Password-masked Tesla token input (never visible, stored only in hardware Keystore AES-256-GCM)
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
                                            when (val tRes = client.fetchLiveTelemetry()) {
                                                is TeslaVaultTelemetryResult.Success -> liveSummary = tRes.summary
                                                is TeslaVaultTelemetryResult.Error -> Unit
                                            }
                                        }
                                        is TeslaVaultStatusResult.Error -> {
                                            feedbackText = mapError(res.code, res.detail)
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
                                            feedbackText = mapError(res.code, res.detail)
                                            feedbackIsError = res.code != "asleep"
                                        }
                                    }
                                    client.fetchFleetVehicles()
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
                                            feedbackText = mapError(res.code, res.detail)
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

                // Virtual Key 1-tap pairing for internet commands (https://tesla.com/_ak/t-you-8ea41.web.app)
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://tesla.com/_ak/t-you-8ea41.web.app"))
                            )
                        }
                    },
                    enabled = !busy,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        tint = S3xyCyan,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = stringResource(R.string.tesla_vault_virtual_key_button),
                        color = TextPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }

                val fleetVehicles by com.teslakey.companion.server.TeslaFleetTelemetryCache.vehicles.collectAsState()
                val showSwitchDot = rememberFeatureUnseen(FeatureHighlightStore.FEATURE_FLEET_SWITCH)

                if (fleetVehicles.isNotEmpty()) {
                    Surface(
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "🚘 Tesla ანგარიშის მანქანები (${fleetVehicles.size})",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextSecondary
                                )
                                TeslaBlueDot(visible = showSwitchDot && fleetVehicles.size > 1, size = 6.dp)
                            }
                            fleetVehicles.forEach { car ->
                                val isActive = car.vin.equals(vin, ignoreCase = true)
                                Surface(
                                    color = if (isActive) EmeraldNominal.copy(alpha = 0.14f) else SurfaceCard,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isActive) EmeraldNominal.copy(alpha = 0.50f) else HairlineBorder
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !isActive && onSelectFleetVehicle != null) {
                                            FeatureHighlightStore.markSeen(FeatureHighlightStore.FEATURE_FLEET_SWITCH)
                                            onSelectFleetVehicle?.invoke(car.vin, car.displayName)
                                            feedbackText = "🚘 აქტიური მანქანა შეიცვალა: ${car.displayName}"
                                            feedbackIsError = false
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${if (isActive) "✅ " else "🚗 "}${car.displayName}",
                                                fontSize = 12.sp,
                                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                                color = if (isActive) EmeraldNominal else TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "VIN …${car.vin.takeLast(6)} · ${car.state}",
                                                fontSize = 10.sp,
                                                color = if (car.state.equals("online", ignoreCase = true)) EmeraldNominal else TextSecondary
                                            )
                                        }
                                        if (!isActive && onSelectFleetVehicle != null) {
                                            Surface(
                                                color = S3xyCyan.copy(alpha = 0.14f),
                                                shape = RoundedCornerShape(8.dp),
                                                border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.4f))
                                            ) {
                                                Text(
                                                    text = "არჩევა",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = S3xyCyan,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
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
                    Row(
                        modifier = Modifier.padding(10.dp),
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
                }
            }
        }
    }
}
