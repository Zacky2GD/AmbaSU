package com.rifsxd.ksunext.ui.customize

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.rifsxd.ksunext.R
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.rifsxd.ksunext.ui.util.LocalSnackbarHost
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.RadioButtonLocation
import top.yukonga.miuix.kmp.preference.RadioButtonPreference

// ---------------------------------------------------------------------------
// Font loading / import
// ---------------------------------------------------------------------------

/** True when [file] exists and Android can actually parse it as a font. */
private fun isValidFontFile(file: File): Boolean {
    if (!file.exists() || file.length() <= 0L) return false
    return runCatching { Typeface.createFromFile(file) }.getOrNull() != null
}

/**
 * Loads the user-imported font as a Compose [FontFamily], or null when no
 * font is set or the stored file no longer parses. The [Typeface] check is
 * the validation gate because the file-based Compose [Font] loads lazily.
 */
fun loadCustomFontFamily(context: Context): FontFamily? {
    val file = runCatching { CustomizePrefs.prefs(context).fontFile(context) }.getOrNull()
        ?: return null
    if (!isValidFontFile(file)) return null
    return runCatching { FontFamily(Font(file)) }.getOrNull()
}

/** Resolves "ttf"/"otf" from the document display name, falling back to its MIME type. */
private fun fontExtension(context: Context, uri: Uri): String? {
    val displayName = runCatching {
        context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else {
                    null
                }
            }
    }.getOrNull()

    val fromName = displayName?.substringAfterLast('.', "")?.lowercase()
    if (fromName == "ttf" || fromName == "otf") return fromName

    val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()?.lowercase()
    return when (mime) {
        "font/ttf", "application/x-font-ttf" -> "ttf"
        "font/otf", "application/x-font-otf" -> "otf"
        else -> null
    }
}

/**
 * Copies the document at [uri] into the font directory as
 * "custom_font.<ext>" after validating it. Returns false (leaving the
 * previous font untouched) for non-font files or unparseable content.
 */
suspend fun importFont(context: Context, uri: Uri): Boolean {
    val ok = withContext(Dispatchers.IO) {
        runCatching {
            val ext = fontExtension(context, uri) ?: return@runCatching false
            val dir = CustomizePrefs.fontDir(context)
            val temp = File(dir, "custom_font_import.tmp")
            runCatching { temp.delete() }

            val input = context.contentResolver.openInputStream(uri) ?: return@runCatching false
            input.use { stream ->
                temp.outputStream().use { out -> stream.copyTo(out) }
            }

            if (!isValidFontFile(temp)) {
                runCatching { temp.delete() }
                return@runCatching false
            }

            // Validation passed: drop the previous font, then move the new one in.
            dir.listFiles()?.forEach { file ->
                if (file.name.startsWith("custom_font.")) runCatching { file.delete() }
            }
            val dest = File(dir, "custom_font.$ext")
            val moved = runCatching { temp.renameTo(dest) }.getOrDefault(false)
            if (!moved) {
                temp.inputStream().use { stream ->
                    dest.outputStream().use { out -> stream.copyTo(out) }
                }
                runCatching { temp.delete() }
            }
            if (!isValidFontFile(dest)) {
                runCatching { dest.delete() }
                return@runCatching false
            }

            CustomizePrefs.prefs(context).edit {
                putString(CustomizePrefs.KEY_FONT_FILE, dest.name)
            }
            true
        }.getOrDefault(false)
    }
    if (ok) CustomizeRuntime.fontVersion++
    return ok
}

/** Deletes the imported font and clears its preference, reverting to the default font. */
fun resetFont(context: Context) {
    runCatching {
        CustomizePrefs.fontDir(context).listFiles()?.forEach { file ->
            if (file.name.startsWith("custom_font")) runCatching { file.delete() }
        }
        CustomizePrefs.prefs(context).fontFile(context)?.let { file ->
            runCatching { file.delete() }
        }
    }
    runCatching {
        CustomizePrefs.prefs(context).edit { remove(CustomizePrefs.KEY_FONT_FILE) }
    }
    CustomizeRuntime.fontVersion++
}

// ---------------------------------------------------------------------------
// Launcher alias (app name + icon)
// ---------------------------------------------------------------------------

/**
 * Enables exactly one launcher alias — the one for [presetId] + [icon] —
 * and disables every other preset/icon combination, then persists the
 * choice. The target alias is enabled first so the app always keeps a
 * launcher entry.
 */
fun applyLauncherAlias(context: Context, presetId: String, icon: IconChoice) {
    if (LauncherPresets.none { it.id == presetId }) return
    val packageManager = context.packageManager
    val packageName = context.packageName

    fun setAlias(suffix: String, enabled: Boolean) {
        runCatching {
            packageManager.setComponentEnabledSetting(
                ComponentName(packageName, packageName + suffix),
                if (enabled) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                },
                PackageManager.DONT_KILL_APP
            )
        }
    }

    setAlias(launcherAliasComponent(presetId, icon), true)
    for (preset in LauncherPresets) {
        for (choice in IconChoice.entries) {
            if (preset.id == presetId && choice == icon) continue
            setAlias(launcherAliasComponent(preset.id, choice), false)
        }
    }

    runCatching {
        CustomizePrefs.prefs(context).edit {
            putString(CustomizePrefs.KEY_LAUNCHER_PRESET, presetId)
            putString(CustomizePrefs.KEY_ICON_CHOICE, icon.name)
        }
    }
}

// ---------------------------------------------------------------------------
// Settings UI
// ---------------------------------------------------------------------------

@Composable
fun FontSection() {
    val context = LocalContext.current
    val prefs = remember(context) { CustomizePrefs.prefs(context) }
    val snackbarHost = LocalSnackbarHost.current
    val scope = rememberCoroutineScope()

    // Reading fontVersion subscribes this section to font changes.
    val fontVersion = CustomizeRuntime.fontVersion
    val fontFile = remember(fontVersion) { prefs.fontFile(context) }
    val fontFamily = remember(fontVersion) { loadCustomFontFamily(context) }

    val pickFontLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = importFont(context, uri)
                snackbarHost.showSnackbar(
                    message = context.getString(
                        if (ok) R.string.ambasu_font_applied else R.string.ambasu_font_import_failed
                    ),
                    duration = SnackbarDuration.Short
                )
            }
        }
    }

    ArrowPreference(
        title = stringResource(R.string.ambasu_font_custom),
        summary = fontFile?.name ?: stringResource(R.string.ambasu_icon_default),
        startAction = { Icon(Icons.Filled.FontDownload, stringResource(R.string.ambasu_font_custom)) },
        onClick = {
            pickFontLauncher.launch(
                arrayOf(
                    "font/ttf",
                    "font/otf",
                    "application/x-font-ttf",
                    "application/x-font-otf",
                    "application/octet-stream"
                )
            )
        }
    )

    if (fontFamily != null) {
        Text(
            text = stringResource(R.string.ambasu_font_preview),
            fontFamily = fontFamily,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }

    if (fontFile != null) {
        ArrowPreference(
            title = stringResource(R.string.ambasu_font_reset),
            summary = stringResource(R.string.ambasu_font_reset_summary),
            onClick = {
                resetFont(context)
                scope.launch {
                    snackbarHost.showSnackbar(
                        message = context.getString(R.string.ambasu_font_reset_done),
                        duration = SnackbarDuration.Short
                    )
                }
            }
        )
    }
}

/**
 * AmbaSU25: global app text size. COMPACT (0.85x) is the LSPosed
 * video-matched default; the factor multiplies fontScale in
 * KernelSUTheme, so every screen rescales live.
 */
@Composable
fun AppTextSizeSection() {
    // AmbaSU26: the v22 variant has no global text scale (v22 shipped
    // without one), so the section is hidden there.
    if (com.rifsxd.ksunext.ui.theme.ThemeVariant.isV22) return
    val context = LocalContext.current
    val size = CustomizeRuntime.appTextSize
    Column(modifier = Modifier.padding(vertical = 8.dp)) {
        Text(
            text = stringResource(R.string.ambasu_text_size),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.65f)
        )
        com.rifsxd.ksunext.ui.component.HyperOsPillSegmented(
            options = listOf(
                stringResource(R.string.ambasu_text_compact),
                stringResource(R.string.ambasu_text_standard),
                stringResource(R.string.ambasu_text_large),
            ),
            selectedIndex = size.ordinal,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 16.dp),
            onSelect = { index ->
                CustomizeRuntime.setAppTextSize(context, AppTextSize.entries[index])
            }
        )
        Text(
            text = stringResource(R.string.ambasu_text_size_summary),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f)
        )
    }
}

@Composable
fun AppNameSection() {
    var showSheet by remember { mutableStateOf(false) }

    ArrowPreference(
        title = stringResource(R.string.ambasu_app_name),
        summary = CustomizeRuntime.displayName(),
        startAction = { Icon(Icons.Filled.Badge, stringResource(R.string.ambasu_app_name)) },
        onClick = { showSheet = true }
    )

    if (showSheet) {
        AppNameBottomSheet(onDismiss = { showSheet = false })
    }
}

@Composable
private fun AppNameBottomSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { CustomizePrefs.prefs(context) }
    var currentPreset by remember { mutableStateOf(prefs.launcherPreset()) }
    var currentIcon by remember { mutableStateOf(prefs.iconChoice()) }
    val nameState = rememberTextFieldState(prefs.customAppName())
    var status by remember { mutableStateOf<String?>(null) }

    com.rifsxd.ksunext.ui.customize.AmbaGlassSheet(
        show = true,
        title = stringResource(R.string.ambasu_app_name),
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            TextField(
                state = nameState,
                label = stringResource(R.string.ambasu_custom_name),
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    val name = nameState.text.toString().trim().take(30)
                    prefs.edit { putString(CustomizePrefs.KEY_CUSTOM_APP_NAME, name) }
                    CustomizeRuntime.customAppName = name
                    val match = LauncherPresets.firstOrNull {
                        it.label.equals(name, ignoreCase = true)
                    }
                    when {
                        match != null -> {
                            applyLauncherAlias(context, match.id, currentIcon)
                            currentPreset = match.id
                            status = context.getString(R.string.ambasu_launcher_name_updated, match.label)
                        }
                        name.isEmpty() -> {
                            status = context.getString(R.string.ambasu_name_reset)
                        }
                        else -> {
                            status = context.getString(R.string.ambasu_name_updated_launcher)
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Text(stringResource(R.string.ambasu_apply))
            }
            status?.let { message ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = message,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.ambasu_launcher_name),
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            LauncherPresets.forEach { preset ->
                RadioButtonPreference(
                    title = preset.label,
                    selected = preset.id == currentPreset,
                    onClick = {
                        applyLauncherAlias(context, preset.id, currentIcon)
                        currentPreset = preset.id
                        nameState.setTextAndPlaceCursorAtEnd(preset.label)
                        prefs.edit {
                            putString(CustomizePrefs.KEY_CUSTOM_APP_NAME, preset.label)
                        }
                        CustomizeRuntime.customAppName = preset.label
                        status = context.getString(R.string.ambasu_launcher_name_updated, preset.label)
                    },
                    radioButtonLocation = RadioButtonLocation.End
                )
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.ambasu_launcher_icon),
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            RadioButtonPreference(
                title = stringResource(R.string.ambasu_icon_amba_photo),
                selected = currentIcon == IconChoice.PERSON,
                onClick = {
                    currentIcon = IconChoice.PERSON
                    applyLauncherAlias(context, currentPreset, IconChoice.PERSON)
                },
                radioButtonLocation = RadioButtonLocation.End
            )
            RadioButtonPreference(
                title = stringResource(R.string.ambasu_icon_kernelsu),
                selected = currentIcon == IconChoice.KERNELSU,
                onClick = {
                    currentIcon = IconChoice.KERNELSU
                    applyLauncherAlias(context, currentPreset, IconChoice.KERNELSU)
                },
                radioButtonLocation = RadioButtonLocation.End
            )

            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.ambasu_launcher_label_note),
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}
