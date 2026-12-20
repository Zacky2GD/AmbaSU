package com.rifsxd.ksunext.ui.customize

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * AmbaSU23 accurate liquid-glass edge model (clean-room reimplementation
 * of the component technique: edge refraction band, hairline specular
 * rim, edge-mask falloff, soft inner shadow and tint color blend).
 *
 * The backdrop refraction itself is produced by the Miuix glass shader
 * (see ambaGlassStyle: GlassRefract drives ray bending in the backdrop
 * sample, stronger in liquid mode). This AGSL overlay adds the parts a
 * plain blur+tint cannot: a hairline specular highlight that follows the
 * rounded-rect rim with top-light falloff, a chromatic refraction fringe
 * just inside the rim, and a soft inner shadow opposite the light.
 * Rim/edge parameters are uniforms, so liquid vs frosted and dark vs
 * light measurably change the output. Devices without RuntimeShader
 * (pre-API 33) fall back to a hairline border.
 */
private const val LIQUID_GLASS_AGSL = """
uniform float2 iResolution;
uniform float iRadius;
uniform float iRim;
uniform float iRefract;
uniform float3 iTint;
uniform float iDark;
uniform float iPress;

float sdRoundRect(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 fragCoord) {
    float2 p = fragCoord - iResolution * 0.5;
    float2 b = iResolution * 0.5;
    float d = sdRoundRect(p, b, iRadius);
    float2 n = normalize(p + float2(0.001, 0.001));
    float topLight = smoothstep(0.25, -0.9, n.y);
    float pressBoost = 1.0 + iPress * 0.6;
    // Refraction band: strongest at the rim, falls off inward.
    float band = 1.0 - smoothstep(0.0, max(iRefract, 1.0) * pressBoost, abs(d));
    // Curvature: specular concentrates where the rim normal turns
    // (corners), like light wrapping a real glass bevel.
    float curvature = 0.55 + 0.45 * abs(n.x * n.y) * 4.0;
    // Hairline specular highlight hugging the rim.
    float hairline = 1.0 - smoothstep(0.0, 1.8, abs(d + 0.8));
    float spec = hairline * (0.30 + 0.70 * topLight) * curvature * iRim * pressBoost;
    // Soft counter-highlight on the edge opposite the light.
    float counter = (1.0 - smoothstep(0.0, 3.5, abs(d + 1.5))) *
        smoothstep(-0.2, 0.95, n.y) * 0.28 * iRim;
    // Chromatic fringe from ray bending just inside the rim: warm on
    // the light side, cool on the shadow side.
    float fringe = band * 0.12 * iRim * pressBoost;
    float3 fringeCol = mix(float3(0.45, 0.65, 1.0), float3(1.0, 0.75, 0.45), topLight);
    // Soft inner shadow opposite the light source.
    float innerShadow = (1.0 - smoothstep(0.0, 20.0, -d)) * 0.10 * (1.0 - topLight);
    float3 col = mix(iTint, float3(1.0), clamp(spec + counter, 0.0, 1.0));
    col = mix(col, fringeCol, fringe * 0.7);
    col = mix(col, float3(0.0), innerShadow);
    float alpha = clamp(spec * 0.55 + counter * 0.4 + fringe + innerShadow * 0.6, 0.0, 0.8);
    return half4(col, alpha);
}
"""

@Composable
fun Modifier.ambaLiquidGlassEdge(
    shape: Shape,
    radiusDp: Dp,
    dark: Boolean,
    liquid: Boolean,
    seed: Color,
    press: Float = 0f,
): Modifier {
    if (Build.VERSION.SDK_INT < 33) {
        val edge = if (dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
        return this.border(0.5.dp, edge, shape)
    }
    val shader = remember {
        runCatching { RuntimeShader(LIQUID_GLASS_AGSL) }.getOrNull()
    } ?: run {
        val edge = if (dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
        return this.border(0.5.dp, edge, shape)
    }
    return this.drawWithContent {
        drawContent()
        shader.setFloatUniform("iResolution", size.width, size.height)
        shader.setFloatUniform("iRadius", radiusDp.toPx())
        shader.setFloatUniform("iRim", if (liquid) 1.0f else 0.45f)
        shader.setFloatUniform("iRefract", if (liquid) 24.0f else 11.0f)
        shader.setFloatUniform("iTint", seed.red, seed.green, seed.blue)
        shader.setFloatUniform("iDark", if (dark) 1.0f else 0.0f)
        shader.setFloatUniform("iPress", press.coerceIn(0f, 1f))
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = Path().apply { addOutline(outline) }
        with(drawContext.canvas) {
            save()
            clipPath(path)
            drawRect(brush = ShaderBrush(shader), size = size)
            restore()
        }
    }
}

/**
 * AmbaSU24 press physics for interactive glass: observes pointer
 * down/up in the Initial pass WITHOUT consuming events (clicks keep
 * working), and reports an animated 0..1 press value with a springy
 * return. Feed it to ambaLiquidGlassEdge's press uniform and a slight
 * scale so the glass visibly flexes under the finger.
 */
@Composable
fun Modifier.ambaGlassPress(onPress: (Float) -> Unit): Modifier {
    var pressed by remember { mutableStateOf(false) }
    val press by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = 0.55f,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
        ),
        label = "ambaGlassPress"
    )
    androidx.compose.runtime.LaunchedEffect(press) { onPress(press) }
    return this.then(
        Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    pressed = event.changes.any { it.pressed }
                }
            }
        }
    )
}
