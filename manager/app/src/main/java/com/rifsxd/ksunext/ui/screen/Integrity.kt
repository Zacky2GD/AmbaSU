package com.rifsxd.ksunext.ui.screen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.content.edit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.LocalNavBarEnabled
import com.rifsxd.ksunext.ui.LocalScrollState
import com.rifsxd.ksunext.ui.customize.CustomizePrefs
import com.rifsxd.ksunext.ui.customize.IntegrityChecker
import androidx.lifecycle.compose.dropUnlessResumed
import com.rifsxd.ksunext.ui.util.LocalSnackbarHost
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * AmbaSU15: Play Integrity status checker (read-only). Requests a
 * verdict token from Google Play services and shows the request
 * outcome, the MEETS_* verdict rows (server-decode pending, since
 * Google encrypts verdicts for backends), and the environment
 * facts behind the verdict. No spoofing of any kind.
 */
@Destination<RootGraph>
@Composable
fun IntegrityScreen(navigator: DestinationsNavigator) {
    val scrollBehavior = MiuixScrollBehavior()
    val snackBarHost = LocalSnackbarHost.current
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()

    val scrollState = LocalScrollState.current
    val navBarEnabled = LocalNavBarEnabled.current
    val isNavBarHidden = (scrollState?.isScrollingDown?.value ?: false) || (navBarEnabled?.value == false)
    val navBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
        if (isNavBarHidden) 0.dp else 112.dp

    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<IntegrityChecker.TokenResult?>(null) }
    val env = remember { IntegrityChecker.environmentFacts(context) }

    // AmbaSU17: Play Integrity requires a valid Google Cloud
    // project number (error -16 otherwise). Persisted in prefs.
    val prefs = remember { CustomizePrefs.prefs(context) }
    var savedProject by remember {
        mutableStateOf(prefs.getString(CustomizePrefs.KEY_INTEGRITY_PROJECT, "") ?: "")
    }
    val projectState = rememberTextFieldState(savedProject)
    var projectError by remember { mutableStateOf(false) }
    var projectSavedFlash by remember { mutableStateOf(false) }
    var needProjectPrompt by remember { mutableStateOf(false) }
    val hasProject = IntegrityChecker.parseProjectNumber(savedProject) != null

    fun saveProject() {
        val raw = projectState.text.toString().trim()
        if (IntegrityChecker.parseProjectNumber(raw) == null) {
            projectError = true
            projectSavedFlash = false
            return
        }
        prefs.edit { putString(CustomizePrefs.KEY_INTEGRITY_PROJECT, raw) }
        savedProject = raw
        projectError = false
        projectSavedFlash = true
        needProjectPrompt = false
    }

    fun clearProject() {
        prefs.edit { remove(CustomizePrefs.KEY_INTEGRITY_PROJECT) }
        savedProject = ""
        projectState.setTextAndPlaceCursorAtEnd("")
        projectError = false
        projectSavedFlash = false
        result = null
    }

    // AmbaSU18: in-app verdict decoding with the user's own
    // service-account key (stored in app-private filesDir).
    var serviceAccount by remember {
        mutableStateOf(IntegrityChecker.loadServiceAccount(context))
    }
    var keyError by remember { mutableStateOf(false) }
    var decoding by remember { mutableStateOf(false) }
    var verdicts by remember { mutableStateOf<IntegrityChecker.DecodedVerdicts?>(null) }
    var decodeFailure by remember { mutableStateOf<IntegrityChecker.DecodeResult.Failure?>(null) }
    var showRawJson by remember { mutableStateOf(false) }

    val keyPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = runCatching {
                    context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
                val stored = text?.let { IntegrityChecker.storeServiceAccount(context, it) }
                if (stored != null) {
                    serviceAccount = stored
                    keyError = false
                    // Decode the current token right away if we have one.
                    val success = result as? IntegrityChecker.TokenResult.Success
                    if (success != null) {
                        decoding = true
                        decodeFailure = null
                        when (val decoded = IntegrityChecker.decodeToken(context, stored, success.token)) {
                            is IntegrityChecker.DecodeResult.Success -> verdicts = decoded.verdicts
                            is IntegrityChecker.DecodeResult.Failure -> decodeFailure = decoded
                        }
                        decoding = false
                    }
                } else {
                    keyError = true
                }
            }
        }
    }

    fun decodeCurrentToken() {
        val sa = serviceAccount ?: return
        val success = result as? IntegrityChecker.TokenResult.Success ?: return
        if (decoding) return
        decoding = true
        decodeFailure = null
        scope.launch {
            when (val decoded = IntegrityChecker.decodeToken(context, sa, success.token)) {
                is IntegrityChecker.DecodeResult.Success -> verdicts = decoded.verdicts
                is IntegrityChecker.DecodeResult.Failure -> decodeFailure = decoded
            }
            decoding = false
        }
    }

    fun runCheck() {
        if (running) return
        val projectNumber = IntegrityChecker.parseProjectNumber(savedProject)
        if (projectNumber == null) {
            // No valid project yet: show the setup card instead of
            // firing a request Google would reject with -16.
            needProjectPrompt = true
            return
        }
        needProjectPrompt = false
        running = true
        verdicts = null
        decodeFailure = null
        scope.launch {
            val tokenResult = IntegrityChecker.requestToken(context, projectNumber)
            result = tokenResult
            running = false
            // AmbaSU18: auto-decode when a service-account key is stored.
            val sa = serviceAccount
            if (sa != null && tokenResult is IntegrityChecker.TokenResult.Success) {
                decoding = true
                when (val decoded = IntegrityChecker.decodeToken(context, sa, tokenResult.token)) {
                    is IntegrityChecker.DecodeResult.Success -> verdicts = decoded.verdicts
                    is IntegrityChecker.DecodeResult.Failure -> decodeFailure = decoded
                }
                decoding = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = stringResource(R.string.ambasu_integrity_title),
                largeTitle = stringResource(R.string.ambasu_integrity_title),
                navigationIcon = {
                    IconButton(onClick = dropUnlessResumed { navigator.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                scrollBehavior = scrollBehavior
            )
        },
        snackbarHost = {
            SnackbarHost(state = snackBarHost, modifier = Modifier.padding(bottom = navBarPadding))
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
            // Cloud project card (AmbaSU17)
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Cloud,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.size(10.dp))
                        Text(
                            text = stringResource(R.string.ambasu_integrity_project_title),
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = scheme.onSurface
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.ambasu_integrity_project_desc),
                        fontSize = 14.sp,
                        color = scheme.onSurface.copy(alpha = 0.72f)
                    )
                    Spacer(Modifier.height(12.dp))
                    TextField(
                        state = projectState,
                        label = stringResource(R.string.ambasu_integrity_project_label),
                        lineLimits = TextFieldLineLimits.SingleLine,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        inputTransformation = InputTransformation {
                            val text = asCharSequence()
                            if (text.length > 20 || !text.all { it.isDigit() }) {
                                revertAllChanges()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (projectError) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.ambasu_integrity_project_invalid),
                            fontSize = 13.sp,
                            color = scheme.error
                        )
                    }
                    if (projectSavedFlash && hasProject) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.ambasu_integrity_project_saved),
                            fontSize = 13.sp,
                            color = scheme.primary
                        )
                    }
                    if (hasProject) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(
                                R.string.ambasu_integrity_project_current,
                                savedProject
                            ),
                            fontSize = 13.sp,
                            color = scheme.onSurface.copy(alpha = 0.6f)
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { saveProject() },
                            colors = ButtonDefaults.buttonColors(
                                color = scheme.primary,
                                contentColor = scheme.onPrimary
                            ),
                            cornerRadius = 12.dp,
                            insideMargin = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.ambasu_integrity_project_save),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (savedProject.isNotEmpty()) {
                            Button(
                                onClick = { clearProject() },
                                colors = ButtonDefaults.buttonColors(
                                    color = scheme.secondaryContainer,
                                    contentColor = scheme.onSecondaryContainer
                                ),
                                cornerRadius = 12.dp,
                                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                Text(stringResource(R.string.ambasu_integrity_project_clear))
                            }
                        }
                    }
                }
            }

            // Setup card: shown until a valid project number is saved
            if (!hasProject || needProjectPrompt) {
                Spacer(Modifier.height(12.dp))
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.ambasu_integrity_setup_title),
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = scheme.onSurface
                        )
                        Spacer(Modifier.height(10.dp))
                        listOf(
                            R.string.ambasu_integrity_setup_step1,
                            R.string.ambasu_integrity_setup_step2,
                            R.string.ambasu_integrity_setup_step3
                        ).forEach { step ->
                            Text(
                                text = stringResource(step),
                                fontSize = 14.sp,
                                color = scheme.onSurface.copy(alpha = 0.85f),
                                modifier = Modifier.padding(vertical = 3.dp)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.ambasu_integrity_setup_note),
                            fontSize = 13.sp,
                            color = scheme.onSurface.copy(alpha = 0.62f)
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Request card
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.VerifiedUser,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.size(10.dp))
                        Text(
                            text = stringResource(R.string.ambasu_integrity_title),
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = scheme.onSurface
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.ambasu_integrity_desc),
                        fontSize = 14.sp,
                        color = scheme.onSurface.copy(alpha = 0.72f)
                    )
                    Spacer(Modifier.height(14.dp))

                    if (needProjectPrompt && !hasProject) {
                        Text(
                            text = stringResource(R.string.ambasu_integrity_need_project),
                            fontSize = 14.sp,
                            color = scheme.error
                        )
                        Spacer(Modifier.height(8.dp))
                    }

                    when (val r = result) {
                        null -> Text(
                            text = stringResource(
                                if (running) R.string.ambasu_integrity_running
                                else R.string.ambasu_integrity_not_run
                            ),
                            fontSize = 14.sp,
                            color = scheme.onSurface.copy(alpha = 0.6f)
                        )
                        is IntegrityChecker.TokenResult.Success -> {
                            Text(
                                text = stringResource(R.string.ambasu_integrity_token_ok),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                color = scheme.primary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(
                                    R.string.ambasu_integrity_checked_at,
                                    formatTime(r.checkedAtMs)
                                ),
                                fontSize = 13.sp,
                                color = scheme.onSurface.copy(alpha = 0.6f)
                            )
                            Text(
                                text = stringResource(
                                    R.string.ambasu_integrity_token_info,
                                    r.token.length,
                                    IntegrityChecker.tokenFingerprint(r.token)
                                ),
                                fontSize = 13.sp,
                                color = scheme.onSurface.copy(alpha = 0.6f)
                            )
                        }
                        is IntegrityChecker.TokenResult.Failure -> {
                            Text(
                                text = stringResource(R.string.ambasu_integrity_failed),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                color = scheme.error
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(
                                    IntegrityChecker.errorMessageRes(r.errorCode)
                                ),
                                fontSize = 14.sp,
                                color = scheme.onSurface.copy(alpha = 0.85f)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(
                                    R.string.ambasu_integrity_checked_at,
                                    formatTime(r.checkedAtMs)
                                ),
                                fontSize = 13.sp,
                                color = scheme.onSurface.copy(alpha = 0.6f)
                            )
                            val rawDetail = listOfNotNull(
                                r.errorCode?.let {
                                    stringResource(R.string.ambasu_integrity_err_detail, it)
                                },
                                r.message.takeIf { it.isNotBlank() }
                                    ?.lineSequence()?.firstOrNull()
                                    ?.take(160)
                            ).joinToString(" · ")
                            if (rawDetail.isNotBlank()) {
                                Text(
                                    text = rawDetail,
                                    fontSize = 11.sp,
                                    color = scheme.onSurface.copy(alpha = 0.45f)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { runCheck() },
                            enabled = !running,
                            colors = ButtonDefaults.buttonColors(
                                color = scheme.primary,
                                contentColor = scheme.onPrimary
                            ),
                            cornerRadius = 12.dp,
                            insideMargin = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    when {
                                        running -> R.string.ambasu_integrity_running
                                        result is IntegrityChecker.TokenResult.Failure ->
                                            R.string.ambasu_integrity_retry
                                        else -> R.string.ambasu_integrity_run
                                    }
                                ),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        val success = result as? IntegrityChecker.TokenResult.Success
                        if (success != null) {
                            Button(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                        as ClipboardManager
                                    clipboard.setPrimaryClip(
                                        ClipData.newPlainText("play-integrity-token", success.token)
                                    )
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.ambasu_integrity_copied),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    color = scheme.secondaryContainer,
                                    contentColor = scheme.onSecondaryContainer
                                ),
                                cornerRadius = 12.dp,
                                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Filled.ContentCopy,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(stringResource(R.string.ambasu_integrity_copy))
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Decode card (AmbaSU18): service-account key + in-app decode
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Lock,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.size(10.dp))
                        Text(
                            text = stringResource(R.string.ambasu_integrity_decode_title),
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = scheme.onSurface
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    val sa = serviceAccount
                    if (sa == null) {
                        Text(
                            text = stringResource(R.string.ambasu_integrity_decode_hint),
                            fontSize = 14.sp,
                            color = scheme.onSurface.copy(alpha = 0.72f)
                        )
                        if (keyError) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.ambasu_integrity_key_invalid),
                                fontSize = 13.sp,
                                color = scheme.error
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { keyPicker.launch(arrayOf("application/json", "*/*")) },
                            colors = ButtonDefaults.buttonColors(
                                color = scheme.primary,
                                contentColor = scheme.onPrimary
                            ),
                            cornerRadius = 12.dp,
                            insideMargin = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.ambasu_integrity_key_add),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else {
                        Text(
                            text = stringResource(
                                R.string.ambasu_integrity_key_current,
                                sa.clientEmail,
                                sa.projectId
                            ),
                            fontSize = 13.sp,
                            color = scheme.onSurface.copy(alpha = 0.72f)
                        )
                        Spacer(Modifier.height(10.dp))
                        when {
                            decoding -> Text(
                                text = stringResource(R.string.ambasu_integrity_decoding),
                                fontSize = 14.sp,
                                color = scheme.onSurface.copy(alpha = 0.6f)
                            )
                            verdicts != null -> Text(
                                text = stringResource(
                                    R.string.ambasu_integrity_decoded_at,
                                    formatTime(verdicts!!.timestampMs)
                                ),
                                fontSize = 13.sp,
                                color = scheme.primary
                            )
                            decodeFailure != null -> {
                                val failure = decodeFailure!!
                                Text(
                                    text = stringResource(
                                        when (failure.kind) {
                                            IntegrityChecker.DecodeResult.Kind.API_DISABLED ->
                                                R.string.ambasu_integrity_decode_api_disabled
                                            IntegrityChecker.DecodeResult.Kind.PERMISSION ->
                                                R.string.ambasu_integrity_decode_permission
                                            IntegrityChecker.DecodeResult.Kind.BAD_KEY ->
                                                R.string.ambasu_integrity_decode_bad_key
                                            IntegrityChecker.DecodeResult.Kind.NETWORK ->
                                                R.string.ambasu_integrity_decode_network
                                            IntegrityChecker.DecodeResult.Kind.HTTP ->
                                                R.string.ambasu_integrity_decode_failed
                                        }
                                    ),
                                    fontSize = 14.sp,
                                    color = scheme.error
                                )
                                Text(
                                    text = failure.message,
                                    fontSize = 11.sp,
                                    color = scheme.onSurface.copy(alpha = 0.45f)
                                )
                                if (failure.kind == IntegrityChecker.DecodeResult.Kind.API_DISABLED) {
                                    Spacer(Modifier.height(8.dp))
                                    Button(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(
                                                        Intent.ACTION_VIEW,
                                                        Uri.parse(
                                                            IntegrityChecker.enableApiUrl(sa.projectId)
                                                        )
                                                    )
                                                )
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            color = scheme.primary,
                                            contentColor = scheme.onPrimary
                                        ),
                                        cornerRadius = 12.dp,
                                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                                    ) {
                                        Text(stringResource(R.string.ambasu_integrity_decode_enable_api))
                                    }
                                }
                            }
                            else -> Text(
                                text = stringResource(R.string.ambasu_integrity_decode_ready),
                                fontSize = 13.sp,
                                color = scheme.onSurface.copy(alpha = 0.6f)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (result is IntegrityChecker.TokenResult.Success) {
                                Button(
                                    onClick = { decodeCurrentToken() },
                                    enabled = !decoding,
                                    colors = ButtonDefaults.buttonColors(
                                        color = scheme.primary,
                                        contentColor = scheme.onPrimary
                                    ),
                                    cornerRadius = 12.dp,
                                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                                ) {
                                    Text(stringResource(R.string.ambasu_integrity_decode_now))
                                }
                            }
                            Button(
                                onClick = { keyPicker.launch(arrayOf("application/json", "*/*")) },
                                colors = ButtonDefaults.buttonColors(
                                    color = scheme.secondaryContainer,
                                    contentColor = scheme.onSecondaryContainer
                                ),
                                cornerRadius = 12.dp,
                                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                Text(stringResource(R.string.ambasu_integrity_key_replace))
                            }
                            Button(
                                onClick = {
                                    IntegrityChecker.removeServiceAccount(context)
                                    serviceAccount = null
                                    verdicts = null
                                    decodeFailure = null
                                    keyError = false
                                },
                                colors = ButtonDefaults.buttonColors(
                                    color = scheme.secondaryContainer,
                                    contentColor = scheme.onSecondaryContainer
                                ),
                                cornerRadius = 12.dp,
                                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                Text(stringResource(R.string.ambasu_integrity_key_remove))
                            }
                        }
                        if (verdicts != null) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Button(
                                    onClick = { showRawJson = !showRawJson },
                                    colors = ButtonDefaults.buttonColors(
                                        color = scheme.secondaryContainer,
                                        contentColor = scheme.onSecondaryContainer
                                    ),
                                    cornerRadius = 12.dp,
                                    insideMargin = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            if (showRawJson) Icons.Filled.KeyboardArrowUp
                                            else Icons.Filled.KeyboardArrowDown,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(stringResource(R.string.ambasu_integrity_decode_raw))
                                    }
                                }
                            }
                            if (showRawJson) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = verdicts!!.rawJson,
                                    fontSize = 11.sp,
                                    color = scheme.onSurface.copy(alpha = 0.75f)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Verdict rows: real Pass/Not met after in-app decode,
            // "Awaiting server decode" until then (Google's design).
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.ambasu_integrity_verdicts),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = scheme.onSurface
                    )
                    Spacer(Modifier.height(10.dp))
                    val v = verdicts
                    VerdictRow("MEETS_BASIC_INTEGRITY", v?.meetsBasic)
                    VerdictRow("MEETS_DEVICE_INTEGRITY", v?.meetsDevice)
                    VerdictRow("MEETS_STRONG_INTEGRITY", v?.meetsStrong)
                    if (v != null) {
                        Spacer(Modifier.height(6.dp))
                        EnvRow(
                            label = stringResource(R.string.ambasu_integrity_app_verdict),
                            value = v.appRecognition.ifBlank {
                                stringResource(R.string.ambasu_integrity_unknown)
                            }
                        )
                        EnvRow(
                            label = stringResource(R.string.ambasu_integrity_license_verdict),
                            value = v.appLicensing.ifBlank {
                                stringResource(R.string.ambasu_integrity_unknown)
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            if (serviceAccount != null) {
                                R.string.ambasu_integrity_decode_note_key
                            } else {
                                R.string.ambasu_integrity_decode_note
                            }
                        ),
                        fontSize = 13.sp,
                        color = scheme.onSurface.copy(alpha = 0.62f)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // Environment facts
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.ambasu_integrity_env),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = scheme.onSurface
                    )
                    Spacer(Modifier.height(10.dp))
                    val unknown = stringResource(R.string.ambasu_integrity_unknown)
                    EnvRow(
                        label = stringResource(R.string.ambasu_integrity_boot_state),
                        value = env.verifiedBootState ?: unknown
                    )
                    EnvRow(
                        label = stringResource(R.string.ambasu_integrity_bootloader),
                        value = when (env.bootloaderLocked) {
                            true -> stringResource(R.string.ambasu_integrity_yes)
                            false -> stringResource(R.string.ambasu_integrity_no)
                            null -> unknown
                        }
                    )
                    EnvRow(
                        label = stringResource(R.string.ambasu_integrity_vbmeta),
                        value = if (env.vbmetaDigest != null) {
                            stringResource(R.string.ambasu_integrity_present) +
                                " · " + env.vbmetaDigest.take(16) + "…"
                        } else {
                            stringResource(R.string.ambasu_integrity_missing)
                        }
                    )
                    EnvRow(
                        label = stringResource(R.string.ambasu_integrity_gms),
                        value = env.playServicesVersion ?: unknown
                    )
                    EnvRow(
                        label = stringResource(R.string.ambasu_integrity_patch),
                        value = env.securityPatch.ifBlank { unknown }
                    )
                    EnvRow(
                        label = stringResource(R.string.ambasu_integrity_fingerprint),
                        value = env.fingerprint.ifBlank { unknown }
                    )
                }
            }
        }
    }
}

@Composable
private fun VerdictRow(label: String, met: Boolean?) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface.copy(alpha = 0.85f)
        )
        when (met) {
            null -> Text(
                text = stringResource(R.string.ambasu_integrity_decode_pending),
                fontSize = 12.sp,
                color = scheme.onSurface.copy(alpha = 0.55f)
            )
            true -> Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.ambasu_integrity_pass),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.primary
                )
            }
            false -> Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.Cancel,
                    contentDescription = null,
                    tint = scheme.error,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.ambasu_integrity_not_met),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.error
                )
            }
        }
    }
}

@Composable
private fun EnvRow(label: String, value: String) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = scheme.onSurface.copy(alpha = 0.65f),
            modifier = Modifier.padding(end = 16.dp)
        )
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface.copy(alpha = 0.9f)
        )
    }
}

private fun formatTime(ms: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(ms))
