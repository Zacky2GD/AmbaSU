package com.rifsxd.ksunext.ui.screen

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rifsxd.ksunext.R
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import kotlin.concurrent.thread
import kotlinx.coroutines.launch

/**
 * AmbaSU38 Terminal: clean-room Termux-like shell (no third-party
 * terminal code). Session is a process-wide singleton so it
 * persists while navigating between tabs. Root (su) by default,
 * toggle to user shell. ANSI SGR colors parsed for display.
 */
object TerminalSession {
    val lines = mutableStateListOf<String>()
    val history = mutableStateListOf<String>()
    var root by mutableStateOf(true)
    var running by mutableStateOf(false)
    private var process: Process? = null
    private var writer: BufferedWriter? = null

    @Synchronized
    fun ensureStarted() {
        if (process?.isAlive == true) return
        start(root)
    }

    @Synchronized
    fun start(asRoot: Boolean) {
        stopLocked()
        root = asRoot
        try {
            val cmd = if (asRoot) arrayOf("su", "-c", "exec /system/bin/sh -i")
                      else arrayOf("/system/bin/sh", "-i")
            val p = ProcessBuilder(*cmd)
                .redirectErrorStream(true)
                .directory(java.io.File("/sdcard"))
                .apply {
                    environment()["TERM"] = "xterm-256color"
                    environment()["HOME"] = "/sdcard"
                    environment()["PS1"] = if (asRoot) "ambasu:# " else "ambasu:$ "
                }
                .start()
            process = p
            writer = BufferedWriter(OutputStreamWriter(p.outputStream))
            running = true
            append("Welcome to AmbaSU Terminal")
            append("")
            append(if (asRoot) "Root shell (su) - you are root, be careful" else "User shell - type su for root")
            append("Swipe up from the bottom edge to show the nav bar")
            append("")
            thread(isDaemon = true, name = "ambasu-terminal") {
                try {
                    val reader = BufferedReader(InputStreamReader(p.inputStream))
                    val buf = StringBuilder()
                    var ch: Int
                    while (reader.read().also { ch = it } != -1) {
                        when (ch.toChar()) {
                            '\n' -> { append(buf.toString()); buf.clear() }
                            '\r' -> Unit
                            else -> buf.append(ch.toChar())
                        }
                        if (buf.length > 4000) { append(buf.toString()); buf.clear() }
                    }
                    if (buf.isNotEmpty()) append(buf.toString())
                } catch (_: Exception) {
                } finally {
                    running = false
                    append("[process exited]")
                }
            }
        } catch (e: Exception) {
            running = false
            append("[failed to start: ${e.message}]")
        }
    }

    private fun append(line: String) {
        // Reader thread -> snapshot list is thread-safe for appends
        // observed by Compose; cap scrollback.
        lines.add(line)
        while (lines.size > 2000) lines.removeAt(0)
    }

    @Synchronized
    fun send(text: String, echo: Boolean = true) {
        ensureStarted()
        if (echo) append((if (root) "# " else "$ ") + text)
        try {
            writer?.apply { write(text); write("\n"); flush() }
        } catch (e: Exception) {
            append("[write failed: ${e.message}]")
        }
    }

    @Synchronized
    fun sendRaw(text: String) {
        try { writer?.apply { write(text); flush() } } catch (_: Exception) {}
    }

    @Synchronized
    fun restart(asRoot: Boolean) = start(asRoot)

    fun clear() = lines.clear()

    private fun stopLocked() {
        try { writer?.close() } catch (_: Exception) {}
        try { process?.destroy() } catch (_: Exception) {}
        process = null; writer = null; running = false
    }
}

private val ansiRegex = Regex("\u001B\\[([0-9;]*)m")
private val ansiColors = mapOf(
    30 to Color(0xFF555555), 31 to Color(0xFFFF5555), 32 to Color(0xFF55FF55),
    33 to Color(0xFFFFFF55), 34 to Color(0xFF5555FF), 35 to Color(0xFFFF55FF),
    36 to Color(0xFF55FFFF), 37 to Color(0xFFFFFFFF),
    90 to Color(0xFFAAAAAA), 91 to Color(0xFFFF8888), 92 to Color(0xFF88FF88),
    93 to Color(0xFFFFFF88), 94 to Color(0xFF8888FF), 95 to Color(0xFFFF88FF),
    96 to Color(0xFF88FFFF), 97 to Color(0xFFFFFFFF),
)

fun parseAnsi(line: String, base: Color): AnnotatedString = buildAnnotatedString {
    var color = base
    var bold = false
    var last = 0
    for (m in ansiRegex.findAll(line)) {
        if (m.range.first > last) {
            withStyle(SpanStyle(color = color, fontWeight = if (bold) androidx.compose.ui.text.font.FontWeight.Bold else null)) {
                append(line.substring(last, m.range.first))
            }
        }
        val codes = m.groupValues[1].split(";").mapNotNull { it.toIntOrNull() }
        if (codes.isEmpty() || 0 in codes) { color = base; bold = false }
        for (c in codes) {
            when {
                c == 1 -> bold = true
                c in ansiColors -> color = ansiColors[c]!!
            }
        }
        last = m.range.last + 1
    }
    if (last < line.length) {
        withStyle(SpanStyle(color = color, fontWeight = if (bold) androidx.compose.ui.text.font.FontWeight.Bold else null)) {
            append(line.substring(last))
        }
    }
    // Strip other escape sequences for display.
}

/**
 * AmbaSU39 Terminal surface, Termux-style (king ngocix reference
 * photo 2026-12-27): pure black, monospace, welcome banner,
 * inline prompt with block cursor, two-row extra keys above the
 * keyboard exactly as Termux lays them out:
 *   ESC  /  -  HOME  up  END  PGUP
 *   TAB  CTRL  ALT  left  down  right  PGDN
 * Bottom nav is hidden while here; swipe up from the bottom edge
 * reveals it (MainActivity), then it auto-hides again.
 */
@Composable
fun TerminalContent(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var fontSize by remember { mutableIntStateOf(prefs.getInt("terminal_font_size", 13)) }
    var input by remember { mutableStateOf("") }
    var historyIndex by remember { mutableIntStateOf(-1) }
    var ctrlArmed by remember { mutableStateOf(false) }
    var altArmed by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { TerminalSession.ensureStarted() }
    LaunchedEffect(TerminalSession.lines.size) {
        if (TerminalSession.lines.isNotEmpty()) {
            listState.animateScrollToItem(TerminalSession.lines.lastIndex)
        }
    }

    fun submit() {
        val cmd = input.trim()
        if (cmd.isNotEmpty()) {
            TerminalSession.history.add(cmd)
            historyIndex = -1
        }
        TerminalSession.send(input)
        input = ""
    }

    fun historyMove(delta: Int) {
        if (TerminalSession.history.isEmpty()) return
        historyIndex = when {
            historyIndex < 0 && delta < 0 -> TerminalSession.history.lastIndex
            historyIndex < 0 -> -1
            else -> (historyIndex + delta).coerceIn(-1, TerminalSession.history.lastIndex)
        }
        input = if (historyIndex < 0) "" else TerminalSession.history[historyIndex]
    }

    Column(
        modifier.fillMaxSize().background(Color.Black)
            .imePadding()
    ) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            SelectionContainer(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    items(TerminalSession.lines) { line ->
                        Text(
                            text = parseAnsi(line.replace(Regex("\u001B\\[[0-9;?]*[A-Za-z]"), ""), Color.White),
                            color = Color.White,
                            fontFamily = FontFamily.Monospace,
                            fontSize = fontSize.sp,
                            lineHeight = (fontSize + 5).sp,
                        )
                    }
                    // Inline prompt + input, Termux-style, block cursor.
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (TerminalSession.root) "~ # " else "~ $ ",
                                color = if (TerminalSession.root) Color(0xFFFF5555) else Color(0xFF55FF55),
                                fontFamily = FontFamily.Monospace,
                                fontSize = fontSize.sp,
                            )
                            BasicTextField(
                                value = input,
                                onValueChange = { v ->
                                    when {
                                        ctrlArmed && v.length > input.length -> {
                                            val c = v.last().uppercaseChar()
                                            if (c in '@'..'_') {
                                                TerminalSession.sendRaw((c.code - 64).toChar().toString())
                                            }
                                            ctrlArmed = false
                                        }
                                        altArmed && v.length > input.length -> {
                                            TerminalSession.sendRaw("\u001B" + v.last())
                                            altArmed = false
                                        }
                                        else -> input = v.replace("\n", "")
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                textStyle = LocalTextStyle.current.copy(
                                    fontFamily = FontFamily.Monospace,
                                    color = Color.White,
                                    fontSize = fontSize.sp,
                                ),
                                cursorBrush = SolidColor(Color.White),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { submit() }),
                            )
                        }
                    }
                }
            }
            // Slim overflow menu (su/user, font, copy/paste, clear,
            // restart) kept out of the way, Termux has none visible.
            Box(Modifier.align(Alignment.TopEnd)) {
                Text(
                    "⋯", color = Color(0xFF888888), fontSize = 20.sp,
                    modifier = Modifier.clickable { menuOpen = true }
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(if (TerminalSession.root) "Switch to user shell" else "Switch to su (root)") },
                        onClick = { menuOpen = false; TerminalSession.restart(!TerminalSession.root) },
                    )
                    DropdownMenuItem(
                        text = { Text("Font A+") },
                        onClick = {
                            fontSize = (fontSize + 1).coerceAtMost(22)
                            prefs.edit().putInt("terminal_font_size", fontSize).apply()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Font A-") },
                        onClick = {
                            fontSize = (fontSize - 1).coerceAtLeast(9)
                            prefs.edit().putInt("terminal_font_size", fontSize).apply()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.terminal_copy)) },
                        onClick = {
                            menuOpen = false
                            clipboard.setText(AnnotatedString(TerminalSession.lines.joinToString("\n")))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.terminal_paste)) },
                        onClick = {
                            menuOpen = false
                            clipboard.getText()?.text?.let { input += it }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.terminal_clear)) },
                        onClick = { menuOpen = false; TerminalSession.clear() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.terminal_restart)) },
                        onClick = { menuOpen = false; TerminalSession.restart(TerminalSession.root) },
                    )
                }
            }
        }
        // Extra keys, two rows, exact Termux layout (photo 2).
        val keyColor = Color.White
        @Composable
        fun ExtraKey(label: String, armed: Boolean = false, action: () -> Unit) {
            Box(
                Modifier.weight(1f).clickable { action() }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (armed) Color(0xFF55FF55) else keyColor,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                )
            }
        }
        Column(Modifier.fillMaxWidth().background(Color.Black)) {
            Row(Modifier.fillMaxWidth()) {
                ExtraKey("ESC") { TerminalSession.sendRaw("\u001B") }
                ExtraKey("/") { input += "/" }
                ExtraKey("-") { input += "-" }
                ExtraKey("HOME") { TerminalSession.sendRaw("\u001B[H") }
                ExtraKey("↑") { historyMove(-1) }
                ExtraKey("END") { TerminalSession.sendRaw("\u001B[F") }
                ExtraKey("PGUP") {
                    scope.launch {
                        val target = (listState.firstVisibleItemIndex - 20).coerceAtLeast(0)
                        listState.animateScrollToItem(target)
                    }
                }
            }
            Row(Modifier.fillMaxWidth()) {
                ExtraKey("TAB") { input += "\t" }
                ExtraKey("CTRL", armed = ctrlArmed) { ctrlArmed = !ctrlArmed; altArmed = false }
                ExtraKey("ALT", armed = altArmed) { altArmed = !altArmed; ctrlArmed = false }
                ExtraKey("←") { TerminalSession.sendRaw("\u001B[D") }
                ExtraKey("↓") { historyMove(1) }
                ExtraKey("→") { TerminalSession.sendRaw("\u001B[C") }
                ExtraKey("PGDN") {
                    scope.launch {
                        val target = (listState.firstVisibleItemIndex + 20)
                            .coerceAtMost(TerminalSession.lines.lastIndex.coerceAtLeast(0))
                        listState.animateScrollToItem(target)
                    }
                }
            }
        }
    }
}
