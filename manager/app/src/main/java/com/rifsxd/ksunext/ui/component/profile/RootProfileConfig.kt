@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.rifsxd.ksunext.ui.component.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.text.isDigitsOnly
import com.maxkeppeker.sheets.core.models.base.Header
import com.maxkeppeker.sheets.core.models.base.rememberUseCaseState
import com.maxkeppeler.sheets.input.InputDialog
import com.maxkeppeler.sheets.input.models.*
import com.maxkeppeler.sheets.list.ListDialog
import com.maxkeppeler.sheets.list.models.ListOption
import com.maxkeppeler.sheets.list.models.ListSelection
import com.rifsxd.ksunext.Natives
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.profile.Capabilities
import com.rifsxd.ksunext.profile.Groups
import com.rifsxd.ksunext.toRawFlags
import com.rifsxd.ksunext.toRootProfileFlags
import com.rifsxd.ksunext.ui.component.rememberCustomDialog
import com.rifsxd.ksunext.ui.util.isSepolicyValid
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun RootProfileConfig(
    modifier: Modifier = Modifier,
    fixedName: Boolean,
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

        OverlayDropdownPreference(
            items = listOf(
                stringResource(R.string.profile_namespace_inherited),
                stringResource(R.string.profile_namespace_global),
                stringResource(R.string.profile_namespace_individual),
            ),
            selectedIndex = when (profile.namespace) {
                Natives.Profile.Namespace.GLOBAL.ordinal -> 1
                Natives.Profile.Namespace.INDIVIDUAL.ordinal -> 2
                else -> 0
            },
            title = stringResource(R.string.profile_namespace),
            onSelectedIndexChange = { index ->
                onProfileChange(
                    profile.copy(
                        namespace = when (index) {
                            1 -> Natives.Profile.Namespace.GLOBAL.ordinal
                            2 -> Natives.Profile.Namespace.INDIVIDUAL.ordinal
                            else -> Natives.Profile.Namespace.INHERITED.ordinal
                        }
                    )
                )
            },
        )

        UidPanel(uid = profile.uid, label = "uid", onUidChange = {
            onProfileChange(
                profile.copy(
                    uid = it,
                    rootUseDefault = false
                )
            )
        })

        UidPanel(uid = profile.gid, label = "gid", onUidChange = {
            onProfileChange(
                profile.copy(
                    gid = it,
                    rootUseDefault = false
                )
            )
        })

        val selectedGroups = profile.groups.ifEmpty { listOf(0) }.let { e ->
            e.mapNotNull { g ->
                Groups.entries.find { it.gid == g }
            }
        }
        GroupsPanel(selectedGroups) {
            onProfileChange(
                profile.copy(
                    groups = it.map { group -> group.gid }.ifEmpty { listOf(0) },
                    rootUseDefault = false
                )
            )
        }

        val selectedCaps = profile.capabilities.mapNotNull { e ->
            Capabilities.entries.find { it.cap == e }
        }

        CapsPanel(selectedCaps) {
            onProfileChange(
                profile.copy(
                    capabilities = it.map { cap -> cap.cap },
                    rootUseDefault = false
                )
            )
        }

        RootProfileFlagPanel(
            enabled = true,
            selected = profile.flags.toRootProfileFlags(),
            onSelectionChange = {
                onProfileChange(
                    profile.copy(
                        flags = it.toRawFlags(),
                        rootUseDefault = false
                    )
                )
            }
        )

        SELinuxPanel(profile = profile, onSELinuxChange = { domain, rules ->
            onProfileChange(
                profile.copy(
                    context = domain,
                    rules = rules,
                    rootUseDefault = false
                )
            )
        })

    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupsPanel(selected: List<Groups>, closeSelection: (selection: Set<Groups>) -> Unit) {
    val selectGroupsDialog = rememberCustomDialog { dismiss: () -> Unit ->
        val groups = Groups.entries.toTypedArray().sortedWith(
            compareBy<Groups> { if (selected.contains(it)) 0 else 1 }
                .then(compareBy {
                    when (it) {
                        Groups.ROOT -> 0
                        Groups.SYSTEM -> 1
                        Groups.SHELL -> 2
                        else -> Int.MAX_VALUE
                    }
                })
                .then(compareBy { it.name })

        )
        val options = groups.map { value ->
            ListOption(
                titleText = value.display,
                subtitleText = value.desc,
                selected = selected.contains(value),
            )
        }

        val selection = HashSet(selected)
        ListDialog(
            state = rememberUseCaseState(visible = true, onFinishedRequest = {
                closeSelection(selection)
            }, onCloseRequest = {
                dismiss()
            }),
            header = Header.Default(
                title = stringResource(R.string.profile_groups),
            ),
            selection = ListSelection.Multiple(
                showCheckBoxes = true,
                options = options,
                maxChoices = 32, // Kernel only supports 32 groups at most
            ) { indecies, _ ->
                // Handle selection
                selection.clear()
                indecies.forEach { index ->
                    val group = groups[index]
                    selection.add(group)
                }
            }
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        onClick = { selectGroupsDialog.show() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Text(stringResource(R.string.profile_groups))
            FlowRow {
                selected.forEach { group ->
                    TextButton(
                        text = group.display,
                        onClick = { /*TODO*/ },
                        modifier = Modifier.padding(3.dp),
                        minWidth = 0.dp,
                        minHeight = 0.dp,
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.textButtonColors(
                            color = MiuixTheme.colorScheme.surfaceContainer,
                            textColor = MiuixTheme.colorScheme.onSurfaceContainer,
                        ),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CapsPanel(
    selected: Collection<Capabilities>,
    closeSelection: (selection: Set<Capabilities>) -> Unit
) {
    val selectCapabilitiesDialog = rememberCustomDialog { dismiss ->
        val caps = Capabilities.entries.toTypedArray().sortedWith(
            compareBy<Capabilities> { if (selected.contains(it)) 0 else 1 }
                .then(compareBy { it.name })
        )
        val options = caps.map { value ->
            ListOption(
                titleText = value.display,
                subtitleText = value.desc,
                selected = selected.contains(value),
            )
        }

        val selection = HashSet(selected)
        ListDialog(
            state = rememberUseCaseState(visible = true, onFinishedRequest = {
                closeSelection(selection)
            }, onCloseRequest = {
                dismiss()
            }),
            header = Header.Default(
                title = stringResource(R.string.profile_capabilities),
            ),
            selection = ListSelection.Multiple(
                showCheckBoxes = true,
                options = options
            ) { indecies, _ ->
                // Handle selection
                selection.clear()
                indecies.forEach { index ->
                    val group = caps[index]
                    selection.add(group)
                }
            }
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        onClick = { selectCapabilitiesDialog.show() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Text(stringResource(R.string.profile_capabilities))
            FlowRow {
                selected.forEach { group ->
                    TextButton(
                        text = group.display,
                        onClick = { /*TODO*/ },
                        modifier = Modifier.padding(3.dp),
                        minWidth = 0.dp,
                        minHeight = 0.dp,
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.textButtonColors(
                            color = MiuixTheme.colorScheme.surfaceContainer,
                            textColor = MiuixTheme.colorScheme.onSurfaceContainer,
                        ),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RootProfileFlagPanel(
    enabled: Boolean,
    selected: List<Natives.Profile.RootProfileFlag>,
    onSelectionChange: (flags: List<Natives.Profile.RootProfileFlag>) -> Unit
) {
    val selectFlagsDialog = rememberCustomDialog { dismiss ->
        val flags = Natives.Profile.RootProfileFlag.entries.toTypedArray().sortedBy { it.display }
        val options = flags.map { value ->
            ListOption(
                titleText = value.display,
                subtitleText = stringResource(value.desc),
                selected = selected.contains(value),
            )
        }

        val selection = HashSet(selected)
        ListDialog(
            state = rememberUseCaseState(visible = true, onFinishedRequest = {
                onSelectionChange(selection.toList())
            }, onCloseRequest = {
                dismiss()
            }),
            header = Header.Default(
                title = stringResource(R.string.profile_flags),
            ),
            selection = ListSelection.Multiple(
                showCheckBoxes = true,
                options = options
            ) { indecies, _ ->
                // Handle selection
                selection.clear()
                indecies.forEach { index ->
                    val flag = flags[index]
                    selection.add(flag)
                }
            }
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        onClick = { if (enabled) selectFlagsDialog.show() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Text(stringResource(R.string.profile_flags))
            FlowRow {
                selected.forEach { flag ->
                    TextButton(
                        text = flag.display,
                        onClick = { /*TODO*/ },
                        modifier = Modifier.padding(3.dp),
                        minWidth = 0.dp,
                        minHeight = 0.dp,
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.textButtonColors(
                            color = MiuixTheme.colorScheme.surfaceContainer,
                            textColor = MiuixTheme.colorScheme.onSurfaceContainer,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun UidPanel(uid: Int, label: String, onUidChange: (Int) -> Unit) {

    BasicComponent {
        var isError by remember {
            mutableStateOf(false)
        }
        var lastValidUid by remember {
            mutableIntStateOf(uid)
        }
        val keyboardController = LocalSoftwareKeyboardController.current

        val uidState = rememberTextFieldState(uid.toString())
        val currentUid by rememberUpdatedState(uid)
        val currentOnUidChange by rememberUpdatedState(onUidChange)
        LaunchedEffect(uidState) {
            snapshotFlow { uidState.text.toString() }.collect { text ->
                if (text == currentUid.toString()) {
                    return@collect
                }
                if (text.isEmpty()) {
                    currentOnUidChange(0)
                    uidState.setTextAndPlaceCursorAtEnd("0")
                    return@collect
                }
                val valid = isTextValidUid(text)

                val targetUid = if (valid) text.toInt() else lastValidUid
                if (valid) {
                    lastValidUid = text.toInt()
                }

                currentOnUidChange(targetUid)
                // Mirror the original controlled field: invalid or
                // non-canonical input snaps back to the accepted uid.
                if (uidState.text.toString() != targetUid.toString()) {
                    uidState.setTextAndPlaceCursorAtEnd(targetUid.toString())
                }

                isError = !valid
            }
        }
        LaunchedEffect(uid) {
            if (uidState.text.toString() != uid.toString()) {
                uidState.setTextAndPlaceCursorAtEnd(uid.toString())
            }
        }

        TextField(
            state = uidState,
            modifier = Modifier.fillMaxWidth(),
            label = label,
            colors = TextFieldDefaults.textFieldColors(
                borderColor = if (isError) {
                    MiuixTheme.colorScheme.error
                } else {
                    MiuixTheme.colorScheme.primary
                }
            ),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done
            ),
            onKeyboardAction = KeyboardActionHandler { keyboardController?.hide() },
            lineLimits = TextFieldLineLimits.SingleLine,
        )
    }
}

@Composable
private fun SELinuxPanel(
    profile: Natives.Profile,
    onSELinuxChange: (domain: String, rules: String) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val editSELinuxDialog = rememberCustomDialog { dismiss ->
        var domain by remember { mutableStateOf(profile.context) }
        var rules by remember { mutableStateOf(profile.rules) }

        val inputOptions = listOf(
            InputTextField(
                text = domain,
                header = InputHeader(
                    title = stringResource(id = R.string.profile_selinux_domain),
                ),
                type = InputTextFieldType.OUTLINED,
                required = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Next
                ),
                resultListener = {
                    domain = it ?: ""
                },
                validationListener = { value ->
                    // value can be a-zA-Z0-9_
                    val regex = Regex("^[a-z_]+:[a-z0-9_]+:[a-z0-9_]+(:[a-z0-9_]+)?$")
                    if (value?.matches(regex) == true) ValidationResult.Valid
                    else ValidationResult.Invalid(context.getString(R.string.profile_selinux_domain_invalid))
                }
            ),
            InputTextField(
                text = rules,
                header = InputHeader(
                    title = stringResource(id = R.string.profile_selinux_rules),
                ),
                type = InputTextFieldType.OUTLINED,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                ),
                singleLine = false,
                resultListener = {
                    rules = it ?: ""
                },
                validationListener = { value ->
                    if (isSepolicyValid(value)) ValidationResult.Valid
                    else ValidationResult.Invalid(context.getString(R.string.profile_selinux_rules_invalid))
                }
            )
        )

        InputDialog(
            state = rememberUseCaseState(visible = true,
                onFinishedRequest = {
                    onSELinuxChange(domain, rules)
                },
                onCloseRequest = {
                    dismiss()
                }),
            header = Header.Default(
                title = stringResource(R.string.profile_selinux_context),
            ),
            selection = InputSelection(
                input = inputOptions,
                onPositiveClick = { result ->
                    // Handle selection
                },
            )
        )
    }

    BasicComponent {
        Box(modifier = Modifier.fillMaxWidth()) {
            val contextState = rememberTextFieldState(profile.context)
            LaunchedEffect(profile.context) {
                if (contextState.text.toString() != profile.context) {
                    contextState.setTextAndPlaceCursorAtEnd(profile.context)
                }
            }
            TextField(
                state = contextState,
                modifier = Modifier.fillMaxWidth(),
                enabled = false,
                readOnly = true,
                label = stringResource(R.string.profile_selinux_context),
                lineLimits = TextFieldLineLimits.SingleLine,
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clickable {
                        editSELinuxDialog.show()
                    }
            )
        }
    }
}

@Preview
@Composable
private fun RootProfileConfigPreview() {
    var profile by remember { mutableStateOf(Natives.Profile("")) }
    RootProfileConfig(fixedName = true, profile = profile) {
        profile = it
    }
}

private fun isTextValidUid(text: String): Boolean {
    return text.isNotEmpty() && text.isDigitsOnly() && text.toInt() >= 0
}
