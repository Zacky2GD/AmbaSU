package com.rifsxd.ksunext.ui.customize

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Animation
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.rifsxd.ksunext.R
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.RadioButtonLocation
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/**
 * Transition customization: style presets + speed multiplier for screen
 * transitions (applied in MainActivity's NavHost transitions and the
 * bottom-bar show/hide animation). Sheets/dialogs follow the liquid-glass
 * toggle for their motion preset (Glass vs Default) since Miuix sheet
 * motions are fixed spring presets without a duration parameter.
 */

/** Base screen-transition duration at 1.0x speed. */
const val TRANSITION_BASE_MS = 300

/** Effective transition duration for the current speed setting. */
fun transitionDurationMs(): Int =
    (TRANSITION_BASE_MS / CustomizeRuntime.transitionSpeed).roundToInt().coerceIn(80, 900)

fun TransitionStyle.labelRes(): Int = when (this) {
    TransitionStyle.SLIDE -> R.string.ambasu_transition_slide
    TransitionStyle.FADE -> R.string.ambasu_transition_fade
    TransitionStyle.SCALE -> R.string.ambasu_transition_scale
    TransitionStyle.SHARED_AXIS -> R.string.ambasu_transition_shared_axis
    TransitionStyle.BLUR -> R.string.ambasu_transition_blur
}

fun TransitionStyle.summaryRes(): Int = when (this) {
    TransitionStyle.SLIDE -> R.string.ambasu_transition_slide_summary
    TransitionStyle.FADE -> R.string.ambasu_transition_fade_summary
    TransitionStyle.SCALE -> R.string.ambasu_transition_scale_summary
    TransitionStyle.SHARED_AXIS -> R.string.ambasu_transition_shared_axis_summary
    TransitionStyle.BLUR -> R.string.ambasu_transition_blur_summary
}

@Composable
fun TransitionsSection() {
    val context = LocalContext.current
    val prefs = remember { CustomizePrefs.prefs(context) }
    var showSheet by remember { mutableStateOf(false) }
    val style = CustomizeRuntime.transitionStyle
    val speed = CustomizeRuntime.transitionSpeed

    ArrowPreference(
        title = stringResource(R.string.ambasu_transitions),
        summary = stringResource(R.string.ambasu_transition_speed_value, stringResource(style.labelRes()), "%.2f".format(speed)),
        startAction = { Icon(Icons.Filled.Animation, stringResource(R.string.ambasu_transitions)) },
        onClick = { showSheet = true }
    )

    if (showSheet) {
        AmbaGlassSheet(
            show = true,
            title = stringResource(R.string.ambasu_transitions),
            onDismissRequest = { showSheet = false }
        ) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                TransitionStyle.entries.forEach { entry ->
                    RadioButtonPreference(
                        title = stringResource(entry.labelRes()),
                        summary = stringResource(entry.summaryRes()),
                        selected = style == entry,
                        onClick = {
                            CustomizeRuntime.transitionStyle = entry
                            prefs.edit { putString(CustomizePrefs.KEY_TRANSITION_STYLE, entry.name) }
                        },
                        radioButtonLocation = RadioButtonLocation.End
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.ambasu_transition_speed))
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "${"%.2f".format(speed)}x • ${transitionDurationMs()}ms",
                            color = MiuixTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = speed,
                        onValueChange = { v ->
                            val clamped = v.coerceIn(0.5f, 2f)
                            CustomizeRuntime.transitionSpeed = clamped
                            prefs.edit { putFloat(CustomizePrefs.KEY_TRANSITION_SPEED, clamped) }
                        },
                        valueRange = 0.5f..2f,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = stringResource(R.string.ambasu_transitions_summary),
                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                    )
                }
            }
        }
    }
}
