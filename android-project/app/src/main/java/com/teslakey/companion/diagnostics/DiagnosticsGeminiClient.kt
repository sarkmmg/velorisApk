package com.teslakey.companion.diagnostics

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val GEMINI_TAG = "DiagnosticsGemini"
private const val GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models/"
private val JSON_MT = "application/json; charset=utf-8".toMediaType()

private const val STRICT_GEORGIAN_NO_MD_RULE =
    "მკაცრი წესი: წერე მხოლოდ გამართული, სუფთა ქართული ასოებით და არ გამოიყენო Markdown სიმბოლოები (არასდროს ჩაწერო **, *, `, #). ლათინური სიმბოლოები გამოიყენე მხოლოდ შეცდომის ორიგინალი კოდებისთვის (მაგ. BMS_a079, VCFRONT_a192, GTW_w072, P0300, U0100) და სტანდარტული ტექნიკური ტერმინებისთვის (VIN, OBD2, ECU, CAN, HV, 12V, 16V, 48V)."

/**
 * Gemini Multimodal Diagnostics client for Tesla AI Vision + Code + History correlation.
 * Sends only matched offline KB records, diagnostic patterns, and compact per-VIN diagnostic history
 * to save quota and prevent hallucinations.
 */
class DiagnosticsGeminiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(50, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
) {

    suspend fun analyzeDiagnostics(
        apiKey: String,
        vehicle: DiagnosticVehicleContext,
        imageJpegs: List<ByteArray>,
        codesAndNotes: String,
        offlineContext: String,
        compactHistorySummary: String,
        ignoredCodes: Set<String>
    ): DiagnosticAnalysisResult = withContext(Dispatchers.IO) {
        val parts = JSONArray()

        val prompt = buildString {
            appendLine("შენ ხარ Tesla-ს უმაღლესი კატეგორიის დიაგნოსტიკოსი და ავტო-ინჟინერი (TScanner AI).")
            appendLine("გააანალიზე მოწოდებული Tesla-ს შეცდომები, ფოტოები (Service Mode / ეკრანი / OBD2), ოფლაინ ცოდნის ბაზა და ამ მანქანის წინა დიაგნოსტიკური ისტორია.")
            appendLine(STRICT_GEORGIAN_NO_MD_RULE)
            appendLine()
            appendLine("=== ავტომობილის პროფილი ===")
            appendLine("მანქანა: ${vehicle.displayName}")
            appendLine("მოდელი: ${vehicle.model} ${vehicle.year ?: ""}".trim())
            appendLine("VIN: ${vehicle.vin.ifBlank { "არ არის მითითებული" }}")
            appendLine("პლატფორმა: ${vehicle.platformLabelKa}")
            appendLine("დაბალი ძაბვის არქიტექტურა: ${vehicle.voltageArchitecture}")
            if (vehicle.driveUnit.isNotBlank()) appendLine("ამძრავი: ${vehicle.driveUnit}")
            if (vehicle.batteryType.isNotBlank()) appendLine("HV ბატარეა: ${vehicle.batteryType}")
            if (vehicle.plantLocation.isNotBlank()) appendLine("ქარხანა: ${vehicle.plantLocation}")
            appendLine()
            appendLine("=== იგნორირებული უვნებელი კოდები ===")
            appendLine(if (ignoredCodes.isEmpty()) "არცერთი" else ignoredCodes.joinToString(", "))
            appendLine("იგნორირებული კოდები არ შეიტანო benignInfo სიაში.")
            appendLine()
            appendLine("=== მიმდინარე შეყვანილი კოდები, ტელემეტრია და შენიშვნა ===")
            appendLine(codesAndNotes.ifBlank { "კოდები ტექსტში არ არის — წაიკითხე ატვირთული ფოტოებიდან." })

            if (offlineContext.isNotBlank()) {
                appendLine()
                appendLine("=== ოფლაინ ცოდნის ბაზა (მხოლოდ დამთხვეული კოდები და პატერნები) ===")
                appendLine(offlineContext)
                appendLine("დაეყრდენი ამ ოფლაინ ჩანაწერებს, არქიტექტურას (${vehicle.voltageArchitecture}) და ჯვარედინ პატერნებს მაქსიმალური სიზუსტისთვის.")
            }

            appendLine()
            if (compactHistorySummary.isNotBlank()) {
                appendLine("=== ამ ავტომობილის წინა დიაგნოსტიკური ისტორია (კორელაციისთვის) ===")
                appendLine(compactHistorySummary)
                appendLine("მნიშვნელოვანია: შეამოწმე არის თუ არა მიმდინარე შეცდომა წინა ჩაწერილი ან მოუგვარებელი პრობლემის გამეორება ან დომინოს ეფექტი, და ეს აუცილებლად მიუთითე ქართულად previousComparison.summary-სა და rootCause.crossCorrelationReason-ში.")
            } else {
                appendLine("=== წინა დიაგნოსტიკური ისტორია ===")
                appendLine("ამ VIN-ზე წინა სკანირება არ არსებობს. previousComparison.hasPreviousScan = false.")
            }

            appendLine()
            appendLine("=== ანალიზის ინსტრუქცია ===")
            appendLine("1. წაიკითხე ყველა Tesla Service Mode ალერტი და OBD2 DTC კოდი ატვირთული ფოტოებიდან და ტექსტიდან.")
            appendLine("2. იპოვე ერთი მთავარი პირველადი მიზეზი (rootCause) და ახსენი რატომ გამოიწვია მან სხვა თანმდევი კოდები (dominoEffects).")
            appendLine("3. გამოაცალკევე უვნებელი / საინფორმაციო შეტყობინებები (benignInfo).")
            appendLine("4. შეადგინე პრაქტიკული, ნაბიჯ-ნაბიჯ მოქმედების გეგმა (actionPlan) ზუსტად ${vehicle.platformLabelKa} (${vehicle.voltageArchitecture}) არქიტექტურისთვის.")
            appendLine("5. დააბრუნე პასუხი მკაცრად JSON სქემით, ყოველგვარი Markdown-ის გარეშე.")
        }

        parts.put(JSONObject().put("text", prompt))

        imageJpegs.take(6).forEach { jpegBytes ->
            if (jpegBytes.isNotEmpty()) {
                val base64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
                parts.put(
                    JSONObject().put(
                        "inlineData",
                        JSONObject().apply {
                            put("mimeType", "image/jpeg")
                            put("data", base64)
                        }
                    )
                )
            }
        }

        val responseJson = executeWithFallback(
            apiKey = apiKey,
            parts = parts,
            responseSchema = buildDiagnosticSchema(),
            maxOutputTokens = 6144
        )
        val parsed = DiagnosticJsonCodec.decodeAnalysis(responseJson)
        val ignoredUpper = ignoredCodes.map { it.uppercase() }.toSet()
        parsed.copy(
            benignInfo = parsed.benignInfo.filterNot { it.code.uppercase() in ignoredUpper }
        )
    }

    suspend fun askSecondOpinion(
        apiKey: String,
        vehicle: DiagnosticVehicleContext,
        record: DiagnosticHistoryRecord,
        compactHistorySummary: String,
        userQuestion: String
    ): String = withContext(Dispatchers.IO) {
        val prompt = buildString {
            appendLine("შენ ხარ Tesla-ს დიაგნოსტიკის AI კონსულტანტი (მეორე აზრი).")
            appendLine("უპასუხე მოკლედ, ზუსტად და პრაქტიკულად ქართულად.")
            appendLine(STRICT_GEORGIAN_NO_MD_RULE)
            appendLine()
            appendLine("მანქანა: ${vehicle.displayName} | VIN: ${vehicle.vin} | ${vehicle.platformLabelKa} | ${vehicle.voltageArchitecture}")
            appendLine("მიმდინარე დიაგნოზი: ${record.summaryKa}")
            appendLine("პირველადი მიზეზი: ${record.rootCause}")
            appendLine("კოდები: ${record.codes.joinToString(", ")}")
            if (record.actionTaken.isNotBlank()) {
                appendLine("მომხმარებლის ქმედება: ${record.actionTaken}")
            }
            if (compactHistorySummary.isNotBlank()) {
                appendLine()
                appendLine("ავტომობილის ისტორია:")
                appendLine(compactHistorySummary)
            }
            if (record.followUps.isNotEmpty()) {
                appendLine()
                appendLine("წინა კითხვა-პასუხები:")
                record.followUps.takeLast(5).forEach { f ->
                    appendLine("მომხმარებელი: ${f.question}")
                    appendLine("ექსპერტი: ${f.answer}")
                }
            }
            appendLine()
            appendLine("ახალი კითხვა: $userQuestion")
        }

        val raw = executeWithFallback(
            apiKey = apiKey,
            parts = JSONArray().put(JSONObject().put("text", prompt)),
            responseSchema = null,
            maxOutputTokens = 2048
        )
        DiagnosticTextCleaner.cleanForDisplay(raw)
    }

    private fun executeWithFallback(
        apiKey: String,
        parts: JSONArray,
        responseSchema: JSONObject?,
        maxOutputTokens: Int
    ): String {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) { "Gemini API გასაღები არ არის შეყვანილი (შეიყვანეთ დიაგნოსტიკის პარამეტრებში)." }

        var lastError: Exception? = null
        for (modelName in MODEL_FALLBACK_ORDER) {
            try {
                return callGenerateContent(cleanKey, modelName, parts, responseSchema, maxOutputTokens)
            } catch (e: GeminiHttpException) {
                lastError = e
                Log.w(GEMINI_TAG, "Model $modelName failed HTTP ${e.statusCode}: ${e.message}")
                if (e.statusCode == 401 || e.statusCode == 403) throw e
            } catch (e: Exception) {
                lastError = e
                Log.w(GEMINI_TAG, "Model $modelName failed: ${e.message}")
            }
        }
        throw lastError ?: IllegalStateException("Gemini API-სთან დაკავშირება ვერ მოხერხდა.")
    }

    private fun callGenerateContent(
        apiKey: String,
        modelName: String,
        parts: JSONArray,
        responseSchema: JSONObject?,
        maxOutputTokens: Int
    ): String {
        val url = "$GEMINI_BASE_URL$modelName:generateContent"
        val generationConfig = JSONObject().apply {
            put("temperature", 0.2)
            put("maxOutputTokens", maxOutputTokens)
            if (responseSchema != null) {
                put("responseMimeType", "application/json")
                put("responseSchema", responseSchema)
            }
        }

        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put("parts", parts)
                    }
                )
            )
            put("generationConfig", generationConfig)
        }

        val request = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MT))
            .build()

        client.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val errMsg = runCatching {
                    JSONObject(bodyStr).optJSONObject("error")?.optString("message").orEmpty()
                }.getOrDefault("").ifBlank { "HTTP ${response.code}" }
                throw GeminiHttpException(response.code, mapFriendlyError(response.code, errMsg))
            }

            val root = JSONObject(bodyStr)
            val first = root.optJSONArray("candidates")?.optJSONObject(0)
                ?: throw IllegalStateException("Gemini-მ ცარიელი პასუხი დააბრუნა.")
            val contentParts = first.optJSONObject("content")?.optJSONArray("parts")
            val textBuilder = StringBuilder()
            if (contentParts != null) {
                for (i in 0 until contentParts.length()) {
                    val partText = contentParts.optJSONObject(i)?.optString("text").orEmpty()
                    if (partText.isNotEmpty()) textBuilder.append(partText)
                }
            }
            val result = textBuilder.toString().trim()
            if (result.isBlank()) throw IllegalStateException("Gemini-ს პასუხი ცარიელია.")
            return result
        }
    }

    private fun mapFriendlyError(code: Int, raw: String): String = when (code) {
        400 -> "მოთხოვნის ფორმატის შეცდომა (400): $raw"
        401, 403 -> "Gemini API გასაღები არასწორია ან შეზღუდულია ($code)."
        429 -> "Gemini API ლიმიტი ამოიწურა (429). სცადეთ რამდენიმე წამში."
        503, 504 -> "Gemini სერვერი დროებით გადატვირთულია ($code)."
        else -> "Gemini API შეცდომა ($code): $raw"
    }

    private fun stringSchema(description: String): JSONObject = JSONObject().apply {
        put("type", "STRING")
        put("description", description)
    }

    private fun stringArraySchema(description: String): JSONObject = JSONObject().apply {
        put("type", "ARRAY")
        put("description", description)
        put("items", JSONObject().put("type", "STRING"))
    }

    private fun buildDiagnosticSchema(): JSONObject = JSONObject().apply {
        put("type", "OBJECT")
        put(
            "properties",
            JSONObject().apply {
                put("summary", stringSchema("მოკლე ტექნიკური შეჯამება ქართულად (Markdown-ის გარეშე)"))
                put(
                    "driveability",
                    JSONObject().apply {
                        put("type", "STRING")
                        put("enum", JSONArray(listOf("SAFE", "CAUTION", "DO_NOT_DRIVE")))
                    }
                )
                put("detectedCodes", stringArraySchema("ყველა ამოცნობილი დიაგნოსტიკური კოდი"))
                put(
                    "rootCause",
                    JSONObject().apply {
                        put("type", "OBJECT")
                        put(
                            "properties",
                            JSONObject().apply {
                                put("primaryCodes", stringArraySchema("პირველადი მიზეზის კოდები"))
                                put("title", stringSchema("პირველადი პრობლემის სათაური ქართულად"))
                                put("affectedSystem", stringSchema("დაზიანებული სისტემა ქართულად"))
                                put("explanation", stringSchema("დეტალური ახსნა ქართულად"))
                                put("crossCorrelationReason", stringSchema("ჯვარედინი კავშირის და წინა ისტორიასთან კორელაციის ახსნა"))
                                put("confidence", stringSchema("სანდოობის დონე (მაღალი / საშუალო / დაბალი)"))
                            }
                        )
                        put("required", JSONArray(listOf("primaryCodes", "title", "affectedSystem", "explanation", "crossCorrelationReason", "confidence")))
                    }
                )
                put(
                    "dominoEffects",
                    JSONObject().apply {
                        put("type", "ARRAY")
                        put(
                            "items",
                            JSONObject().apply {
                                put("type", "OBJECT")
                                put(
                                    "properties",
                                    JSONObject().apply {
                                        put("code", stringSchema("თანმდევი კოდი"))
                                        put("title", stringSchema("კოდის მოკლე დასახელება ქართულად"))
                                        put("linkedExplanation", stringSchema("როგორ გამოიწვია პირველადმა მიზეზმა ეს შეცდომა"))
                                    }
                                )
                                put("required", JSONArray(listOf("code", "title", "linkedExplanation")))
                            }
                        )
                    }
                )
                put(
                    "benignInfo",
                    JSONObject().apply {
                        put("type", "ARRAY")
                        put(
                            "items",
                            JSONObject().apply {
                                put("type", "OBJECT")
                                put(
                                    "properties",
                                    JSONObject().apply {
                                        put("code", stringSchema("უვნებელი / საინფორმაციო კოდი"))
                                        put("title", stringSchema("მოკლე აღწერა ქართულად"))
                                        put("explanation", stringSchema("რატომ არ არის საშიში"))
                                    }
                                )
                                put("required", JSONArray(listOf("code", "title", "explanation")))
                            }
                        )
                    }
                )
                put(
                    "actionPlan",
                    JSONObject().apply {
                        put("type", "ARRAY")
                        put(
                            "items",
                            JSONObject().apply {
                                put("type", "OBJECT")
                                put(
                                    "properties",
                                    JSONObject().apply {
                                        put("stepNumber", JSONObject().put("type", "INTEGER"))
                                        put("title", stringSchema("ნაბიჯის სათაური ქართულად"))
                                        put("detail", stringSchema("კონკრეტული ინსტრუქცია"))
                                        put("priority", stringSchema("სასწრაფო / მაღალი / საშუალო / დაბალი"))
                                    }
                                )
                                put("required", JSONArray(listOf("stepNumber", "title", "detail", "priority")))
                            }
                        )
                    }
                )
                put(
                    "previousComparison",
                    JSONObject().apply {
                        put("type", "OBJECT")
                        put(
                            "properties",
                            JSONObject().apply {
                                put("hasPreviousScan", JSONObject().put("type", "BOOLEAN"))
                                put("resolvedCodes", stringArraySchema("კოდები რომლებიც გაქრა"))
                                put("persistingCodes", stringArraySchema("კოდები რომლებიც ისევ აქტიურია"))
                                put("newCodes", stringArraySchema("ახალი კოდები"))
                                put("summary", stringSchema("წინა დიაგნოსტიკურ ისტორიასთან კორელაციის შეჯამება ქართულად"))
                            }
                        )
                        put("required", JSONArray(listOf("hasPreviousScan", "resolvedCodes", "persistingCodes", "newCodes", "summary")))
                    }
                )
            }
        )
        put(
            "required",
            JSONArray(
                listOf(
                    "summary",
                    "driveability",
                    "detectedCodes",
                    "rootCause",
                    "dominoEffects",
                    "benignInfo",
                    "actionPlan",
                    "previousComparison"
                )
            )
        )
    }

    private class GeminiHttpException(val statusCode: Int, message: String) : Exception(message)

    companion object {
        private val MODEL_FALLBACK_ORDER = listOf(
            "gemini-4-neon",
            "gemini-4-helium",
            "gemini-3.8-flash",
            "gemini-3.5-flash-lite",
            "gemini-3-flash-preview",
            "gemini-2.5-flash"
        )
    }
}
