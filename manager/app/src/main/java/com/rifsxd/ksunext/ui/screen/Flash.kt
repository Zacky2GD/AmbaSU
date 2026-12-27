package com.rifsxd.ksunext.ui.screen

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Parcelable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.text.BidiFormatter
import androidx.lifecycle.compose.dropUnlessResumed
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import com.ramcosta.composedestinations.navigation.EmptyDestinationsNavigator
import com.rifsxd.ksunext.Natives
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.component.ConfirmResult
import com.rifsxd.ksunext.ui.component.KeyEventBlocker
import com.rifsxd.ksunext.ui.component.rememberConfirmDialog
import com.rifsxd.ksunext.ui.theme.GREEN
import com.rifsxd.ksunext.ui.theme.ORANGE
import com.rifsxd.ksunext.ui.theme.RED
import com.rifsxd.ksunext.ui.util.*
import com.rifsxd.ksunext.ui.util.module.ModuleSafetyScanner
import kotlinx.coroutines.CompletableDeferred
import androidx.compose.foundation.rememberScrollState as rememberSafetyScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.BufferedInputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.ZipInputStream

enum class FlashingStatus {
    FLASHING,
    SUCCESS,
    FAILED
}

fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

// Lets you flash modules sequentially when mutiple zipUris are selected
fun flashModulesSequentially(
    uris: List<Uri>,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit
): FlashResult {
    var needsReboot = false
    for (uri in uris) {
        flashModule(uri, onStdout, onStderr).apply {
            needsReboot = needsReboot || showReboot
            if (code != 0) {
                return FlashResult(code, err, needsReboot)
            }
        }
    }
    return FlashResult(0, "", needsReboot)
}

/**
 * @author weishu
 * @date 2023/1/1.
 */
@Composable
@Destination<RootGraph>
fun FlashScreen(
    navigator: DestinationsNavigator,
    flashIt: FlashIt
) {

    var text by rememberSaveable { mutableStateOf("") }
    var tempText: String
    val logContent = rememberSaveable { StringBuilder() }
    var showFloatAction by rememberSaveable { mutableStateOf(false) }

    val snackBarHost = LocalSnackbarHost.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val scrollBehavior = MiuixScrollBehavior()
    var flashing by rememberSaveable {
        mutableStateOf(FlashingStatus.FLASHING)
    }

    val context = LocalContext.current

    val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val developerOptionsEnabled = prefs.getBoolean("enable_developer_options", false)
    val softRebootAfterModuleFlash = prefs.getBoolean("soft_reboot_after_module_flash", false)

    val activity = context.findActivity()

    val view = LocalView.current
    DisposableEffect(flashing) {
        view.keepScreenOn = flashing == FlashingStatus.FLASHING
        onDispose {
            view.keepScreenOn = false
        }
    }

    BackHandler(enabled = flashing == FlashingStatus.FLASHING) {
        // Disable back button if flashing is running
    }

    BackHandler(enabled = flashing != FlashingStatus.FLASHING) {
        navigator.popBackStack()
    }

    val confirmDialog = rememberConfirmDialog()
    var confirmed by rememberSaveable { mutableStateOf(flashIt !is FlashIt.FlashModules && flashIt !is FlashIt.FlashAnyKernel) }
    var pendingFlashIt by rememberSaveable { mutableStateOf<FlashIt?>(null) }
    var hasFlashed by rememberSaveable { mutableStateOf(false) }

    // AmbaSU40: module safety warning (Cancel / View details / Install anyway)
    var safetyPrompt by remember {
        mutableStateOf<Pair<String, CompletableDeferred<Boolean>>?>(null)
    }
    var safetyDetails by remember { mutableStateOf<String?>(null) }
    safetyPrompt?.let { (content, deferred) ->
        AlertDialog(
            onDismissRequest = { safetyPrompt = null; deferred.complete(false) },
            title = { Text(stringResource(R.string.ambasu_safety_warning_title)) },
            text = {
                Text(
                    content,
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberSafetyScrollState())
                )
            },
            confirmButton = {
                TextButton(onClick = { safetyPrompt = null; deferred.complete(true) }) {
                    Text(stringResource(R.string.ambasu_safety_install_anyway))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { safetyDetails = content }) {
                        Text(stringResource(R.string.ambasu_safety_view_details))
                    }
                    TextButton(onClick = { safetyPrompt = null; deferred.complete(false) }) {
                        Text(stringResource(R.string.ambasu_safety_cancel))
                    }
                }
            }
        )
    }
    safetyDetails?.let { details ->
        AlertDialog(
            onDismissRequest = { safetyDetails = null },
            title = { Text(stringResource(R.string.ambasu_safety_details_title)) },
            text = {
                Text(
                    details,
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberSafetyScrollState())
                )
            },
            confirmButton = {
                TextButton(onClick = { safetyDetails = null }) {
                    Text(stringResource(R.string.ambasu_safety_cancel))
                }
            }
        )
    }

    LaunchedEffect(flashIt) {
        when {
            flashIt is FlashIt.FlashModules && !confirmed -> {
                val uris = flashIt.uris
                val modules = withContext(Dispatchers.IO) {
                    uris.map { uri -> uri.getModuleMetadata(context) }
                }
                val moduleDetails = modules.mapIndexed { index, module ->
                    buildString {
                        append("${index + 1}. ${module.fileName}\n")
                        append("- ${context.getString(R.string.module_id)}: ${module.id}\n")
                        append("- ${context.getString(R.string.module)}: ${module.name}\n")
                        append("- ${context.getString(R.string.module_version)}: ${module.version}\n")
                        append("- ${context.getString(R.string.module_author)}: ${module.author}\n")
                    }
                }.joinToString("\n\n")
                // AmbaSU40: pre-install safety scan of every selected module.
                val safetyReports = withContext(Dispatchers.IO) {
                    val installedIds = runCatching {
                        org.json.JSONArray(listModules()).let { arr ->
                            (0 until arr.length()).mapNotNull {
                                arr.optJSONObject(it)?.optString("id")?.takeIf { id -> id.isNotEmpty() }
                            }.toSet()
                        }
                    }.getOrDefault(emptySet())
                    val mode = runCatching { getMountMode() }.getOrDefault("")
                    uris.map { uri ->
                        runCatching {
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                ModuleSafetyScanner.scan(input, installedIds, mode)
                            }
                        }.getOrNull() ?: ModuleSafetyScanner.Report(
                            "", "",
                            listOf(
                                ModuleSafetyScanner.Finding(
                                    ModuleSafetyScanner.Severity.ERROR,
                                    ModuleSafetyScanner.Code.NOT_A_ZIP, ""
                                )
                            )
                        )
                    }
                }
                // Log verdicts to history (settings prefs, capped).
                runCatching {
                    val histPrefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                    val prev = histPrefs.getString("amba_safety_history", "") ?: ""
                    val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
                    val lines = safetyReports.map { r ->
                        "$stamp ${r.moduleId.ifEmpty { "?" }} " +
                            if (r.safe) "SAFE" else "WARN:" + r.findings
                                .filter { it.severity != ModuleSafetyScanner.Severity.INFO }
                                .joinToString(",") { it.code.name }
                    }
                    histPrefs.edit().putString(
                        "amba_safety_history",
                        (lines + prev.lines()).take(50).joinToString("\n")
                    ).apply()
                }
                val unsafe = safetyReports.filter { !it.safe }
                if (unsafe.isNotEmpty()) {
                    val warning = buildString {
                        unsafe.forEach { report ->
                            append(
                                context.getString(
                                    R.string.ambasu_safety_warning_intro,
                                    report.moduleName.ifEmpty { report.moduleId }
                                )
                            )
                            append("\n\n")
                            report.findings
                                .filter { it.severity != ModuleSafetyScanner.Severity.INFO }
                                .forEach { f ->
                                    append("- ")
                                    append(context.getString(safetyReasonRes(f.code)))
                                    if (f.detail.isNotEmpty()) append("\n  ").append(f.detail)
                                    append("\n")
                                }
                            append("\n")
                        }
                    }
                    val deferred = CompletableDeferred<Boolean>()
                    safetyPrompt = warning to deferred
                    if (!deferred.await()) {
                        navigator.popBackStack()
                        return@LaunchedEffect
                    }
                }
                val safeBadge = if (unsafe.isEmpty()) {
                    "\n\n" + context.getString(R.string.ambasu_safety_safe) + ": " +
                        context.getString(R.string.ambasu_safety_safe_summary)
                } else ""
                val confirmContent = moduleDetails + safeBadge
                val confirmTitle = context.getString(R.string.module)
                val result = confirmDialog.awaitConfirm(
                    title = confirmTitle,
                    content = confirmContent,
                    markdown = true
                )
                if (result == ConfirmResult.Confirmed) {
                    confirmed = true
                    pendingFlashIt = flashIt
                } else {
                    // User cancelled, go back
                    navigator.popBackStack()
                }
            }
            flashIt is FlashIt.FlashAnyKernel && !confirmed -> {
                val name = flashIt.uri.getFileName(context)
                val confirmContent =
                    context.getString(R.string.anykernel_flash_prompt, name)
                // reuse the existing label for title
                val confirmTitle = context.getString(R.string.flash_anykernel)
                val result = confirmDialog.awaitConfirm(
                    title = confirmTitle,
                    content = confirmContent,
                    markdown = true
                )
                if (result == ConfirmResult.Confirmed) {
                    confirmed = true
                    pendingFlashIt = flashIt
                } else {
                    navigator.popBackStack()
                }
            }
            else -> {
                confirmed = true
                pendingFlashIt = flashIt
            }
        }
    }

    LaunchedEffect(confirmed, pendingFlashIt) {
        if (!confirmed || pendingFlashIt == null || text.isNotEmpty() || hasFlashed) return@LaunchedEffect
        hasFlashed = true
        withContext(Dispatchers.IO) {
            flashIt(pendingFlashIt!!, onStdout = {
                tempText = "$it\n"
                if (tempText.startsWith("[H[J")) { // clear command
                    text = tempText.substring(6)
                } else {
                    text += tempText
                }
                logContent.append(it).append("\n")
            }, onStderr = {
                logContent.append(it).append("\n")
            }).apply {
                if (code != 0) {
                    text += context.getString(R.string.flash_error_output, code, err)
                }
                if (showReboot) {
                    text += "\n\n\n"
                    showFloatAction = true
                }
                flashing = if (code == 0) FlashingStatus.SUCCESS else FlashingStatus.FAILED
            }
        }
    }

    Scaffold(
        topBar = {
            TopBar(
                flashing,
                onBack = dropUnlessResumed {
                    navigator.popBackStack()
                },
                onSave = {
                    scope.launch {
                        val format = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss", Locale.getDefault())
                        val date = format.format(Date())
                        val file = File(
                            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                            "KernelSU_Next_install_log_${date}.log"
                        )
                        file.writeText(logContent.toString())
                        snackBarHost.showSnackbar(context.getString(R.string.log_saved_to, BidiFormatter.getInstance().unicodeWrap(file.absolutePath)))
                    }
                },
                scrollBehavior = scrollBehavior
            )
        },
        floatingActionButton = {
            if (flashIt is FlashIt.FlashModules && (flashing == FlashingStatus.SUCCESS) && showFloatAction) {
                // Reboot button for modules flashing
                FloatingActionButton(
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                reboot(if (softRebootAfterModuleFlash) "soft-reboot" else "")
                            }
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.reboot), tint = MiuixTheme.colorScheme.onPrimary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = stringResource(R.string.reboot), color = MiuixTheme.colorScheme.onPrimary)
                    }
                }
            }

            if (flashIt is FlashIt.FlashAnyKernel && (flashing == FlashingStatus.SUCCESS)) {
                FloatingActionButton(
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                reboot()
                            }
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.reboot), tint = MiuixTheme.colorScheme.onPrimary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = stringResource(R.string.reboot), color = MiuixTheme.colorScheme.onPrimary)
                    }
                }
            }

            if (flashIt is FlashIt.FlashAnyKernel && (flashing == FlashingStatus.FAILED)) {
                FloatingActionButton(
                    onClick = {
                        navigator.popBackStack()
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = null, tint = MiuixTheme.colorScheme.onPrimary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = stringResource(R.string.close), color = MiuixTheme.colorScheme.onPrimary)
                    }
                }
            }

            if (flashIt is FlashIt.FlashModules && (flashing == FlashingStatus.FAILED)) {
                // Close button for modules flashing
                FloatingActionButton(
                    onClick = {
                        navigator.popBackStack()
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = null, tint = MiuixTheme.colorScheme.onPrimary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = stringResource(R.string.close), color = MiuixTheme.colorScheme.onPrimary)
                    }
                }
            }

            if (flashIt is FlashIt.FlashBoot && (flashing == FlashingStatus.SUCCESS || flashing == FlashingStatus.FAILED)) {
                val isLocalPatch = flashIt.boot != null && !flashIt.ota
                val isDirectOrOta = flashIt.boot == null || flashIt.ota

                if (flashing == FlashingStatus.FAILED) {
                    // Always show close on failure
                    FloatingActionButton(
                        onClick = {
                            navigator.popBackStack()
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = null, tint = MiuixTheme.colorScheme.onPrimary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = stringResource(R.string.close), color = MiuixTheme.colorScheme.onPrimary)
                        }
                    }
                } else if (flashing == FlashingStatus.SUCCESS) {
                    if (isLocalPatch) {
                        // Local patching: show only Close
                        FloatingActionButton(
                            onClick = {
                                navigator.popBackStack()
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = null, tint = MiuixTheme.colorScheme.onPrimary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = stringResource(R.string.close), color = MiuixTheme.colorScheme.onPrimary)
                            }
                        }
                    } else if (isDirectOrOta) {
                        // Direct install or OTA inactive slot: show only Reboot
                        FloatingActionButton(
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        reboot()
                                    }
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.reboot), tint = MiuixTheme.colorScheme.onPrimary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = stringResource(R.string.reboot), color = MiuixTheme.colorScheme.onPrimary)
                            }
                        }
                    }
                }
            }

            if ((flashIt is FlashIt.FlashUninstall || flashIt is FlashIt.FlashRestore) && (flashing == FlashingStatus.SUCCESS || flashing == FlashingStatus.FAILED)) {
                if (flashing == FlashingStatus.SUCCESS) {
                    // Show reboot button on successful uninstall or restore
                    FloatingActionButton(
                        onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    reboot()
                                }
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.reboot), tint = MiuixTheme.colorScheme.onPrimary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = stringResource(R.string.reboot), color = MiuixTheme.colorScheme.onPrimary)
                        }
                    }
                } else {
                    // Show close button on failure
                    FloatingActionButton(
                        onClick = {
                            navigator.popBackStack()
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = null, tint = MiuixTheme.colorScheme.onPrimary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = stringResource(R.string.close), color = MiuixTheme.colorScheme.onPrimary)
                        }
                    }
                }
            }
        },
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(state = snackBarHost) }
    ) { innerPadding ->
        KeyEventBlocker {
            it.key == Key.VolumeDown || it.key == Key.VolumeUp
        }
        // AmbaSU29: crown-catcher mini-game while flashing. The flash runs
        // on IO exactly as before; the game is UI-thread Canvas only and
        // the log stays one tap away.
        var showGame by rememberSaveable { mutableStateOf(false) }
        Column(
            modifier = Modifier
                .fillMaxSize(1f)
                .padding(innerPadding),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                top.yukonga.miuix.kmp.basic.Button(
                    onClick = { showGame = !showGame },
                ) {
                    Text(
                        text = stringResource(
                            if (showGame) R.string.ambasu_game_show_log
                            else R.string.ambasu_game_play
                        )
                    )
                }
            }
            if (showGame) {
                com.rifsxd.ksunext.ui.component.CrownCatcherGame(
                    running = flashing == FlashingStatus.FLASHING,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                if (flashing != FlashingStatus.FLASHING) {
                    Text(
                        text = stringResource(
                            if (flashing == FlashingStatus.SUCCESS) {
                                R.string.flash_success
                            } else {
                                R.string.flash_failed
                            }
                        ),
                        modifier = Modifier.padding(16.dp),
                        color = if (flashing == FlashingStatus.SUCCESS) GREEN else RED,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize(1f)
                        .nestedScroll(scrollBehavior.nestedScrollConnection)
                        .verticalScroll(scrollState),
                ) {
                    LaunchedEffect(text) {
                        scrollState.animateScrollTo(scrollState.maxValue)
                    }
                    Text(
                        modifier = Modifier.padding(8.dp),
                        text = if (developerOptionsEnabled) logContent.toString() else text,
                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = MiuixTheme.textStyles.body2.lineHeight,
                    )
                }
            }
        }
    }
}

data class ModuleMetadata(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val fileName: String,
)

fun Uri.getModuleMetadata(context: Context): ModuleMetadata {
    val fileName = getFileName(context)
    val properties = mutableMapOf<String, String>()

    try {
        context.contentResolver.openInputStream(this)?.use { inputStream ->
            ZipInputStream(BufferedInputStream(inputStream)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name == "module.prop") {
                        zip.bufferedReader(Charsets.UTF_8).useLines { lines ->
                            lines.forEach { line ->
                                val trimmed = line.trim()
                                if (trimmed.isEmpty() || trimmed.startsWith("#") || !trimmed.contains("=")) return@forEach
                                val (key, value) = trimmed.split("=", limit = 2)
                                properties[key.trim()] = value.trim()
                            }
                        }
                        break
                    }
                    entry = zip.nextEntry
                }
            }
        }
    } catch (ignored: Exception) {
    }

    val id = properties["id"].takeUnless { it.isNullOrBlank() } ?: "unknown"
    val name = properties["name"].takeUnless { it.isNullOrBlank() } ?: "unknown"
    val version = properties["version"].takeUnless { it.isNullOrBlank() } ?: "unknown"
    val author = properties["author"].takeUnless { it.isNullOrBlank() } ?: "unknown"

    return ModuleMetadata(id = id, name = name, version = version, author = author, fileName = fileName)
}

fun Uri.getFileName(context: Context): String {
    val contentResolver = context.contentResolver
    val cursor = contentResolver.query(this, null, null, null, null)
    return cursor?.use {
        val nameIndex = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (it.moveToFirst() && nameIndex != -1) {
            it.getString(nameIndex)
        } else {
            this.lastPathSegment ?: "unknown.zip"
        }
    } ?: (this.lastPathSegment ?: "unknown.zip")
}

@Parcelize
sealed class FlashIt : Parcelable {
    data class FlashBoot(
        val boot: Uri? = null,
        val lkm: LkmSelection,
        val ota: Boolean,
        val allowShell: Boolean = false,
        val enableAdb: Boolean = false
    ) : FlashIt()

    data class FlashModules(val uris: List<Uri>) : FlashIt()

    data class FlashAnyKernel(val uri: Uri) : FlashIt()

    data object FlashRestore : FlashIt()

    data object FlashUninstall : FlashIt()
}

fun flashIt(
    flashIt: FlashIt,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit
): FlashResult {
    if (Natives.isLateLoadMode && (
            flashIt is FlashIt.FlashAnyKernel ||
                flashIt is FlashIt.FlashUninstall ||
                flashIt is FlashIt.FlashRestore ||
                flashIt is FlashIt.FlashBoot && (flashIt.boot == null || flashIt.ota)
            )
    ) {
        return FlashResult(1, "", false)
    }

    return when (flashIt) {
        is FlashIt.FlashBoot -> installBoot(
            flashIt.boot,
            flashIt.lkm,
            flashIt.ota,
            flashIt.allowShell,
            flashIt.enableAdb,
            onStdout,
            onStderr
        )

        is FlashIt.FlashAnyKernel -> flashAnyKernelZip(
            flashIt.uri,
            onStdout,
            onStderr
        )

        is FlashIt.FlashModules -> {
            flashModulesSequentially(flashIt.uris, onStdout, onStderr)
        }

        FlashIt.FlashRestore -> restoreBoot(onStdout, onStderr)

        FlashIt.FlashUninstall -> uninstallPermanently(onStdout, onStderr)
    }
}

@Composable
private fun TopBar(
    status: FlashingStatus,
    onBack: () -> Unit = {},
    onSave: () -> Unit = {},
    scrollBehavior: ScrollBehavior? = null
) {
    SmallTopAppBar(
        title = stringResource(
            when (status) {
                FlashingStatus.FLASHING -> R.string.flashing
                FlashingStatus.SUCCESS -> R.string.flash_success
                FlashingStatus.FAILED -> R.string.flash_failed
            }
        ),
        titleColor = when (status) {
            FlashingStatus.FLASHING -> ORANGE
            FlashingStatus.SUCCESS -> GREEN
            FlashingStatus.FAILED -> RED
        },
        navigationIcon = {
            IconButton(
                onClick = { if (status != FlashingStatus.FLASHING) onBack() },
                enabled = status != FlashingStatus.FLASHING
            ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) }
        },
        actions = {
            IconButton(
                onClick = { if (status != FlashingStatus.FLASHING) onSave() },
                enabled = status != FlashingStatus.FLASHING
            ) {
                Icon(
                    imageVector = Icons.Filled.Save,
                    contentDescription = null
                )
            }
        },
        scrollBehavior = scrollBehavior
    )
}

@Preview
@Composable
fun InstallPreview() {
    InstallScreen(EmptyDestinationsNavigator)
}


/** AmbaSU40: human-language reason for each safety finding. */
fun safetyReasonRes(code: ModuleSafetyScanner.Code): Int = when (code) {
    ModuleSafetyScanner.Code.NOT_A_ZIP -> R.string.ambasu_safety_not_a_zip
    ModuleSafetyScanner.Code.MISSING_MODULE_PROP -> R.string.ambasu_safety_missing_prop
    ModuleSafetyScanner.Code.INVALID_MODULE_ID -> R.string.ambasu_safety_invalid_id
    ModuleSafetyScanner.Code.MISSING_NAME -> R.string.ambasu_safety_missing_name
    ModuleSafetyScanner.Code.ZIP_SLIP_PATH -> R.string.ambasu_safety_zip_slip
    ModuleSafetyScanner.Code.DESTRUCTIVE_DELETE -> R.string.ambasu_safety_destructive_delete
    ModuleSafetyScanner.Code.PARTITION_WRITE -> R.string.ambasu_safety_partition_write
    ModuleSafetyScanner.Code.THERMAL_DISABLE -> R.string.ambasu_safety_thermal_disable
    ModuleSafetyScanner.Code.PROTECTOR_DISABLE -> R.string.ambasu_safety_protector_disable
    ModuleSafetyScanner.Code.SELINUX_PERMISSIVE -> R.string.ambasu_safety_selinux_permissive
    ModuleSafetyScanner.Code.SKIP_MOUNT_WITH_MOUNT -> R.string.ambasu_safety_skip_mount_mount
    ModuleSafetyScanner.Code.MOUNT_IN_POST_FS_DATA -> R.string.ambasu_safety_mount_post_fs
    ModuleSafetyScanner.Code.BLOCKING_POST_FS_DATA -> R.string.ambasu_safety_blocking_post_fs
    ModuleSafetyScanner.Code.BINARY_BLOB -> R.string.ambasu_safety_binary_blob
    ModuleSafetyScanner.Code.DUPLICATE_INSTALLED -> R.string.ambasu_safety_duplicate
    ModuleSafetyScanner.Code.METAMODULE_MODE_NO_METAMODULE -> R.string.ambasu_safety_metamodule_mode
    ModuleSafetyScanner.Code.OVERLAY_WITHOUT_PROTECTOR -> R.string.ambasu_safety_overlay_no_protector
    ModuleSafetyScanner.Code.UNKNOWN_INSTALLER -> R.string.ambasu_safety_unknown_installer
}
