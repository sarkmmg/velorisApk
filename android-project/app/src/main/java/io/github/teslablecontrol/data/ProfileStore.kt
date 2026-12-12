package io.github.teslablecontrol.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** Which controls make sense for the car. */
@Serializable
enum class CarModel(val label: String) {
    MODEL_3("Model 3"),
    MODEL_Y("Model Y"),
    MODEL_S("Model S"),
    MODEL_X("Model X"),
    CYBERTRUCK("Cybertruck"),
    OTHER("Other"),
}

@Serializable
data class VehicleProfile(
    val vin: String,
    val name: String,
    val model: CarModel = CarModel.MODEL_3,
    /** Role requested when pairing ("owner" or "driver"). */
    val role: String = "owner",
    /** Bluetooth address learned from the first scan, so later connections skip scanning. */
    val bleAddress: String? = null,
    val paired: Boolean = false,
    val pairedAtMillis: Long? = null,
    val lastSet: Map<String, Boolean> = emptyMap(),
    val heatedSeats: Set<String>? = null,
    val cooledSeats: Set<String>? = null,
)

/**
 * Lightweight file-backed vehicle profile store (replaces DataStore with synchronous atomic JSON
 * persistence in noBackupFilesDir so MAC address caching has zero async race conditions).
 */
class ProfileStore(
    context: Context,
    @Suppress("UNUSED_PARAMETER") scope: CoroutineScope? = null,
) {
    private val file = File(context.noBackupFilesDir, "vehicle_profiles.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    private val _profiles = MutableStateFlow<List<VehicleProfile>?>(loadFromDisk())
    val profiles: StateFlow<List<VehicleProfile>?> = _profiles.asStateFlow()

    private fun loadFromDisk(): List<VehicleProfile> {
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<VehicleProfile>>(file.readText())
        }.getOrDefault(emptyList())
    }

    private fun writeToDisk(list: List<VehicleProfile>) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        val encoded = json.encodeToString(list)
        temp.writeText(encoded)
        if (!temp.renameTo(file)) {
            file.writeText(encoded)
            temp.delete()
        }
    }

    fun find(vin: String): VehicleProfile? = synchronized(lock) {
        val normalized = vin.trim().uppercase()
        _profiles.value?.firstOrNull { it.vin.equals(normalized, ignoreCase = true) }
    }

    suspend fun upsert(profile: VehicleProfile): List<VehicleProfile> = edit { list ->
        list.filterNot { it.vin.equals(profile.vin, ignoreCase = true) } + profile
    }

    suspend fun update(vin: String, transform: (VehicleProfile) -> VehicleProfile): List<VehicleProfile> = edit { list ->
        list.map { if (it.vin.equals(vin, ignoreCase = true)) transform(it) else it }
    }

    suspend fun remove(vin: String): List<VehicleProfile> = removeNow(vin)

    fun removeNow(vin: String): List<VehicleProfile> = edit { list ->
        list.filterNot { it.vin.equals(vin, ignoreCase = true) }
    }

    private fun edit(transform: (List<VehicleProfile>) -> List<VehicleProfile>): List<VehicleProfile> =
        synchronized(lock) {
            val current = _profiles.value ?: emptyList()
            val saved = transform(current)
            runCatching { writeToDisk(saved) }
            _profiles.value = saved
            saved
        }
}
