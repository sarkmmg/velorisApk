package com.teslakey.companion.diagnostics

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val KB_TAG = "TeslaAlertsKB"
private const val MASTER_ASSET_NAME = "tesla_master_alerts_ka.json"

enum class TeslaAlertSeverity(val georgianLabel: String) {
    STOP_IMMEDIATELY("სასწრაფოდ გაჩერდით"),
    CRITICAL("კრიტიკული"),
    WARNING("გაფრთხილება"),
    INFO("საინფორმაციო")
}

data class EcuRegistryEntry(
    val ecuCode: String,
    val nameEn: String,
    val nameKa: String,
    val platforms: List<String>
)

data class ModelSpecificVariant(
    val platforms: List<String>,
    val modelsYears: List<String>,
    val touchscreenMessage: String?,
    val whatItMeansEn: String?,
    val fixStepsEn: String?
)

data class VisualGuideEntry(
    val id: String,
    val titleKa: String,
    val appliesToEcus: List<String>,
    val driveUrl: String,
    val localAssetPath: String? = null
)

data class DiagnosticPatternEntry(
    val patternId: String,
    val titleKa: String,
    val relatedCodes: List<String>,
    val analysisKa: String,
    val recommendedStepsKa: List<String>
)

data class TeslaAlertEntry(
    val code: String,
    val fullId: String?,
    val ecu: String,
    val source: String,
    val isUniversalAllModels: Boolean,
    val platforms: List<String>,
    val modelsYears: List<String>,
    val rawSeverity: String?,
    val touchscreenMessage: String?,
    val touchscreenMessageKa: String?,
    val descriptionKa: String,
    val fixStepsKa: String,
    val potentialImpactKa: String?,
    val diagnosticNotesKa: String?,
    val setConditionKa: String?,
    val clearConditionKa: String?,
    val signalsToCheck: List<String>,
    val visualGuideUrl: String?,
    val modelSpecificDifferences: List<ModelSpecificVariant>
)

data class OfflineCodeMatch(
    val inputCode: String,
    val entry: TeslaAlertEntry,
    val ecuInfo: EcuRegistryEntry?,
    val matchedPlatformKey: String?,
    val matchedVariant: ModelSpecificVariant?,
    val visualGuide: VisualGuideEntry?,
    val effectiveTitleKa: String,
    val effectiveSeverity: TeslaAlertSeverity
)

data class OfflineLookupBundle(
    val matches: List<OfflineCodeMatch> = emptyList(),
    val matchedPatterns: List<DiagnosticPatternEntry> = emptyList(),
    val platformKey: String? = null,
    val platformLabelKa: String? = null,
    val voltageArchitecture: String = "12V Lead-Acid / 16V Li-Ion",
    val totalCodesInDb: Int = 0
) {
    val isEmpty: Boolean get() = matches.isEmpty() && matchedPatterns.isEmpty()
}

private data class KnowledgeIndex(
    val totalCodes: Int,
    val byShortCode: Map<String, TeslaAlertEntry>,
    val byFullId: Map<String, TeslaAlertEntry>,
    val ecuRegistry: Map<String, EcuRegistryEntry>,
    val diagnosticPatterns: List<DiagnosticPatternEntry>,
    val visualGuides: List<VisualGuideEntry>,
    val visualGuidesByEcu: Map<String, VisualGuideEntry>,
    val visualGuidesByUrl: Map<String, VisualGuideEntry>,
    val fallbackVisualGuide: VisualGuideEntry?
)

/**
 * Offline Tesla Master Alerts & DTC Knowledge Base backed by `assets/tesla_master_alerts_ka.json`
 * and 10 offline Service Mode visual fix PNG guides in `assets/visual_guides/`.
 */
class TeslaAlertsKnowledgeBase(private val appContext: Context) {

    private val loadMutex = Mutex()

    @Volatile
    private var cachedIndex: KnowledgeIndex? = null

    suspend fun ensureLoaded(): Boolean = getOrLoadIndex() != null

    suspend fun totalCodesCount(): Int = getOrLoadIndex()?.totalCodes ?: 0

    suspend fun lookupFromRawText(
        rawText: String,
        vehicle: DiagnosticVehicleContext
    ): OfflineLookupBundle {
        val extracted = extractDiagnosticCodes(rawText)
        return lookupCodes(extracted, vehicle)
    }

    suspend fun lookupCodes(
        codes: Collection<String>,
        vehicle: DiagnosticVehicleContext
    ): OfflineLookupBundle {
        val index = getOrLoadIndex() ?: return OfflineLookupBundle(
            platformKey = vehicle.platformKey,
            platformLabelKa = vehicle.platformLabelKa,
            voltageArchitecture = vehicle.voltageArchitecture
        )
        return lookupWithIndex(index, codes, vehicle)
    }

    fun resolveVisualGuideCached(codes: Collection<String>): VisualGuideEntry? {
        val index = cachedIndex ?: return null
        return resolveVisualGuideInternal(index, codes)
    }

    suspend fun resolveVisualGuide(codes: Collection<String>): VisualGuideEntry? {
        val index = getOrLoadIndex() ?: return null
        return resolveVisualGuideInternal(index, codes)
    }

    private fun lookupWithIndex(
        index: KnowledgeIndex,
        codes: Collection<String>,
        vehicle: DiagnosticVehicleContext
    ): OfflineLookupBundle {
        val platformKey = vehicle.platformKey
        val platformLabel = vehicle.platformLabelKa
        val voltageArch = vehicle.voltageArchitecture

        if (codes.isEmpty()) {
            return OfflineLookupBundle(
                platformKey = platformKey,
                platformLabelKa = platformLabel,
                voltageArchitecture = voltageArch,
                totalCodesInDb = index.totalCodes
            )
        }

        val seenEntries = LinkedHashSet<String>()
        val matches = mutableListOf<OfflineCodeMatch>()
        val normalizedQueryCodes = LinkedHashSet<String>()

        codes.forEach { rawCode ->
            val trimmed = rawCode.trim()
            if (trimmed.isBlank()) return@forEach
            val upper = trimmed.uppercase()
            val shortUpper = normalizeShortCode(trimmed)
            normalizedQueryCodes.add(upper)
            normalizedQueryCodes.add(shortUpper)

            val entry = findEntry(index, trimmed) ?: return@forEach
            val dedupeKey = entry.code.uppercase()
            if (!seenEntries.add(dedupeKey)) return@forEach

            normalizedQueryCodes.add(dedupeKey)
            entry.fullId?.uppercase()?.let { normalizedQueryCodes.add(it) }

            val ecuInfo = index.ecuRegistry[entry.ecu.uppercase()]
            val matchedVariant = selectMatchingVariant(entry, platformKey)
            val visualGuide = resolveEntryVisualGuide(index, entry)
            val effectiveTitle = resolveEffectiveTitleKa(entry, matchedVariant)
            val severity = resolveEffectiveSeverity(entry)

            matches.add(
                OfflineCodeMatch(
                    inputCode = trimmed,
                    entry = entry,
                    ecuInfo = ecuInfo,
                    matchedPlatformKey = if (matchedVariant != null || (platformKey != null && entry.platforms.contains(platformKey))) {
                        platformKey
                    } else {
                        null
                    },
                    matchedVariant = matchedVariant,
                    visualGuide = visualGuide,
                    effectiveTitleKa = effectiveTitle,
                    effectiveSeverity = severity
                )
            )
        }

        val matchedPatterns = index.diagnosticPatterns.filter { pattern ->
            pattern.relatedCodes.any { rel ->
                val relUpper = rel.uppercase()
                val relShort = normalizeShortCode(rel)
                relUpper in normalizedQueryCodes || relShort in normalizedQueryCodes
            }
        }

        return OfflineLookupBundle(
            matches = matches,
            matchedPatterns = matchedPatterns,
            platformKey = platformKey,
            platformLabelKa = platformLabel,
            voltageArchitecture = voltageArch,
            totalCodesInDb = index.totalCodes
        )
    }

    private fun findEntry(index: KnowledgeIndex, rawCode: String): TeslaAlertEntry? {
        val upper = rawCode.trim().uppercase()
        if (upper.isBlank()) return null
        index.byFullId[upper]?.let { return it }
        index.byShortCode[upper]?.let { return it }
        val shortUpper = normalizeShortCode(upper)
        return index.byShortCode[shortUpper]
    }

    private fun selectMatchingVariant(
        entry: TeslaAlertEntry,
        platformKey: String?
    ): ModelSpecificVariant? {
        if (entry.modelSpecificDifferences.isEmpty() || platformKey == null) return null
        return entry.modelSpecificDifferences.firstOrNull { variant ->
            variant.platforms.any { it.equals(platformKey, ignoreCase = true) }
        }
    }

    private fun resolveEntryVisualGuide(
        index: KnowledgeIndex,
        entry: TeslaAlertEntry
    ): VisualGuideEntry? {
        val directUrl = entry.visualGuideUrl?.trim().orEmpty()
        if (directUrl.isNotBlank()) {
            index.visualGuidesByUrl[directUrl]?.let { return it }
            val ecuGuide = index.visualGuidesByEcu[entry.ecu.uppercase()]
            return VisualGuideEntry(
                id = ecuGuide?.id ?: "guide_${entry.code.lowercase()}",
                titleKa = ecuGuide?.titleKa ?: "სერვისის სქემის ნახვა (${entry.ecu})",
                appliesToEcus = listOf(entry.ecu),
                driveUrl = directUrl,
                localAssetPath = ecuGuide?.localAssetPath
            )
        }
        return index.visualGuidesByEcu[entry.ecu.uppercase()] ?: index.fallbackVisualGuide
    }

    private fun resolveVisualGuideInternal(
        index: KnowledgeIndex,
        codes: Collection<String>
    ): VisualGuideEntry? {
        var fallback: VisualGuideEntry? = null
        codes.forEach { rawCode ->
            val trimmed = rawCode.trim()
            if (trimmed.isBlank()) return@forEach
            val entry = findEntry(index, trimmed)
            if (entry != null) {
                val guide = resolveEntryVisualGuide(index, entry)
                if (guide != null) {
                    if (!guide.appliesToEcus.contains("ALL")) {
                        return guide
                    }
                    if (fallback == null) fallback = guide
                }
            } else {
                val ecuPrefix = trimmed.substringBefore("_", "").uppercase()
                if (ecuPrefix.isNotBlank()) {
                    index.visualGuidesByEcu[ecuPrefix]?.let { return it }
                }
            }
        }
        return fallback
    }

    private fun resolveEffectiveTitleKa(
        entry: TeslaAlertEntry,
        matchedVariant: ModelSpecificVariant?
    ): String {
        val kaTitle = entry.touchscreenMessageKa?.trim().orEmpty()
        if (kaTitle.isNotBlank()) return kaTitle
        val variantMsg = matchedVariant?.touchscreenMessage?.trim().orEmpty()
        if (variantMsg.isNotBlank()) return variantMsg
        val baseMsg = entry.touchscreenMessage?.trim().orEmpty()
        if (baseMsg.isNotBlank()) return baseMsg
        return entry.fullId?.takeIf { it.isNotBlank() } ?: entry.code
    }

    private fun resolveEffectiveSeverity(entry: TeslaAlertEntry): TeslaAlertSeverity {
        when (entry.rawSeverity?.trim()?.lowercase()) {
            "stop_immediately" -> return TeslaAlertSeverity.STOP_IMMEDIATELY
            "critical" -> return TeslaAlertSeverity.CRITICAL
            "warning" -> return TeslaAlertSeverity.WARNING
            "info" -> return TeslaAlertSeverity.INFO
        }
        val msgLower = "${entry.touchscreenMessage.orEmpty()} ${entry.descriptionKa}".lowercase()
        if (
            msgLower.contains("pull over safely") ||
            msgLower.contains("shut down unexpectedly") ||
            msgLower.contains("სასწრაფოდ გაჩერდით") ||
            msgLower.contains("დაუყოვნებლივ გაჩერდით")
        ) {
            return TeslaAlertSeverity.STOP_IMMEDIATELY
        }
        val codeSuffix = entry.code.substringAfter("_", "")
        return when (codeSuffix.firstOrNull()?.lowercaseChar()) {
            'f' -> TeslaAlertSeverity.CRITICAL
            'w' -> TeslaAlertSeverity.WARNING
            'a' -> if (msgLower.contains("unable to") || msgLower.contains("ვერ იტენება") || msgLower.contains("შეზღუდ")) {
                TeslaAlertSeverity.CRITICAL
            } else {
                TeslaAlertSeverity.WARNING
            }
            else -> TeslaAlertSeverity.INFO
        }
    }

    private suspend fun getOrLoadIndex(): KnowledgeIndex? {
        cachedIndex?.let { return it }
        return loadMutex.withLock {
            cachedIndex?.let { return@withLock it }
            withContext(Dispatchers.IO) {
                runCatching {
                    val jsonString = appContext.assets.open(MASTER_ASSET_NAME)
                        .bufferedReader(Charsets.UTF_8)
                        .use { it.readText() }
                    parseKnowledgeIndex(jsonString)
                }.onFailure { err ->
                    Log.e(KB_TAG, "Failed to load $MASTER_ASSET_NAME", err)
                }.getOrNull()?.also { parsed ->
                    cachedIndex = parsed
                }
            }
        }
    }

    private fun parseKnowledgeIndex(rawJson: String): KnowledgeIndex {
        val root = JSONObject(rawJson)

        val ecuRegistry = mutableMapOf<String, EcuRegistryEntry>()
        val ecuObj = root.optJSONObject("ecu_registry")
        if (ecuObj != null) {
            val keys = ecuObj.keys()
            while (keys.hasNext()) {
                val ecuKey = keys.next()
                val item = ecuObj.optJSONObject(ecuKey) ?: continue
                ecuRegistry[ecuKey.uppercase()] = EcuRegistryEntry(
                    ecuCode = ecuKey,
                    nameEn = item.optString("name_en"),
                    nameKa = item.optString("name_ka"),
                    platforms = item.optJSONArray("platforms").toStringList()
                )
            }
        }

        val visualGuides = mutableListOf<VisualGuideEntry>()
        val guidesByEcu = mutableMapOf<String, VisualGuideEntry>()
        val guidesByUrl = mutableMapOf<String, VisualGuideEntry>()
        var fallbackGuide: VisualGuideEntry? = null
        val guidesArr = root.optJSONArray("visual_guides")
        if (guidesArr != null) {
            for (i in 0 until guidesArr.length()) {
                val obj = guidesArr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val driveUrl = obj.optString("drive_url").trim()
                val localPath = resolveLocalAssetPath(id)
                if (driveUrl.isBlank() && localPath == null) continue
                val ecus = obj.optJSONArray("applies_to_ecus").toStringList()
                val entry = VisualGuideEntry(
                    id = id,
                    titleKa = obj.optString("title_ka"),
                    appliesToEcus = ecus,
                    driveUrl = driveUrl,
                    localAssetPath = localPath
                )
                visualGuides.add(entry)
                if (driveUrl.isNotBlank()) guidesByUrl.putIfAbsent(driveUrl, entry)
                ecus.forEach { ecu ->
                    val upper = ecu.uppercase()
                    if (upper == "ALL") {
                        if (fallbackGuide == null) fallbackGuide = entry
                    } else {
                        val existing = guidesByEcu[upper]
                        if (existing == null || entry.appliesToEcus.size < existing.appliesToEcus.size) {
                            guidesByEcu[upper] = entry
                        }
                    }
                }
            }
        }

        val patterns = mutableListOf<DiagnosticPatternEntry>()
        val patternsArr = root.optJSONArray("diagnostic_patterns")
        if (patternsArr != null) {
            for (i in 0 until patternsArr.length()) {
                val obj = patternsArr.optJSONObject(i) ?: continue
                patterns.add(
                    DiagnosticPatternEntry(
                        patternId = obj.optString("pattern_id"),
                        titleKa = obj.optString("title_ka"),
                        relatedCodes = obj.optJSONArray("related_codes").toStringList(),
                        analysisKa = obj.optString("analysis_ka"),
                        recommendedStepsKa = obj.optJSONArray("recommended_steps_ka").toStringList()
                    )
                )
            }
        }

        val byShortCode = LinkedHashMap<String, TeslaAlertEntry>(320)
        val byFullId = LinkedHashMap<String, TeslaAlertEntry>(128)
        val codesArr = root.optJSONArray("codes")
        var totalCodes = 0
        if (codesArr != null) {
            totalCodes = codesArr.length()
            for (i in 0 until codesArr.length()) {
                val obj = codesArr.optJSONObject(i) ?: continue
                val code = obj.optString("code").trim()
                if (code.isBlank()) continue

                val diffs = mutableListOf<ModelSpecificVariant>()
                val diffArr = obj.optJSONArray("model_specific_differences")
                if (diffArr != null) {
                    for (j in 0 until diffArr.length()) {
                        val dObj = diffArr.optJSONObject(j) ?: continue
                        diffs.add(
                            ModelSpecificVariant(
                                platforms = dObj.optJSONArray("platforms").toStringList(),
                                modelsYears = dObj.optJSONArray("models_years").toStringList(),
                                touchscreenMessage = dObj.optNullableString("touchscreen_message"),
                                whatItMeansEn = dObj.optNullableString("what_it_means_en"),
                                fixStepsEn = dObj.optNullableString("fix_steps_en")
                            )
                        )
                    }
                }

                val entry = TeslaAlertEntry(
                    code = code,
                    fullId = obj.optNullableString("full_id"),
                    ecu = obj.optString("ecu").trim(),
                    source = obj.optString("source").trim(),
                    isUniversalAllModels = obj.optBoolean("is_universal_all_models", false),
                    platforms = obj.optJSONArray("platforms").toStringList(),
                    modelsYears = obj.optJSONArray("models_years").toStringList(),
                    rawSeverity = obj.optNullableString("severity"),
                    touchscreenMessage = obj.optNullableString("touchscreen_message"),
                    touchscreenMessageKa = obj.optNullableString("touchscreen_message_ka"),
                    descriptionKa = obj.optString("description_ka").trim(),
                    fixStepsKa = obj.optString("fix_steps_ka").trim(),
                    potentialImpactKa = obj.optNullableString("potential_impact_ka"),
                    diagnosticNotesKa = obj.optNullableString("diagnostic_notes_ka"),
                    setConditionKa = obj.optNullableString("set_condition_ka"),
                    clearConditionKa = obj.optNullableString("clear_condition_ka"),
                    signalsToCheck = obj.optJSONArray("signals_to_check").toStringList(),
                    visualGuideUrl = obj.optNullableString("visual_guide_url"),
                    modelSpecificDifferences = diffs
                )

                byShortCode[code.uppercase()] = entry
                entry.fullId?.trim()?.takeIf { it.isNotBlank() }?.let { full ->
                    byFullId[full.uppercase()] = entry
                }
            }
        }

        return KnowledgeIndex(
            totalCodes = totalCodes,
            byShortCode = byShortCode,
            byFullId = byFullId,
            ecuRegistry = ecuRegistry,
            diagnosticPatterns = patterns,
            visualGuides = visualGuides,
            visualGuidesByEcu = guidesByEcu,
            visualGuidesByUrl = guidesByUrl,
            fallbackVisualGuide = fallbackGuide
        )
    }

    companion object {
        private val TESLA_CODE_REGEX = Regex("""\b([A-Za-z]{2,12}_[a-zA-Z]\d{3,5}(?:_[A-Za-z0-9]+)?)\b""")
        private val OBD2_CODE_REGEX = Regex("""\b([PBCUpbcu][0-3][0-9A-Fa-f]{3})\b""")
        private val SHORT_CODE_PREFIX_REGEX = Regex("""^([A-Za-z]{2,12}_[a-zA-Z]\d{3,5})""")

        val QUICK_TESLA_CODES = listOf(
            "BMS_a079",
            "BMS_a066",
            "VCFRONT_a192",
            "GTW_w072",
            "THC_a001",
            "CP_a051",
            "PCS_a016",
            "DI_a138",
            "UI_a081"
        )

        val LOCAL_VISUAL_GUIDE_ASSETS: Map<String, String> = mapOf(
            "service_alerts_panel" to "visual_guides/01_Service_Alerts_Panel.png",
            "software_reinstall" to "visual_guides/02_Software_Reinstall_GTW_Fix.png",
            "infotainment_modem" to "visual_guides/03_Infotainment_Modem_UI_a081_Fix.png",
            "driver_assist_cameras" to "visual_guides/04_Driver_Assist_Cameras_APP_DAS_Fix.png",
            "charging_pcs_cp" to "visual_guides/06_Charging_PCS_CP_Panel.png",
            "thermal_heatpump" to "visual_guides/07_Thermal_HeatPump_Panel.png",
            "ecu_update_status" to "visual_guides/08_ECU_Update_Status_GTW_w072_Fix.png",
            "hv_battery_bms" to "visual_guides/09_HV_Battery_BMS_Panel.png",
            "low_voltage_vcfront" to "visual_guides/10_Low_Voltage_VCFRONT_Panel.png",
            "safety_restraints_rcm" to "visual_guides/11_Safety_Restraints_RCM_Fix.png"
        )

        fun resolveLocalAssetPath(guideId: String): String? =
            LOCAL_VISUAL_GUIDE_ASSETS[guideId.trim()]

        fun hasLocalAsset(context: Context, assetPath: String?): Boolean {
            val clean = assetPath?.trim().orEmpty()
            if (clean.isBlank()) return false
            return runCatching {
                context.assets.open(clean).use { true }
            }.getOrDefault(false)
        }

        fun extractDiagnosticCodes(rawText: String): List<String> {
            if (rawText.isBlank()) return emptyList()
            val seen = LinkedHashSet<String>()
            val result = mutableListOf<String>()
            TESLA_CODE_REGEX.findAll(rawText).forEach { match ->
                val value = match.groupValues[1].trim()
                if (seen.add(value.uppercase())) result.add(value)
            }
            OBD2_CODE_REGEX.findAll(rawText).forEach { match ->
                val value = match.groupValues[1].trim().uppercase()
                if (seen.add(value)) result.add(value)
            }
            return result
        }

        fun normalizeShortCode(code: String): String {
            val clean = code.trim()
            val match = SHORT_CODE_PREFIX_REGEX.find(clean)
            return (match?.groupValues?.get(1) ?: clean).uppercase()
        }

        fun resolveVehiclePlatformKey(model: String, year: Int?, factory: String): String? {
            val modelLower = model.lowercase()
            val factoryLower = factory.lowercase()
            return when {
                modelLower.contains("cybertruck") -> "cybertruck_2024_plus"
                modelLower.contains("model 3") || modelLower.contains("model3") -> {
                    if (year != null && year >= 2024) "model_3_2024_plus" else "model_3_2017_2023"
                }
                modelLower.contains("model y") || modelLower.contains("modely") -> {
                    when {
                        year != null && year >= 2025 -> "model_y_2025_plus"
                        factoryLower.contains("berlin") || factoryLower.contains("shanghai") || factoryLower.contains("eu") -> {
                            "model_y_2020_2024_eu"
                        }
                        else -> "model_y_2020_2024_na"
                    }
                }
                modelLower.contains("model s") || modelLower.contains("models") -> {
                    if (year != null && year >= 2021) "model_s_2021_plus" else "model_s_2012_2020"
                }
                modelLower.contains("model x") || modelLower.contains("modelx") -> {
                    if (year != null && year >= 2021) "model_x_2021_plus" else "model_x_2015_2020"
                }
                else -> null
            }
        }

        fun resolvePlatformLabelKa(platformKey: String?): String? = when (platformKey) {
            "model_s_2012_2020" -> "Model S (2012–2020 Legacy)"
            "model_s_2021_plus" -> "Model S (2021+ Refresh)"
            "model_3_2017_2023" -> "Model 3 (2017–2023)"
            "model_3_2024_plus" -> "Model 3 (2024+ Highland)"
            "model_x_2015_2020" -> "Model X (2015–2020 Legacy)"
            "model_x_2021_plus" -> "Model X (2021+ Refresh)"
            "model_y_2020_2024_na" -> "Model Y (2020–2024 NA)"
            "model_y_2020_2024_eu" -> "Model Y (2020–2024 EU)"
            "model_y_2025_plus" -> "Model Y (2025+ Juniper)"
            "cybertruck_2024_plus" -> "Cybertruck (2024+)"
            else -> null
        }

        fun resolveVoltageArchitecture(model: String, year: Int?): String {
            val lower = model.lowercase()
            return when {
                lower.contains("cybertruck") -> "48V Cybertruck"
                year != null && year >= 2022 -> "16V Li-Ion"
                else -> "12V Lead-Acid"
            }
        }

        fun buildCompactGeminiContext(
            bundle: OfflineLookupBundle,
            vehicle: DiagnosticVehicleContext
        ): String = buildString {
            appendLine("პლატფორმა: ${bundle.platformKey ?: "tesla"} (${bundle.platformLabelKa ?: vehicle.platformLabelKa})")
            appendLine("დაბალი ძაბვის არქიტექტურა: ${bundle.voltageArchitecture}")
            if (bundle.matches.isEmpty() && bundle.matchedPatterns.isEmpty()) return@buildString

            if (bundle.matches.isNotEmpty()) {
                appendLine()
                appendLine("ოფლაინ კოდების ბაზის დამთხვევები (${bundle.matches.size} კოდი):")
                bundle.matches.take(15).forEach { match ->
                    val e = match.entry
                    val ecuLabel = match.ecuInfo?.nameKa?.takeIf { it.isNotBlank() } ?: e.ecu
                    val codeLabel = if (!e.fullId.isNullOrBlank() && !e.fullId.equals(e.code, ignoreCase = true)) {
                        "${e.code} (${e.fullId})"
                    } else {
                        e.code
                    }
                    appendLine("- $codeLabel | ECU: ${e.ecu} ($ecuLabel) | სიმძიმე: ${match.effectiveSeverity.georgianLabel}")
                    appendLine("  შეტყობინება: ${match.effectiveTitleKa}")
                    if (e.descriptionKa.isNotBlank()) {
                        appendLine("  აღწერა: ${e.descriptionKa.take(400)}")
                    }
                    if (e.fixStepsKa.isNotBlank()) {
                        appendLine("  გამოსწორება: ${e.fixStepsKa.take(400)}")
                    }
                    if (!e.potentialImpactKa.isNullOrBlank()) {
                        appendLine("  გავლენა: ${e.potentialImpactKa.take(200)}")
                    }
                    if (e.signalsToCheck.isNotEmpty()) {
                        appendLine("  შესამოწმებელი სიგნალები: ${e.signalsToCheck.joinToString(", ")}")
                    }
                    match.matchedVariant?.let { variant ->
                        val note = buildString {
                            variant.touchscreenMessage?.takeIf { it.isNotBlank() }?.let { append("[$it] ") }
                            variant.whatItMeansEn?.takeIf { it.isNotBlank() }?.let { append(it.take(220)) }
                        }.trim()
                        if (note.isNotBlank()) {
                            appendLine("  მოდელის სპეციფიკა (${bundle.platformKey}): $note")
                        }
                    }
                }
            }

            if (bundle.matchedPatterns.isNotEmpty()) {
                appendLine()
                appendLine("დადასტურებული ჯვარედინი დიაგნოსტიკური პატერნები:")
                bundle.matchedPatterns.forEach { pattern ->
                    appendLine("* [${pattern.patternId}] ${pattern.titleKa}")
                    appendLine("  დაკავშირებული კოდები: ${pattern.relatedCodes.joinToString(", ")}")
                    appendLine("  ანალიზი: ${pattern.analysisKa}")
                    if (pattern.recommendedStepsKa.isNotEmpty()) {
                        appendLine("  ნაბიჯები: ${pattern.recommendedStepsKa.joinToString(" | ")}")
                    }
                }
            }
        }.trim()
    }
}

private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    val list = ArrayList<String>(length())
    for (i in 0 until length()) {
        val value = optString(i).trim()
        if (value.isNotEmpty()) list.add(value)
    }
    return list
}

private fun JSONObject.optNullableString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return optString(key).trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
}
