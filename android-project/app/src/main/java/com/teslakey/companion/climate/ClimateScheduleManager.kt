package com.teslakey.companion.climate

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.Calendar
import java.util.UUID

/**
 * Smart Climate Schedule rule: weekday selection (ISO 1=Mon..7=Sun), HH:MM time,
 * target cabin temperature (°C), per-seat heater levels (0..3), steering wheel heater, and max defrost.
 */
@Serializable
data class ClimateScheduleRule(
    val id: String = UUID.randomUUID().toString(),
    val label: String = "დილის გათბობა",
    val enabled: Boolean = true,
    val hour: Int = 8,
    val minute: Int = 30,
    val daysOfWeek: Set<Int> = setOf(1, 2, 3, 4, 5), // 1=ორშ .. 7=კვი
    val targetTempC: Double = 22.0,
    val seatFl: Int = 2,
    val seatFr: Int = 0,
    val seatRl: Int = 0,
    val seatRc: Int = 0,
    val seatRr: Int = 0,
    val steeringWheel: Boolean = true,
    val defrost: Boolean = false
)

object ClimateScheduleStore {
    private const val PREFS_NAME = "s3xy_climate_schedules_v1"
    private const val KEY_RULES = "rules_json"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _schedules = MutableStateFlow<List<ClimateScheduleRule>>(emptyList())
    val schedules: StateFlow<List<ClimateScheduleRule>> = _schedules.asStateFlow()

    fun init(context: Context) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_RULES, null)
        val parsed = if (!raw.isNullOrBlank()) {
            runCatching { json.decodeFromString(ListSerializer(ClimateScheduleRule.serializer()), raw) }
                .getOrDefault(emptyList())
        } else emptyList()
        _schedules.value = parsed
        rescheduleAll(context.applicationContext)
    }

    fun upsert(context: Context, rule: ClimateScheduleRule) {
        val ctx = context.applicationContext
        val list = _schedules.value.toMutableList()
        val idx = list.indexOfFirst { it.id == rule.id }
        if (idx >= 0) list[idx] = rule else list.add(rule)
        val sorted = list.sortedWith(compareBy<ClimateScheduleRule> { it.hour }.thenBy { it.minute })
        saveAndReschedule(ctx, sorted)
    }

    fun setEnabled(context: Context, id: String, enabled: Boolean) {
        val ctx = context.applicationContext
        val updated = _schedules.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
        saveAndReschedule(ctx, updated)
    }

    fun delete(context: Context, id: String) {
        val ctx = context.applicationContext
        cancelAlarm(ctx, id)
        val updated = _schedules.value.filterNot { it.id == id }
        saveAndReschedule(ctx, updated)
    }

    fun getById(context: Context, id: String): ClimateScheduleRule? {
        if (_schedules.value.isEmpty()) init(context)
        return _schedules.value.firstOrNull { it.id == id }
    }

    private fun saveAndReschedule(ctx: Context, list: List<ClimateScheduleRule>) {
        _schedules.value = list
        runCatching {
            val encoded = json.encodeToString(ListSerializer(ClimateScheduleRule.serializer()), list)
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(KEY_RULES, encoded)
                .apply()
        }
        rescheduleAll(ctx)
    }

    fun rescheduleAll(context: Context) {
        val ctx = context.applicationContext
        _schedules.value.forEach { rule ->
            if (rule.enabled && rule.daysOfWeek.isNotEmpty()) {
                scheduleNextForRule(ctx, rule)
            } else {
                cancelAlarm(ctx, rule.id)
            }
        }
    }

    fun computeNextTriggerMs(rule: ClimateScheduleRule, nowMs: Long = System.currentTimeMillis()): Long? {
        if (rule.daysOfWeek.isEmpty()) return null
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        for (offsetDays in 0..7) {
            val cand = (cal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, offsetDays)
                set(Calendar.HOUR_OF_DAY, rule.hour.coerceIn(0, 23))
                set(Calendar.MINUTE, rule.minute.coerceIn(0, 59))
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val isoDay = calendarDayToIso(cand.get(Calendar.DAY_OF_WEEK))
            if (isoDay in rule.daysOfWeek && cand.timeInMillis > nowMs + 5_000L) {
                return cand.timeInMillis
            }
        }
        return null
    }

    private fun scheduleNextForRule(ctx: Context, rule: ClimateScheduleRule) {
        val triggerAt = computeNextTriggerMs(rule) ?: return
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = buildPendingIntent(ctx, rule.id)
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        runCatching {
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        }
    }

    private fun cancelAlarm(ctx: Context, ruleId: String) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { am.cancel(buildPendingIntent(ctx, ruleId)) }
    }

    private fun buildPendingIntent(ctx: Context, ruleId: String): PendingIntent {
        val intent = Intent(ctx, ClimateScheduleReceiver::class.java).apply {
            action = ClimateScheduleReceiver.ACTION_RUN_CLIMATE_SCHEDULE
            putExtra(ClimateScheduleReceiver.EXTRA_RULE_ID, ruleId)
        }
        return PendingIntent.getBroadcast(
            ctx,
            ruleId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun calendarDayToIso(calDay: Int): Int = when (calDay) {
        Calendar.MONDAY -> 1
        Calendar.TUESDAY -> 2
        Calendar.WEDNESDAY -> 3
        Calendar.THURSDAY -> 4
        Calendar.FRIDAY -> 5
        Calendar.SATURDAY -> 6
        Calendar.SUNDAY -> 7
        else -> 1
    }

    fun formatDaysKa(days: Set<Int>): String {
        if (days.size == 7) return "ყოველდღე"
        if (days == setOf(1, 2, 3, 4, 5)) return "ორშ–პარ"
        if (days == setOf(6, 7)) return "შაბ–კვი"
        val map = mapOf(1 to "ორშ", 2 to "სამ", 3 to "ოთხ", 4 to "ხუთ", 5 to "პარ", 6 to "შაბ", 7 to "კვი")
        return days.sorted().mapNotNull { map[it] }.joinToString(", ")
    }
}
