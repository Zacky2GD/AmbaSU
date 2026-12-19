package com.rifsxd.ksunext.ui.component.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReadMore
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material.icons.filled.Create
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.rifsxd.ksunext.Natives
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.util.listAppProfileTemplates
import com.rifsxd.ksunext.ui.util.setSepolicy
import com.rifsxd.ksunext.ui.viewmodel.getTemplateInfoById
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.TextField

/**
 * @author weishu
 * @date 2023/10/21.
 */
@Composable
fun TemplateConfig(
    profile: Natives.Profile,
    onViewTemplate: (id: String) -> Unit = {},
    onManageTemplate: () -> Unit = {},
    onProfileChange: (Natives.Profile) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var template by rememberSaveable {
        mutableStateOf(profile.rootTemplate ?: "")
    }
    val profileTemplates = listAppProfileTemplates()
    val noTemplates = profileTemplates.isEmpty()

    BasicComponent {
        Box(modifier = Modifier.fillMaxWidth()) {
            val displayValue = template.ifEmpty { "None" }
            val fieldState = rememberTextFieldState(displayValue)
            LaunchedEffect(displayValue) {
                if (fieldState.text.toString() != displayValue) {
                    fieldState.setTextAndPlaceCursorAtEnd(displayValue)
                }
            }
            TextField(
                state = fieldState,
                modifier = Modifier.fillMaxWidth(),
                enabled = false,
                readOnly = true,
                label = stringResource(R.string.profile_template),
                lineLimits = TextFieldLineLimits.SingleLine,
                trailingIcon = {
                    if (noTemplates) {
                        IconButton(
                            onClick = onManageTemplate
                        ) {
                            Icon(Icons.Filled.Create, null)
                        }
                    } else if (expanded) Icon(Icons.Filled.ArrowDropUp, null)
                    else Icon(Icons.Filled.ArrowDropDown, null)
                },
            )
            // Click overlay: the disabled field does not consume taps, this
            // layer opens the popup (disabled when there are no templates so
            // the Create button stays reachable).
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clickable(enabled = !noTemplates) { expanded = true }
            )
            com.rifsxd.ksunext.ui.customize.AmbaGlassListPopup(
                show = expanded,
                onDismissRequest = { expanded = false },
            ) {
                ListPopupColumn {
                    profileTemplates.forEach { tid ->
                        val templateInfo =
                            getTemplateInfoById(tid) ?: return@forEach
                        BasicComponent(
                            title = tid,
                            endActions = {
                                IconButton(onClick = {
                                    onViewTemplate(tid)
                                }) {
                                    Icon(Icons.AutoMirrored.Filled.ReadMore, null)
                                }
                            },
                            onClick = {
                                template = tid
                                if (setSepolicy(tid, templateInfo.rules.joinToString("\n"))) {
                                    onProfileChange(
                                        profile.copy(
                                            rootTemplate = tid,
                                            rootUseDefault = false,
                                            uid = templateInfo.uid,
                                            gid = templateInfo.gid,
                                            groups = templateInfo.groups,
                                            capabilities = templateInfo.capabilities,
                                            context = templateInfo.context,
                                            namespace = templateInfo.namespace,
                                        )
                                    )
                                }
                                expanded = false
                            },
                        )
                    }
                }
            }
        }
    }
}
