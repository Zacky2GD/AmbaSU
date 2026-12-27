package com.rifsxd.ksunext.ui.screen

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.component.HyperOsCard
import com.rifsxd.ksunext.ui.component.TonalIconChip
import com.rifsxd.ksunext.ui.util.BootProtectorStatus
import com.rifsxd.ksunext.ui.util.LogSeverity
import com.rifsxd.ksunext.ui.util.PreviewScenario
import com.rifsxd.ksunext.ui.util.SuspectDiagnosis
import com.rifsxd.ksunext.ui.util.logTranslator
import com.rifsxd.ksunext.ui.util.previewLogLines
import com.rifsxd.ksunext.ui.util.readBootLogLines
import com.rifsxd.ksunext.ui.util.restoreModuleSnapshot
import com.rifsxd.ksunext.ui.util.targetedDisable
import com.rifsxd.ksunext.ui.util.ackBootProtectorRescue
import com.rifsxd.ksunext.ui.util.buildDiagnosticsZip
import com.rifsxd.ksunext.ui.util.getBootProtectorStatus
import com.rifsxd.ksunext.ui.util.guideExcept
import com.rifsxd.ksunext.ui.util.guideKeep
import com.rifsxd.ksunext.ui.util.guideNext
import com.rifsxd.ksunext.ui.util.guideStart
import com.rifsxd.ksunext.ui.util.listProtectorModules
import com.rifsxd.ksunext.ui.util.previewConclusionStatus
import com.rifsxd.ksunext.ui.util.reboot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.DateFormat
import java.util.Date

/**
 * AmbaSU30: bootloop conclusion flow. When the protector rescued a boot
 * (or guided re-enable is mid-flight), opening AmbaSU shows a full-screen
 * wizard: detected -> what happened -> what can we do -> your plan.
 * Guided state lives in ksud, so the flow resumes across reboots and a
 * recurring bootloop blames the module that was trialing.
 */
object ConclusionState {
    var show by mutableStateOf(false)
    var preview by mutableStateOf(false)

    fun open() {
        preview = false
        show = true
    }

    fun openPreview() {
        preview = true
        show = true
    }

    fun close() {
        show = false
        preview = false
    }
}

private const val CONCLUSION_PAGES = 4

/** Always composed: auto-opens the wizard once per process when needed. */
@Composable
fun BootConclusionHost() {
    var checked by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!checked) {
            checked = true
            val status = getBootProtectorStatus()
            if (status.loaded && (status.rescuePending || status.guidedActive)) {
                ConclusionState.open()
            }
        }
    }
    if (ConclusionState.show) {
        BootConclusionWizard(preview = ConclusionState.preview)
    }
}

@Composable
private fun BootConclusionWizard(preview: Boolean) {
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()

    var status by remember { mutableStateOf<BootProtectorStatus?>(null) }
    var names by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var plan by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    var logLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var scenario by remember { mutableStateOf(PreviewScenario.HUNG) }

    LaunchedEffect(preview, scenario) {
        status = if (preview) {
            previewConclusionStatus(scenario)
        } else {
            getBootProtectorStatus()
        }
        names = listProtectorModules().associate { it.id to it.name }
        if (status?.guidedActive == true) plan = "guided"
    }

    val current = status
    val resumeAtPlan = current != null && current.guidedActive && !current.rescuePending
    val pagerState = rememberPagerState(
        initialPage = if (resumeAtPlan) 3 else 0,
        pageCount = { CONCLUSION_PAGES },
    )
    val page = pagerState.currentPage

    fun nameOf(id: String): String = names[id] ?: id

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val zip = buildDiagnosticsZip(context) ?: return@runCatching false
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        zip.inputStream().use { it.copyTo(output) }
                    } ?: return@runCatching false
                    true
                }.getOrDefault(false)
            }
            Toast.makeText(
                context,
                context.getString(
                    if (ok) R.string.ambasu_protector_export_done
                    else R.string.ambasu_protector_failed
                ),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    fun fail() {
        Toast.makeText(
            context,
            context.getString(R.string.ambasu_protector_failed),
            Toast.LENGTH_LONG,
        ).show()
    }

    // Guided queue: incident disabled set ordered by log evidence -
    // no-evidence modules first, strongest suspect last.
    val queue = remember(current) {
        val disabled = current?.incidentDisabled.orEmpty()
        val scores = current?.diagSuspects.orEmpty().associate { it.id to it.score }
        disabled.sortedBy { scores[it] ?: 0 }
    }
    val targetedIds = remember(current, plan) {
        when (plan) {
            "targeted1" -> listOfNotNull(current?.diagSuspects?.firstOrNull()?.id)
            "targeted2" -> current?.diagSuspects.orEmpty().take(2).map { it.id }
            else -> emptyList()
        }
    }
    val nextTrial = current?.guidedCurrent?.takeIf { it.isNotBlank() }
        ?: current?.guidedQueue?.firstOrNull()
        ?: queue.firstOrNull()

    fun runPlan() {
        if (preview) {
            ConclusionState.close()
            return
        }
        if (busy) return
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    when (plan) {
                        "guided" -> {
                            if (current?.guidedActive != true && !guideStart(queue)) {
                                false
                            } else {
                                guideNext() != null
                            }
                        }
                        "keep" -> guideKeep()
                        "except" -> guideExcept(current?.incidentSuspect.orEmpty()) != null
                        "targeted1", "targeted2" ->
                            targetedIds.isNotEmpty() && targetedDisable(targetedIds)
                        "restore" -> restoreModuleSnapshot() != null
                        else -> true
                    }
                }.getOrDefault(false)
            }
            busy = false
            if (!ok) {
                fail()
                return@launch
            }
            ConclusionState.close()
            if (plan in listOf("guided", "except", "targeted1", "targeted2", "restore")) {
                reboot()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.ambasu_conclusion_title),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onBackground,
                )
                Text(
                    text = stringResource(R.string.ambasu_conclusion_close),
                    fontSize = 15.sp,
                    color = scheme.onBackground.copy(alpha = 0.55f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { ConclusionState.close() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            if (preview) {
                Text(
                    text = stringResource(R.string.ambasu_conclusion_preview_badge),
                    fontSize = 13.sp,
                    color = scheme.primary,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                Row(
                    modifier = Modifier
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        PreviewScenario.HUNG to R.string.ambasu_conclusion_scenario_hung,
                        PreviewScenario.SELINUX to R.string.ambasu_conclusion_scenario_selinux,
                        PreviewScenario.NONE to R.string.ambasu_conclusion_scenario_none,
                    ).forEach { (sc, label) ->
                        val selected = scenario == sc
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (selected) scheme.primaryContainer
                                    else scheme.surfaceContainerHighest
                                )
                                .clickable { scenario = sc; plan = null }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = stringResource(label),
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = scheme.onSurface,
                            )
                        }
                    }
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { p ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (current == null) {
                        Text(
                            text = stringResource(R.string.ambasu_protector_unavailable),
                            fontSize = 15.sp,
                            color = scheme.onBackground.copy(alpha = 0.7f),
                        )
                    } else {
                        when (p) {
                            0 -> DetectedPage(current)
                            1 -> HappenedPage(current, ::nameOf)
                            2 -> OptionsPage(
                                current = current,
                                plan = plan,
                                onPlan = { chosen ->
                                    plan = chosen
                                    scope.launch { pagerState.animateScrollToPage(3) }
                                },
                                onExport = {
                                    exportLauncher.launch("ambasu-diagnostics.zip")
                                },
                                onLog = {
                                    scope.launch {
                                        logLines = if (preview) {
                                            previewLogLines(scenario)
                                        } else {
                                            readBootLogLines()
                                        }
                                        showLog = true
                                    }
                                },
                            )
                            else -> PlanPage(
                                current = current,
                                plan = plan,
                                queueSize = queue.size,
                                nameOf = ::nameOf,
                            )
                        }
                    }
                }
            }

            // Page dots
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(CONCLUSION_PAGES) { i ->
                    val active = i == page
                    val dotWidth by animateDpAsState(
                        targetValue = if (active) 22.dp else 7.dp,
                        animationSpec = spring(dampingRatio = 0.7f, stiffness = 300f),
                        label = "conclusionDot",
                    )
                    Box(
                        modifier = Modifier
                            .height(7.dp)
                            .width(dotWidth)
                            .clip(CircleShape)
                            .background(
                                if (active) scheme.primary
                                else scheme.onBackground.copy(alpha = 0.25f)
                            )
                    )
                    if (i < CONCLUSION_PAGES - 1) Spacer(Modifier.width(6.dp))
                }
            }

            // Back / Next / plan action
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (page > 0) {
                    Button(
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage(page - 1) }
                        },
                        colors = ButtonDefaults.buttonColors(
                            color = scheme.surfaceContainerHighest,
                            contentColor = scheme.onSurface,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.ambasu_conclusion_back))
                    }
                }
                if (page < CONCLUSION_PAGES - 1) {
                    Button(
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage(page + 1) }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.ambasu_conclusion_next))
                    }
                } else {
                    Button(
                        onClick = { runPlan() },
                        enabled = !busy && current != null,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = when (plan) {
                                "guided" -> if (nextTrial != null) {
                                    stringResource(
                                        R.string.ambasu_conclusion_start_trial,
                                        nameOf(nextTrial),
                                    )
                                } else {
                                    stringResource(R.string.ambasu_conclusion_finish)
                                }
                                "except", "targeted1", "targeted2", "restore" ->
                                    stringResource(R.string.ambasu_conclusion_reboot_now)
                                else -> stringResource(R.string.ambasu_conclusion_finish)
                            }
                        )
                    }
                }
            }
            if (page == CONCLUSION_PAGES - 1 && !preview) {
                Text(
                    text = stringResource(R.string.ambasu_conclusion_dont_show),
                    fontSize = 13.sp,
                    color = scheme.onBackground.copy(alpha = 0.55f),
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            scope.launch {
                                withContext(Dispatchers.IO) { ackBootProtectorRescue() }
                                ConclusionState.close()
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .padding(bottom = 10.dp),
                )
            }
        }
    }

    if (showLog) {
        LogViewerDialog(
            lines = logLines,
            names = names,
            moduleIds = current?.incidentDisabled.orEmpty(),
            onClose = { showLog = false },
        )
    }
}
@Composable
private fun PageTitle(icon: ImageVector, title: String, body: String? = null) {
    val scheme = MiuixTheme.colorScheme
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(scheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = scheme.onPrimaryContainer,
                modifier = Modifier.size(42.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = scheme.onBackground,
        )
        if (body != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = body,
                fontSize = 15.sp,
                color = scheme.onBackground.copy(alpha = 0.75f),
            )
        }
    }
}

@Composable
private fun InfoRow(icon: ImageVector, text: String) {
    val scheme = MiuixTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        TonalIconChip(icon, null)
        Spacer(Modifier.width(12.dp))
        Text(text = text, fontSize = 14.sp, color = scheme.onSurface)
    }
}

@Composable
private fun DetectedPage(status: BootProtectorStatus) {
    val context = LocalContext.current
    PageTitle(
        icon = Icons.Filled.Shield,
        title = stringResource(R.string.ambasu_conclusion_detected),
        body = stringResource(R.string.ambasu_conclusion_detected_body),
    )
    HyperOsCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            InfoRow(
                Icons.Filled.History,
                stringResource(
                    R.string.ambasu_conclusion_when,
                    formatConclusionEpoch(status.incidentEpoch, context),
                ),
            )
            InfoRow(
                Icons.Filled.RestartAlt,
                stringResource(
                    R.string.ambasu_conclusion_failed,
                    status.incidentFailed,
                ),
            )
            InfoRow(
                Icons.Filled.WarningAmber,
                stringResource(
                    if (status.incidentReason == "watchdog-timeout") {
                        R.string.ambasu_conclusion_reason_watchdog
                    } else {
                        R.string.ambasu_conclusion_reason_failed
                    }
                ),
            )
        }
    }
}

@Composable
private fun HappenedPage(status: BootProtectorStatus, nameOf: (String) -> String) {
    val scheme = MiuixTheme.colorScheme
    PageTitle(
        icon = Icons.Filled.HealthAndSafety,
        title = stringResource(R.string.ambasu_conclusion_happened),
    )
    HyperOsCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            InfoRow(
                Icons.Filled.Error,
                stringResource(
                    R.string.ambasu_conclusion_timeline_failed,
                    status.incidentFailed,
                ),
            )
            InfoRow(
                Icons.Filled.Shield,
                stringResource(R.string.ambasu_conclusion_timeline_trigger),
            )
            InfoRow(
                Icons.Filled.PauseCircle,
                stringResource(
                    R.string.ambasu_conclusion_timeline_action,
                    stringResource(
                        when (status.incidentAction) {
                            "new" -> R.string.ambasu_protector_action_new
                            "mount" -> R.string.ambasu_protector_action_mount
                            else -> R.string.ambasu_protector_action_all
                        }
                    ),
                ),
            )
            if (status.incidentMountFrom.isNotBlank() &&
                status.incidentMountFrom != status.incidentMountTo
            ) {
                InfoRow(
                    Icons.Filled.RestartAlt,
                    stringResource(
                        R.string.ambasu_conclusion_mount,
                        status.incidentMountFrom,
                        status.incidentMountTo,
                    ),
                )
            }
            if (status.incidentFellBack) {
                InfoRow(
                    Icons.Filled.WarningAmber,
                    stringResource(R.string.ambasu_protector_fell_back),
                )
            }
        }
    }
    SuspectsCard(status, nameOf)
    HyperOsCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(
                    R.string.ambasu_conclusion_disabled,
                    status.incidentDisabled.size,
                ),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            if (status.incidentDisabled.isEmpty()) {
                Text(
                    text = stringResource(R.string.ambasu_conclusion_none_disabled),
                    fontSize = 14.sp,
                    color = scheme.onSurface.copy(alpha = 0.75f),
                )
            }
            status.incidentDisabled.forEach { id ->
                val isSuspect = id == status.incidentSuspect
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 4.dp),
                ) {
                    TonalIconChip(
                        if (isSuspect) Icons.Filled.WarningAmber else Icons.Filled.Extension,
                        null,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = nameOf(id),
                            fontSize = 14.sp,
                            fontWeight = if (isSuspect) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSuspect) scheme.error else scheme.onSurface,
                        )
                        Text(
                            text = if (isSuspect) {
                                stringResource(R.string.ambasu_conclusion_suspect) +
                                    " - " + id
                            } else {
                                id
                            },
                            fontSize = 12.sp,
                            color = scheme.onSurface.copy(alpha = 0.6f),
                        )
                    }
                }
            }
            if (status.incidentSuspect.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.ambasu_conclusion_suspect_why),
                    fontSize = 13.sp,
                    color = scheme.onSurface.copy(alpha = 0.7f),
                )
            }
        }
    }
}

@Composable
private fun OptionCard(
    icon: ImageVector,
    title: String,
    risk: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    HyperOsCard(
        modifier = Modifier.fillMaxWidth(),
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TonalIconChip(icon, null)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = risk,
                    fontSize = 13.sp,
                    color = scheme.onSurface.copy(alpha = 0.7f),
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = scheme.primary,
                )
            }
        }
    }
}

@Composable
private fun OptionsPage(
    current: BootProtectorStatus,
    plan: String?,
    onPlan: (String) -> Unit,
    onExport: () -> Unit,
    onLog: () -> Unit,
) {
    PageTitle(
        icon = Icons.Filled.PlayArrow,
        title = stringResource(R.string.ambasu_conclusion_options),
    )
    val suspects = current.diagSuspects
    val top = suspects.firstOrNull()
    val second = suspects.getOrNull(1)
    // AmbaSU31: options are generated from the log diagnosis. Strong
    // evidence -> targeted disable is the recommended plan; no evidence
    // -> guided one-by-one stays the honest default.
    if (top != null && current.diagConfidence in listOf("high", "medium")) {
        OptionCard(
            icon = Icons.Filled.Error,
            title = stringResource(
                R.string.ambasu_conclusion_opt_targeted_one,
                top.id,
            ),
            risk = stringResource(
                R.string.ambasu_conclusion_opt_targeted_one_risk,
                top.id,
            ),
            selected = plan == "targeted1",
            onClick = { onPlan("targeted1") },
        )
        if (second != null && second.score >= 40) {
            OptionCard(
                icon = Icons.Filled.WarningAmber,
                title = stringResource(
                    R.string.ambasu_conclusion_opt_targeted_two,
                    top.id,
                    second.id,
                ),
                risk = stringResource(R.string.ambasu_conclusion_opt_targeted_two_risk),
                selected = plan == "targeted2",
                onClick = { onPlan("targeted2") },
            )
        }
    }
    if (current.incidentDisabled.isNotEmpty()) {
        OptionCard(
            icon = Icons.Filled.PlayArrow,
            title = stringResource(R.string.ambasu_conclusion_opt_guided),
            risk = stringResource(R.string.ambasu_conclusion_opt_guided_risk),
            selected = plan == "guided",
            onClick = { onPlan("guided") },
        )
        OptionCard(
            icon = Icons.Filled.PauseCircle,
            title = stringResource(R.string.ambasu_conclusion_opt_keep),
            risk = stringResource(R.string.ambasu_conclusion_opt_keep_risk),
            selected = plan == "keep",
            onClick = { onPlan("keep") },
        )
        OptionCard(
            icon = Icons.Filled.RestartAlt,
            title = stringResource(
                if (current.incidentSuspect.isNotBlank()) {
                    R.string.ambasu_conclusion_opt_except
                } else {
                    R.string.ambasu_conclusion_opt_all
                }
            ),
            risk = stringResource(R.string.ambasu_conclusion_opt_except_risk),
            selected = plan == "except",
            onClick = { onPlan("except") },
        )
    }
    if (current.snapshotEpoch > 0) {
        OptionCard(
            icon = Icons.Filled.History,
            title = stringResource(R.string.ambasu_conclusion_opt_restore),
            risk = stringResource(R.string.ambasu_conclusion_opt_restore_risk),
            selected = plan == "restore",
            onClick = { onPlan("restore") },
        )
    }
    OptionCard(
        icon = Icons.Filled.BugReport,
        title = stringResource(R.string.ambasu_conclusion_opt_export),
        risk = stringResource(R.string.ambasu_conclusion_opt_export_risk),
        selected = false,
        onClick = onExport,
    )
    OptionCard(
        icon = Icons.Filled.History,
        title = stringResource(R.string.ambasu_conclusion_opt_log),
        risk = stringResource(R.string.ambasu_conclusion_opt_log_risk),
        selected = false,
        onClick = onLog,
    )
}

@Composable
private fun PlanPage(
    current: BootProtectorStatus,
    plan: String?,
    queueSize: Int,
    nameOf: (String) -> String,
) {
    val scheme = MiuixTheme.colorScheme
    PageTitle(
        icon = Icons.Filled.CheckCircle,
        title = stringResource(R.string.ambasu_conclusion_done),
        body = when (plan) {
            "guided" -> stringResource(
                R.string.ambasu_conclusion_done_guided,
                if (current.guidedActive) {
                    current.guidedQueue.size +
                        if (current.guidedCurrent.isNotBlank()) 1 else 0
                } else {
                    queueSize
                },
            )
            "keep" -> stringResource(R.string.ambasu_conclusion_done_keep)
            "except" -> stringResource(R.string.ambasu_conclusion_done_except)
            "targeted1", "targeted2" ->
                stringResource(R.string.ambasu_conclusion_done_targeted)
            "restore" -> stringResource(R.string.ambasu_conclusion_done_restore)
            else -> stringResource(R.string.ambasu_conclusion_done_none)
        },
    )
    val okCount = current.guidedVerdicts.count { it.second == "ok" }
    val culpritCount = current.guidedVerdicts.count { it.second == "culprit" }
    val left = current.guidedQueue.size +
        if (current.guidedCurrent.isNotBlank()) 1 else 0
    if (current.guidedVerdicts.isNotEmpty() || current.guidedActive) {
        HyperOsCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = stringResource(
                        R.string.ambasu_conclusion_progress,
                        okCount,
                        culpritCount,
                        left,
                    ),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                current.guidedVerdicts.forEach { (id, verdict) ->
                    VerdictRow(nameOf(id), id, verdict)
                }
                if (current.guidedCurrent.isNotBlank()) {
                    VerdictRow(
                        nameOf(current.guidedCurrent),
                        current.guidedCurrent,
                        "current",
                    )
                }
                current.guidedQueue.forEach { id ->
                    VerdictRow(nameOf(id), id, "queued")
                }
            }
        }
    }
}

@Composable
private fun VerdictRow(name: String, id: String, verdict: String) {
    val scheme = MiuixTheme.colorScheme
    val (icon, labelRes, color) = when (verdict) {
        "ok" -> Triple(
            Icons.Filled.CheckCircle,
            R.string.ambasu_conclusion_verdict_ok,
            scheme.primary,
        )
        "culprit" -> Triple(
            Icons.Filled.Error,
            R.string.ambasu_conclusion_verdict_culprit,
            scheme.error,
        )
        "current" -> Triple(
            Icons.Filled.PlayArrow,
            R.string.ambasu_conclusion_verdict_current,
            scheme.onSurface,
        )
        else -> Triple(
            Icons.Filled.PauseCircle,
            R.string.ambasu_conclusion_verdict_queued,
            scheme.onSurface.copy(alpha = 0.6f),
        )
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 4.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = color)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(text = name, fontSize = 14.sp, color = scheme.onSurface)
            Text(
                text = stringResource(labelRes) + " - " + id,
                fontSize = 12.sp,
                color = scheme.onSurface.copy(alpha = 0.6f),
            )
        }
    }
}

private fun formatConclusionEpoch(epoch: Long, context: android.content.Context): String {
    if (epoch <= 0) return context.getString(R.string.ambasu_protector_never)
    return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        .format(Date(epoch * 1000))
}

/** AmbaSU31: ranked suspects with human evidence reasons from the log. */
@Composable
private fun SuspectsCard(status: BootProtectorStatus, nameOf: (String) -> String) {
    val scheme = MiuixTheme.colorScheme
    HyperOsCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.ambasu_conclusion_suspects_title),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(
                    when (status.diagConfidence) {
                        "high" -> R.string.ambasu_conclusion_confidence_high
                        "medium" -> R.string.ambasu_conclusion_confidence_medium
                        "low" -> R.string.ambasu_conclusion_confidence_low
                        else -> R.string.ambasu_conclusion_confidence_none
                    }
                ),
                fontSize = 13.sp,
                color = scheme.onSurface.copy(alpha = 0.7f),
            )
            if (status.diagHungStage.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        R.string.ambasu_conclusion_hung_stage,
                        status.diagHungStage,
                    ),
                    fontSize = 13.sp,
                    color = scheme.error,
                )
            }
            Spacer(Modifier.height(8.dp))
            if (status.diagSuspects.isEmpty()) {
                Text(
                    text = stringResource(R.string.ambasu_conclusion_no_culprit),
                    fontSize = 14.sp,
                    color = scheme.onSurface.copy(alpha = 0.75f),
                )
            }
            status.diagSuspects.forEachIndexed { index, suspect ->
                SuspectRow(index, suspect, nameOf)
            }
            if (status.targetedStatus == "confirmed" || status.targetedStatus == "failed") {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        if (status.targetedStatus == "confirmed") {
                            R.string.ambasu_log_targeted_confirmed
                        } else {
                            R.string.ambasu_log_targeted_failed
                        },
                        status.targetedTargets.joinToString(", ") { nameOf(it) },
                    ),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (status.targetedStatus == "confirmed") {
                        scheme.primary
                    } else {
                        scheme.error
                    },
                )
            }
        }
    }
}

@Composable
private fun SuspectRow(index: Int, suspect: SuspectDiagnosis, nameOf: (String) -> String) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier.padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        TonalIconChip(
            if (index == 0) Icons.Filled.Error else Icons.Filled.WarningAmber,
            null,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = nameOf(suspect.id) + " - " +
                    stringResource(R.string.ambasu_conclusion_score, suspect.score),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = if (index == 0) scheme.error else scheme.onSurface,
            )
            suspect.reasons.forEach { reason ->
                Text(
                    text = "- " + reasonText(reason),
                    fontSize = 13.sp,
                    color = scheme.onSurface.copy(alpha = 0.8f),
                )
            }
            if (suspect.quote.isNotBlank()) {
                Text(
                    text = suspect.quote,
                    fontSize = 11.sp,
                    color = scheme.onSurface.copy(alpha = 0.55f),
                )
            }
        }
    }
}

/** Machine reason code from ksud -> human sentence. */
@Composable
private fun reasonText(reason: String): String {
    val parts = reason.split(":")
    return when (parts[0]) {
        "hung" -> stringResource(R.string.ambasu_reason_hung, parts.getOrElse(1) { "" })
        "timeout" -> stringResource(
            R.string.ambasu_reason_timeout,
            parts.getOrElse(1) { "" },
            parts.getOrElse(2) { "" },
        )
        "exit" -> stringResource(
            R.string.ambasu_reason_exit,
            parts.getOrElse(1) { "" },
            parts.getOrElse(2) { "" },
        )
        "slow" -> stringResource(
            R.string.ambasu_reason_slow,
            parts.getOrElse(1) { "" },
            parts.getOrElse(2) { "" },
        )
        "denials" -> stringResource(
            R.string.ambasu_reason_denials,
            parts.getOrElse(1) { "" },
        )
        "stderr" -> stringResource(
            R.string.ambasu_reason_stderr,
            parts.getOrElse(1) { "" },
        )
        "mount-error" -> stringResource(R.string.ambasu_reason_mount_error)
        "recent" -> stringResource(R.string.ambasu_reason_recent)
        "freshest" -> stringResource(R.string.ambasu_reason_freshest)
        "guided-culprit" -> stringResource(R.string.ambasu_reason_guided_culprit)
        "last-running" -> stringResource(
            R.string.ambasu_reason_last_running,
            parts.getOrElse(1) { "" },
        )
        else -> reason
    }
}

/**
 * AmbaSU31 log viewer: Human (default) / Raw toggle, search, module
 * filter, severity highlighting, tap a human entry to expand its raw line.
 */
@Composable
private fun LogViewerDialog(
    lines: List<String>,
    names: Map<String, String>,
    moduleIds: List<String>,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme
    var human by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var moduleFilter by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(-1) }

    val translated = remember(lines, names) {
        val translator = logTranslator(context, names)
        lines.map { translator.translate(it) }
    }
    val visible = translated.withIndex().filter { (_, t) ->
        (moduleFilter.isEmpty() || t.module == moduleFilter ||
            t.raw.contains(moduleFilter)) &&
            (query.isBlank() || t.human.contains(query, true) ||
                t.raw.contains(query, true))
    }

    Dialog(onDismissRequest = onClose) {
        HyperOsCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = stringResource(R.string.ambasu_conclusion_log_title),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        true to R.string.ambasu_log_view_human,
                        false to R.string.ambasu_log_view_raw,
                    ).forEach { (isHuman, label) ->
                        val selected = human == isHuman
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (selected) scheme.primaryContainer
                                    else scheme.surfaceContainerHighest
                                )
                                .clickable { human = isHuman }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = stringResource(label),
                                fontSize = 13.sp,
                                fontWeight = if (selected) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Normal
                                },
                                color = scheme.onSurface,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(scheme.surfaceContainerHighest)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.ambasu_log_search_hint),
                            fontSize = 14.sp,
                            color = scheme.onSurface.copy(alpha = 0.5f),
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            fontSize = 14.sp,
                            color = scheme.onSurface,
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (moduleIds.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val filters = listOf("" to stringResource(R.string.ambasu_log_filter_all)) +
                            moduleIds.map { it to (names[it] ?: it) }
                        filters.forEach { (id, label) ->
                            val selected = moduleFilter == id
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        if (selected) scheme.primaryContainer
                                        else scheme.surfaceContainerHighest
                                    )
                                    .clickable { moduleFilter = id }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    color = scheme.onSurface,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .height(360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (visible.isEmpty()) {
                        Text(
                            text = if (lines.isEmpty()) {
                                stringResource(R.string.ambasu_conclusion_log_empty)
                            } else {
                                stringResource(R.string.ambasu_log_no_matches)
                            },
                            fontSize = 13.sp,
                            color = scheme.onSurface.copy(alpha = 0.7f),
                        )
                    }
                    visible.forEach { (index, t) ->
                        val color = when (t.severity) {
                            LogSeverity.ERROR -> scheme.error
                            LogSeverity.WARN -> scheme.onSurface
                            LogSeverity.INFO -> scheme.onSurface.copy(alpha = 0.85f)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (t.severity == LogSeverity.ERROR) {
                                        scheme.errorContainer.copy(alpha = 0.35f)
                                    } else {
                                        scheme.surfaceContainerHighest.copy(alpha = 0.5f)
                                    }
                                )
                                .clickable {
                                    expanded = if (expanded == index) -1 else index
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            if (human) {
                                Text(
                                    text = t.human,
                                    fontSize = 13.sp,
                                    color = if (t.recognized) {
                                        color
                                    } else {
                                        scheme.onSurface.copy(alpha = 0.55f)
                                    },
                                )
                                val meta = buildList {
                                    if (t.epoch > 0) {
                                        add(formatConclusionEpoch(t.epoch, context))
                                    }
                                    if (t.module.isNotBlank()) {
                                        add(names[t.module] ?: t.module)
                                    }
                                    if (!t.recognized) {
                                        add(
                                            context.getString(
                                                R.string.ambasu_log_unrecognized
                                            )
                                        )
                                    }
                                }.joinToString(" - ")
                                if (meta.isNotBlank()) {
                                    Text(
                                        text = meta,
                                        fontSize = 11.sp,
                                        color = scheme.onSurface.copy(alpha = 0.55f),
                                    )
                                }
                                if (expanded == index) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = t.raw,
                                        fontSize = 11.sp,
                                        color = scheme.onSurface.copy(alpha = 0.7f),
                                    )
                                }
                            } else {
                                Text(text = t.raw, fontSize = 11.sp, color = color)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.ambasu_conclusion_close))
                }
            }
        }
    }
}
