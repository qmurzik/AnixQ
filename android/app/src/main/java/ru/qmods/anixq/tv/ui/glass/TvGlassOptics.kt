package ru.qmods.anixq.tv.ui.glass

import android.os.Build
import android.graphics.RenderEffect as AndroidEffect
import android.graphics.Shader
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect

internal data class TvGlassEffect(val renderEffect: RenderEffect, val adaptiveContrast: Boolean)

/** Kept separate so older Android versions never load the class using RuntimeShader. */
@RequiresApi(31)
internal object TvGlassOptics {
    fun effect(
        width: Float, height: Float, corner: Float, density: Float,
        tier: TvOpticalTier, full: Boolean, strong: Boolean, clear: Boolean, readable: Boolean, chrome: Boolean,
    ): TvGlassEffect? {
        // Clear lenses keep detail intact; frosted defaults keep the established hierarchy.
        val blurPx = (if (clear) { if (strong) 1.8f else .70f } else { if (strong) 4.0f else 2.4f }) * density
        val blur = try { AndroidEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP) }
        catch (_: RuntimeException) { return null }
        val glass = if (Build.VERSION.SDK_INT >= 33 && tier == TvOpticalTier.LENS) {
            // A driver that rejects AGSL must not prevent the TV UI from rendering.
            try {
                TvLiquidApi33.lens(width, height, corner, density, full, clear, strong, readable, chrome)
            } catch (_: RuntimeException) { null }
        } else null
        // A blur-only result must use the stronger protective veil; do not assume
        // RuntimeShader worked merely because the Android version is high enough.
        return if (glass == null) TvGlassEffect(blur.asComposeRenderEffect(), false)
        else try { TvGlassEffect(AndroidEffect.createChainEffect(glass, blur).asComposeRenderEffect(), true) }
        catch (_: RuntimeException) { TvGlassEffect(blur.asComposeRenderEffect(), false) }
    }
}

@RequiresApi(33)
private object TvLiquidApi33 {
    // Coordinates are local to the glass surface. A rounded-box SDF and its analytic
    // normal bend the live source near the edge; the centre stays optically neutral.
    // Input returns premultiplied colours, also preserved by the specular term.
    private const val AGSL = """
        uniform shader scene;
        uniform float2 bounds;
        uniform float radius;
        uniform float edge;
        uniform float bend;
        uniform float spread;
        uniform float shadePower;
        uniform float glintPower;
        uniform float reflectionPower;
        uniform float chromeStyle;
        // -1 for light text on a dark material, +1 for dark text on a light material.
        uniform float polarity;
        half4 main(float2 p) {
            float2 a = p - bounds * 0.5;
            float2 q = abs(a) - (bounds * 0.5 - radius);
            float2 e = max(q, float2(0.0));
            float len = length(e);
            float sd = len + min(max(q.x, q.y), 0.0) - radius;
            float2 n = len > 0.001 ? e / max(len, 0.001) * sign(a) :
                (q.x > q.y ? float2(sign(a.x), 0.0) : float2(0.0, sign(a.y)));
            float t = 1.0 - smoothstep(0.0, edge, max(-sd, 0.0));
            float2 at = p - n * (bend * t * t);
            half4 c = scene.eval(at);
            if (spread > 0.0 && t > 0.05) {
                // Tiny edge-only dispersion; never rainbow text.
                c.r = min(scene.eval(at - n * spread * t).r, c.a);
                c.b = min(scene.eval(at + n * spread * t).b, c.a);
            }
            // Read the already-sampled, pre-blurred scene. Shade a bright patch under
            // white labels or lift a dark one under dark labels; never read pixels on CPU.
            half3 rgb = clamp(c.rgb / max(c.a, half(0.001)), 0.0, 1.0);
            half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));
            // On browsing chrome protect the label line locally, not the clear
            // shoulders; preserve more colour and detail at the actual lens rim.
            float y = p.y / max(bounds.y, 1.0);
            float readingZone = smoothstep(0.12, 0.35, y) * (1.0 - smoothstep(0.65, 0.88, y));
            half shade = half(max(-polarity, 0.0) * mix(1.0, 0.70 + 0.30 * readingZone, chromeStyle)) *
                smoothstep(half(0.28), half(0.92), luma);
            half lift = half(max(polarity, 0.0)) * (half(1.0) - smoothstep(half(0.10), half(0.75), luma));
            // A touch of the scene's own hue stays in the material as it changes.
            half3 pigment = max(rgb - half3(luma), half3(0.0));
            half3 adjusted = mix(rgb, half3(0.055) + pigment * half(0.18), shade * half(shadePower));
            adjusted = mix(adjusted, half3(0.95) + pigment * half(0.05), lift * half(0.43));
            // A soft environmental reflection over dark artwork gives the lens
            // perceptible depth even where there is little light to refract.
            half darkness = half(1.0) - smoothstep(half(0.04), half(0.42), luma);
            float slope = clamp(1.0 - 0.43 * p.x / max(bounds.x, 1.0) - p.y / max(bounds.y, 1.0), 0.0, 1.0);
            half reflection = half(reflectionPower * (0.25 + 0.75 * slope)) * darkness;
            half3 reflectedColor = min(half3(0.78, 0.79, 0.81) + pigment * half(0.15), half3(1.0));
            adjusted = mix(adjusted, reflectedColor, reflection);
            float light = max(dot(n, float2(-0.64, -0.77)), 0.0);
            float backLight = max(dot(n, float2(0.63, 0.78)), 0.0);
            // A very small shaded shoulder opposite the incoming reflection
            // describes glass thickness; it never creates an opaque outline.
            half shoulder = half(chromeStyle * .045 * (4.0 * t * (1.0 - t)) * (1.0 - light));
            adjusted *= half(1.0) - shoulder;
            c.rgb = clamp(adjusted, 0.0, 1.0) * c.a;
            float diffuse = mix(light, .72 * pow(light, 1.8) + .28 * pow(light, 4.0), chromeStyle);
            half glint = half(glintPower * t * t * diffuse + chromeStyle * .035 * t * t * t * backLight);
            c.rgb = mix(c.rgb, half3(c.a), glint);
            return c;
        }
    """

    fun lens(width: Float, height: Float, corner: Float, density: Float, high: Boolean, clear: Boolean, strong: Boolean, readable: Boolean, chrome: Boolean): AndroidEffect {
        val extent = minOf((if (clear) 15f else 9f) * density, minOf(width, height) * .30f)
        val shader = android.graphics.RuntimeShader(AGSL).apply {
            setFloatUniform("polarity", -1f)
            setFloatUniform("bounds", width, height)
            setFloatUniform("radius", corner)
            setFloatUniform("edge", extent.coerceAtLeast(1f))
            setFloatUniform("bend", extent * (if (clear) .79f else .66f))
            setFloatUniform("spread", if (high) (if (clear) .40f else .48f) * density else 0f)
            setFloatUniform("shadePower", if (clear) {
                if (strong) .76f else if (chrome && readable) .62f else if (chrome) .46f
                else if (readable) .70f else .52f
            } else .48f)
            setFloatUniform("glintPower", if (clear) .19f else .115f)
            setFloatUniform("reflectionPower", if (clear && !strong) (if (chrome) .14f else .12f) else 0f)
            setFloatUniform("chromeStyle", if (clear && !strong && chrome) 1f else 0f)
        }
        return AndroidEffect.createRuntimeShaderEffect(shader, "scene")
    }
}
