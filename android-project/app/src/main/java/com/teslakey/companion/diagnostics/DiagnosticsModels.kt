package com.teslakey.companion.diagnostics

import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.ui.components.VehicleModelPreset
import org.json.JSONArray
import org.json.JSONObject

enum class DiagnosticHistoryStatus(val storageKey: String, val georgianLabel: String) {
    ACTIVE("active", "აქტიური"),
    RESOLVED("resolved", "მოგვარდა"),
    IGNORED("ignored", "იგნორირებული");

    companion object {
        fun fromKey(key: String?): DiagnosticHistoryStatus =
            entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: ACTIVE
    }
}

enum class DriveabilityLevel(val key: String, val georgianLabel: String) {
    SAFE("SAFE", "მგზავრობა უსაფრთხოა"),
    CAUTION("CAUTION", "საჭიროებს შემოწმებას"),
    DO_NOT_DRIVE("DO_NOT_DRIVE", "მგზავრობა არ არის რეკომენდებული");

    companion object {
        fun fromKey(key: String?): DriveabilityLevel =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: CAUTION
    }
}

enum class TtsProviderOption(val id: String, val label: String, val endpointUrl: String) {
    GIUU("giuu", "Giuu", "https://tscanner-tts.sarkmmg.workers.dev/"),
    EKO("eko", "Eko", "https://ekonails-app.onrender.com/tts");

    companion object {
        fun fromId(id: String?): TtsProviderOption =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: GIUU
    }
}

data class DiagnosticVehicleContext(
    val vin: String,
    val displayName: String,
    val model: String,
    val year: Int?,
    val driveUnit: String,
    val batteryType: String,
    val plantLocation: String,
    val platformKey: String?,
    val platformLabelKa: String,
    val voltageArchitecture: String
) {
    companion object {
        fun fromBridgeConfig(config: BridgeConfig): DiagnosticVehicleContext {
            val cleanVin = config.vin.trim().uppercase()
            val vinInfo = if (VinUtils.isValidVin(cleanVin)) VinUtils.parseVinInfo(cleanVin) else null
            val preset = VehicleModelPreset.resolve(config.vehicleModelId, cleanVin)
            val garageEntry = config.vehicles.firstOrNull { it.vin.equals(cleanVin, ignoreCase = true) }

            val model = vinInfo?.modelName?.takeIf { it.isNotBlank() } ?: preset.displayName
            val year = vinInfo?.modelYear
            val plant = vinInfo?.plantLocation.orEmpty()
            val platformKey = TeslaAlertsKnowledgeBase.resolveVehiclePlatformKey(model, year, plant)
            val platformLabel = TeslaAlertsKnowledgeBase.resolvePlatformLabelKa(platformKey)
                ?: listOfNotNull(year?.toString(), model).joinToString(" ").ifBlank { "Tesla" }
            val voltageArch = TeslaAlertsKnowledgeBase.resolveVoltageArchitecture(model, year)
            val title = garageEntry?.nickname?.takeIf { it.isNotBlank() }
                ?: vinInfo?.shortTitle?.takeIf { it.isNotBlank() }
                ?: preset.displayName

            return DiagnosticVehicleContext(
                vin = cleanVin,
                displayName = title,
                model = model,
                year = year,
                driveUnit = vinInfo?.driveUnit.orEmpty(),
                batteryType = vinInfo?.batteryType.orEmpty(),
                plantLocation = plant,
                platformKey = platformKey,
                platformLabelKa = platformLabel,
                voltageArchitecture = voltageArch
            )
        }
    }
}

data class RootCauseBlock(
    val primaryCodes: List<String>,
    val title: String,
    val affectedSystem: String,
    val explanation: String,
    val crossCorrelationReason: String,
    val confidence: String
)

data class DominoEffectItem(
    val code: String,
    val title: String,
    val linkedExplanation: String
)

data class BenignInfoItem(
    val code: String,
    val title: String,
    val explanation: String
)

data class ActionStep(
    val stepNumber: Int,
    val title: String,
    val detail: String,
    val priority: String
)

data class PreviousScanComparison(
    val hasPreviousScan: Boolean,
    val resolvedCodes: List<String>,
    val persistingCodes: List<String>,
    val newCodes: List<String>,
    val summary: String
)

data class DiagnosticAnalysisResult(
    val summary: String,
    val driveability: DriveabilityLevel,
    val detectedCodes: List<String>,
    val rootCause: RootCauseBlock,
    val dominoEffects: List<DominoEffectItem>,
    val benignInfo: List<BenignInfoItem>,
    val actionPlan: List<ActionStep>,
    val previousComparison: PreviousScanComparison
)

data class FollowUpEntry(
    val id: String,
    val question: String,
    val answer: String,
    val timestamp: Long
)

data class DiagnosticHistoryRecord(
    val id: String,
    val vin: String,
    val timestamp: Long,
    val codes: List<String>,
    val summaryKa: String,
    val rootCause: String,
    val actionTaken: String = "",
    val status: DiagnosticHistoryStatus = DiagnosticHistoryStatus.ACTIVE,
    val analysisJson: String = "",
    val followUps: List<FollowUpEntry> = emptyList()
)

object DiagnosticTextCleaner {
    private val MD_LINK = Regex("""\[([^]]+)]\([^)]+\)""")
    private val MD_BOLD_ITALIC = Regex("""[*_~`]+""")
    private val MD_HEADERS = Regex("""(?m)^\s{0,3}#{1,6}\s+""")
    private val MD_QUOTE = Regex("""(?m)^\s*>\s?""")
    private val MULTI_SPACE = Regex("""[ \t]{2,}""")

    /** Strips raw Markdown syntax (`**`, `` ` ``, `#`, etc.) cleanly for UI display. */
    fun cleanForDisplay(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(MD_LINK, "$1")
            .replace(MD_HEADERS, "")
            .replace(MD_QUOTE, "")
            .replace("**", "")
            .replace("__", "")
            .replace("`", "")
            .replace(Regex("""(?<=\s)\*(?=\S)|(?<=\S)\*(?=\s|[.,!?:;]|$)"""), "")
            .replace(MULTI_SPACE, " ")
            .trim()
    }

    /** Strips all Markdown and symbols so TTS reads English codes and Georgian cleanly. */
    fun cleanForSpeech(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(MD_LINK, "$1")
            .replace(MD_HEADERS, "")
            .replace(MD_BOLD_ITALIC, " ")
            .replace(Regex("""[#<>|\[\]{}]+"""), " ")
            .replace("\r\n", ". ")
            .replace("\n", ". ")
            .replace("•", ", ")
            .replace(Regex("""\s+"""), " ")
            .replace(Regex("""\s+([.,!?:;])"""), "$1")
            .replace(Regex("""\.{2,}"""), ".")
            .trim(' ', ',', '.', '-', ':')
            .trim()
    }
}

object DiagnosticJsonCodec {

    fun encodeAnalysis(result: DiagnosticAnalysisResult): String {
        val root = JSONObject()
        root.put("summary", result.summary)
        root.put("driveability", result.driveability.key)
        root.put("detectedCodes", JSONArray(result.detectedCodes))

        root.put(
            "rootCause",
            JSONObject().apply {
                put("primaryCodes", JSONArray(result.rootCause.primaryCodes))
                put("title", result.rootCause.title)
                put("affectedSystem", result.rootCause.affectedSystem)
                put("explanation", result.rootCause.explanation)
                put("crossCorrelationReason", result.rootCause.crossCorrelationReason)
                put("confidence", result.rootCause.confidence)
            }
        )

        root.put(
            "dominoEffects",
            JSONArray().apply {
                result.dominoEffects.forEach { item ->
                    put(
                        JSONObject().apply {
                            put("code", item.code)
                            put("title", item.title)
                            put("linkedExplanation", item.linkedExplanation)
                        }
                    )
                }
            }
        )

        root.put(
            "benignInfo",
            JSONArray().apply {
                result.benignInfo.forEach { item ->
                    put(
                        JSONObject().apply {
                            put("code", item.code)
                            put("title", item.title)
                            put("explanation", item.explanation)
                        }
                    )
                }
            }
        )

        root.put(
            "actionPlan",
            JSONArray().apply {
                result.actionPlan.forEach { step ->
                    put(
                        JSONObject().apply {
                            put("stepNumber", step.stepNumber)
                            put("title", step.title)
                            put("detail", step.detail)
                            put("priority", step.priority)
                        }
                    )
                }
            }
        )

        root.put(
            "previousComparison",
            JSONObject().apply {
                put("hasPreviousScan", result.previousComparison.hasPreviousScan)
                put("resolvedCodes", JSONArray(result.previousComparison.resolvedCodes))
                put("persistingCodes", JSONArray(result.previousComparison.persistingCodes))
                put("newCodes", JSONArray(result.previousComparison.newCodes))
                put("summary", result.previousComparison.summary)
            }
        )
        return root.toString()
    }

    fun decodeAnalysis(rawJson: String): DiagnosticAnalysisResult {
        val obj = JSONObject(rawJson)
        val rcObj = obj.optJSONObject("rootCause") ?: JSONObject()
        val rootCause = RootCauseBlock(
            primaryCodes = rcObj.optJSONArray("primaryCodes").toCleanStringList(),
            title = DiagnosticTextCleaner.cleanForDisplay(rcObj.optString("title", "პირველადი მიზეზი")),
            affectedSystem = DiagnosticTextCleaner.cleanForDisplay(rcObj.optString("affectedSystem", "ზოგადი სისტემა")),
            explanation = DiagnosticTextCleaner.cleanForDisplay(rcObj.optString("explanation", "")),
            crossCorrelationReason = DiagnosticTextCleaner.cleanForDisplay(rcObj.optString("crossCorrelationReason", "")),
            confidence = DiagnosticTextCleaner.cleanForDisplay(rcObj.optString("confidence", "საშუალო"))
        )

        val dominoArray = obj.optJSONArray("dominoEffects") ?: JSONArray()
        val dominoList = buildList {
            for (i in 0 until dominoArray.length()) {
                val item = dominoArray.optJSONObject(i) ?: continue
                add(
                    DominoEffectItem(
                        code = item.optString("code", "").trim(),
                        title = DiagnosticTextCleaner.cleanForDisplay(item.optString("title", "")),
                        linkedExplanation = DiagnosticTextCleaner.cleanForDisplay(item.optString("linkedExplanation", ""))
                    )
                )
            }
        }

        val benignArray = obj.optJSONArray("benignInfo") ?: JSONArray()
        val benignList = buildList {
            for (i in 0 until benignArray.length()) {
                val item = benignArray.optJSONObject(i) ?: continue
                add(
                    BenignInfoItem(
                        code = item.optString("code", "").trim(),
                        title = DiagnosticTextCleaner.cleanForDisplay(item.optString("title", "")),
                        explanation = DiagnosticTextCleaner.cleanForDisplay(item.optString("explanation", ""))
                    )
                )
            }
        }

        val planArray = obj.optJSONArray("actionPlan") ?: JSONArray()
        val planList = buildList {
            for (i in 0 until planArray.length()) {
                val item = planArray.optJSONObject(i) ?: continue
                add(
                    ActionStep(
                        stepNumber = item.optInt("stepNumber", i + 1),
                        title = DiagnosticTextCleaner.cleanForDisplay(item.optString("title", "")),
                        detail = DiagnosticTextCleaner.cleanForDisplay(item.optString("detail", "")),
                        priority = DiagnosticTextCleaner.cleanForDisplay(item.optString("priority", "საშუალო"))
                    )
                )
            }
        }.sortedBy { it.stepNumber }

        val compObj = obj.optJSONObject("previousComparison") ?: JSONObject()
        val comparison = PreviousScanComparison(
            hasPreviousScan = compObj.optBoolean("hasPreviousScan", false),
            resolvedCodes = compObj.optJSONArray("resolvedCodes").toCleanStringList(),
            persistingCodes = compObj.optJSONArray("persistingCodes").toCleanStringList(),
            newCodes = compObj.optJSONArray("newCodes").toCleanStringList(),
            summary = DiagnosticTextCleaner.cleanForDisplay(compObj.optString("summary", ""))
        )

        return DiagnosticAnalysisResult(
            summary = DiagnosticTextCleaner.cleanForDisplay(obj.optString("summary", "")),
            driveability = DriveabilityLevel.fromKey(obj.optString("driveability")),
            detectedCodes = obj.optJSONArray("detectedCodes").toCleanStringList(),
            rootCause = rootCause,
            dominoEffects = dominoList,
            benignInfo = benignList,
            actionPlan = planList,
            previousComparison = comparison
        )
    }

    fun encodeHistoryList(records: List<DiagnosticHistoryRecord>): String {
        val arr = JSONArray()
        records.forEach { rec ->
            arr.put(
                JSONObject().apply {
                    put("id", rec.id)
                    put("vin", rec.vin)
                    put("timestamp", rec.timestamp)
                    put("codes", JSONArray(rec.codes))
                    put("summaryKa", rec.summaryKa)
                    put("rootCause", rec.rootCause)
                    put("actionTaken", rec.actionTaken)
                    put("status", rec.status.storageKey)
                    if (rec.analysisJson.isNotBlank()) put("analysisJson", rec.analysisJson)
                    if (rec.followUps.isNotEmpty()) {
                        put(
                            "followUps",
                            JSONArray().apply {
                                rec.followUps.forEach { f ->
                                    put(
                                        JSONObject().apply {
                                            put("id", f.id)
                                            put("question", f.question)
                                            put("answer", f.answer)
                                            put("timestamp", f.timestamp)
                                        }
                                    )
                                }
                            }
                        )
                    }
                }
            )
        }
        return arr.toString()
    }

    fun decodeHistoryList(rawJson: String): List<DiagnosticHistoryRecord> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty() || trimmed == "null") return emptyList()
        val arr = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> {
                val obj = JSONObject(trimmed)
                val out = JSONArray()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    obj.optJSONObject(k)?.let { out.put(it) }
                }
                out
            }
            else -> return emptyList()
        }
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val id = item.optString("id").trim()
                if (id.isEmpty()) continue
                val fArr = item.optJSONArray("followUps")
                val followUps = buildList {
                    if (fArr != null) {
                        for (j in 0 until fArr.length()) {
                            val f = fArr.optJSONObject(j) ?: continue
                            add(
                                FollowUpEntry(
                                    id = f.optString("id", "fu_$j"),
                                    question = f.optString("question", ""),
                                    answer = DiagnosticTextCleaner.cleanForDisplay(f.optString("answer", "")),
                                    timestamp = f.optLong("timestamp", 0L)
                                )
                            )
                        }
                    }
                }
                add(
                    DiagnosticHistoryRecord(
                        id = id,
                        vin = item.optString("vin", "").trim().uppercase(),
                        timestamp = item.optLong("timestamp", 0L),
                        codes = item.optJSONArray("codes").toCleanStringList(),
                        summaryKa = DiagnosticTextCleaner.cleanForDisplay(item.optString("summaryKa", "")),
                        rootCause = DiagnosticTextCleaner.cleanForDisplay(item.optString("rootCause", "")),
                        actionTaken = item.optString("actionTaken", "").trim(),
                        status = DiagnosticHistoryStatus.fromKey(item.optString("status")),
                        analysisJson = item.optString("analysisJson", ""),
                        followUps = followUps
                    )
                )
            }
        }.sortedByDescending { it.timestamp }
    }

    private fun JSONArray?.toCleanStringList(): List<String> {
        if (this == null) return emptyList()
        val out = ArrayList<String>(length())
        for (i in 0 until length()) {
            val v = optString(i).trim()
            if (v.isNotEmpty()) out.add(v)
        }
        return out
    }
}
