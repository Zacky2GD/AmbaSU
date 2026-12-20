package com.rifsxd.ksunext.ui.customize

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import top.yukonga.miuix.kmp.blur.BackdropEffectScope

/**
 * AmbaSU24 liquid-glass backdrop refraction (clean-room implementation
 * of the liquid-glass technique: SDF-normal backdrop displacement,
 * RGB-split chromatic aberration, luminance-adaptive tint blend,
 * curvature specular rim with counter-highlight, inner shadow).
 *
 * Runs inside the miuix-blur backdrop effect chain AFTER blur(): the
 * blurred backdrop arrives as the shader input, and this effect
 * re-samples it with a displacement along the rounded-rect SDF normal
 * so content behind the glass visibly bends/lenses at the rim while
 * the center stays calm. RGB channels sample at slightly different
 * offsets along the normal for the subtle color fringing of real
 * liquid glass. Tint blends against backdrop luminance (glass
 * brightens over bright content, deepens over dark), matching the
 * color-blend behavior of the reference component model.
 *
 * Uniforms differ measurably between liquid and frosted and between
 * dark and light. Pre-API 33 has no RuntimeShader: the effect is a
 * no-op and the blur alone remains.
 */
private const val LIQUID_REFRACTION_AGSL = """
uniform shader iBackdrop;
uniform float2 iSize;
uniform float iRadius;
uniform float iStrength;
uniform float iChroma;
uniform float3 iTint;
uniform float iDark;
uniform float iPress;

float sdRoundRect(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

float2 sdfNormal(float2 p, float2 b, float r) {
    float e = 1.0;
    float dx = sdRoundRect(p + float2(e, 0.0), b, r) - sdRoundRect(p - float2(e, 0.0), b, r);
    float dy = sdRoundRect(p + float2(0.0, e), b, r) - sdRoundRect(p - float2(0.0, e), b, r);
    float2 g = float2(dx, dy);
    float len = length(g);
    return len > 0.0001 ? g / len : float2(0.0, -1.0);
}

half4 main(float2 fragCoord) {
    float2 p = fragCoord - iSize * 0.5;
    float2 b = iSize * 0.5;
    float d = sdRoundRect(p, b, iRadius);
    float2 n = sdfNormal(p, b, iRadius);

    // Lens displacement: strongest in a band inside the rim, calm in
    // the center. Sampling inward along the normal magnifies the
    // backdrop at the edge like a glass bevel.
    float bandWidth = max(iRadius * 1.4, 18.0);
    float band = 1.0 - smoothstep(0.0, bandWidth, -d);
    float lens = band * band * (3.0 - 2.0 * band);
    float pressBoost = 1.0 + iPress * 0.55;
    float2 disp = n * (iStrength * lens * pressBoost);

    // Chromatic aberration: RGB split along the rim normal.
    float2 chroma = n * (iChroma * lens * pressBoost);
    half r = iBackdrop.eval(fragCoord - disp - chroma).r;
    half g = iBackdrop.eval(fragCoord - disp).g;
    half bl = iBackdrop.eval(fragCoord - disp + chroma).b;
    half a = iBackdrop.eval(fragCoord - disp).a;
    float3 col = float3(r, g, bl);

    // Luminance-adaptive tint blend: brighten over bright content,
    // deepen over dark content.
    float lum = dot(col, float3(0.299, 0.587, 0.114));
    float tintAmt = mix(0.16, 0.30, lum) * mix(0.75, 1.0, iDark);
    col = mix(col, iTint, tintAmt * 0.35);
    col *= mix(0.94, 1.06, lum);

    // Specular rim: hairline highlight with top-light falloff, plus a
    // soft counter-highlight on the opposite edge. Intensity follows
    // rim curvature (stronger where the normal turns, i.e. corners).
    float topLight = smoothstep(0.35, -0.95, n.y);
    float curvature = 0.55 + 0.45 * abs(n.x * n.y) * 4.0;
    float hairline = 1.0 - smoothstep(0.0, 1.6, abs(d + 0.7));
    float spec = hairline * (0.25 + 0.75 * topLight) * curvature;
    float counter = (1.0 - smoothstep(0.0, 3.5, abs(d + 1.5))) *
        smoothstep(-0.2, 0.95, n.y) * 0.30;
    col = mix(col, float3(1.0), clamp(spec * 0.85 + counter, 0.0, 1.0));

    // Soft inner shadow opposite the light.
    float innerShadow = (1.0 - smoothstep(0.0, 26.0, -d)) * 0.10 * (1.0 - topLight);
    col = mix(col, float3(0.0), innerShadow);

    return half4(col, a);
}
"""

/**
 * Chains the liquid-glass refraction effect after the current backdrop
 * effect (call after blur()). No-op below API 33.
 *
 * AmbaSU28 warning: do NOT apply this to a full-screen scrim.
 * miuix-blur renders backdrop effects through tiled/downscaled
 * layers, so this shader's iSize (node size) does not match the
 * fragCoord space it runs in at screen scale, and the SDF rim
 * contour lands mid-screen as a stretched arc. Small glass
 * surfaces only; scrims get plain blur + dim.
 */
fun BackdropEffectScope.ambaLiquidRefraction(
    radiusPx: Float,
    liquid: Boolean,
    dark: Boolean,
    seed: Color,
    press: Float = 0f,
    strengthScale: Float = 1f,
) {
    if (Build.VERSION.SDK_INT < 33) return
    val shader = runCatching { RuntimeShader(LIQUID_REFRACTION_AGSL) }.getOrNull() ?: return
    val scale = strengthScale.coerceIn(0f, 1f)
    shader.setFloatUniform("iSize", size.width, size.height)
    shader.setFloatUniform("iRadius", radiusPx)
    shader.setFloatUniform("iStrength", (if (liquid) 14.0f else 5.0f) * scale)
    shader.setFloatUniform("iChroma", (if (liquid) 2.6f else 0.9f) * scale)
    shader.setFloatUniform("iTint", seed.red, seed.green, seed.blue)
    shader.setFloatUniform("iDark", if (dark) 1.0f else 0.0f)
    shader.setFloatUniform("iPress", press.coerceIn(0f, 1f))
    val effect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "iBackdrop")
    val current = renderEffect
    renderEffect = if (current != null) {
        AndroidRenderEffect.createChainEffect(effect, current.asAndroidRenderEffect())
            .asComposeRenderEffect()
    } else {
        effect.asComposeRenderEffect()
    }
}
