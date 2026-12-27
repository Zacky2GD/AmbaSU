package com.rifsxd.ksunext.ui.customize

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * AmbaSU35 motion blur effect: pure settings + math (no Android / Compose
 * imports) so the whole decision surface is JVM-testable off-device.
 *
 * The renderer (MotionBlur.kt) is an AGSL directional blur sampled
 * along a blur vector. This file decides, for every surface, whether
 * the shader may run at all and how long the vector is:
 *
 *  - OFF (global toggle, surface unchecked, intensity 0, API < 33,
 *    battery saver with the guard on) means the modifier is never
 *    composed: no layer, no shader, zero cost, crisp UI.
 *  - Radius is hard-capped ([MOTION_BLUR_MAX_RADIUS_PX]) no matter
 *    the intensity or velocity, and scaled down by the frame-time
 *    guard when frames run long.
 */

enum class MotionBlurDirection { AUTO, HORIZONTAL, VERTICAL }

enum class MotionBlurSurface { TRANSITIONS, NAV, POPUPS, SCROLL }

/** Hard cap on the full head-to-tail trail length, in pixels. */
const val MOTION_BLUR_MAX_TRAIL_PX = 110f

/** Legacy name: the vector is a trail length now, not a radius. */
const val MOTION_BLUR_MAX_RADIUS_PX = MOTION_BLUR_MAX_TRAIL_PX

/** Velocity (px/s) at which the blur reaches ~full strength. */
const val MOTION_BLUR_FULL_VELOCITY = 1800f

/** Below this speed (px/s) scrolling stays crisp. */
const val MOTION_BLUR_SCROLL_THRESHOLD = 180f

enum class MotionBlurPreset { SUBTLE, STRONG, JEDAG }

data class MotionBlurSettings(
    /** Proper on/off, default OFF: never forced on (king ngocix 2026-12-27). */
    val enabled: Boolean = false,
    /** 0..100, as shown on the adjuster slider. */
    val intensity: Int = 40,
    /** Shutter/trail length 0..100: longer shutter = longer trails. */
    val shutter: Int = 40,
    /** Shader samples 5..25 (quality vs perf). */
    val samples: Int = 13,
    /** Edge-weighted blur: center sharper, edges smear more. */
    val edgeFocus: Boolean = true,
    val edgeAmount: Int = 55,
    /** Velocity sensitivity 0..100: higher = blur kicks in sooner. */
    val sensitivity: Int = 45,
    val direction: MotionBlurDirection = MotionBlurDirection.AUTO,
    val transitions: Boolean = true,
    val nav: Boolean = true,
    val popups: Boolean = true,
    val scroll: Boolean = true,
    /** Auto-disable while Android battery saver is on. */
    val batterySaverGuard: Boolean = true,
    /** AmbaSU36: numeric velocity/trail readout overlay. Default OFF. */
    val debugReadout: Boolean = false,
) {
    fun surfaceEnabled(surface: MotionBlurSurface): Boolean = when (surface) {
        MotionBlurSurface.TRANSITIONS -> transitions
        MotionBlurSurface.NAV -> nav
        MotionBlurSurface.POPUPS -> popups
        MotionBlurSurface.SCROLL -> scroll
    }

    /** Stable string map for prefs/profile persistence. */
    fun encode(): Map<String, String> = mapOf(
        "enabled" to enabled.toString(),
        "intensity" to intensity.coerceIn(0, 100).toString(),
        "direction" to direction.name,
        "transitions" to transitions.toString(),
        "nav" to nav.toString(),
        "popups" to popups.toString(),
        "scroll" to scroll.toString(),
        "battery_saver_guard" to batterySaverGuard.toString(),
        "shutter" to shutter.coerceIn(0, 100).toString(),
        "samples" to samples.coerceIn(5, 25).toString(),
        "edge_focus" to edgeFocus.toString(),
        "edge_amount" to edgeAmount.coerceIn(0, 100).toString(),
        "sensitivity" to sensitivity.coerceIn(0, 100).toString(),
        "debug_readout" to debugReadout.toString(),
    )

    companion object {
        val DEFAULT = MotionBlurSettings()

        /** Lenient decode: unknown/missing values fall back to defaults. */
        fun decode(map: Map<String, String?>): MotionBlurSettings {
            fun bool(key: String, fallback: Boolean): Boolean =
                map[key]?.toBooleanStrictOrNull() ?: fallback
            return MotionBlurSettings(
                enabled = bool("enabled", DEFAULT.enabled),
                intensity = (map["intensity"]?.toIntOrNull() ?: DEFAULT.intensity)
                    .coerceIn(0, 100),
                direction = MotionBlurDirection.entries
                    .firstOrNull { it.name == map["direction"] } ?: DEFAULT.direction,
                transitions = bool("transitions", DEFAULT.transitions),
                nav = bool("nav", DEFAULT.nav),
                popups = bool("popups", DEFAULT.popups),
                scroll = bool("scroll", DEFAULT.scroll),
                batterySaverGuard = bool("battery_saver_guard", DEFAULT.batterySaverGuard),
                shutter = (map["shutter"]?.toIntOrNull() ?: DEFAULT.shutter).coerceIn(0, 100),
                samples = (map["samples"]?.toIntOrNull() ?: DEFAULT.samples).coerceIn(5, 25),
                edgeFocus = bool("edge_focus", DEFAULT.edgeFocus),
                edgeAmount = (map["edge_amount"]?.toIntOrNull() ?: DEFAULT.edgeAmount)
                    .coerceIn(0, 100),
                sensitivity = (map["sensitivity"]?.toIntOrNull() ?: DEFAULT.sensitivity)
                    .coerceIn(0, 100),
                debugReadout = bool("debug_readout", DEFAULT.debugReadout),
            )
        }
    }
}

/**
 * Master gate. False means: do not compose the shader modifier at all.
 * RuntimeShader needs API 33; below that motion blur is a clean no-op.
 */
fun motionBlurShouldApply(
    settings: MotionBlurSettings,
    surface: MotionBlurSurface,
    sdkInt: Int,
    powerSaveMode: Boolean,
): Boolean =
    settings.enabled &&
        settings.intensity > 0 &&
        settings.surfaceEnabled(surface) &&
        sdkInt >= 33 &&
        !(settings.batterySaverGuard && powerSaveMode)

/**
 * AmbaSU35 flicker fix: while the master toggle is ON the shader
 * layer stays attached permanently (identity vector at rest).
 * Toggling renderEffect on/off on a full-screen layer at every
 * threshold crossing made content disappear/reappear for a frame
 * on device. Only the master toggle (or API < 33) removes the
 * layer; surface/intensity/battery-saver gates just zero the
 * vector inside the already-attached layer.
 */
fun motionBlurLayerAttached(settings: MotionBlurSettings, sdkInt: Int): Boolean =
    settings.enabled && sdkInt >= 33

/** Finite-or-fallback: NaN/Inf uniforms must never reach the shader. */
fun motionBlurFinite(value: Float, fallback: Float = 0f): Float =
    if (value.isFinite()) value else fallback

/**
 * Engage/disengage hysteresis for the velocity gate: engage at the
 * full threshold, stay engaged until speed falls below 55% of it,
 * so velocity hovering near the threshold cannot chatter the
 * effect on/off (visible flicker) during a scroll.
 */
class MotionBlurHysteresis(
    private val disengageRatio: Float = 0.55f,
) {
    var engaged: Boolean = false
        private set

    fun update(speed: Float, threshold: Float): Boolean {
        val s = motionBlurFinite(speed)
        val t = motionBlurFinite(threshold, 1f).coerceAtLeast(1f)
        engaged = if (engaged) s >= t * disengageRatio else s >= t
        return engaged
    }

    fun reset() {
        engaged = false
    }

    /** Threshold multiplier for the vector math while engaged. */
    val thresholdScale: Float get() = if (engaged) disengageRatio else 1f
}

/** Smoothstep 0..1, for continuous (pop-free) response ramps. */
fun motionBlurSmoothStep(edge0: Float, edge1: Float, x: Float): Float {
    if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Frame-time auto-reduce: long average frames shrink the radius so
 * the effect backs off instead of adding jank. 1f = full strength.
 */
fun motionBlurFrameScale(avgFrameMs: Float): Float = when {
    !avgFrameMs.isFinite() -> 1f
    avgFrameMs <= 20f -> 1f
    avgFrameMs <= 28f -> 0.65f
    avgFrameMs <= 40f -> 0.4f
    else -> 0.2f
}

/**
 * AmbaSU35: frame-scale changes are rate-limited so the auto-reduce
 * guard cannot make trail length jump (or oscillate) between
 * sampling bursts - another visible flicker source.
 */
fun motionBlurFrameScaleStep(
    current: Float,
    target: Float,
    maxStep: Float = 0.15f,
): Float {
    val c = motionBlurFinite(current, 1f).coerceIn(0f, 1f)
    val t = motionBlurFinite(target, 1f).coerceIn(0f, 1f)
    val step = motionBlurFinite(maxStep, 0.15f).coerceAtLeast(0f)
    return when {
        t > c -> minOf(c + step, t)
        t < c -> maxOf(c - step, t)
        else -> c
    }
}

/** Peak radius for an intensity, before velocity/frame scaling. */
fun motionBlurPeakRadiusPx(intensity: Int): Float {
    val i = intensity.coerceIn(0, 100)
    if (i <= 0) return 0f
    // Floor term: even 30% must streak visibly (~55px peak trail
    // before density scaling), 60% ~86px, 100% ~128px. AmbaSU36:
    // the cap is 192px so QHD+ density scaling has headroom.
    return 72f * (0.18f + 0.82f * i / 100f)
}

/**
 * Blur vector for a moving surface. [velocityX]/[velocityY] are px/s.
 * AUTO follows the velocity direction; HORIZONTAL/VERTICAL force the
 * axis (keeping the sign of travel, defaulting positive). Length is
 * intensity * velocity response, hard-capped, then frame-scaled.
 * Returns (0, 0) when the surface is effectively still.
 */
fun motionBlurVector(
    settings: MotionBlurSettings,
    velocityX: Float,
    velocityY: Float,
    frameScale: Float = 1f,
    lowRamScale: Float = 1f,
): Pair<Float, Float> {
    val vx = motionBlurFinite(velocityX)
    val vy = motionBlurFinite(velocityY)
    val speed = hypot(vx, vy)
    if (speed < 1f || settings.intensity <= 0) return 0f to 0f
    // sqrt response: visible early, saturates instead of exploding.
    // AmbaSU35: ramped in from zero (no 0 -> floor-length pop).
    val response = (0.35f + 0.65f * sqrt((speed / MOTION_BLUR_FULL_VELOCITY).coerceIn(0f, 1f))) *
        motionBlurSmoothStep(1f, 160f, speed)
    val length = (motionBlurPeakRadiusPx(settings.intensity) * response *
        motionBlurFinite(frameScale, 1f).coerceIn(0f, 1f) *
        motionBlurFinite(lowRamScale, 1f).coerceIn(0f, 1f))
        .coerceAtMost(MOTION_BLUR_MAX_RADIUS_PX)
    if (length < 0.4f) return 0f to 0f
    return when (settings.direction) {
        MotionBlurDirection.AUTO ->
            (vx / speed * length) to (vy / speed * length)
        MotionBlurDirection.HORIZONTAL ->
            (length * (sign(vx).takeIf { it != 0f } ?: 1f)) to 0f
        MotionBlurDirection.VERTICAL ->
            0f to (length * (sign(vy).takeIf { it != 0f } ?: 1f))
    }
}

/**
 * Blur vector for a decaying animation (page transition, nav slider,
 * popup open/close): [progress] runs 1 at peak motion to 0 at rest,
 * [signX]/[signY] give the travel direction. Direction mode still
 * applies: AUTO keeps the given axis, HORIZONTAL/VERTICAL force it.
 */
fun motionBlurDecayVector(
    settings: MotionBlurSettings,
    progress: Float,
    signX: Float,
    signY: Float,
    frameScale: Float = 1f,
    lowRamScale: Float = 1f,
): Pair<Float, Float> {
    val p = motionBlurFinite(progress).coerceIn(0f, 1f)
    if (p <= 0f || settings.intensity <= 0) return 0f to 0f
    // Ease the tail so the last frames settle crisp, not smeared.
    val eased = p * p * (3f - 2f * p)
    val length = (motionBlurPeakRadiusPx(settings.intensity) * 0.7f * eased *
        motionBlurFinite(frameScale, 1f).coerceIn(0f, 1f) *
        motionBlurFinite(lowRamScale, 1f).coerceIn(0f, 1f))
        .coerceAtMost(MOTION_BLUR_MAX_RADIUS_PX)
    if (length < 0.4f) return 0f to 0f
    val sx = sign(motionBlurFinite(signX))
    val sy = sign(motionBlurFinite(signY))
    return when (settings.direction) {
        MotionBlurDirection.AUTO -> when {
            sx != 0f && sy != 0f -> {
                val inv = 1f / hypot(sx, sy)
                (sx * inv * length) to (sy * inv * length)
            }
            sx != 0f -> (sx * length) to 0f
            sy != 0f -> 0f to (sy * length)
            else -> length to 0f
        }
        MotionBlurDirection.HORIZONTAL ->
            (length * (sx.takeIf { it != 0f } ?: 1f)) to 0f
        MotionBlurDirection.VERTICAL ->
            0f to (length * (sy.takeIf { it != 0f } ?: 1f))
    }
}

/** Scroll gate: only fast flings smear; slow reading scroll is crisp. */
fun motionBlurScrollVelocity(rawVelocityY: Float): Float =
    if (abs(rawVelocityY) < MOTION_BLUR_SCROLL_THRESHOLD) 0f else rawVelocityY

/** Preset values; applying one never flips the on/off toggle. */
fun MotionBlurSettings.withPreset(preset: MotionBlurPreset): MotionBlurSettings = when (preset) {
    MotionBlurPreset.SUBTLE -> copy(
        intensity = 20, shutter = 25, samples = 13,
        edgeFocus = true, edgeAmount = 35, sensitivity = 35,
    )
    MotionBlurPreset.STRONG -> copy(
        intensity = 40, shutter = 40, samples = 17,
        edgeFocus = true, edgeAmount = 55, sensitivity = 45,
    )
    MotionBlurPreset.JEDAG -> copy(
        intensity = 100, shutter = 100, samples = 25,
        edgeFocus = true, edgeAmount = 80, sensitivity = 80,
    )
}

/** Which preset the current values match, or null for custom. */
fun MotionBlurSettings.detectPreset(): MotionBlurPreset? =
    MotionBlurPreset.entries.firstOrNull { preset ->
        val p = withPreset(preset)
        intensity == p.intensity && shutter == p.shutter && samples == p.samples &&
            edgeFocus == p.edgeFocus && edgeAmount == p.edgeAmount &&
            sensitivity == p.sensitivity
    }

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)

/** Speed (px/s) below which the screen stays crisp, by sensitivity. */
fun motionBlurThresholdPx(sensitivity: Int): Float =
    lerp(420f, 90f, sensitivity.coerceIn(0, 100) / 100f)

/** Speed (px/s) at which blur reaches full strength, by sensitivity. */
fun motionBlurFullVelocityPx(sensitivity: Int): Float =
    lerp(3200f, 900f, sensitivity.coerceIn(0, 100) / 100f)

/**
 * Screen-space camera motion blur vector: whole content smears along
 * the global motion direction, peaks mid-motion, settles crisp at
 * rest. Shutter scales trail length; sensitivity moves the
 * threshold/full-strength speeds. Hard-capped, frame-scaled.
 */
/**
 * AmbaSU36 density scale: trail lengths were tuned in physical px
 * that read as ~9dp on a QHD+ panel (density ~3.5) - invisible.
 * Scale trails by density/2 (1x at mdpi-ish 2.0, 1.75x at 3.5,
 * capped 2x) so 30/30 clearly streaks on king ngocix's S23 Ultra.
 */
fun motionBlurDensityScale(density: Float): Float =
    (motionBlurFinite(density, 2f) / 2f).coerceIn(1f, 2f)

fun motionBlurScreenVector(
    settings: MotionBlurSettings,
    velocityX: Float,
    velocityY: Float,
    frameScale: Float = 1f,
    lowRamScale: Float = 1f,
    thresholdScale: Float = 1f,
    densityScale: Float = 1f,
): Pair<Float, Float> {
    val vx = motionBlurFinite(velocityX)
    val vy = motionBlurFinite(velocityY)
    val speed = hypot(vx, vy)
    // AmbaSU35 hysteresis: while engaged the caller passes 0.55 so
    // trails fade out well below the engage threshold instead of
    // chattering at it.
    val threshold = motionBlurThresholdPx(settings.sensitivity) *
        motionBlurFinite(thresholdScale, 1f).coerceIn(0.3f, 1f)
    if (speed < threshold || settings.intensity <= 0) return 0f to 0f
    val full = motionBlurFullVelocityPx(settings.sensitivity)
    val t = ((speed - threshold) / (full - threshold)).coerceIn(0f, 1f)
    // Floor response: once past threshold, trails are immediately
    // visible (normal scroll), then grow to full at fling speed.
    // AmbaSU35: the floor is ramped in with a smoothstep over the
    // first slice above threshold, so trail length is CONTINUOUS
    // at the crossing (v34 jumped 0 -> ~19px and back, which read
    // as flicker). At normal scroll speeds t is already past the
    // ramp, so v34 trail lengths are preserved.
    val response = (0.35f + 0.65f * sqrt(t)) *
        motionBlurSmoothStep(0f, 0.18f, t)
    // AmbaSU37 shutter-integration model (Wikipedia "Motion blur"):
    // the image integrates every position over the exposure, so
    // streak length = speed x shutter-open time. Shutter slider is
    // the open fraction of a 90ms exposure window (100% = full
    // window, 50% ~ 180-degree shutter = half the travel). Intensity
    // is an artistic strength multiplier on top. Temporal samples in
    // the shader integrate positions along the velocity over that
    // window (head = latest position, tail = earliest).
    val length = (motionBlurShutterTrailPx(speed, settings.shutter, settings.intensity) *
        response.coerceAtLeast(motionBlurSmoothStep(0f, 0.18f, t)) *
        motionBlurFinite(densityScale, 1f).coerceIn(1f, 2f) *
        motionBlurFinite(frameScale, 1f).coerceIn(0f, 1f) *
        motionBlurFinite(lowRamScale, 1f).coerceIn(0f, 1f))
        .coerceAtMost(MOTION_BLUR_MAX_RADIUS_PX)
    if (length < 0.4f) return 0f to 0f
    return (vx / speed * length) to (vy / speed * length)
}

/**
 * Edge-focus weight mirrored in the shader: [r2] is squared distance
 * from screen center (0 center, ~1 corner). Center stays sharper,
 * edges smear more. edgeAmount 0 = uniform.
 */
fun motionBlurEdgeFactor(edgeAmount: Int, r2: Float): Float {
    val e = edgeAmount.coerceIn(0, 100) / 100f
    return (1f - e * 0.15f) + e * 0.9f * r2.coerceIn(0f, 1f)
}

/**
 * AmbaSU37: streak length from shutter integration.
 * trail = speed(px/s) x shutterOpenSeconds x intensityFactor,
 * shutterOpenSeconds = (shutter/100) x 0.20s exposure window.
 * 50% shutter ~ 180-degree shutter (half the frame travel).
 */
fun motionBlurShutterTrailPx(speedPxPerSec: Float, shutter: Int, intensity: Int): Float {
    val speed = motionBlurFinite(speedPxPerSec).coerceAtLeast(0f)
    // AmbaSU38 tame: exposure window halved (was 0.20s, too aggressive on device).
    val openSeconds = shutter.coerceIn(0, 100) / 100f * 0.10f
    val intensityFactor = 0.3f + 0.7f * intensity.coerceIn(0, 100) / 100f
    return speed * openSeconds * intensityFactor
}

/** Trail settle time after motion stops, from shutter. */
fun motionBlurSettleMs(shutter: Int): Int =
    160 + shutter.coerceIn(0, 100) * 5
