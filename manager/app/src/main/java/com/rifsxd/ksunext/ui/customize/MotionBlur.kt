package com.rifsxd.ksunext.ui.customize

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.os.PowerManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MotionPhotosOn
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.component.SwitchItem
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/**
 * AmbaSU35 motion blur EFFECT: full-screen camera-style smear along
 * global motion (scroll/fling/pan/page swipe), adjusted in
 * Customization > Effects > Motion blur. Proper on/off, default OFF.
 *
 * Surfaces: page transitions + fast list scrolling (MainActivity host),
 * nav slider travel (MergedBar), popup/sheet/dialog open-close
 * (PopupGlass wrappers, composing with the v28 uniform scrim blur -
 * the scrim itself is untouched). Crown Catcher is deferred: its
 * crowns already move on Canvas and a full-screen shader there would
 * smear the catcher too.
 *
 * Safety shape: settings/math live in MotionBlurCore (JVM-tested).
 * Master toggle OFF (or API < 33) composes no layer and no shader
 * at all. While ON, the layer stays attached with an identity
 * vector at rest (AmbaSU35 anti-flicker: never attach/detach the
 * render effect per motion frame). Shader creation is
 * runCatching-guarded; any failure falls back to crisp rendering,
 * never a crash. Radius is hard-capped and scaled down by the
 * frame-time guard when frames run long.
 */

private const val MOTION_BLUR_AGSL = """
uniform shader content;
uniform float2 blurVector;
uniform float2 size;
uniform float samples;
uniform float edgeAmount;

// Real motion blur: one-sided shutter accumulation. blurVector is
// the content velocity direction scaled to the full head-to-tail
// trail length. Ghost copies sit BEHIND the head (opposite the
// travel), which in sampling terms is fragCoord + vec * t for
// t in [0,1]: t=0 is the sharp bright head, t=1 the faded tail.
// No symmetric/uniform component: streaks run strictly along the
// velocity vector, object stays recognizable at the head.
half4 main(float2 fragCoord) {
    // AmbaSU35 identity fast path: the layer stays attached at
    // rest (no renderEffect attach/detach flicker); a zero vector
    // is a single-sample pass-through.
    if (dot(blurVector, blurVector) < 0.01) {
        return content.eval(fragCoord);
    }
    float2 uv = fragCoord / max(size, float2(1.0));
    float2 centered = (uv - 0.5) * 2.0;
    float r2 = clamp(dot(centered, centered) * 0.5, 0.0, 1.0);
    float edgeFactor = (1.0 - edgeAmount * 0.15) + edgeAmount * 0.9 * r2;
    float2 vec = blurVector * edgeFactor;
    int count = int(clamp(samples, 5.0, 25.0));
    half4 sum = half4(0.0);
    float weightSum = 0.0;
    for (int i = 0; i < 25; i++) {
        if (i >= count) break;
        float t = count > 1 ? float(i) / float(count - 1) : 0.0;
        // Bright head, exponentially fading tail (shutter trail).
        float w = 1.6 * exp(-1.8 * t) + 0.18;
        float2 p = clamp(fragCoord + vec * t, float2(0.5), max(size - 0.5, float2(0.5)));
        sum += content.eval(p) * half(w);
        weightSum += w;
    }
    return sum / half(weightSum);
}
"""

/** Battery-saver / low-RAM / frame-time guards, read by every surface. */
object MotionBlurGuard {
    var powerSave by mutableStateOf(false)
        private set
    var lowRam by mutableStateOf(false)
        private set
    var frameScale by mutableFloatStateOf(1f)
        private set

    private var receiverRegistered = false

    val lowRamScale: Float get() = if (lowRam) 0.5f else 1f

    fun init(context: Context) {
        val app = context.applicationContext
        runCatching {
            val pm = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
            powerSave = pm?.isPowerSaveMode == true
            val am = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            lowRam = am?.isLowRamDevice == true
            if (!receiverRegistered) {
                receiverRegistered = true
                app.registerReceiver(
                    object : BroadcastReceiver() {
                        override fun onReceive(c: Context, intent: Intent) {
                            powerSave = (c.getSystemService(Context.POWER_SERVICE)
                                as? PowerManager)?.isPowerSaveMode == true
                        }
                    },
                    IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                )
            }
        }
    }

    fun updateFrameScale(avgFrameMs: Float) {
        // Rate-limited: trail length must never jump between bursts.
        val next = motionBlurFrameScaleStep(frameScale, motionBlurFrameScale(avgFrameMs))
        if (next != frameScale) frameScale = next
    }
}

/**
 * AmbaSU36 numeric proof: live velocity/trail values written by the
 * host velocity sources (MainActivity) on every push, read by the
 * debug overlay + adjuster readout. Raw speed is recorded even
 * below the engage threshold, so a screenshot distinguishes
 * "no velocity arriving" from "velocity arrives, trail too short".
 */
object MotionBlurDebug {
    var rawSpeed by mutableFloatStateOf(0f)
        private set
    var velocityX by mutableFloatStateOf(0f)
        private set
    var velocityY by mutableFloatStateOf(0f)
        private set
    var trailPx by mutableFloatStateOf(0f)
        private set
    var source by mutableStateOf("-")
        private set
    var engaged by mutableStateOf(false)
        private set

    fun update(
        vx: Float, vy: Float, trail: Float, src: String, isEngaged: Boolean,
    ) {
        velocityX = motionBlurFinite(vx)
        velocityY = motionBlurFinite(vy)
        rawSpeed = kotlin.math.hypot(velocityX, velocityY)
        trailPx = motionBlurFinite(trail)
        source = src
        engaged = isEngaged
    }
}

/**
 * AmbaSU37 guaranteed-visible activation test: bumping [trigger]
 * makes the host inject a synthetic fast pan velocity, so toggling
 * motion blur ON (or tapping Test blur) streaks the whole screen
 * once, undeniably, even standing still.
 */
object MotionBlurPulse {
    var trigger by mutableStateOf(0)
        private set
    fun fire() { trigger++ }
}

/** Debug pill (outside the blurred host, so it stays readable). */
@Composable
fun MotionBlurDebugOverlay() {
    val settings = CustomizeRuntime.motionBlur
    if (!settings.debugReadout) return
    val density = LocalDensity.current.density
    Box(
        modifier = Modifier
            .padding(start = 12.dp, top = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = "MB vel ${MotionBlurDebug.rawSpeed.roundToInt()}px/s " +
                "(${MotionBlurDebug.velocityX.roundToInt()}," +
                "${MotionBlurDebug.velocityY.roundToInt()}) " +
                "trail ${MotionBlurDebug.trailPx.roundToInt()}px " +
                "src ${MotionBlurDebug.source} " +
                "eng ${if (MotionBlurDebug.engaged) 1 else 0} " +
                "fs ${"%.2f".format(MotionBlurGuard.frameScale)} " +
                "d ${"%.2f".format(density)}",
            color = Color.White,
        )
    }
}

/**
 * Frame-time sampler: short bursts (20 frames every 1.5s) while motion
 * blur is enabled, so idle cost stays near zero. Long average frames
 * shrink the radius via [MotionBlurGuard.frameScale].
 */
@Composable
fun MotionBlurFrameMonitor() {
    val enabled = CustomizeRuntime.motionBlur.enabled
    LaunchedEffect(enabled) {
        if (!enabled) {
            MotionBlurGuard.updateFrameScale(16f)
            return@LaunchedEffect
        }
        while (true) {
            var last = -1L
            var ema = 16f
            var samples = 0
            while (samples < 20) {
                withFrameMillis { frame ->
                    if (last > 0L) {
                        val delta = (frame - last).toFloat()
                        if (delta in 1f..100f) {
                            ema = ema * 0.8f + delta * 0.2f
                            samples++
                        }
                    }
                    last = frame
                }
            }
            MotionBlurGuard.updateFrameScale(ema)
            delay(1500)
        }
    }
}

/**
 * Raw directional-blur layer. [vector] is read inside the graphics
 * layer block, so per-frame velocity/progress updates invalidate the
 * layer without recomposing the surface.
 *
 * AmbaSU35 flicker fix: the render effect is attached ONCE and never
 * detached while this modifier is composed. v34 set
 * `renderEffect = null` whenever the vector hit zero and re-attached
 * it on the next motion frame; toggling a render effect on a
 * full-screen layer forces HWUI to reallocate the offscreen layer,
 * which dropped a frame - menu/content disappeared then reappeared.
 * At rest the shader runs its identity fast path (zero vector,
 * single sample), so staying attached is near-free and stable.
 * Uniforms are clamped finite so a NaN velocity can never blank
 * the layer. API < 33 or shader failure = plain modifier.
 */
@Composable
fun Modifier.motionBlurRaw(
    samples: Int = 13,
    edgeAmount: Float = 0f,
    vector: () -> Pair<Float, Float>,
): Modifier {
    if (Build.VERSION.SDK_INT < 33) return this
    val shader = remember {
        runCatching {
            RuntimeShader(MOTION_BLUR_AGSL).apply {
                // Valid identity uniforms from the first frame.
                setFloatUniform("blurVector", 0f, 0f)
                setFloatUniform("samples", 13f)
                setFloatUniform("edgeAmount", 0f)
                setFloatUniform("size", 1f, 1f)
            }
        }.getOrNull()
    } ?: return this
    // AmbaSU37 activation fix: v33-v36 kept ONE RenderEffect instance
    // and only mutated shader uniforms inside the graphicsLayer
    // block. Layer properties never changed (same effect object), so
    // HWUI never re-read the uniforms - the identity (0,0) uniforms
    // from init rendered forever and the option appeared to do
    // nothing on device. Proven Compose pattern (Android AGSL docs /
    // RenderEffect samples): assign a FRESH createRuntimeShaderEffect
    // when inputs change so the RenderNode effect actually updates.
    // Shader itself is remembered (no recompile); effect creation is
    // cheap and only happens when the quantized vector changes.
    val lastKey = remember { longArrayOf(Long.MIN_VALUE) }
    val lastEffect = remember {
        arrayOfNulls<androidx.compose.ui.graphics.RenderEffect>(1)
    }
    return this.graphicsLayer {
        val (rawX, rawY) = vector()
        val bx = motionBlurFinite(rawX).coerceIn(
            -MOTION_BLUR_MAX_TRAIL_PX, MOTION_BLUR_MAX_TRAIL_PX,
        )
        val by = motionBlurFinite(rawY).coerceIn(
            -MOTION_BLUR_MAX_TRAIL_PX, MOTION_BLUR_MAX_TRAIL_PX,
        )
        val s = samples.coerceIn(5, 25)
        val edge = motionBlurFinite(edgeAmount).coerceIn(0f, 1f)
        val w = size.width.coerceAtLeast(1f)
        val h = size.height.coerceAtLeast(1f)
        // Quantize to 0.5px steps: sub-pixel jitter must not churn
        // effect instances (flicker/perf), real motion always does.
        val key = ((bx * 2).roundToInt().toLong() shl 42) xor
            ((by * 2).roundToInt().toLong() shl 21) xor
            (s.toLong() shl 12) xor (edge * 100).roundToInt().toLong() xor
            w.roundToInt().toLong() xor (h.roundToInt().toLong() shl 32)
        if (key != lastKey[0] || lastEffect[0] == null) {
            lastKey[0] = key
            runCatching {
                shader.setFloatUniform("blurVector", bx, by)
                shader.setFloatUniform("samples", s.toFloat())
                shader.setFloatUniform("edgeAmount", edge)
                shader.setFloatUniform("size", w, h)
                lastEffect[0] =
                    AndroidRenderEffect.createRuntimeShaderEffect(shader, "content")
                        .asComposeRenderEffect()
            }
        }
        // Always attached (identity at rest): never toggle null.
        renderEffect = lastEffect[0]
    }
}

/**
 * Gated motion blur for one surface. Master toggle OFF (or API < 33)
 * returns the modifier untouched: no layer, no shader, zero cost.
 * AmbaSU35: while the master toggle is ON the layer stays attached
 * even when this surface's gate is closed (surface unchecked,
 * intensity 0, battery saver) - the vector is forced to identity
 * instead of removing the modifier, so gate flips (slider to zero,
 * battery saver toggling, popup open) can never change the modifier
 * chain and recreate the layer mid-frame (the disappear flicker).
 */
@Composable
fun Modifier.motionBlur(
    surface: MotionBlurSurface,
    edge: Boolean = false,
    vector: () -> Pair<Float, Float>,
): Modifier {
    val settings = CustomizeRuntime.motionBlur
    if (!motionBlurLayerAttached(settings, Build.VERSION.SDK_INT)) {
        return this
    }
    val apply = motionBlurShouldApply(
        settings, surface, Build.VERSION.SDK_INT, MotionBlurGuard.powerSave,
    )
    return motionBlurRaw(
        samples = settings.samples,
        edgeAmount = if (edge && settings.edgeFocus) settings.edgeAmount / 100f else 0f,
        vector = if (apply) vector else ({ 0f to 0f }),
    )
}

/**
 * Decaying 1 -> 0 progress for one-shot motions (route change, nav
 * selection, popup show/hide). The first composition never fires, so
 * entering a screen at rest stays crisp.
 */
@Composable
fun rememberMotionBlurDecay(
    key: Any?,
    durationMs: Int = 340,
    skipFirst: Boolean = true,
): State<Float> {
    val progress = remember { Animatable(0f) }
    var first by remember { mutableStateOf(skipFirst) }
    LaunchedEffect(key) {
        if (first) {
            first = false
            return@LaunchedEffect
        }
        progress.snapTo(1f)
        progress.animateTo(0f, tween(durationMs, easing = FastOutSlowInEasing))
    }
    return progress.asState()
}

// ---------------------------------------------------------------------------
// Customization UI (Effects category)
// ---------------------------------------------------------------------------

private fun MotionBlurPreset.labelRes(): Int = when (this) {
    MotionBlurPreset.SUBTLE -> R.string.ambasu_motion_blur_preset_subtle
    MotionBlurPreset.STRONG -> R.string.ambasu_motion_blur_preset_strong
    MotionBlurPreset.JEDAG -> R.string.ambasu_motion_blur_preset_jedag
}

@Composable
fun MotionBlurSection() {
    val context = LocalContext.current
    var showSheet by remember { mutableStateOf(false) }
    val settings = CustomizeRuntime.motionBlur

    fun update(next: MotionBlurSettings) = CustomizeRuntime.setMotionBlur(context, next)

    ArrowPreference(
        title = stringResource(R.string.ambasu_motion_blur),
        summary = if (!settings.enabled) {
            stringResource(R.string.ambasu_motion_blur_off)
        } else {
            stringResource(
                R.string.ambasu_motion_blur_on_value,
                settings.intensity,
                stringResource(
                    settings.detectPreset()?.labelRes()
                        ?: R.string.ambasu_motion_blur_preset_custom,
                ),
            )
        },
        startAction = {
            Icon(Icons.Filled.MotionPhotosOn, stringResource(R.string.ambasu_motion_blur))
        },
        onClick = { showSheet = true },
    )

    if (showSheet) {
        AmbaGlassSheet(
            show = true,
            title = stringResource(R.string.ambasu_motion_blur),
            onDismissRequest = { showSheet = false },
        ) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                MotionBlurPreview(settings)
                Text(
                    text = stringResource(R.string.ambasu_motion_blur_desc),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                if (Build.VERSION.SDK_INT < 33) {
                    Text(
                        text = stringResource(R.string.ambasu_motion_blur_unsupported),
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                } else if (settings.enabled && settings.batterySaverGuard &&
                    MotionBlurGuard.powerSave
                ) {
                    Text(
                        text = stringResource(R.string.ambasu_motion_blur_power_save),
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }

                SwitchItem(
                    icon = Icons.Filled.MotionPhotosOn,
                    title = stringResource(R.string.ambasu_motion_blur_enable),
                    summary = stringResource(R.string.ambasu_motion_blur_enable_summary),
                    checked = settings.enabled,
                ) {
                    update(settings.copy(enabled = it))
                    if (it) MotionBlurPulse.fire()
                }

                if (settings.enabled) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        TextButton(
                            text = stringResource(R.string.ambasu_motion_blur_test),
                            onClick = { MotionBlurPulse.fire() },
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.18f)),
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.ambasu_motion_blur_preset),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    MotionBlurPreset.entries.forEach { preset ->
                        val selected = settings.detectPreset() == preset
                        TextButton(
                            text = stringResource(preset.labelRes()),
                            onClick = { update(settings.withPreset(preset)) },
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (selected) {
                                        MiuixTheme.colorScheme.primary.copy(alpha = 0.18f)
                                    } else {
                                        MiuixTheme.colorScheme.surfaceContainerHigh
                                    },
                                ),
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                }

                MotionBlurSlider(
                    title = stringResource(R.string.ambasu_motion_blur_intensity),
                    valueText = "${settings.intensity}%",
                    summary = stringResource(R.string.ambasu_motion_blur_intensity_summary),
                    value = settings.intensity.toFloat(),
                    range = 0f..100f,
                ) { update(settings.copy(intensity = it.roundToInt().coerceIn(0, 100))) }

                MotionBlurSlider(
                    title = stringResource(R.string.ambasu_motion_blur_shutter),
                    valueText = "${settings.shutter}%",
                    summary = stringResource(R.string.ambasu_motion_blur_shutter_summary),
                    value = settings.shutter.toFloat(),
                    range = 0f..100f,
                ) { update(settings.copy(shutter = it.roundToInt().coerceIn(0, 100))) }

                MotionBlurSlider(
                    title = stringResource(R.string.ambasu_motion_blur_sensitivity),
                    valueText = "${settings.sensitivity}%",
                    summary = stringResource(R.string.ambasu_motion_blur_sensitivity_summary),
                    value = settings.sensitivity.toFloat(),
                    range = 0f..100f,
                ) { update(settings.copy(sensitivity = it.roundToInt().coerceIn(0, 100))) }

                MotionBlurSlider(
                    title = stringResource(R.string.ambasu_motion_blur_samples),
                    valueText = "${settings.samples}",
                    summary = stringResource(R.string.ambasu_motion_blur_samples_summary),
                    value = settings.samples.toFloat(),
                    range = 5f..25f,
                ) {
                    val v = it.roundToInt().coerceIn(5, 25)
                    update(settings.copy(samples = if (v % 2 == 0) v + 1 else v))
                }

                SwitchItem(
                    icon = null,
                    title = stringResource(R.string.ambasu_motion_blur_edge_focus),
                    summary = stringResource(R.string.ambasu_motion_blur_edge_focus_summary),
                    checked = settings.edgeFocus,
                ) { update(settings.copy(edgeFocus = it)) }

                if (settings.edgeFocus) {
                    MotionBlurSlider(
                        title = stringResource(R.string.ambasu_motion_blur_edge_amount),
                        valueText = "${settings.edgeAmount}%",
                        summary = null,
                        value = settings.edgeAmount.toFloat(),
                        range = 0f..100f,
                    ) { update(settings.copy(edgeAmount = it.roundToInt().coerceIn(0, 100))) }
                }

                SwitchItem(
                    icon = null,
                    title = stringResource(R.string.ambasu_motion_blur_debug),
                    summary = stringResource(R.string.ambasu_motion_blur_debug_summary),
                    checked = settings.debugReadout,
                ) { update(settings.copy(debugReadout = it)) }

                if (settings.debugReadout) {
                    Text(
                        text = "vel ${MotionBlurDebug.rawSpeed.roundToInt()}px/s " +
                            "trail ${MotionBlurDebug.trailPx.roundToInt()}px " +
                            "src ${MotionBlurDebug.source} " +
                            "engaged ${MotionBlurDebug.engaged}",
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }

                SwitchItem(
                    icon = null,
                    title = stringResource(R.string.ambasu_motion_blur_battery_guard),
                    summary = stringResource(R.string.ambasu_motion_blur_battery_guard_summary),
                    checked = settings.batterySaverGuard,
                ) { update(settings.copy(batterySaverGuard = it)) }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        text = stringResource(R.string.ambasu_motion_blur_reset),
                        onClick = {
                            update(settings.withPreset(MotionBlurPreset.STRONG))
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun MotionBlurSlider(
    title: String,
    valueText: String,
    summary: String?,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(title)
            Spacer(Modifier.weight(1f))
            Text(text = valueText, color = MiuixTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
        if (summary != null) {
            Text(
                text = summary,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

/**
 * Live preview: top row is a STATIC reference (crisp), below it the
 * same chips pan fast left/right inside the card with real shutter
 * trails at current settings. The pan stays inside the card bounds
 * (v33 panned the row off-card, leaving an empty dark box), and the
 * blur vector reads travel.value so the layer re-renders every
 * frame of the pan. Demonstrates the effect even while the master
 * toggle is off; real surfaces honor the toggle.
 */
@Composable
private fun MotionBlurPreview(settings: MotionBlurSettings) {
    val density = LocalDensity.current
    val travel = remember { Animatable(-1f) }
    var travelSign by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(Unit) {
        travel.snapTo(-1f)
        while (true) {
            travelSign = 1f
            travel.animateTo(1f, tween(520, easing = LinearEasing))
            delay(420)
            travelSign = -1f
            travel.animateTo(-1f, tween(520, easing = LinearEasing))
            delay(420)
        }
    }
    val scheme = MiuixTheme.colorScheme

    @Composable
    fun Chip(primary: Boolean) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(if (primary) scheme.primary else scheme.surfaceContainer)
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            Icon(
                Icons.Filled.WorkspacePremium,
                contentDescription = null,
                tint = if (primary) scheme.onPrimary else scheme.onSurface,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = CustomizeRuntime.displayName(),
                color = if (primary) scheme.onPrimary else scheme.onSurface,
                fontWeight = FontWeight.Bold,
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .height(168.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainerHigh),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            // Static reference row: crisp, no blur, for contrast.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip(primary = false)
                Spacer(Modifier.width(10.dp))
                Chip(primary = true)
            }
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(scheme.onSurfaceVariantSummary.copy(alpha = 0.35f)),
            )
            Spacer(Modifier.height(14.dp))
            // Moving row: pans inside the card, trails behind head.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .offset {
                        val rangePx = with(density) { 52.dp.toPx() }
                        IntOffset((travel.value * rangePx).roundToInt(), 0)
                    }
                    .motionBlurRaw(
                        samples = settings.samples,
                        edgeAmount = 0f,
                    ) {
                        // Reading travel.value subscribes the layer
                        // to every pan frame; velocity is the pan
                        // speed, zero during the rest pauses.
                        val pos = travel.value
                        val moving = travel.isRunning && pos > -1f && pos < 1f
                        motionBlurScreenVector(
                            settings = settings.copy(enabled = true),
                            velocityX = if (moving) 1400f * travelSign else 0f,
                            velocityY = 0f,
                            frameScale = MotionBlurGuard.frameScale,
                            lowRamScale = MotionBlurGuard.lowRamScale,
                            densityScale = motionBlurDensityScale(density.density),
                        )
                    },
            ) {
                Chip(primary = true)
                Spacer(Modifier.width(10.dp))
                Chip(primary = false)
            }
        }
        Text(
            text = stringResource(R.string.ambasu_motion_blur_preview),
            color = scheme.onSurfaceVariantSummary,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}
