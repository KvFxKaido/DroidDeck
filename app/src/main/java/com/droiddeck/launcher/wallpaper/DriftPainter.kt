package com.droiddeck.launcher.wallpaper

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Drift's Silk ribbon: the folds run per pixel in AGSL, the sparkles are additive circles. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class DriftPainter {
    private val silk = RuntimeShader(SILK)
    private val silkPaint = Paint().apply { shader = silk }
    private val spark = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.PLUS }
    private val layer = RenderNode("drift").apply {
        setUseCompositingLayer(true, Paint(Paint.FILTER_BITMAP_FLAG))
        setPivotX(0f)
        setPivotY(0f)
    }
    private val ramp = IntArray(256)
    private val rampBitmap = Bitmap.createBitmap(256, 1, Bitmap.Config.ARGB_8888)
    private var paletteIndex = -1

    fun draw(canvas: Canvas, w: Int, h: Int, time: Float, palette: Int, native: Boolean, look: Silk) {
        if (w <= 0 || h <= 0) return
        usePalette(palette)
        val ratio = w.toFloat() / h
        val k = min(1f, sqrt(900_000f / (w.toFloat() * h)))
        val sw = if (native) w else max(1, (w * k * (if (ratio > 1f) 0.76f else 1f)).roundToInt())
        val sh = if (native) h else max(1, (h * k).roundToInt())
        val unit = min(w, h).toFloat()
        val pitch = unit * sh / h
        silk.setFloatUniform("dims", w.toFloat(), h.toFloat(), sw.toFloat(), sh.toFloat())
        silk.setFloatUniform("motion", time, look.swell / 100f, look.folds / 100f, sh * (if (ratio < 1f) 0.135f else 0.165f) * look.width / 100f)
        silk.setFloatUniform(
            "widths",
            pitch * (0.00048f + 0.005f * (1f - look.sharpness / 100f).pow(1.7f)),
            pitch * (0.002f + 0.083f * (look.radius / 100f).pow(1.45f)),
        )
        silk.setFloatUniform("light", look.opacity / 100f, 0.41f * look.glow / 100f)
        canvas.drawColor(Color.BLACK)
        if (sw == w && sh == h) {
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), silkPaint)
        } else {
            layer.setPosition(0, 0, sw, sh)
            layer.setScaleX(w.toFloat() / sw)
            layer.setScaleY(h.toFloat() / sh)
            val c = layer.beginRecording(sw, sh)
            try {
                c.drawRect(0f, 0f, sw.toFloat(), sh.toFloat(), silkPaint)
            } finally {
                layer.endRecording()
            }
            canvas.drawRenderNode(layer)
        }
        drawSparks(canvas, w, h, unit, ratio, time, look)
    }

    private fun drawSparks(canvas: Canvas, w: Int, h: Int, unit: Float, ratio: Float, t: Float, look: Silk) {
        val a = 0.36 * t
        val n = floor(look.dust * 1.2f).toInt().coerceIn(0, MOTES.size)
        for (j in 0 until n) {
            val (u, v, m, f, p) = MOTES[j]
            val x = fract(u + t * (0.004 + 0.009 * m))
            val life = fract(v + t * (0.024 + 0.023 * f))
            val y = center(x, a, ratio, look.swell / 100.0) + (0.5 - life) * (0.28 + 0.39 * p) + 0.036 * sin(x * 9 + p * TAU + a)
            val r = max(0.48, unit / 770.0 * (0.48 + 1.35 * m * m)).toFloat()
            val pulse = 0.5 + 0.5 * sin(1.1 * t + TAU * p)
            val alpha = sin(life * PI).pow(2) * (0.26 + 0.52 * pulse * pulse * pulse)
            val px = (x * w).toFloat()
            val py = (y * h).toFloat()
            spark.color = ramp[(255 * hue(x, a).coerceIn(0.0, 1.0)).roundToInt()]
            spark.alpha = (255 * 0.13 * alpha).roundToInt().coerceIn(0, 255)
            canvas.drawCircle(px, py, 3.3f * r, spark)
            spark.color = SPARK_CORE
            spark.alpha = (255 * alpha).roundToInt().coerceIn(0, 255)
            canvas.drawCircle(px, py, r, spark)
        }
    }

    private fun usePalette(index: Int) {
        val i = index.coerceIn(0, PALETTES.lastIndex)
        if (i == paletteIndex) return
        paletteIndex = i
        val stops = PALETTES[i].colors
        for (s in 0 until 256) {
            val k = s / 255f * (stops.size - 1)
            val lo = min(k.toInt(), stops.size - 2)
            val f = k - lo
            val c0 = stops[lo]
            val c1 = stops[lo + 1]
            fun mix(shift: Int) = (((c0 shr shift) and 0xff) + (((c1 shr shift) and 0xff) - ((c0 shr shift) and 0xff)) * f).roundToInt()
            ramp[s] = Color.rgb(mix(16), mix(8), mix(0))
        }
        rampBitmap.setPixels(ramp, 0, 256, 0, 0, 256, 1)
        silk.setInputShader(
            "ramp",
            BitmapShader(rampBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_NEAREST },
        )
    }

    class Palette(val name: String, val colors: IntArray)

    companion object {
        private const val TAU = 2 * PI
        const val SPEED = 0.62f
        private const val SPARK_CORE = 0xFFEDF5FF.toInt()

        val PALETTES = listOf(
            Palette("Ember", intArrayOf(0xff1530, 0xff3a0c, 0xff6a1a, 0xff2a1e)),
            Palette("Prism", intArrayOf(0xff234b, 0xff6205, 0xffd32d, 0x17ffe6, 0x029aff, 0x3b24ff, 0xd50bff, 0xff0863, 0xff7b00)),
            Palette("Ultraviolet", intArrayOf(0x8300ff, 0xfa21ff, 0x5b18ff, 0x0b63ff, 0x1efaff, 0x1153ff, 0xeb23ff)),
            Palette("Solar", intArrayOf(0xff0542, 0xff3902, 0xffb51d, 0xfff288, 0xff5800, 0xff1244)),
            Palette("Lagoon", intArrayOf(0x003dff, 0x00bdff, 0x37ffe7, 0x0aff6e, 0x00bde0, 0x202aff)),
            Palette("Rose", intArrayOf(0x820aff, 0xff1e86, 0xff5426, 0xffd191, 0xff3468, 0xa30cff)),
            Palette("Glacier", intArrayOf(0x4a6893, 0xa7c9ff, 0xf9ffff, 0x8091ae, 0xf2faff)),
        )

        /** The same sparkle seeds as Drift, from its fixed LCG start. */
        private val MOTES: List<DoubleArray> = run {
            var seed = 524968036
            fun rand(): Double {
                seed = seed * 1664525 + 1013904223
                return (seed.toLong() and 0xffffffffL) / 4294967296.0
            }
            List(260) { DoubleArray(5) { rand() } }
        }

        private fun fract(v: Double) = v - floor(v)

        private fun center(x: Double, a: Double, ratio: Float, swell: Double): Double {
            val phone = ((1.35 - ratio) / 0.88).coerceIn(0.0, 1.0)
            return 0.5 + swell * ((0.124 + 0.025 * sin(a * 0.42)) * sin(5.65 * x - 0.38 - a) + 0.039 * sin(8.5 * x + 1.5 - 0.51 * a) +
                phone * 0.26 * (0.5 - x) + 0.035 * sin(a * 0.71))
        }

        private fun hue(x: Double, a: Double) = (0.02 + 0.05 * sin(0.57 * a)).coerceIn(0.0, 1.0) + 0.93 * x + 0.19 * sin(a * 0.64) * 0.34

        private const val SILK = """
uniform float4 dims;
uniform float4 motion;
uniform float2 widths;
uniform float2 light;
uniform shader ramp;

float age() { return 0.36 * motion.x; }

float center(float x) {
    float a = age();
    float ratio = dims.x / dims.y;
    float phone = clamp((1.35 - ratio) / 0.88, 0.0, 1.0);
    return 0.5 + motion.y * ((0.124 + 0.025 * sin(a * 0.42)) * sin(5.65 * x - 0.38 - a)
        + 0.039 * sin(8.5 * x + 1.5 - 0.51 * a) + phone * 0.26 * (0.5 - x) + 0.035 * sin(a * 0.71));
}

float hue(float x) { float a = age(); return clamp(0.02 + 0.05 * sin(0.57 * a), 0.0, 1.0) + 0.93 * x + 0.19 * sin(a * 0.64) * 0.34; }

float3 tint(float v) { return ramp.eval(float2(floor(clamp(v, 0.0, 1.0) * 255.0 + 0.5) + 0.5, 0.5)).rgb; }

float4 section(float x, out float e) {
    float a = age();
    float angle = x * 6.1 - 0.77 * a;
    float twist = x * 8.2 - 0.93 * a + 0.35 * sin(a * 0.74);
    float y = center(x) * dims.w;
    float r = motion.w * (0.74 + 0.18 * cos(angle * 1.65 + 0.63 * cos(0.87 * a)) + 0.14 * sin(3.9 * x + a));
    e = y + r * (0.54 * sin(1.38 * twist + 2.6 + 0.25 * a));
    return float4(y - r * (0.74 + 0.15 * cos(angle + 1.0)),
        y + r * (0.93 + 0.11 * cos(angle * 1.3 + 0.4)),
        y + r * (0.78 * sin(twist + 0.62) + 0.12 * cos(1.6 * twist + 0.6 * a)),
        y + r * (0.69 * cos(twist * 0.72 - 1.7 + 0.4 * a) + 0.15 * sin(1.3 * twist + 0.63 * cos(0.87 * a))));
}

float gaussian(float z) { return exp(-0.5 * z * z); }

float scatter(float z) { return 0.43 * exp(-0.5 * z * z) + 0.57 * exp(-0.5 * (z * 3.25) * (z * 3.25)); }

float fabric(float z) {
    float s = sin(3.14159265 * z);
    return (0.34 * exp(-z * 4.3) + 0.10 * s * s) * clamp((1.0 - z) * 8.0, 0.0, 1.0) * clamp(z * 80.0, 0.0, 1.0);
}

float3 fold(float y, float prev, float endY, float gain, float c, float edge, float row) {
    float d = endY - y;
    float alpha = gain * min(1.0, abs(d) / (0.29 * motion.w + 1.0));
    if (alpha < 0.0001) return float3(0.0);
    float slope = (y - prev) * dims.z * dims.y / (dims.x * dims.w);
    float n = sqrt(1.0 + slope * slope);
    float2 width = n * widths;
    float fillStep = abs(d) > 0.00001 ? 2048.0 / d : 0.0;
    float coreStep = 1024.0 * inversesqrt(0.3025 + width.x * width.x);
    float haloStep = 1024.0 / max(0.85, width.y);
    float dy = row - y;
    float ad = abs(dy);
    float v = dy * fillStep;
    float k = ad * coreStep;
    float b = ad * haloStep;
    bool inBody = v >= 0.0 && v < 2048.0;
    if (!inBody && k >= 4096.0 && b >= 4096.0) return float3(0.0);
    float body = inBody ? fabric(floor(v) / 2048.0) * light.x : 0.0;
    float spec = k < 4096.0 ? gaussian(floor(k) / 1024.0) : 0.0;
    float glow = b < 4096.0 ? scatter(floor(b) / 1024.0) * light.y : 0.0;
    return alpha * (tint(c) * (body + edge * (spec + glow)) + edge * edge * spec * spec * (91.0 / 255.0));
}

half4 main(float2 p) {
    float i = clamp(floor(p.x), 0.0, dims.z - 1.0);
    float x = i / dims.z;
    float e;
    float pe;
    float4 s = section(x, e);
    float4 b = section(max(i - 1.0, 0.0) / dims.z, pe);
    float a = age();
    float c = hue(x) + 0.044 * sin(5.0 * x - 0.65 * a);
    float strength = 0.70 + 0.20 * cos(6.8 * x - 0.72 * a) + 0.11 * sin((x * 6.1 - 0.77 * a) * 2.42 + 0.46 * a);
    float row = floor(p.y);
    float3 rgb = fold(s.x, b.x, s.y, 0.52, c - 0.045, 0.52, row)
        + fold(s.y, b.y, s.x, 0.48, c + 0.034, 0.62, row)
        + fold(s.z, b.z, s.x, motion.z * strength, c + 0.025, 0.98, row)
        + fold(s.w, b.w, s.y, motion.z * (1.19 - strength * 0.64), c - 0.033, 0.88, row)
        + fold(e, pe, s.z, motion.z * 0.45, c + 0.07, 0.60, row);
    rgb *= 1.08;
    rgb += 0.32 * max(0.0, max(rgb.r, max(rgb.g, rgb.b)) - 185.0 / 255.0);
    return half4(half3(floor(clamp(rgb, 0.0, 1.0) * 255.0) / 255.0), 1.0);
}
"""
    }
}

/** Drift's Light & motion sliders, in percent as its page showed them. */
data class Silk(
    val sharpness: Int = 78,
    val opacity: Int = 60,
    val glow: Int = 58,
    val radius: Int = 42,
    val width: Int = 100,
    val swell: Int = 100,
    val folds: Int = 100,
    val dust: Int = 72,
)
