package com.teslakey.companion.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

enum class VehiclePaintViewProfile {
    HERO_34,
    CHARGING_REAR34,
    OVERHEAD_TOPDOWN
}

private data class EllipseMask(
    val cx: Float,
    val cy: Float,
    val rx: Float,
    val ry: Float,
    val strength: Float = 1f
)

private data class ModelExclusionGeometry(
    val floorY: Float,
    val exclusions: List<EllipseMask>
)

private data class PaintCurve(
    val shadow: IntArray,
    val mid: IntArray,
    val high: IntArray,
    val clearcoat: Float,
    val specStart: Float,
    val specColor: IntArray,
    val mix: Float
)

/**
 * Per-pixel 2-layer metallic automotive clearcoat shader for Android studio vehicle renders.
 * Repaints ONLY metallic body panels while keeping black tires, alloy wheels, smoked glass,
 * pure white LED headlights/lightbars, red taillights, green charge cables, and obsidian
 * backgrounds untouched.
 */
object VehiclePaintProcessor {
    private val cache = LruCache<String, ImageBitmap>(24)
    private val widgetCache = LruCache<String, Bitmap>(8)

    private val curvesByHex = mapOf(
        "#B91C1C" to PaintCurve(
            shadow = intArrayOf(78, 7, 16),
            mid = intArrayOf(188, 18, 38),
            high = intArrayOf(232, 46, 62),
            clearcoat = 0.82f,
            specStart = 0.72f,
            specColor = intArrayOf(255, 244, 245),
            mix = 0.96f
        ),
        "#1D4ED8" to PaintCurve(
            shadow = intArrayOf(8, 22, 54),
            mid = intArrayOf(24, 68, 152),
            high = intArrayOf(66, 124, 214),
            clearcoat = 0.82f,
            specStart = 0.72f,
            specColor = intArrayOf(240, 247, 255),
            mix = 0.96f
        ),
        "#E4E4E7" to PaintCurve(
            shadow = intArrayOf(186, 194, 206),
            mid = intArrayOf(238, 242, 248),
            high = intArrayOf(252, 253, 255),
            clearcoat = 0.65f,
            specStart = 0.78f,
            specColor = intArrayOf(255, 255, 255),
            mix = 0.92f
        ),
        "#1E2028" to PaintCurve(
            shadow = intArrayOf(7, 8, 11),
            mid = intArrayOf(22, 25, 31),
            high = intArrayOf(72, 78, 88),
            clearcoat = 0.90f,
            specStart = 0.68f,
            specColor = intArrayOf(236, 242, 250),
            mix = 0.96f
        ),
        "#525866" to PaintCurve(
            shadow = intArrayOf(26, 30, 38),
            mid = intArrayOf(68, 75, 88),
            high = intArrayOf(132, 142, 158),
            clearcoat = 0.72f,
            specStart = 0.74f,
            specColor = intArrayOf(238, 242, 248),
            mix = 0.94f
        )
    )

    private fun geometryFor(
        modelPreset: VehicleModelPreset,
        profile: VehiclePaintViewProfile
    ): ModelExclusionGeometry = when (profile) {
        VehiclePaintViewProfile.CHARGING_REAR34 -> ModelExclusionGeometry(
            floorY = 0.80f,
            exclusions = listOf(
                EllipseMask(0.55f, 0.70f, 0.11f, 0.16f, 0.92f),
                EllipseMask(0.82f, 0.64f, 0.08f, 0.13f, 0.92f),
                EllipseMask(0.59f, 0.35f, 0.18f, 0.10f, 0.82f)
            )
        )
        VehiclePaintViewProfile.OVERHEAD_TOPDOWN -> ModelExclusionGeometry(
            floorY = 0.98f,
            exclusions = listOf(
                EllipseMask(0.50f, 0.52f, 0.175f, 0.245f, 0.92f)
            )
        )
        VehiclePaintViewProfile.HERO_34 -> when (modelPreset) {
            VehicleModelPreset.MODEL_3 -> ModelExclusionGeometry(
                floorY = 0.78f,
                exclusions = listOf(
                    EllipseMask(0.398f, 0.675f, 0.082f, 0.155f, 1f),
                    EllipseMask(0.852f, 0.642f, 0.068f, 0.132f, 1f),
                    EllipseMask(0.270f, 0.530f, 0.078f, 0.040f, 0.95f),
                    EllipseMask(0.440f, 0.340f, 0.145f, 0.085f, 0.85f),
                    EllipseMask(0.665f, 0.345f, 0.145f, 0.082f, 0.85f)
                )
            )
            VehicleModelPreset.MODEL_S -> ModelExclusionGeometry(
                floorY = 0.79f,
                exclusions = listOf(
                    EllipseMask(0.428f, 0.678f, 0.080f, 0.155f, 1f),
                    EllipseMask(0.852f, 0.640f, 0.068f, 0.135f, 1f),
                    EllipseMask(0.285f, 0.542f, 0.080f, 0.045f, 0.95f),
                    EllipseMask(0.448f, 0.342f, 0.145f, 0.082f, 0.85f),
                    EllipseMask(0.675f, 0.342f, 0.140f, 0.078f, 0.85f)
                )
            )
            VehicleModelPreset.MODEL_X -> ModelExclusionGeometry(
                floorY = 0.79f,
                exclusions = listOf(
                    EllipseMask(0.435f, 0.678f, 0.084f, 0.158f, 1f),
                    EllipseMask(0.842f, 0.640f, 0.070f, 0.135f, 1f),
                    EllipseMask(0.308f, 0.518f, 0.076f, 0.042f, 0.95f),
                    EllipseMask(0.440f, 0.320f, 0.145f, 0.090f, 0.85f),
                    EllipseMask(0.670f, 0.322f, 0.145f, 0.084f, 0.85f)
                )
            )
            VehicleModelPreset.CYBERTRUCK -> ModelExclusionGeometry(
                floorY = 0.80f,
                exclusions = listOf(
                    EllipseMask(0.438f, 0.675f, 0.088f, 0.165f, 1f),
                    EllipseMask(0.815f, 0.625f, 0.072f, 0.138f, 1f),
                    EllipseMask(0.205f, 0.720f, 0.070f, 0.072f, 1f),
                    EllipseMask(0.248f, 0.475f, 0.135f, 0.036f, 1f),
                    EllipseMask(0.380f, 0.312f, 0.165f, 0.085f, 0.90f),
                    EllipseMask(0.610f, 0.322f, 0.125f, 0.075f, 0.90f)
                )
            )
            VehicleModelPreset.ROADSTER -> ModelExclusionGeometry(
                floorY = 0.76f,
                exclusions = listOf(
                    EllipseMask(0.492f, 0.612f, 0.082f, 0.158f, 1f),
                    EllipseMask(0.892f, 0.568f, 0.070f, 0.142f, 1f),
                    EllipseMask(0.320f, 0.542f, 0.085f, 0.036f, 0.95f),
                    EllipseMask(0.100f, 0.535f, 0.035f, 0.040f, 0.95f),
                    EllipseMask(0.440f, 0.352f, 0.145f, 0.080f, 0.88f),
                    EllipseMask(0.622f, 0.355f, 0.095f, 0.068f, 0.88f)
                )
            )
            VehicleModelPreset.MODEL_Y,
            VehicleModelPreset.MODEL_Y_JUNIPER -> ModelExclusionGeometry(
                floorY = 0.78f,
                exclusions = listOf(
                    EllipseMask(0.422f, 0.672f, 0.088f, 0.165f, 1f),
                    EllipseMask(0.838f, 0.630f, 0.072f, 0.140f, 1f),
                    EllipseMask(0.295f, 0.502f, 0.072f, 0.052f, 0.95f),
                    EllipseMask(0.125f, 0.485f, 0.036f, 0.048f, 0.95f),
                    EllipseMask(0.435f, 0.312f, 0.145f, 0.092f, 0.85f),
                    EllipseMask(0.655f, 0.320f, 0.145f, 0.085f, 0.85f)
                )
            )
        }
    }

    fun getOrRender(
        context: Context,
        @DrawableRes drawableRes: Int,
        paintHex: String,
        modelPreset: VehicleModelPreset,
        profile: VehiclePaintViewProfile
    ): ImageBitmap? {
        val normHex = paintHex.uppercase()
        val curve = curvesByHex[normHex] ?: return null // Quicksilver (#B8C0CA) renders untouched
        val cacheKey = "${drawableRes}_${normHex}_${modelPreset.id}_${profile.name}"
        cache.get(cacheKey)?.let { return it }

        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = true
        }
        val decoded = BitmapFactory.decodeResource(context.resources, drawableRes, options) ?: return null
        val bitmap = if (decoded.isMutable && decoded.config == Bitmap.Config.ARGB_8888) {
            decoded
        } else {
            decoded.copy(Bitmap.Config.ARGB_8888, true).also { decoded.recycle() }
        }

        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val geom = geometryFor(modelPreset, profile)
        val invW = if (w > 1) 1f / (w - 1) else 0f
        val invH = if (h > 1) 1f / (h - 1) else 0f
        val isCybertruck = modelPreset == VehicleModelPreset.CYBERTRUCK
        val modelWeight = if (isCybertruck && normHex != "#1E2028") 0.92f else 1.0f

        var idx = 0
        for (y in 0 until h) {
            val ny = y * invH
            val floorGate = if (ny > geom.floorY) {
                lerp(1.0f, 0.22f, smoothstep(geom.floorY, geom.floorY + 0.07f, ny))
            } else {
                1.0f
            }
            for (x in 0 until w) {
                val argb = pixels[idx]
                val a = argb ushr 24
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF

                val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                if (lum > 0.11f) {
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    val sat = (maxC - minC) / 255f
                    val satGate = 1f - smoothstep(0.14f, 0.28f, sat)
                    if (satGate > 0.01f) {
                        val shadowGate = smoothstep(0.11f, 0.25f, lum)
                        val emissiveGate = 1f - smoothstep(0.91f, 0.985f, lum)
                        val nx = x * invW
                        val excl = evalExclusionWeight(nx, ny, geom.exclusions)
                        val paintMask = shadowGate * emissiveGate * satGate * (1f - excl) * floorGate * curve.mix * modelWeight
                        if (paintMask > 0.005f) {
                            val tNorm = ((lum - 0.12f) / 0.78f).coerceIn(0f, 1f)
                            val baseR: Float
                            val baseG: Float
                            val baseB: Float
                            if (tNorm < 0.5f) {
                                val k = tNorm * 2f
                                baseR = lerp(curve.shadow[0].toFloat(), curve.mid[0].toFloat(), k)
                                baseG = lerp(curve.shadow[1].toFloat(), curve.mid[1].toFloat(), k)
                                baseB = lerp(curve.shadow[2].toFloat(), curve.mid[2].toFloat(), k)
                            } else {
                                val k = (tNorm - 0.5f) * 2f
                                baseR = lerp(curve.mid[0].toFloat(), curve.high[0].toFloat(), k)
                                baseG = lerp(curve.mid[1].toFloat(), curve.high[1].toFloat(), k)
                                baseB = lerp(curve.mid[2].toFloat(), curve.high[2].toFloat(), k)
                            }
                            val specRaw = smoothstep(curve.specStart, 0.97f, lum)
                            val spec = specRaw.toDouble().pow(1.6).toFloat() * curve.clearcoat
                            val finalR = lerp(baseR, curve.specColor[0].toFloat(), spec)
                            val finalG = lerp(baseG, curve.specColor[1].toFloat(), spec)
                            val finalB = lerp(baseB, curve.specColor[2].toFloat(), spec)

                            val nr = lerp(r.toFloat(), finalR, paintMask).roundToInt().coerceIn(0, 255)
                            val ng = lerp(g.toFloat(), finalG, paintMask).roundToInt().coerceIn(0, 255)
                            val nb = lerp(b.toFloat(), finalB, paintMask).roundToInt().coerceIn(0, 255)
                            pixels[idx] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
                        }
                    }
                }
                idx++
            }
        }

        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        val imageBitmap = bitmap.asImageBitmap()
        cache.put(cacheKey, imageBitmap)
        return imageBitmap
    }

    /**
     * Renders a lightweight (~320px wide) painted vehicle bitmap with feathered dark-background
     * transparency so it floats cleanly on the Home Screen Widget without hitting RemoteViews
     * Binder size limits.
     */
    fun getOrRenderWidgetBitmap(
        context: Context,
        @DrawableRes drawableRes: Int,
        paintHex: String,
        modelPreset: VehicleModelPreset,
        maxWidthPx: Int = 320
    ): Bitmap? {
        val normHex = paintHex.uppercase()
        val cacheKey = "w_${drawableRes}_${normHex}_${modelPreset.id}_${maxWidthPx}"
        widgetCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, drawableRes, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= maxWidthPx) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeResource(context.resources, drawableRes, decodeOpts) ?: return null
        val targetW = min(maxWidthPx, decoded.width).coerceAtLeast(1)
        val targetH = ((decoded.height.toFloat() / decoded.width.toFloat()) * targetW).roundToInt().coerceAtLeast(1)
        val scaled = if (decoded.width != targetW || decoded.height != targetH) {
            Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }
        val bitmap = if (scaled.isMutable && scaled.config == Bitmap.Config.ARGB_8888) {
            scaled
        } else {
            scaled.copy(Bitmap.Config.ARGB_8888, true).also { scaled.recycle() }
        }

        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val curve = curvesByHex[normHex]
        val geom = geometryFor(modelPreset, VehiclePaintViewProfile.HERO_34)
        val invW = if (w > 1) 1f / (w - 1) else 0f
        val invH = if (h > 1) 1f / (h - 1) else 0f
        val isCybertruck = modelPreset == VehicleModelPreset.CYBERTRUCK
        val modelWeight = if (isCybertruck && normHex != "#1E2028") 0.92f else 1.0f

        var idx = 0
        for (y in 0 until h) {
            val ny = y * invH
            val edgeY = min(smoothstep(0.0f, 0.10f, ny), 1f - smoothstep(0.86f, 1.0f, ny))
            val floorGate = if (ny > geom.floorY) {
                lerp(1.0f, 0.22f, smoothstep(geom.floorY, geom.floorY + 0.07f, ny))
            } else {
                1.0f
            }
            for (x in 0 until w) {
                val nx = x * invW
                val argb = pixels[idx]
                val a = argb ushr 24
                var r = (argb ushr 16) and 0xFF
                var g = (argb ushr 8) and 0xFF
                var b = argb and 0xFF

                val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                if (curve != null && lum > 0.11f) {
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    val sat = (maxC - minC) / 255f
                    val satGate = 1f - smoothstep(0.14f, 0.28f, sat)
                    if (satGate > 0.01f) {
                        val shadowGate = smoothstep(0.11f, 0.25f, lum)
                        val emissiveGate = 1f - smoothstep(0.91f, 0.985f, lum)
                        val excl = evalExclusionWeight(nx, ny, geom.exclusions)
                        val paintMask = shadowGate * emissiveGate * satGate * (1f - excl) * floorGate * curve.mix * modelWeight
                        if (paintMask > 0.005f) {
                            val tNorm = ((lum - 0.12f) / 0.78f).coerceIn(0f, 1f)
                            val baseR: Float
                            val baseG: Float
                            val baseB: Float
                            if (tNorm < 0.5f) {
                                val k = tNorm * 2f
                                baseR = lerp(curve.shadow[0].toFloat(), curve.mid[0].toFloat(), k)
                                baseG = lerp(curve.shadow[1].toFloat(), curve.mid[1].toFloat(), k)
                                baseB = lerp(curve.shadow[2].toFloat(), curve.mid[2].toFloat(), k)
                            } else {
                                val k = (tNorm - 0.5f) * 2f
                                baseR = lerp(curve.mid[0].toFloat(), curve.high[0].toFloat(), k)
                                baseG = lerp(curve.mid[1].toFloat(), curve.high[1].toFloat(), k)
                                baseB = lerp(curve.mid[2].toFloat(), curve.high[2].toFloat(), k)
                            }
                            val specRaw = smoothstep(curve.specStart, 0.97f, lum)
                            val spec = specRaw.toDouble().pow(1.6).toFloat() * curve.clearcoat
                            val finalR = lerp(baseR, curve.specColor[0].toFloat(), spec)
                            val finalG = lerp(baseG, curve.specColor[1].toFloat(), spec)
                            val finalB = lerp(baseB, curve.specColor[2].toFloat(), spec)

                            r = lerp(r.toFloat(), finalR, paintMask).roundToInt().coerceIn(0, 255)
                            g = lerp(g.toFloat(), finalG, paintMask).roundToInt().coerceIn(0, 255)
                            b = lerp(b.toFloat(), finalB, paintMask).roundToInt().coerceIn(0, 255)
                        }
                    }
                }

                // Softly blend studio black background & outer margins into the dark widget card
                val edgeX = min(smoothstep(0.0f, 0.08f, nx), 1f - smoothstep(0.92f, 1.0f, nx))
                val bgAlpha = smoothstep(0.025f, 0.095f, lum)
                val finalA = (a * edgeX * edgeY * bgAlpha).roundToInt().coerceIn(0, 255)
                pixels[idx] = (finalA shl 24) or (r shl 16) or (g shl 8) or b
                idx++
            }
        }

        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        widgetCache.put(cacheKey, bitmap)
        return bitmap
    }

    private fun evalExclusionWeight(nx: Float, ny: Float, exclusions: List<EllipseMask>): Float {
        var keepOriginal = 0f
        for (e in exclusions) {
            val dx = (nx - e.cx) / e.rx
            val dy = (ny - e.cy) / e.ry
            val d2 = dx * dx + dy * dy
            if (d2 < 1.35f) {
                val w = (1f - smoothstep(0.62f, 1.32f, d2)) * e.strength
                if (w > keepOriginal) keepOriginal = w
            }
        }
        return keepOriginal
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 == edge0) return if (x < edge0) 0f else 1f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}

@Composable
fun rememberPaintedVehicleBitmap(
    @DrawableRes drawableRes: Int,
    paintHex: String,
    modelPreset: VehicleModelPreset,
    profile: VehiclePaintViewProfile
): ImageBitmap? {
    val context = LocalContext.current
    var bitmap by remember(drawableRes, paintHex, modelPreset, profile) {
        mutableStateOf<ImageBitmap?>(null)
    }

    LaunchedEffect(drawableRes, paintHex, modelPreset, profile) {
        bitmap = if (paintHex.equals("#B8C0CA", ignoreCase = true)) {
            null
        } else {
            withContext(Dispatchers.Default) {
                VehiclePaintProcessor.getOrRender(
                    context = context,
                    drawableRes = drawableRes,
                    paintHex = paintHex,
                    modelPreset = modelPreset,
                    profile = profile
                )
            }
        }
    }
    return bitmap
}
