package com.teslakey.companion.diagnostics

import android.content.Context
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.server.TeslaMediaServerClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Persists per-VIN diagnostic scans, resolutions, follow-ups, and ignored benign codes locally
 * in app-private storage, with optional Firebase RTDB sync under
 * `/teslamedia/{userKey}/vehicles/{VIN}/diagnosticsHistory.json`.
 */
class DiagnosticsHistoryRepository(
    context: Context,
    private val prefs: SecurePrefsRepository,
    private val serverClient: TeslaMediaServerClient
) {
    private val appContext = context.applicationContext
    private val ioMutex = Mutex()
    private val storageDir: File
        get() = File(appContext.filesDir, "tscanner_history").apply { mkdirs() }

    private fun safeVinKey(vin: String): String =
        SecurePrefsRepository.sanitizeVinKey(vin).ifBlank { "DEFAULT_TESLA" }

    private fun historyFile(vin: String): File =
        File(storageDir, "history_${safeVinKey(vin)}.json")

    private fun ignoredFile(vin: String): File =
        File(storageDir, "ignored_${safeVinKey(vin)}.txt")

    suspend fun loadHistory(vin: String, pullCloudIfEnabled: Boolean = false): List<DiagnosticHistoryRecord> =
        ioMutex.withLock {
            withContext(Dispatchers.IO) {
                val local = readLocalHistoryLocked(vin)
                if (!pullCloudIfEnabled || !prefs.isDiagnosticsCloudSyncEnabled()) {
                    return@withContext local
                }
                val cfg = prefs.loadBridgeConfig()
                if (!cfg.isLinked || !SecurePrefsRepository.isAllowedLiveVin(vin)) {
                    return@withContext local
                }
                val remoteRaw = runCatching {
                    serverClient.fetchDiagnosticsHistory(cfg.userKey, vin)
                }.getOrNull()
                if (remoteRaw.isNullOrBlank()) return@withContext local

                val remote = runCatching { DiagnosticJsonCodec.decodeHistoryList(remoteRaw) }.getOrDefault(emptyList())
                if (remote.isEmpty()) return@withContext local

                val merged = mergeHistory(local, remote)
                writeLocalHistoryLocked(vin, merged)
                merged
            }
        }

    suspend fun upsertRecord(record: DiagnosticHistoryRecord): List<DiagnosticHistoryRecord> =
        ioMutex.withLock {
            withContext(Dispatchers.IO) {
                val current = readLocalHistoryLocked(record.vin).toMutableList()
                val idx = current.indexOfFirst { it.id == record.id }
                if (idx >= 0) current[idx] = record else current.add(0, record)
                val sorted = current.sortedByDescending { it.timestamp }.take(MAX_HISTORY_RECORDS)
                writeLocalHistoryLocked(record.vin, sorted)
                syncToCloudIfEnabledLocked(record.vin, sorted)
                sorted
            }
        }

    suspend fun updateRecordStatus(
        vin: String,
        recordId: String,
        status: DiagnosticHistoryStatus,
        actionTaken: String = ""
    ): List<DiagnosticHistoryRecord> = ioMutex.withLock {
        withContext(Dispatchers.IO) {
            val current = readLocalHistoryLocked(vin).map { rec ->
                if (rec.id == recordId) {
                    rec.copy(
                        status = status,
                        actionTaken = actionTaken.trim().ifBlank { rec.actionTaken }
                    )
                } else {
                    rec
                }
            }
            writeLocalHistoryLocked(vin, current)
            syncToCloudIfEnabledLocked(vin, current)
            current
        }
    }

    suspend fun appendFollowUp(
        vin: String,
        recordId: String,
        entry: FollowUpEntry
    ): List<DiagnosticHistoryRecord> = ioMutex.withLock {
        withContext(Dispatchers.IO) {
            val current = readLocalHistoryLocked(vin).map { rec ->
                if (rec.id == recordId) {
                    rec.copy(followUps = rec.followUps + entry)
                } else {
                    rec
                }
            }
            writeLocalHistoryLocked(vin, current)
            syncToCloudIfEnabledLocked(vin, current)
            current
        }
    }

    suspend fun deleteRecord(vin: String, recordId: String): List<DiagnosticHistoryRecord> =
        ioMutex.withLock {
            withContext(Dispatchers.IO) {
                val updated = readLocalHistoryLocked(vin).filterNot { it.id == recordId }
                writeLocalHistoryLocked(vin, updated)
                syncToCloudIfEnabledLocked(vin, updated)
                updated
            }
        }

    suspend fun loadIgnoredCodes(vin: String): Set<String> = ioMutex.withLock {
        withContext(Dispatchers.IO) {
            val f = ignoredFile(vin)
            if (!f.exists()) return@withContext emptySet()
            runCatching {
                f.readLines(Charsets.UTF_8)
                    .map { it.trim().uppercase(Locale.US) }
                    .filter { it.isNotBlank() }
                    .toSet()
            }.getOrDefault(emptySet())
        }
    }

    suspend fun addIgnoredCode(vin: String, code: String): Set<String> = ioMutex.withLock {
        withContext(Dispatchers.IO) {
            val clean = code.trim().uppercase(Locale.US)
            val existing = if (ignoredFile(vin).exists()) {
                runCatching {
                    ignoredFile(vin).readLines(Charsets.UTF_8)
                        .map { it.trim().uppercase(Locale.US) }
                        .filter { it.isNotBlank() }
                        .toMutableSet()
                }.getOrDefault(mutableSetOf())
            } else {
                mutableSetOf()
            }
            if (clean.isNotBlank()) existing.add(clean)
            runCatching {
                ignoredFile(vin).writeText(existing.joinToString("\n"), Charsets.UTF_8)
            }
            existing
        }
    }

    suspend fun clearIgnoredCodes(vin: String): Set<String> = ioMutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching { ignoredFile(vin).delete() }
            emptySet()
        }
    }

    private fun readLocalHistoryLocked(vin: String): List<DiagnosticHistoryRecord> {
        val f = historyFile(vin)
        if (!f.exists()) return emptyList()
        return runCatching {
            DiagnosticJsonCodec.decodeHistoryList(f.readText(Charsets.UTF_8))
        }.getOrDefault(emptyList())
    }

    private fun writeLocalHistoryLocked(vin: String, records: List<DiagnosticHistoryRecord>) {
        runCatching {
            val target = historyFile(vin)
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(DiagnosticJsonCodec.encodeHistoryList(records), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private suspend fun syncToCloudIfEnabledLocked(vin: String, records: List<DiagnosticHistoryRecord>) {
        if (!prefs.isDiagnosticsCloudSyncEnabled()) return
        val cfg = prefs.loadBridgeConfig()
        if (!cfg.isLinked || !SecurePrefsRepository.isAllowedLiveVin(vin)) return
        // Strip verbose full analysisJson only if huge; keep compact schema fields cleanly under RTDB
        val compactForCloud = records.take(25).map { rec ->
            if (rec.analysisJson.length > 12_000) rec.copy(analysisJson = "") else rec
        }
        val payload = DiagnosticJsonCodec.encodeHistoryList(compactForCloud)
        runCatching {
            serverClient.saveDiagnosticsHistory(cfg.userKey, vin, payload)
        }
    }

    private fun mergeHistory(
        local: List<DiagnosticHistoryRecord>,
        remote: List<DiagnosticHistoryRecord>
    ): List<DiagnosticHistoryRecord> {
        val byId = LinkedHashMap<String, DiagnosticHistoryRecord>()
        remote.forEach { byId[it.id] = it }
        local.forEach { loc ->
            val rem = byId[loc.id]
            if (rem == null) {
                byId[loc.id] = loc
            } else {
                // Prefer resolved/richer local record if analysisJson or actionTaken is present
                val bestStatus = if (loc.status == DiagnosticHistoryStatus.RESOLVED || rem.status != DiagnosticHistoryStatus.RESOLVED) {
                    loc.status
                } else {
                    rem.status
                }
                byId[loc.id] = loc.copy(
                    status = bestStatus,
                    actionTaken = loc.actionTaken.ifBlank { rem.actionTaken },
                    analysisJson = loc.analysisJson.ifBlank { rem.analysisJson },
                    followUps = if (loc.followUps.size >= rem.followUps.size) loc.followUps else rem.followUps
                )
            }
        }
        return byId.values.sortedByDescending { it.timestamp }.take(MAX_HISTORY_RECORDS)
    }

    companion object {
        private const val MAX_HISTORY_RECORDS = 40

        /**
         * Produces a compact Georgian summary of prior diagnostic history for Gemini AI correlation
         * (detecting recurring symptoms or domino effects from unresolved/resolved past issues).
         */
        fun buildCompactHistoryForAi(records: List<DiagnosticHistoryRecord>): String {
            if (records.isEmpty()) return ""
            val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US)
            return buildString {
                records.take(8).forEachIndexed { idx, rec ->
                    val dateStr = if (rec.timestamp > 0L) fmt.format(Date(rec.timestamp)) else "უცნობი თარიღი"
                    val codesStr = rec.codes.take(10).joinToString(", ").ifBlank { "კოდების გარეშე" }
                    appendLine("${idx + 1}) [$dateStr] სტატუსი: ${rec.status.georgianLabel} | კოდები: $codesStr")
                    if (rec.rootCause.isNotBlank()) {
                        appendLine("   პირველადი მიზეზი: ${rec.rootCause.take(180)}")
                    }
                    if (rec.summaryKa.isNotBlank()) {
                        appendLine("   შეჯამება: ${rec.summaryKa.take(180)}")
                    }
                    if (rec.actionTaken.isNotBlank()) {
                        appendLine("   გაკეთებული ქმედება: ${rec.actionTaken.take(160)}")
                    }
                }
            }.trim()
        }
    }
}
