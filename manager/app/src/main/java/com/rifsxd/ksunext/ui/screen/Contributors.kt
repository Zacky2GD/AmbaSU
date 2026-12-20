package com.rifsxd.ksunext.ui.screen

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Send
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.dropUnlessResumed
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import com.rifsxd.ksunext.BuildConfig
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.LocalNavBarEnabled
import com.rifsxd.ksunext.ui.LocalScrollState
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

// AmbaSU About: beta note + community links + upstream credits (public beta).
const val AMBASU_GITHUB_URL = "https://github.com/Zacky2GD/AmbaSU"
const val AMBASU_ISSUES_URL = "https://github.com/Zacky2GD/AmbaSU/issues"
const val AMBASU_TELEGRAM_URL = "https://t.me/z4ckyzz"
const val KERNELSU_NEXT_URL = "https://github.com/KernelSU-Next/KernelSU-Next"
const val MIUIX_URL = "https://github.com/compose-miuix-ui/miuix"
const val LSPOSED_URL = "https://github.com/LSPosed/LSPosed"

fun openAmbaUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}

@Destination<RootGraph>
@Composable
fun ContributorsScreen(navigator: DestinationsNavigator) {
    val scrollBehavior = MiuixScrollBehavior()
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme

    val scrollState = LocalScrollState.current
    val navBarEnabled = LocalNavBarEnabled.current
    val isNavBarHidden = (scrollState?.isScrollingDown?.value ?: false) || (navBarEnabled?.value == false)
    val navBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
        if (isNavBarHidden) 0.dp else 112.dp

    Scaffold(
        topBar = {
            TopAppBar(
                title = stringResource(R.string.ambasu_about_title),
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    IconButton(onClick = dropUnlessResumed { navigator.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal
        )
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(bottom = navBarPadding)
        ) {
            // App identity + version (merged from the old upstream About)
            com.rifsxd.ksunext.ui.component.HyperOsCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        modifier = Modifier.size(48.dp),
                        color = colorResource(id = R.color.ic_launcher_background),
                        shape = CircleShape
                    ) {
                        Image(
                            painter = painterResource(id = R.mipmap.ic_launcher_foreground),
                            contentDescription = null,
                            modifier = Modifier.scale(1.5f)
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(
                            text = com.rifsxd.ksunext.ui.customize.LocalCustomAppName.current,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 18.sp,
                            color = scheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.home_manager_version) +
                                " " + BuildConfig.VERSION_NAME +
                                " (" + BuildConfig.VERSION_CODE + ")",
                            fontSize = 13.sp,
                            color = scheme.onSurface.copy(alpha = 0.6f)
                        )
                        // AmbaSU26: which theme variant this APK carries.
                        Text(
                            text = stringResource(R.string.ambasu_theme_variant),
                            fontSize = 12.sp,
                            color = scheme.primary
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Public beta note
            com.rifsxd.ksunext.ui.component.HyperOsCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.ambasu_contributors_beta),
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = scheme.primary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.ambasu_contributors_beta_note),
                        fontSize = 14.sp,
                        color = scheme.onSurface.copy(alpha = 0.72f)
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Community links
            com.rifsxd.ksunext.ui.component.HyperOsCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    LinkRow(
                        icon = { Icon(Icons.Filled.BugReport, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(22.dp)) },
                        title = stringResource(R.string.ambasu_github_issues_title),
                        summary = stringResource(R.string.ambasu_github_issues_summary),
                        onClick = { openAmbaUrl(context, AMBASU_ISSUES_URL) }
                    )
                    LinkRow(
                        icon = { Icon(Icons.Filled.Code, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(22.dp)) },
                        title = stringResource(R.string.ambasu_contributors_source),
                        summary = "github.com/Zacky2GD/AmbaSU",
                        onClick = { openAmbaUrl(context, AMBASU_GITHUB_URL) }
                    )
                    LinkRow(
                        icon = { Icon(Icons.Filled.Send, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(22.dp)) },
                        title = stringResource(R.string.ambasu_telegram_title),
                        summary = stringResource(R.string.ambasu_telegram_summary),
                        onClick = { openAmbaUrl(context, AMBASU_TELEGRAM_URL) }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Upstream credits
            com.rifsxd.ksunext.ui.component.HyperOsCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.ambasu_contributors_upstream_title),
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = scheme.onSurface
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.ambasu_contributors_upstream_desc),
                        fontSize = 14.sp,
                        color = scheme.onSurface.copy(alpha = 0.72f)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.ambasu_contributors_kernelsu),
                        fontSize = 15.sp,
                        color = scheme.primary,
                        modifier = Modifier.clickable { openAmbaUrl(context, KERNELSU_NEXT_URL) }
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.ambasu_contributors_miuix),
                        fontSize = 15.sp,
                        color = scheme.primary,
                        modifier = Modifier.clickable { openAmbaUrl(context, MIUIX_URL) }
                    )
                    Spacer(Modifier.height(10.dp))
                    // AmbaSU23: LSPosed credit for merged theme and fixes.
                    Text(
                        text = stringResource(R.string.ambasu_lsposed_credit),
                        fontSize = 14.sp,
                        color = scheme.onSurface.copy(alpha = 0.72f),
                        modifier = Modifier.clickable { openAmbaUrl(context, LSPOSED_URL) }
                    )
                }
            }
        }
    }
}

@Composable
private fun LinkRow(
    icon: @Composable () -> Unit,
    title: String,
    summary: String,
    onClick: () -> Unit
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                .background(scheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) { icon() }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(text = title, fontSize = 16.sp, color = scheme.onSurface)
            Text(
                text = summary,
                fontSize = 13.sp,
                color = scheme.onSurface.copy(alpha = 0.6f)
            )
        }
    }
}
