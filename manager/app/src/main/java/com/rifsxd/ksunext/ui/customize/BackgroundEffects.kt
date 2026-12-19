package com.rifsxd.ksunext.ui.customize

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.rifsxd.ksunext.R
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.RadioButtonLocation
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * AmbaSU6 animated background effects: procedural Compose Canvas particle
 * overlays (rain, snow, sakura, fireflies, bubbles, leaves, confetti,
 * matrix). The overlay is placed inside MainActivity's layerBackdrop
 * recording box, above the wallpaper and below screen content, so glass
 * surfaces backdrop-blur the effect along with everything else. The Canvas
 * has no pointer input, so touches pass straight through.
 *
 * Performance: particle counts are capped per effect and scaled by the
 * intensity slider; the frame loop pauses when the activity leaves the
 * foreground; all speeds are gentle (reduced-motion friendly).
 */

// ---------------------------------------------------------------------------
// Labels
// ---------------------------------------------------------------------------

fun bgEffectLabelRes(effect: BackgroundEffect): Int = when (effect) {
    BackgroundEffect.NONE -> R.string.ambasu_effect_none
    BackgroundEffect.RAIN -> R.string.ambasu_effect_rain
    BackgroundEffect.SNOW -> R.string.ambasu_effect_snow
    BackgroundEffect.SAKURA -> R.string.ambasu_effect_sakura
    BackgroundEffect.FIREFLIES -> R.string.ambasu_effect_fireflies
    BackgroundEffect.BUBBLES -> R.string.ambasu_effect_bubbles
    BackgroundEffect.LEAVES -> R.string.ambasu_effect_leaves
    BackgroundEffect.CONFETTI -> R.string.ambasu_effect_confetti
    BackgroundEffect.MATRIX -> R.string.ambasu_effect_matrix
    BackgroundEffect.WATERDROPS -> R.string.ambasu_effect_waterdrops
}

private fun bgEffectSummaryRes(effect: BackgroundEffect): Int = when (effect) {
    BackgroundEffect.NONE -> R.string.ambasu_effect_none_summary
    BackgroundEffect.RAIN -> R.string.ambasu_effect_rain_summary
    BackgroundEffect.SNOW -> R.string.ambasu_effect_snow_summary
    BackgroundEffect.SAKURA -> R.string.ambasu_effect_sakura_summary
    BackgroundEffect.FIREFLIES -> R.string.ambasu_effect_fireflies_summary
    BackgroundEffect.BUBBLES -> R.string.ambasu_effect_bubbles_summary
    BackgroundEffect.LEAVES -> R.string.ambasu_effect_leaves_summary
    BackgroundEffect.CONFETTI -> R.string.ambasu_effect_confetti_summary
    BackgroundEffect.MATRIX -> R.string.ambasu_effect_matrix_summary
    BackgroundEffect.WATERDROPS -> R.string.ambasu_effect_waterdrops_summary
}

/** Representative dot color per effect, used as a cheap preview chip. */
private fun bgEffectDotColor(effect: BackgroundEffect): Color = when (effect) {
    BackgroundEffect.NONE -> Color(0xFF9E9E9E)
    BackgroundEffect.RAIN -> Color(0xFF7FB2E5)
    BackgroundEffect.SNOW -> Color(0xFFE8F1FA)
    BackgroundEffect.SAKURA -> Color(0xFFF7A8B8)
    BackgroundEffect.FIREFLIES -> Color(0xFFFFD54F)
    BackgroundEffect.BUBBLES -> Color(0xFF9AD1F5)
    BackgroundEffect.LEAVES -> Color(0xFFE08A3C)
    BackgroundEffect.CONFETTI -> Color(0xFFFF5DA2)
    BackgroundEffect.MATRIX -> Color(0xFF3DDC64)
    BackgroundEffect.WATERDROPS -> Color(0xFF9AD1F5)
}

// ---------------------------------------------------------------------------
// Particle engine
// ---------------------------------------------------------------------------

private class Particle {
    var x = 0f          // 0..1 of width
    var y = 0f          // 0..1 of height
    var vx = 0f         // width-fractions per second
    var vy = 0f         // height-fractions per second
    var size = 0f       // width-fraction (radius or half-extent)
    var phase = 0f      // sway/twinkle phase
    var phaseSpeed = 0f
    var rot = 0f        // degrees
    var vr = 0f         // degrees per second
    var alpha = 1f
    var colorIdx = 0
    // Waterdrops lifecycle (AmbaSU7): 0 = forming, 1 = sliding, 2 = static
    var state = 0
    var timer = 0f      // seconds in current state (negative = spawn delay)
    var trailY = 0f     // y where the current slide began
}

private fun baseCount(effect: BackgroundEffect): Int = when (effect) {
    BackgroundEffect.NONE -> 0
    BackgroundEffect.RAIN -> 90
    BackgroundEffect.SNOW -> 70
    BackgroundEffect.SAKURA -> 34
    BackgroundEffect.FIREFLIES -> 38
    BackgroundEffect.BUBBLES -> 28
    BackgroundEffect.LEAVES -> 28
    BackgroundEffect.CONFETTI -> 56
    BackgroundEffect.MATRIX -> 26 // columns
    BackgroundEffect.WATERDROPS -> 30
}

private fun spawn(effect: BackgroundEffect, rnd: Random, anywhere: Boolean): Particle {
    val p = Particle()
    p.x = rnd.nextFloat()
    p.y = if (anywhere) rnd.nextFloat() else -0.05f
    p.phase = rnd.nextFloat() * (2f * PI).toFloat()
    p.phaseSpeed = 0.6f + rnd.nextFloat() * 1.4f
    p.rot = rnd.nextFloat() * 360f
    p.colorIdx = rnd.nextInt(8)
    when (effect) {
        BackgroundEffect.RAIN -> {
            p.vy = 0.55f + rnd.nextFloat() * 0.5f
            p.vx = 0.05f + rnd.nextFloat() * 0.03f
            p.size = 0.012f + rnd.nextFloat() * 0.02f // streak length (height-fraction)
            p.alpha = 0.25f + rnd.nextFloat() * 0.3f
        }
        BackgroundEffect.SNOW -> {
            p.vy = 0.03f + rnd.nextFloat() * 0.05f
            p.vx = 0f
            p.size = 0.003f + rnd.nextFloat() * 0.006f
            p.alpha = 0.5f + rnd.nextFloat() * 0.5f
        }
        BackgroundEffect.SAKURA -> {
            p.vy = 0.04f + rnd.nextFloat() * 0.05f
            p.vx = 0.01f + rnd.nextFloat() * 0.02f
            p.size = 0.008f + rnd.nextFloat() * 0.008f
            p.vr = 40f + rnd.nextFloat() * 90f
            p.alpha = 0.75f + rnd.nextFloat() * 0.25f
        }
        BackgroundEffect.FIREFLIES -> {
            p.y = rnd.nextFloat()
            p.vy = -(0.008f + rnd.nextFloat() * 0.02f)
            p.vx = (rnd.nextFloat() - 0.5f) * 0.02f
            p.size = 0.003f + rnd.nextFloat() * 0.004f
            p.alpha = 0.6f + rnd.nextFloat() * 0.4f
        }
        BackgroundEffect.BUBBLES -> {
            p.y = if (anywhere) rnd.nextFloat() else 1.05f
            p.vy = -(0.03f + rnd.nextFloat() * 0.05f)
            p.vx = 0f
            p.size = 0.006f + rnd.nextFloat() * 0.014f
            p.alpha = 0.5f + rnd.nextFloat() * 0.4f
        }
        BackgroundEffect.LEAVES -> {
            p.vy = 0.05f + rnd.nextFloat() * 0.06f
            p.vx = 0.01f + rnd.nextFloat() * 0.025f
            p.size = 0.009f + rnd.nextFloat() * 0.009f
            p.vr = 60f + rnd.nextFloat() * 140f
            p.alpha = 0.85f + rnd.nextFloat() * 0.15f
        }
        BackgroundEffect.CONFETTI -> {
            p.vy = 0.08f + rnd.nextFloat() * 0.1f
            p.vx = (rnd.nextFloat() - 0.5f) * 0.03f
            p.size = 0.005f + rnd.nextFloat() * 0.006f
            p.vr = 90f + rnd.nextFloat() * 220f
            p.alpha = 0.85f + rnd.nextFloat() * 0.15f
        }
        BackgroundEffect.MATRIX -> {
            p.y = rnd.nextFloat()
            p.vy = 0.12f + rnd.nextFloat() * 0.2f
            p.vx = 0f
            p.size = 0.5f + rnd.nextFloat() * 0.5f // trail length factor
            p.alpha = 0.5f + rnd.nextFloat() * 0.5f
        }
        BackgroundEffect.WATERDROPS -> {
            // Droplets condense anywhere on the glass. colorIdx 0 = will
            // slide once grown; 1 = static condensation that evaporates.
            p.y = rnd.nextFloat() * 0.92f
            p.vy = 0f
            p.vx = 0f
            p.size = 0.006f + rnd.nextFloat() * 0.011f // target radius
            p.alpha = 0.85f + rnd.nextFloat() * 0.15f
            p.colorIdx = if (rnd.nextFloat() < 0.6f) 0 else 1
            p.state = 0
            p.timer = if (anywhere) rnd.nextFloat() * 3f else -rnd.nextFloat() * 3f
            p.trailY = p.y
        }
        BackgroundEffect.NONE -> Unit
    }
    return p
}

private fun respawnDrop(p: Particle, rnd: Random) {
    p.x = rnd.nextFloat()
    p.y = rnd.nextFloat() * 0.9f
    p.vy = 0f
    p.size = 0.006f + rnd.nextFloat() * 0.011f
    p.colorIdx = if (rnd.nextFloat() < 0.6f) 0 else 1
    p.state = 0
    p.timer = -rnd.nextFloat() * 2.5f
    p.trailY = p.y
    p.phase = rnd.nextFloat() * (2f * PI).toFloat()
}

private fun updateParticle(effect: BackgroundEffect, p: Particle, dt: Float, speedScale: Float, rnd: Random) {
    val t = dt * speedScale
    p.phase += p.phaseSpeed * t
    p.rot += p.vr * t
    when (effect) {
        BackgroundEffect.RAIN -> {
            p.y += p.vy * t
            p.x += p.vx * t
            if (p.y > 1.05f) { p.y = -0.05f; p.x = rnd.nextFloat() - 0.05f }
            if (p.x > 1.05f) p.x -= 1.1f
        }
        BackgroundEffect.SNOW -> {
            p.y += p.vy * t
            p.x += sin(p.phase) * 0.012f * t * 3f
            if (p.y > 1.03f) { p.y = -0.03f; p.x = rnd.nextFloat() }
            if (p.x < -0.03f) p.x += 1.06f
            if (p.x > 1.03f) p.x -= 1.06f
        }
        BackgroundEffect.SAKURA, BackgroundEffect.LEAVES -> {
            p.y += p.vy * t
            p.x += (p.vx + sin(p.phase) * 0.02f) * t
            if (p.y > 1.05f) { p.y = -0.05f; p.x = rnd.nextFloat() }
            if (p.x > 1.05f) p.x -= 1.1f
            if (p.x < -0.05f) p.x += 1.1f
        }
        BackgroundEffect.FIREFLIES -> {
            p.y += p.vy * t + sin(p.phase * 0.7f) * 0.004f * t * 3f
            p.x += p.vx * t + sin(p.phase) * 0.006f * t * 3f
            if (p.y < -0.03f) p.y = 1.03f
            if (p.y > 1.03f) p.y = -0.03f
            if (p.x < -0.03f) p.x += 1.06f
            if (p.x > 1.03f) p.x -= 1.06f
        }
        BackgroundEffect.BUBBLES -> {
            p.y += p.vy * t
            p.x += sin(p.phase) * 0.01f * t * 3f
            if (p.y < -0.05f) { p.y = 1.05f; p.x = rnd.nextFloat() }
            if (p.x < -0.03f) p.x += 1.06f
            if (p.x > 1.03f) p.x -= 1.06f
        }
        BackgroundEffect.CONFETTI -> {
            p.y += p.vy * t
            p.x += (p.vx + sin(p.phase) * 0.015f) * t
            if (p.y > 1.04f) { p.y = -0.04f; p.x = rnd.nextFloat() }
            if (p.x > 1.04f) p.x -= 1.08f
            if (p.x < -0.04f) p.x += 1.08f
        }
        BackgroundEffect.MATRIX -> {
            p.y += p.vy * t
            if (p.y > 1.3f) p.y = -0.1f - rnd.nextFloat() * 0.3f
        }
        BackgroundEffect.WATERDROPS -> {
            p.timer += t
            when (p.state) {
                0 -> { // forming: grow until heavy enough
                    val growTime = 1.8f + p.phaseSpeed * 2.2f
                    if (p.timer > growTime) {
                        if (p.colorIdx == 0 && rnd.nextFloat() < 0.75f) {
                            p.state = 1
                            p.trailY = p.y
                            p.vy = 0.015f
                        } else {
                            p.state = 2
                            p.timer = 0f
                        }
                    }
                }
                1 -> { // sliding: accelerate, wobble, leave water behind
                    p.vy = (p.vy + 0.22f * t).coerceAtMost(0.32f)
                    p.y += p.vy * t
                    p.x += sin(p.phase * 3f) * 0.0035f * t * 3f
                    p.size *= (1f - 0.05f * t)
                    if (p.y > 1.02f || p.size < 0.0032f || rnd.nextFloat() < 0.0015f) {
                        respawnDrop(p, rnd)
                    }
                }
                else -> { // static condensation: slowly evaporates
                    if (p.timer > 6f + p.phaseSpeed * 4f) respawnDrop(p, rnd)
                }
            }
        }
        BackgroundEffect.NONE -> Unit
    }
}

private val SakuraColors = listOf(
    Color(0xFFF7A8B8), Color(0xFFF9C5D5), Color(0xFFF28BA8), Color(0xFFFFD6E0),
    Color(0xFFF7A8B8), Color(0xFFF9C5D5), Color(0xFFF28BA8), Color(0xFFFFD6E0)
)
private val LeafColors = listOf(
    Color(0xFFE08A3C), Color(0xFFC96F2E), Color(0xFFB84A2B), Color(0xFFD9A441),
    Color(0xFFA85B32), Color(0xFFE08A3C), Color(0xFFC96F2E), Color(0xFFD9A441)
)
private val ConfettiColors = listOf(
    Color(0xFFFF5DA2), Color(0xFF3482FF), Color(0xFFFFC93C), Color(0xFF3DDC84),
    Color(0xFFAF52DE), Color(0xFFFF9500), Color(0xFF32ADE6), Color(0xFFFF3B30)
)

private const val MATRIX_GLYPHS = "ｱｲｳｴｵｶｷｸｹｺｻｼｽｾｿﾀﾁﾂﾃﾄﾅﾆﾇﾈﾉ0123456789"

@Composable
fun BackgroundEffectOverlay(modifier: Modifier = Modifier) {
    val effect = CustomizeRuntime.bgEffect
    if (effect == BackgroundEffect.NONE) return
    val intensity = CustomizeRuntime.bgEffectIntensity.coerceIn(0f, 1f)
    val dark = CustomizeRuntime.effectiveDark(isSystemInDarkTheme())

    // Count bucket: rebuild the particle field only on coarse intensity steps.
    val countScale = 0.3f + intensity * 1.2f
    val count = (baseCount(effect) * countScale).toInt().coerceAtLeast(4)
    val speedScale = 0.7f + intensity * 0.6f

    val particles = remember(effect, count) {
        val rnd = Random(effect.ordinal * 7919 + count)
        List(count) { spawn(effect, rnd, anywhere = true) }
    }
    val matrixPaint = remember {
        Paint().apply {
            isAntiAlias = true
            typeface = Typeface.MONOSPACE
        }
    }

    var running by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { running = false }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { running = true }

    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(effect, particles, running) {
        if (!running) return@LaunchedEffect
        val rnd = Random(System.nanoTime())
        var last = 0L
        while (true) {
            withFrameMillis { frame ->
                val dt = if (last == 0L) 0.016f else ((frame - last) / 1000f).coerceIn(0f, 0.05f)
                last = frame
                particles.forEach { updateParticle(effect, it, dt, speedScale, rnd) }
                tick = frame
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        @Suppress("UNUSED_EXPRESSION") tick // draw-phase read: redraw every frame
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        when (effect) {
            BackgroundEffect.RAIN -> {
                val color = if (dark) Color(0xFFA8C8E8) else Color(0xFF5B84B8)
                particles.forEach { p ->
                    val x = p.x * w
                    val y = p.y * h
                    val len = p.size * h
                    drawLine(
                        color = color.copy(alpha = p.alpha * if (dark) 0.55f else 0.5f),
                        start = Offset(x, y),
                        end = Offset(x - len * 0.12f, y + len),
                        strokeWidth = (w * 0.0016f).coerceAtLeast(1f),
                        cap = StrokeCap.Round
                    )
                }
            }
            BackgroundEffect.SNOW -> {
                val color = if (dark) Color.White else Color(0xFFB9CFE8)
                particles.forEach { p ->
                    drawCircle(
                        color = color.copy(alpha = p.alpha * if (dark) 0.85f else 0.75f),
                        radius = (p.size * w).coerceAtLeast(1.2f),
                        center = Offset(p.x * w, p.y * h)
                    )
                }
            }
            BackgroundEffect.SAKURA -> {
                particles.forEach { p ->
                    val cx = p.x * w
                    val cy = p.y * h
                    val r = (p.size * w).coerceAtLeast(2f)
                    val flutter = sin(p.phase * 1.7f) * 35f
                    withTransform({ rotate(p.rot + flutter, Offset(cx, cy)) }) {
                        drawOval(
                            color = SakuraColors[p.colorIdx].copy(alpha = p.alpha * 0.9f),
                            topLeft = Offset(cx - r, cy - r * 0.62f),
                            size = Size(r * 2f, r * 1.24f)
                        )
                        drawCircle(
                            color = Color(0xFFF28BA8).copy(alpha = p.alpha * 0.55f),
                            radius = r * 0.28f,
                            center = Offset(cx, cy)
                        )
                    }
                }
            }
            BackgroundEffect.FIREFLIES -> {
                particles.forEach { p ->
                    val cx = p.x * w
                    val cy = p.y * h
                    val twinkle = 0.45f + 0.55f * (0.5f + 0.5f * sin(p.phase * 2.2f))
                    val r = (p.size * w).coerceAtLeast(1.4f)
                    val glow = if (dark) Color(0xFFFFD54F) else Color(0xFFE8A93C)
                    drawCircle(
                        color = glow.copy(alpha = 0.16f * twinkle * p.alpha),
                        radius = r * 3.4f,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = glow.copy(alpha = (if (dark) 0.95f else 0.8f) * twinkle * p.alpha),
                        radius = r,
                        center = Offset(cx, cy)
                    )
                }
            }
            BackgroundEffect.BUBBLES -> {
                val rim = if (dark) Color(0xFFBFE3FF) else Color(0xFF6FA8D8)
                particles.forEach { p ->
                    val cx = p.x * w
                    val cy = p.y * h
                    val r = (p.size * w).coerceAtLeast(2f)
                    drawCircle(
                        color = rim.copy(alpha = 0.10f * p.alpha),
                        radius = r,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = rim.copy(alpha = 0.55f * p.alpha),
                        radius = r,
                        center = Offset(cx, cy),
                        style = Stroke(width = (w * 0.0012f).coerceAtLeast(0.8f))
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.7f * p.alpha),
                        radius = r * 0.22f,
                        center = Offset(cx - r * 0.35f, cy - r * 0.35f)
                    )
                }
            }
            BackgroundEffect.LEAVES -> {
                particles.forEach { p ->
                    val cx = p.x * w
                    val cy = p.y * h
                    val r = (p.size * w).coerceAtLeast(2.5f)
                    val tumble = sin(p.phase * 1.3f) * 40f
                    withTransform({ rotate(p.rot + tumble, Offset(cx, cy)) }) {
                        val path = Path().apply {
                            moveTo(cx, cy - r)
                            quadraticTo(cx + r * 0.9f, cy - r * 0.2f, cx, cy + r)
                            quadraticTo(cx - r * 0.9f, cy - r * 0.2f, cx, cy - r)
                            close()
                        }
                        drawPath(path, LeafColors[p.colorIdx].copy(alpha = p.alpha * 0.9f))
                        drawLine(
                            color = Color(0xFF7A4A21).copy(alpha = p.alpha * 0.5f),
                            start = Offset(cx, cy - r * 0.9f),
                            end = Offset(cx, cy + r * 0.9f),
                            strokeWidth = (w * 0.001f).coerceAtLeast(0.7f)
                        )
                    }
                }
            }
            BackgroundEffect.CONFETTI -> {
                particles.forEach { p ->
                    val cx = p.x * w
                    val cy = p.y * h
                    val r = (p.size * w).coerceAtLeast(2f)
                    val flip = 0.35f + 0.65f * kotlin.math.abs(sin(p.phase * 2.4f))
                    withTransform({ rotate(p.rot, Offset(cx, cy)) }) {
                        drawRect(
                            color = ConfettiColors[p.colorIdx].copy(alpha = p.alpha * 0.9f),
                            topLeft = Offset(cx - r, cy - r * 0.55f * flip),
                            size = Size(r * 2f, r * 1.1f * flip)
                        )
                    }
                }
            }
            BackgroundEffect.MATRIX -> {
                val cols = particles.size
                val colW = w / cols
                val rowH = colW * 1.15f
                matrixPaint.textSize = colW * 0.82f
                val timeBucket = (tick / 120L).toInt()
                particles.forEachIndexed { col, p ->
                    val x = col * colW + colW * 0.12f
                    val headRow = (p.y * h / rowH).toInt()
                    val trail = (10 * p.size).toInt().coerceAtLeast(5)
                    for (i in 0 until trail) {
                        val row = headRow - i
                        if (row < 0) continue
                        val y = row * rowH + rowH * 0.85f
                        if (y < -rowH || y > h + rowH) continue
                        val glyphIdx = ((col * 131 + row * 17 + timeBucket * 7) % MATRIX_GLYPHS.length + MATRIX_GLYPHS.length) % MATRIX_GLYPHS.length
                        val fade = 1f - i.toFloat() / trail
                        matrixPaint.color = if (i == 0) {
                            android.graphics.Color.argb((200 * p.alpha).toInt(), 180, 255, 190)
                        } else {
                            android.graphics.Color.argb((150 * fade * p.alpha * if (dark) 1f else 0.8f).toInt(), 40, 200, 80)
                        }
                        drawContext.canvas.nativeCanvas.drawText(
                            MATRIX_GLYPHS[glyphIdx].toString(), x, y, matrixPaint
                        )
                    }
                }
            }
            BackgroundEffect.WATERDROPS -> {
                // Condensation on glass: translucent body, bright rim,
                // specular highlight, darker refraction shade at the base.
                val fill = if (dark) Color(0xFFCFE8FF) else Color.White
                val rim = if (dark) Color.White else Color(0xFF8FB4D8)
                val shade = if (dark) Color(0xFF7FB2E5) else Color(0xFF6FA8D8)
                particles.forEach { p ->
                    if (p.timer < 0f) return@forEach
                    val grow = when (p.state) {
                        0 -> (p.timer / (1.8f + p.phaseSpeed * 2.2f)).coerceIn(0f, 1f)
                        2 -> 1f - (p.timer / (6f + p.phaseSpeed * 4f)).coerceIn(0f, 1f) * 0.7f
                        else -> 1f
                    }
                    val r = (p.size * w * grow).coerceAtLeast(0.8f)
                    val cx = p.x * w
                    val cy = p.y * h
                    // Fading trail left behind a sliding droplet.
                    if (p.state == 1) {
                        val startY = p.trailY * h
                        val steps = 9
                        for (i in 1..steps) {
                            val f = i.toFloat() / steps
                            val ty = cy - (cy - startY) * f
                            if (ty < startY) break
                            drawCircle(
                                color = fill.copy(alpha = 0.20f * (1f - f) * p.alpha),
                                radius = (r * 0.38f * (1f - f * 0.5f)).coerceAtLeast(0.6f),
                                center = Offset(cx + sin(p.phase * 3f) * r * 0.15f * f, ty)
                            )
                        }
                    }
                    val squash = if (p.state == 1) 1.3f else 1f // teardrop stretch while sliding
                    val bodyAlpha = p.alpha * (0.35f + 0.65f * grow)
                    drawOval(
                        color = fill.copy(alpha = (if (dark) 0.13f else 0.30f) * bodyAlpha),
                        topLeft = Offset(cx - r, cy - r * squash),
                        size = Size(r * 2f, r * 2f * squash)
                    )
                    // Refraction shade pooled at the bottom of the drop.
                    drawArc(
                        color = shade.copy(alpha = 0.30f * bodyAlpha),
                        startAngle = 20f,
                        sweepAngle = 140f,
                        useCenter = false,
                        topLeft = Offset(cx - r * 0.8f, cy - r * squash * 0.8f),
                        size = Size(r * 1.6f, r * 1.6f * squash),
                        style = Stroke(width = (r * 0.28f).coerceAtLeast(0.8f), cap = StrokeCap.Round)
                    )
                    drawOval(
                        color = rim.copy(alpha = (if (dark) 0.32f else 0.5f) * bodyAlpha),
                        topLeft = Offset(cx - r, cy - r * squash),
                        size = Size(r * 2f, r * 2f * squash),
                        style = Stroke(width = (w * 0.0011f).coerceAtLeast(0.7f))
                    )
                    // Specular highlight.
                    drawCircle(
                        color = Color.White.copy(alpha = (if (dark) 0.75f else 0.9f) * bodyAlpha),
                        radius = (r * 0.22f).coerceAtLeast(0.5f),
                        center = Offset(cx - r * 0.35f, cy - r * squash * 0.4f)
                    )
                }
            }
            BackgroundEffect.NONE -> Unit
        }
    }
}

// ---------------------------------------------------------------------------
// Settings UI
// ---------------------------------------------------------------------------

@Composable
fun BackgroundEffectsSection() {
    val context = LocalContext.current
    val prefs = remember { CustomizePrefs.prefs(context) }
    var showSheet by remember { mutableStateOf(false) }
    val effect = CustomizeRuntime.bgEffect
    val intensity = CustomizeRuntime.bgEffectIntensity

    fun setEffect(e: BackgroundEffect) {
        CustomizeRuntime.bgEffect = e
        prefs.edit { putString(CustomizePrefs.KEY_BG_EFFECT, e.name) }
    }

    ArrowPreference(
        title = stringResource(R.string.ambasu_effects_title),
        summary = if (effect == BackgroundEffect.NONE) stringResource(R.string.ambasu_effect_none)
        else "${stringResource(bgEffectLabelRes(effect))} · ${(intensity * 100).toInt()}%",
        startAction = { Icon(Icons.Filled.AutoAwesome, stringResource(R.string.ambasu_effects_title)) },
        onClick = { showSheet = true }
    )

    if (showSheet) {
        AmbaGlassSheet(
            show = true,
            title = stringResource(R.string.ambasu_effects_title),
            onDismissRequest = { showSheet = false }
        ) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                BackgroundEffect.entries.forEach { e ->
                    RadioButtonPreference(
                        title = stringResource(bgEffectLabelRes(e)),
                        summary = stringResource(bgEffectSummaryRes(e)),
                        selected = effect == e,
                        onClick = { setEffect(e) },
                        radioButtonLocation = RadioButtonLocation.End
                    )
                }

                if (effect != BackgroundEffect.NONE) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(bgEffectDotColor(effect))
                                    .border(
                                        width = 1.dp,
                                        color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.15f),
                                        shape = CircleShape
                                    )
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.ambasu_effects_intensity))
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "${(intensity * 100).toInt()}%",
                                color = MiuixTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = intensity,
                            onValueChange = { value ->
                                CustomizeRuntime.bgEffectIntensity = value
                                prefs.edit {
                                    putFloat(CustomizePrefs.KEY_BG_EFFECT_INTENSITY, value)
                                }
                            },
                            valueRange = 0f..1f,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = stringResource(R.string.ambasu_effects_intensity_summary),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                }
            }
        }
    }
}
