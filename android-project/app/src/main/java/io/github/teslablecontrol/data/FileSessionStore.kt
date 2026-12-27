package io.github.teslablecontrol.data

import io.github.teslablecontrol.core.SessionStore
import io.github.teslablecontrol.protocol.Domain
import io.github.teslablecontrol.protocol.dispatch.SessionCacheEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Session caches backed by an in-RAM [ConcurrentHashMap] with asynchronous disk persistence.
 *
 * Pre-loaded into RAM when the foreground service starts so VCSEC authentication challenges and
 * RKE commands NEVER perform synchronous disk reads or writes on the hot path.
 */
class FileSessionStore(private val directory: File) : SessionStore {
    @Serializable
    private data class Entry(val domain: Int, val sessionInfo: String, val createdAtMillis: Long)

    private val json = Json { ignoreUnknownKeys = true }
    private val ramCache = ConcurrentHashMap<String, List<SessionCacheEntry>>()
    private val diskLock = Any()
    private val diskExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "tesla-session-disk-writer").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
    }

    private fun normalizeKey(vin: String): String =
        vin.trim().uppercase(Locale.US).filter { it.isLetterOrDigit() }

    private fun fileForKey(key: String) = File(directory, "$key.json")

    private fun copyEntries(entries: List<SessionCacheEntry>): List<SessionCacheEntry> =
        entries.map { SessionCacheEntry(it.domain, it.sessionInfo.copyOf(), it.createdAtMillis) }

    /**
     * Eagerly loads the cached VCSEC/Infotainment session counters from disk into RAM so subsequent
     * [load] calls during BLE reconnects and proximity unlocks do zero disk I/O.
     */
    fun preload(vin: String): List<SessionCacheEntry> {
        val key = normalizeKey(vin)
        if (key.isEmpty()) return emptyList()
        val loaded = readFromDisk(key)
        ramCache[key] = loaded
        return copyEntries(loaded)
    }

    override fun load(vin: String): List<SessionCacheEntry> {
        val key = normalizeKey(vin)
        if (key.isEmpty()) return emptyList()
        ramCache[key]?.let { return copyEntries(it) }
        val loaded = readFromDisk(key)
        ramCache[key] = loaded
        return copyEntries(loaded)
    }

    override fun save(vin: String, entries: List<SessionCacheEntry>) {
        val key = normalizeKey(vin)
        if (key.isEmpty()) return
        val snapshot = copyEntries(entries)
        // Update RAM immediately (zero latency for VCSEC hot path)
        ramCache[key] = snapshot
        // Persist asynchronously off the VCSEC / BLE handler thread
        diskExecutor.execute {
            writeToDisk(key, snapshot)
        }
    }

    override fun clear(vin: String) {
        val key = normalizeKey(vin)
        if (key.isEmpty()) return
        ramCache[key] = emptyList()
        diskExecutor.execute {
            synchronized(diskLock) {
                runCatching { fileForKey(key).delete() }
            }
        }
    }

    private fun readFromDisk(key: String): List<SessionCacheEntry> = synchronized(diskLock) {
        val file = fileForKey(key)
        if (!file.exists()) return emptyList()
        runCatching {
            val decoder = Base64.getDecoder()
            json.decodeFromString<List<Entry>>(file.readText()).mapNotNull { entry ->
                Domain.fromNumber(entry.domain)?.let {
                    SessionCacheEntry(it, decoder.decode(entry.sessionInfo), entry.createdAtMillis)
                }
            }
        }.getOrElse {
            runCatching { file.delete() }
            emptyList()
        }
    }

    private fun writeToDisk(key: String, entries: List<SessionCacheEntry>) = synchronized(diskLock) {
        runCatching {
            directory.mkdirs()
            val encoder = Base64.getEncoder()
            val encoded = json.encodeToString(
                entries.map {
                    Entry(it.domain.number, encoder.encodeToString(it.sessionInfo), it.createdAtMillis)
                }
            )
            val target = fileForKey(key)
            val temp = File(directory, "${target.name}.tmp")
            temp.writeText(encoded)
            if (!temp.renameTo(target)) {
                target.writeText(encoded)
                temp.delete()
            }
        }
    }
}
