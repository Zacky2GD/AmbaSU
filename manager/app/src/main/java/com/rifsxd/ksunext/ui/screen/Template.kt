package com.rifsxd.ksunext.ui.screen

import android.content.ClipData
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.Sync
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import com.rifsxd.ksunext.ui.LocalNavBarEnabled
import com.rifsxd.ksunext.ui.LocalScrollState
import com.rifsxd.ksunext.ui.rememberScrollConnection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dergoogler.mmrl.ui.component.LabelItem
import com.dergoogler.mmrl.ui.component.LabelItemDefaults
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.generated.destinations.TemplateEditorScreenDestination
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import com.ramcosta.composedestinations.result.ResultRecipient
import com.ramcosta.composedestinations.result.getOr
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.viewmodel.TemplateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * @author weishu
 * @date 2023/10/20.
 */

@Destination<RootGraph>
@Composable
fun AppProfileTemplateScreen(
    navigator: DestinationsNavigator,
    resultRecipient: ResultRecipient<TemplateEditorScreenDestination, Boolean>
) {
    val viewModel = viewModel<TemplateViewModel>()
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    // Bottom bar scroll tracking
    val bottomBarScrollState = LocalScrollState.current
    val bottomBarScrollConnection = if (bottomBarScrollState != null) {
        rememberScrollConnection(
            isScrollingDown = bottomBarScrollState.isScrollingDown,
            scrollOffset = bottomBarScrollState.scrollOffset,
            previousScrollOffset = bottomBarScrollState.previousScrollOffset,
            threshold = 30f
        )
    } else null

    LaunchedEffect(Unit) {
        if (viewModel.templateList.isEmpty()) {
            viewModel.fetchTemplates()
        }
    }

    // handle result from TemplateEditorScreen, refresh if needed
    resultRecipient.onNavResult { result ->
        if (result.getOr { false }) {
            scope.launch { viewModel.fetchTemplates() }
        }
    }

    val listState = rememberLazyListState()

    val scrollStateOuter = LocalScrollState.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    Scaffold(
        topBar = {
            val clipboard = LocalClipboard.current
            val context = LocalContext.current
            val showToast = fun(msg: String) {
                scope.launch(Dispatchers.Main) {
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
                    TopBar(
                        onBack = dropUnlessResumed { navigator.popBackStack() },
                
                        onImport = {
                            scope.launch {
                                clipboard.getClipEntry()?.clipData?.getItemAt(0)?.text?.toString()?.let {
                                    if (it.isEmpty()) {
                                        showToast(context.getString(R.string.app_profile_template_import_empty))
                                        return@let
                                    }
                                    viewModel.importTemplates(
                                        it, {
                                            showToast(context.getString(R.string.app_profile_template_import_success))
                                            viewModel.fetchTemplates(false)
                                        },
                                        showToast
                                    )
                                }
                            }
                        },
                        onExport = {
                            scope.launch {
                                viewModel.exportTemplates(
                                    {
                                        showToast(context.getString(R.string.app_profile_template_export_empty))
                                    },
                                    {
                                        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("template", it))) }
                                    }
                                )


                            }
                        },
                        onCreate = {
                            navigator.navigate(
                                TemplateEditorScreenDestination(
                                    TemplateViewModel.TemplateInfo(),
                                    false
                                )
                            )
                        },
                        scrollBehavior = scrollBehavior
                    )
        },
        floatingActionButton = {},
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    ) { innerPadding ->
        PullToRefresh(
            modifier = Modifier.padding(innerPadding),
            isRefreshing = viewModel.isRefreshing,
            onRefresh = {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                scope.launch { viewModel.fetchTemplates(true) }
            },
            topAppBarScrollBehavior = scrollBehavior,
        ) {
            val scrollState = LocalScrollState.current
            val navBarEnabled = LocalNavBarEnabled.current
            val isNavBarHidden = (scrollState?.isScrollingDown?.value ?: false) || (navBarEnabled?.value == false)
            val navBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (isNavBarHidden) 0.dp else if (com.rifsxd.ksunext.ui.customize.MusicPlayer.hasQueue) 160.dp else 112.dp

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .let { modifier ->
                        if (bottomBarScrollConnection != null) {
                            modifier.nestedScroll(bottomBarScrollConnection)
                        } else {
                            modifier
                        }
                    },
                contentPadding = PaddingValues(
                    bottom = 16.dp + navBarPadding
                )
            ) {
                items(viewModel.templateList, key = { it.id }) { app ->
                    TemplateItem(navigator, app)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TemplateItem(
    navigator: DestinationsNavigator,
    template: TemplateViewModel.TemplateInfo
) {
    BasicComponent(
        onClick = {
            navigator.navigate(TemplateEditorScreenDestination(template, !template.local))
        },
    ) {
        Text(
            text = template.name,
            style = MiuixTheme.textStyles.title4,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "${template.id}${if (template.author.isEmpty()) "" else "@${template.author}"}",
            style = MiuixTheme.textStyles.body2,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
        )
        Text(template.description)

        Spacer(modifier = Modifier.height(4.dp))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LabelItem(
                text = "UID: ${template.uid}"
            )
            LabelItem(
                text = "GID: ${template.gid}",
                style = LabelItemDefaults.style.copy(
                    containerColor = MiuixTheme.colorScheme.secondaryContainer,
                    contentColor = MiuixTheme.colorScheme.onSecondaryContainer
                )
            )
            LabelItem(
                text = template.context,
                style = LabelItemDefaults.style.copy(
                    containerColor = MiuixTheme.colorScheme.secondaryContainer,
                    contentColor = MiuixTheme.colorScheme.onSecondaryContainer
                )
            )
            if (template.local) {
                LabelItem(
                    text = "local",
                    style = LabelItemDefaults.style.copy(
                        containerColor = MiuixTheme.colorScheme.secondaryContainer,
                        contentColor = MiuixTheme.colorScheme.onSecondaryContainer
                    )
                )
            } else {
                LabelItem(
                    text = "remote",
                    style = LabelItemDefaults.style.copy(
                        containerColor = MiuixTheme.colorScheme.tertiaryContainerVariant,
                        contentColor = MiuixTheme.colorScheme.onTertiaryContainer
                    )
                )
            }
        }
    }
}

@Composable
private fun TopBar(
    onBack: () -> Unit,
    onImport: () -> Unit = {},
    onExport: () -> Unit = {},
    onCreate: () -> Unit = {},
    scrollBehavior: ScrollBehavior? = null
) {
    SmallTopAppBar(
        title = stringResource(R.string.settings_profile_template),
        navigationIcon = {
            IconButton(
                onClick = onBack
            ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) }
        },
        actions = {
            IconButton(onClick = onCreate) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = stringResource(id = R.string.app_profile_template_create)
                )
            }

            var showDropdown by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = {
                    showDropdown = true
                }) {
                    Icon(
                        imageVector = Icons.Filled.ImportExport,
                        contentDescription = stringResource(id = R.string.app_profile_import_export)
                    )
                }

                com.rifsxd.ksunext.ui.customize.AmbaGlassListPopup(
                    show = showDropdown,
                    onDismissRequest = {
                        showDropdown = false
                    },
                ) {
                    ListPopupColumn {
                        BasicComponent(
                            title = stringResource(id = R.string.app_profile_import_from_clipboard),
                            onClick = {
                                onImport()
                                showDropdown = false
                            },
                        )
                        BasicComponent(
                            title = stringResource(id = R.string.app_profile_export_to_clipboard),
                            onClick = {
                                onExport()
                                showDropdown = false
                            },
                        )
                    }
                }
            }
        },
        scrollBehavior = scrollBehavior
    )
}