package com.rifsxd.ksunext.ui.customize

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * AmbaSU8: lightweight in-app diagnostics log for the music path.
 *
 * A persisted ring buffer (app-private file, capped ~200KB) recording
 * stream-resolution attempts, player errors, and InnerTube failures so
 * the user can share a log that shows exactly which wall playback hit.
 * Privacy rules: stream URLs are logged by host only (never the signed
 * query), cookies are never logged (only signed-in yes/no), and no
 * track titles beyond videoIds are needed for diagnosis.
 */
object DiagLog {
    private const val MAX_BYTES = 200 * 1024
    private val io = Executors.newSingleThreadExecutor()
    private val timeFmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    @Volatile private var appContext: Context? = null

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        log("diag", "log started")
    }

    private fun logFile(ctx: Context): File =
        File(CustomizePrefs.customizeDir(ctx), "diag.log")

    /** Appends one timestamped line. Safe from any thread; never throws. */
    fun log(tag: String, message: String) {
        val ctx = appContext ?: return
        val line = "${timeFmt.format(Date())} [$tag] $message\n"
        io.execute {
            runCatching {
                val f = logFile(ctx)
                f.parentFile?.mkdirs()
                f.appendText(line)
                if (f.length() > MAX_BYTES) {
                    // Trim to the newest ~150KB, cutting at a line boundary.
                    val text = f.readText()
                    val cut = text.length - 150 * 1024
                    val nl = if (cut > 0) text.indexOf('\n', cut) else -1
                    f.writeText(if (nl >= 0) text.substring(nl + 1) else text)
                }
            }
        }
    }

    /** Logs an exception with its cause chain (class + message only). */
    fun logError(tag: String, message: String, error: Throwable?) {
        val chain = generateSequence(error) { it.cause }
            .take(4)
            .joinToString(" <- ") { "${it.javaClass.simpleName}: ${it.message?.take(160)}" }
        log(tag, if (chain.isBlank()) message else "$message | $chain")
    }

    /** Host-only rendering of a URL for logs (never the signed query). */
    fun hostOf(url: String): String =
        Regex("^https?://([^/]+)").find(url)?.groupValues?.get(1) ?: "unknown-host"

    private fun networkType(ctx: Context): String = runCatching {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            ?: return@runCatching "none"
        when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
            else -> "other"
        }
    }.getOrDefault("unknown")

    /** Full shareable diagnostics text: header + ring buffer contents. */
    fun exportText(context: Context): String {
        val ctx = context.applicationContext
        val pkg = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
        val version = pkg?.let {
            val code = if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong()
            "${it.versionName} ($code)"
        } ?: "unknown"
        val header = buildString {
            appendLine("AmbaSU diagnostics")
            appendLine("app: $version")
            appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            appendLine("android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("network: ${networkType(ctx)}")
            appendLine("yt signed in: ${YtMusicClient.isSignedIn(ctx)}")
            appendLine("exported: ${timeFmt.format(Date())}")
            appendLine("---")
        }
        val body = runCatching { logFile(ctx).readText() }.getOrDefault("(log empty)")
        return header + body
    }

    /** Writes the export to a shareable .txt and fires the share sheet. */
    fun share(context: Context) {
        val ctx = context.applicationContext
        runCatching {
            val dir = File(ctx.cacheDir, "diag").apply { mkdirs() }
            val out = File(dir, "ambasu-diagnostics.txt")
            out.writeText(exportText(ctx))
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", out)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "AmbaSU diagnostics")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(
                Intent.createChooser(intent, "Share diagnostics")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            log("diag", "diagnostics shared")
        }.onFailure { logError("diag", "share failed", it) }
    }

    fun copy(context: Context) {
        val ctx = context.applicationContext
        runCatching {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("AmbaSU diagnostics", exportText(ctx)))
            log("diag", "diagnostics copied")
        }.onFailure { logError("diag", "copy failed", it) }
    }
}
