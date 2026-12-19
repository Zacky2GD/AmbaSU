package com.rifsxd.ksunext.ui.component.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.rifsxd.ksunext.Natives
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.component.SwitchItem
import top.yukonga.miuix.kmp.basic.TextField

@Composable
fun AppProfileConfig(
    modifier: Modifier = Modifier,
    fixedName: Boolean,
    enabled: Boolean,
    profile: Natives.Profile,
    onProfileChange: (Natives.Profile) -> Unit,
) {
    Column(modifier = modifier) {
        if (!fixedName) {
            val nameState = rememberTextFieldState(profile.name)
            val currentProfile by rememberUpdatedState(profile)
            val currentOnProfileChange by rememberUpdatedState(onProfileChange)
            LaunchedEffect(nameState) {
                snapshotFlow { nameState.text.toString() }.collect { text ->
                    if (text != currentProfile.name) {
                        currentOnProfileChange(currentProfile.copy(name = text))
                    }
                }
            }
            LaunchedEffect(profile.name) {
                if (nameState.text.toString() != profile.name) {
                    nameState.setTextAndPlaceCursorAtEnd(profile.name)
                }
            }
            TextField(
                state = nameState,
                label = stringResource(R.string.profile_name),
                lineLimits = TextFieldLineLimits.SingleLine,
            )
        }

        SwitchItem(
            title = stringResource(R.string.profile_umount_modules),
            summary = stringResource(R.string.profile_umount_modules_summary),
            checked = if (enabled) {
                profile.umountModules
            } else {
                Natives.isDefaultUmountModules()
            },
            enabled = enabled,
            onCheckedChange = {
                onProfileChange(
                    profile.copy(
                        umountModules = it,
                        nonRootUseDefault = false
                    )
                )
            }
        )
    }
}

@Preview
@Composable
private fun AppProfileConfigPreview() {
    var profile by remember { mutableStateOf(Natives.Profile("")) }
    AppProfileConfig(fixedName = true, enabled = false, profile = profile) {
        profile = it
    }
}
