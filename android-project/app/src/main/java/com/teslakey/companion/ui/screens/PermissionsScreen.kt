package com.teslakey.companion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.teslakey.companion.R
import com.teslakey.companion.ui.components.TeslaMediaLogo
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary

enum class OnboardingPermissionStep {
    BLUETOOTH,
    CAMERA,
    NOTIFICATIONS,
    BATTERY,
    ALL_SET
}

/**
 * Sequential per-permission onboarding step: asks only missing permissions, shows a concise
 * reason and denial consequence, provides an Open App Settings fallback, and ends on "All Set".
 */
@Composable
fun PermissionsOnboardingScreen(
    step: OnboardingPermissionStep,
    stepNumber: Int,
    totalSteps: Int,
    wasDenied: Boolean,
    onAllowStep: (OnboardingPermissionStep) -> Unit,
    onSkipStep: (OnboardingPermissionStep) -> Unit,
    onOpenAppSettings: () -> Unit,
    onFinishAllSet: () -> Unit
) {
    val icon: ImageVector
    val titleRes: Int
    val descRes: Int
    val denialRes: Int

    when (step) {
        OnboardingPermissionStep.BLUETOOTH -> {
            icon = Icons.Rounded.Bluetooth
            titleRes = R.string.perm_bluetooth_title
            descRes = R.string.perm_bluetooth_desc
            denialRes = R.string.perm_bluetooth_denial
        }
        OnboardingPermissionStep.CAMERA -> {
            icon = Icons.Rounded.CameraAlt
            titleRes = R.string.perm_camera_title
            descRes = R.string.perm_camera_desc
            denialRes = R.string.perm_camera_denial
        }
        OnboardingPermissionStep.NOTIFICATIONS -> {
            icon = Icons.Rounded.NotificationsActive
            titleRes = R.string.perm_notifications_title
            descRes = R.string.perm_notifications_desc
            denialRes = R.string.perm_notifications_denial
        }
        OnboardingPermissionStep.BATTERY -> {
            icon = Icons.Rounded.BatteryChargingFull
            titleRes = R.string.perm_battery_title
            descRes = R.string.perm_battery_desc
            denialRes = R.string.perm_battery_denial
        }
        OnboardingPermissionStep.ALL_SET -> {
            icon = Icons.Rounded.CheckCircle
            titleRes = R.string.all_set_title
            descRes = R.string.all_set_desc
            denialRes = R.string.all_set_desc
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .systemBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(
                1.dp,
                if (step == OnboardingPermissionStep.ALL_SET) EmeraldNominal.copy(alpha = 0.6f) else HairlineBorder
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                TeslaMediaLogo(size = 48.dp, drawOuterBackground = false)

                if (step != OnboardingPermissionStep.ALL_SET) {
                    Text(
                        text = stringResource(R.string.onboarding_step_counter, stepNumber, totalSteps),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = (if (step == OnboardingPermissionStep.ALL_SET) EmeraldNominal else TeslaCrimson).copy(alpha = 0.14f),
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (step == OnboardingPermissionStep.ALL_SET) EmeraldNominal else TeslaCrimson,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                Text(
                    text = stringResource(titleRes),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = stringResource(descRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )

                if (wasDenied && step != OnboardingPermissionStep.ALL_SET) {
                    Surface(
                        color = AmberWarning.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(denialRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                if (step == OnboardingPermissionStep.ALL_SET) {
                    Button(
                        onClick = onFinishAllSet,
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldNominal),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.continue_action),
                            color = ObsidianBackground,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Button(
                        onClick = { onAllowStep(step) },
                        colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.allow_permission),
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }

                    if (wasDenied) {
                        OutlinedButton(
                            onClick = onOpenAppSettings,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            Text(stringResource(R.string.open_app_settings), color = TextPrimary)
                        }
                    }

                    TextButton(onClick = { onSkipStep(step) }) {
                        Text(stringResource(R.string.skip_for_now), color = TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
fun PermissionRationaleCard(
    onGrantClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Security,
                contentDescription = null,
                tint = TeslaCrimson,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = stringResource(R.string.permissions_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = stringResource(R.string.permissions_rationale),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onGrantClick,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.grant_permissions), fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onOpenSettingsClick,
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.open_app_settings), color = TextPrimary)
            }
        }
    }
}

@Composable
fun BluetoothOffBanner(
    onEnableBluetoothClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.BluetoothDisabled,
                contentDescription = null,
                tint = TeslaCrimson,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = stringResource(R.string.bluetooth_off_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = stringResource(R.string.bluetooth_off_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            Button(
                onClick = onEnableBluetoothClick,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.enable_bluetooth), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun LocationOffBanner(
    onEnableLocationClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.LocationOff,
                contentDescription = null,
                tint = TeslaCrimson,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = stringResource(R.string.location_off_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = stringResource(R.string.location_off_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            Button(
                onClick = onEnableLocationClick,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.enable_location), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
