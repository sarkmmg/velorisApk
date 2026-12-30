package com.teslakey.companion.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.teslakey.companion.climate.ClimateScheduleRule
import com.teslakey.companion.climate.ClimateScheduleStore
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import java.util.Locale

private val WEEKDAYS_KA = listOf(
    1 to "ორშ",
    2 to "სამ",
    3 to "ოთხ",
    4 to "ხუთ",
    5 to "პარ",
    6 to "შაბ",
    7 to "კვი"
)

/**
 * Smart Climate Scheduler card placed inside ClimateScreen.
 * Allows creating weekday + time schedules with cabin °C, per-seat heating (0..3),
 * steering wheel heater, and max defrost — executed automatically via AlarmManager + Fleet API.
 */
@Composable
fun SmartClimateScheduleCard(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val schedules by ClimateScheduleStore.schedules.collectAsState()
    val showBlueDot = rememberFeatureUnseen(FeatureHighlightStore.FEATURE_SMART_CLIMATE)
    var editingRule by remember { mutableStateOf<ClimateScheduleRule?>(null) }
    var isNewRule by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        ClimateScheduleStore.init(context)
        if (showBlueDot) {
            kotlinx.coroutines.delay(2500L)
            FeatureHighlightStore.markSeen(FeatureHighlightStore.FEATURE_SMART_CLIMATE)
        }
    }

    editingRule?.let { draft ->
        ClimateScheduleEditorDialog(
            initial = draft,
            isNew = isNewRule,
            onSave = { updated ->
                ClimateScheduleStore.upsert(context, updated)
                FeatureHighlightStore.markSeen(FeatureHighlightStore.FEATURE_SMART_CLIMATE)
                editingRule = null
            },
            onDismiss = { editingRule = null }
        )
    }

    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = S3xyCyan,
                        modifier = Modifier.size(19.dp)
                    )
                    Text(
                        text = "ჭკვიანი კლიმატის დაგეგმვა",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    TeslaBlueDot(visible = showBlueDot, size = 7.dp)
                }
                Button(
                    onClick = {
                        FeatureHighlightStore.markSeen(FeatureHighlightStore.FEATURE_SMART_CLIMATE)
                        isNewRule = true
                        editingRule = ClimateScheduleRule()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                    Text(" დამატება", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            Text(
                text = "დააყენე კვირის დღეები, საათი, ტემპერატურა და რომელი სავარძლის/საჭის გათბობა ჩაირთოს ავტომატურად.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                lineHeight = 16.sp
            )

            if (schedules.isEmpty()) {
                Surface(
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "განრიგი ჯერ არ არის დამატებული — დააჭირე „+ დამატება“ დილის ან საღამოს კლიმატის დასაგეგმად.",
                        fontSize = 11.sp,
                        color = TextSecondary,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                schedules.forEach { rule ->
                    val timeStr = String.format(Locale.US, "%02d:%02d", rule.hour, rule.minute)
                    val daysStr = ClimateScheduleStore.formatDaysKa(rule.daysOfWeek)
                    val extras = buildList {
                        add("${rule.targetTempC.toInt()}°C")
                        if (rule.seatFl > 0) add("მძღ.${rule.seatFl}🔥")
                        if (rule.seatFr > 0) add("მგზ.${rule.seatFr}🔥")
                        if (rule.seatRl > 0) add("უ.მარცხ.${rule.seatRl}")
                        if (rule.seatRc > 0) add("შუა.${rule.seatRc}")
                        if (rule.seatRr > 0) add("უ.მარჯვ.${rule.seatRr}")
                        if (rule.steeringWheel) add("საჭე🔥")
                        if (rule.defrost) add("Defrost")
                    }.joinToString(" · ")

                    Surface(
                        color = if (rule.enabled) EmeraldNominal.copy(alpha = 0.08f) else SurfaceElevated,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            1.dp,
                            if (rule.enabled) EmeraldNominal.copy(alpha = 0.35f) else HairlineBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                isNewRule = false
                                editingRule = rule
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = timeStr,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (rule.enabled) TextPrimary else TextSecondary
                                    )
                                    Text(
                                        text = rule.label,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "$daysStr · $extras",
                                    fontSize = 10.5.sp,
                                    color = if (rule.enabled) EmeraldNominal else TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = rule.enabled,
                                onCheckedChange = { ClimateScheduleStore.setEnabled(context, rule.id, it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = TextPrimary,
                                    checkedTrackColor = EmeraldNominal
                                )
                            )
                            IconButton(
                                onClick = { ClimateScheduleStore.delete(context, rule.id) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "წაშლა",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClimateScheduleEditorDialog(
    initial: ClimateScheduleRule,
    isNew: Boolean,
    onSave: (ClimateScheduleRule) -> Unit,
    onDismiss: () -> Unit
) {
    var label by remember(initial.id) { mutableStateOf(initial.label) }
    var hour by remember(initial.id) { mutableIntStateOf(initial.hour) }
    var minute by remember(initial.id) { mutableIntStateOf(initial.minute) }
    var days by remember(initial.id) { mutableStateOf(initial.daysOfWeek) }
    var tempC by remember(initial.id) { mutableDoubleStateOf(initial.targetTempC) }
    var seatFl by remember(initial.id) { mutableIntStateOf(initial.seatFl) }
    var seatFr by remember(initial.id) { mutableIntStateOf(initial.seatFr) }
    var seatRl by remember(initial.id) { mutableIntStateOf(initial.seatRl) }
    var seatRc by remember(initial.id) { mutableIntStateOf(initial.seatRc) }
    var seatRr by remember(initial.id) { mutableIntStateOf(initial.seatRr) }
    var steering by remember(initial.id) { mutableStateOf(initial.steeringWheel) }
    var defrost by remember(initial.id) { mutableStateOf(initial.defrost) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.94f),
        shape = RoundedCornerShape(22.dp),
        containerColor = SurfaceCard,
        title = {
            Text(
                text = if (isNew) "⏰ ახალი კლიმატის განრიგი" else "⏰ განრიგის რედაქტირება",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(36) },
                    label = { Text("დასახელება", fontSize = 11.sp) },
                    placeholder = { Text("მაგ: დილის გათბობა") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                // Time selector (Hour & Minute steppers)
                Text("ჩართვის საათი", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TimeStepperBox(
                        label = "საათი",
                        value = String.format(Locale.US, "%02d", hour),
                        onMinus = { hour = (hour + 23) % 24 },
                        onPlus = { hour = (hour + 1) % 24 },
                        modifier = Modifier.weight(1f)
                    )
                    Text(":", fontSize = 22.sp, fontWeight = FontWeight.Black, color = TextPrimary)
                    TimeStepperBox(
                        label = "წუთი",
                        value = String.format(Locale.US, "%02d", minute),
                        onMinus = { minute = (minute + 55) % 60 },
                        onPlus = { minute = (minute + 5) % 60 },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Weekdays multi-select
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("კვირის დღეები", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "ორშ–პარ",
                            fontSize = 10.sp,
                            color = S3xyCyan,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { days = setOf(1, 2, 3, 4, 5) }
                        )
                        Text("·", fontSize = 10.sp, color = TextSecondary)
                        Text(
                            text = "ყოველდღე",
                            fontSize = 10.sp,
                            color = S3xyCyan,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { days = setOf(1, 2, 3, 4, 5, 6, 7) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    WEEKDAYS_KA.forEach { (iso, shortLabel) ->
                        val active = iso in days
                        Surface(
                            color = if (active) EmeraldNominal.copy(alpha = 0.22f) else SurfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (active) EmeraldNominal else HairlineBorder),
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    days = if (active && days.size > 1) days - iso else days + iso
                                }
                        ) {
                            Text(
                                text = shortLabel,
                                fontSize = 10.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) EmeraldNominal else TextSecondary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    }
                }

                // Target temperature
                Text("სალონის ტემპერატურა", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextSecondary)
                TimeStepperBox(
                    label = "მიზნობრივი °C",
                    value = "${String.format(Locale.US, "%.1f", tempC)}°C",
                    onMinus = { tempC = (tempC - 0.5).coerceAtLeast(16.0) },
                    onPlus = { tempC = (tempC + 0.5).coerceAtMost(28.0) },
                    modifier = Modifier.fillMaxWidth()
                )

                // Seat Heaters (tap to cycle 0 -> 1 -> 2 -> 3 -> 0)
                Text("სავარძლების გათბობა (დააჭირე დონისთვის 0–3)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SeatLevelChip("მძღოლი", seatFl, { seatFl = (seatFl + 1) % 4 }, Modifier.weight(1f))
                    SeatLevelChip("მგზავრი", seatFr, { seatFr = (seatFr + 1) % 4 }, Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SeatLevelChip("უ. მარცხ.", seatRl, { seatRl = (seatRl + 1) % 4 }, Modifier.weight(1f))
                    SeatLevelChip("შუა", seatRc, { seatRc = (seatRc + 1) % 4 }, Modifier.weight(1f))
                    SeatLevelChip("უ. მარჯვ.", seatRr, { seatRr = (seatRr + 1) % 4 }, Modifier.weight(1f))
                }

                // Steering Wheel & Defrost
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ToggleFeatureChip(
                        label = "🛞 საჭის გათბობა",
                        active = steering,
                        onClick = { steering = !steering },
                        modifier = Modifier.weight(1f)
                    )
                    ToggleFeatureChip(
                        label = "💨 წინა Defrost",
                        active = defrost,
                        onClick = { defrost = !defrost },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("გაუქმება", color = TextSecondary)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            label = label.trim().ifBlank { "კლიმატის განრიგი" },
                            enabled = true,
                            hour = hour,
                            minute = minute,
                            daysOfWeek = days.ifEmpty { setOf(1, 2, 3, 4, 5) },
                            targetTempC = tempC,
                            seatFl = seatFl,
                            seatFr = seatFr,
                            seatRl = seatRl,
                            seatRc = seatRc,
                            seatRr = seatRr,
                            steeringWheel = steering,
                            defrost = defrost
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldNominal),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("შენახვა", fontWeight = FontWeight.Bold, color = TextPrimary)
            }
        }
    )
}

@Composable
private fun TimeStepperBox(
    label: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onMinus,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.size(32.dp)
            ) { Text("−", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextPrimary) }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, fontSize = 9.sp, color = TextSecondary)
                Text(
                    text = value,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = TextPrimary
                )
            }
            OutlinedButton(
                onClick = onPlus,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.size(32.dp)
            ) { Text("+", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextPrimary) }
        }
    }
}

@Composable
private fun SeatLevelChip(
    label: String,
    level: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val active = level > 0
    val accent = if (active) TeslaCrimson else HairlineBorder
    Surface(
        color = if (active) TeslaCrimson.copy(alpha = 0.18f) else SurfaceElevated,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, accent),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (active) TextPrimary else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (active) "🔥".repeat(level) else "გამორთ.",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (active) AmberWarning else TextSecondary
            )
        }
    }
}

@Composable
private fun ToggleFeatureChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (active) AmberWarning.copy(alpha = 0.18f) else SurfaceElevated,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (active) AmberWarning else HairlineBorder),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) AmberWarning else TextSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp)
        )
    }
}
