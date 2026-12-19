package com.rifsxd.ksunext.ui.customize

import androidx.compose.ui.res.stringResource
import com.rifsxd.ksunext.R

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.webkit.MimeTypeMap
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.rifsxd.ksunext.ui.util.LocalSnackbarHost
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ColorPicker
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.RadioButtonLocation
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * AmbaSU wallpaper background + theme-color customization.
 *
 * State contract lives in [CustomizeState] ([CustomizePrefs], [CustomizeRuntime]);
 * this file only renders the wallpaper, imports/removes wallpaper files,
 * extracts seed colors, and provides the settings UI section.
 */

// ---------------------------------------------------------------------------
// Background rendering
// ---------------------------------------------------------------------------

/**
 * Renders the current wallpaper full-bleed behind the app content.
 * The parent is expected to place this over the theme background color;
 * the wallpaper is drawn at [CustomizeRuntime.wallpaperOpacity] with a
 * subtle readability scrim on top. Renders nothing when no wallpaper is set
 * or the file is missing.
 */
@Composable
fun WallpaperBackground(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val kind = CustomizeRuntime.wallpaperKind
    val fileName = CustomizeRuntime.wallpaperFileName
    val opacity = CustomizeRuntime.wallpaperOpacity.coerceIn(0f, 1f)

    if (kind == WallpaperKind.NONE || fileName.isNullOrBlank()) return
    val file = remember(fileName) { File(CustomizePrefs.wallpaperDir(context), fileName) }
    if (!file.exists()) return

    val blurDp = CustomizeRuntime.wallpaperBlur.coerceIn(0f, 25f)
    // AmbaSU13 blur fix: Compose Modifier.blur is a RenderEffect on the
    // Compose layer. It reaches Compose-drawn content (static Image)
    // but NOT AndroidView interop content, and never SurfaceView
    // content (a separate SurfaceFlinger layer) — so GIF/video
    // wallpapers silently skipped the blur. Static keeps the Compose
    // blur; GIF/video render in views that carry their own
    // View.setRenderEffect blur (see applyWallpaperBlur).
    val composeBlurred = kind == WallpaperKind.STATIC ||
        (kind == WallpaperKind.GIF && Build.VERSION.SDK_INT < 28)
    val blurModifier = if (composeBlurred && blurDp > 0f && Build.VERSION.SDK_INT >= 31) {
        Modifier.blur(blurDp.dp)
    } else {
        Modifier
    }

    Box(modifier = modifier.fillMaxSize()) {
      Box(modifier = Modifier.fillMaxSize().then(blurModifier)) {
        when (kind) {
            WallpaperKind.STATIC -> StaticWallpaper(file, opacity)
            WallpaperKind.GIF -> {
                if (Build.VERSION.SDK_INT >= 28) GifWallpaper(file, opacity, blurDp)
                else StaticWallpaper(file, opacity) // first frame fallback
            }
            WallpaperKind.VIDEO -> VideoWallpaper(file, opacity, blurDp)
            WallpaperKind.NONE -> Unit
        }
      }
        // Subtle scrim so text stays readable over busy wallpapers.
        Box(
            Modifier
                .fillMaxSize()
                .background(MiuixTheme.colorScheme.background.copy(alpha = 0.25f))
        )
    }
}

@Composable
private fun StaticWallpaper(file: File, opacity: Float) {
    val bitmap by produceState<Bitmap?>(null, file.absolutePath, file.lastModified()) {
        value = withContext(Dispatchers.IO) { decodeDownscaled(file, 1440) }
    }
    bitmap?.let { bmp ->
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            alpha = opacity
        )
    }
}

/**
 * AmbaSU13: view-level blur for interop wallpaper views. A Compose
 * layer RenderEffect does not capture AndroidView content, so the
 * blur must live on the view itself. CLAMP tiling replicates edge
 * pixels instead of fading to transparent at the borders.
 */
private fun applyWallpaperBlur(view: android.view.View, blurDp: Float) {
    if (Build.VERSION.SDK_INT < 31) return
    view.setRenderEffect(
        if (blurDp > 0f) {
            val px = blurDp * view.resources.displayMetrics.density
            android.graphics.RenderEffect.createBlurEffect(px, px, android.graphics.Shader.TileMode.CLAMP)
        } else {
            null
        }
    )
}

@Composable
private fun GifWallpaper(file: File, opacity: Float, blurDp: Float) {
    val drawable by produceState<Drawable?>(null, file.absolutePath, file.lastModified()) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(file))
            }.getOrNull()
        }
    }
    val d = drawable ?: return

    DisposableEffect(d) {
        onDispose {
            runCatching { (d as? AnimatedImageDrawable)?.stop() }
        }
    }

    key(d) {
        AndroidView(
            factory = { ctx ->
                ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageDrawable(d)
                    (d as? AnimatedImageDrawable)?.apply {
                        repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                        start()
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = { view ->
                view.alpha = opacity
                applyWallpaperBlur(view, blurDp)
            }
        )
    }
}

@Composable
private fun VideoWallpaper(file: File, opacity: Float, blurDp: Float) {
    val state = remember(file.absolutePath, file.lastModified()) { VideoWallpaperState() }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { state.pause() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { state.resume() }

    DisposableEffect(state) {
        onDispose { state.release() }
    }

    key(file.absolutePath, file.lastModified()) {
        AndroidView(
            factory = { ctx -> state.createView(ctx, file) },
            modifier = Modifier.fillMaxSize(),
            update = { view ->
                view.alpha = opacity
                applyWallpaperBlur(view, blurDp)
            }
        )
    }
}

/**
 * Owns the [MediaPlayer] + [android.view.TextureView] pair for a looping
 * muted video wallpaper.
 *
 * AmbaSU13: this used to be a SurfaceView. SurfaceView frames live in a
 * separate SurfaceFlinger layer punched through the window, so neither
 * the Compose layer blur nor View.setRenderEffect could ever reach
 * them — video wallpapers ignored the blur slider entirely (and view
 * alpha was unreliable). TextureView draws through the view hierarchy,
 * so the per-view RenderEffect blur and alpha apply exactly like the
 * image wallpaper path.
 */
private class VideoWallpaperState {
    private var player: MediaPlayer? = null
    private var textureView: android.view.TextureView? = null
    private var surface: android.view.Surface? = null
    private var prepared = false
    private var preparing = false
    private var surfaceReady = false
    private var wantPlay = true
    private var videoWidth = 0
    private var videoHeight = 0

    fun createView(context: Context, file: File): android.view.TextureView {
        val view = android.view.TextureView(context)
        textureView = view

        val mp = MediaPlayer()
        player = mp
        mp.setOnPreparedListener {
            prepared = true
            preparing = false
            if (wantPlay) runCatching { it.start() }
        }
        // Swallow playback errors: render nothing instead of crashing.
        mp.setOnErrorListener { _, _, _ -> true }
        mp.setOnVideoSizeChangedListener { _, width, height ->
            videoWidth = width
            videoHeight = height
            applyCrop()
        }

        view.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(
                st: android.graphics.SurfaceTexture,
                width: Int,
                height: Int
            ) {
                surfaceReady = true
                surface = android.view.Surface(st)
                runCatching { mp.setSurface(surface) }
                if (prepared) {
                    if (wantPlay) runCatching { mp.start() }
                } else if (!preparing) {
                    preparing = true
                    runCatching {
                        mp.setDataSource(file.absolutePath)
                        mp.isLooping = true
                        mp.setVolume(0f, 0f)
                        mp.prepareAsync()
                    }.onFailure { preparing = false }
                }
                applyCrop()
            }

            override fun onSurfaceTextureSizeChanged(
                st: android.graphics.SurfaceTexture,
                width: Int,
                height: Int
            ) {
                applyCrop()
            }

            override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                surfaceReady = false
                runCatching { mp.setSurface(null) }
                surface?.release()
                surface = null
                return true
            }

            override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
        }
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyCrop() }
        return view
    }

    /**
     * Center-crops the video: TextureView stretches the texture to the
     * view by default, so a uniform scale about the center (relative
     * to the per-axis stretch) makes it cover, cropping the overflow.
     */
    private fun applyCrop() {
        val view = textureView ?: return
        val vw = videoWidth
        val vh = videoHeight
        val w = view.width
        val h = view.height
        if (vw <= 0 || vh <= 0 || w <= 0 || h <= 0) return
        val sx = w.toFloat() / vw
        val sy = h.toFloat() / vh
        val s = max(sx, sy)
        val matrix = android.graphics.Matrix()
        matrix.setScale(s / sx, s / sy, w / 2f, h / 2f)
        view.setTransform(matrix)
    }

    fun pause() {
        wantPlay = false
        val mp = player ?: return
        runCatching { if (prepared && mp.isPlaying) mp.pause() }
    }

    fun resume() {
        wantPlay = true
        val mp = player ?: return
        runCatching { if (prepared && surfaceReady) mp.start() }
    }

    fun release() {
        runCatching { player?.release() }
        player = null
        surface?.release()
        surface = null
        textureView = null
    }
}

// ---------------------------------------------------------------------------
// Import / remove / seed extraction
// ---------------------------------------------------------------------------

/**
 * Copies the picked document into the wallpaper dir as `wallpaper.<ext>`,
 * replacing any previous wallpaper, then persists prefs and updates
 * [CustomizeRuntime]. Returns the imported [WallpaperKind], or
 * [WallpaperKind.NONE] on failure.
 */
suspend fun importWallpaper(context: Context, uri: Uri): WallpaperKind =
    withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val mime = resolver.getType(uri)?.lowercase()
            val uriExt = uri.lastPathSegment
                ?.substringAfterLast('.', "")
                ?.lowercase()
                ?.takeIf { it.isNotEmpty() }
            val mimeExt = mime?.let {
                MimeTypeMap.getSingleton().getExtensionFromMimeType(it)
            }
            val rawExt = (mimeExt ?: uriExt ?: "").lowercase()

            val (kind, ext) = when {
                mime == "image/gif" || rawExt == "gif" ->
                    WallpaperKind.GIF to "gif"
                mime == "video/mp4" || rawExt == "mp4" ->
                    WallpaperKind.VIDEO to "mp4"
                mime == "video/quicktime" || rawExt == "mov" ->
                    WallpaperKind.VIDEO to "mov"
                mime?.startsWith("video/") == true ->
                    WallpaperKind.VIDEO to rawExt.ifEmpty { "mp4" }
                mime == "image/jpeg" || rawExt == "jpg" || rawExt == "jpeg" ->
                    WallpaperKind.STATIC to "jpg"
                mime == "image/png" || rawExt == "png" ->
                    WallpaperKind.STATIC to "png"
                mime == "image/webp" || rawExt == "webp" ->
                    WallpaperKind.STATIC to "webp"
                mime?.startsWith("image/") == true ->
                    WallpaperKind.STATIC to rawExt.ifEmpty { "jpg" }
                else -> return@runCatching WallpaperKind.NONE
            }

            val dir = CustomizePrefs.wallpaperDir(context)
            val tmp = File(dir, "wallpaper.tmp")
            val input = resolver.openInputStream(uri)
                ?: return@runCatching WallpaperKind.NONE
            input.use { stream ->
                tmp.outputStream().use { out -> stream.copyTo(out) }
            }
            if (tmp.length() == 0L) {
                tmp.delete()
                return@runCatching WallpaperKind.NONE
            }

            dir.listFiles()?.forEach { f ->
                if (f.name.startsWith("wallpaper.") && f.name != tmp.name) f.delete()
            }
            val dest = File(dir, "wallpaper.$ext")
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }

            CustomizePrefs.prefs(context).edit {
                putString(CustomizePrefs.KEY_WALLPAPER_FILE, dest.name)
                putString(CustomizePrefs.KEY_WALLPAPER_KIND, kind.name)
            }
            CustomizeRuntime.wallpaperKind = kind
            CustomizeRuntime.wallpaperFileName = dest.name

            // Keep a wallpaper-derived seed in sync with the new wallpaper.
            if (CustomizeRuntime.themeColorMode == ThemeColorMode.WALLPAPER) {
                extractSeedColor(context)?.let { seed ->
                    CustomizePrefs.prefs(context).edit {
                        putInt(CustomizePrefs.KEY_THEME_SEED, seed.toArgb())
                    }
                    CustomizeRuntime.themeSeed = seed
                }
            }
            kind
        }.getOrDefault(WallpaperKind.NONE)
    }

/** Deletes the wallpaper file, clears prefs, and updates [CustomizeRuntime]. */
fun removeWallpaper(context: Context) {
    runCatching {
        CustomizePrefs.wallpaperDir(context).listFiles()?.forEach { f ->
            if (f.name.startsWith("wallpaper.")) f.delete()
        }
    }
    CustomizePrefs.prefs(context).edit {
        remove(CustomizePrefs.KEY_WALLPAPER_FILE)
        putString(CustomizePrefs.KEY_WALLPAPER_KIND, WallpaperKind.NONE.name)
    }
    CustomizeRuntime.wallpaperKind = WallpaperKind.NONE
    CustomizeRuntime.wallpaperFileName = null
}

/**
 * Extracts a dominant seed color from the current wallpaper, or null when
 * there is no wallpaper or decoding fails. Blocking IO — call off the main
 * thread.
 */
fun extractSeedColor(context: Context): Color? {
    val prefs = CustomizePrefs.prefs(context)
    val file = prefs.wallpaperFile(context) ?: return null

    val bitmap = runCatching {
        when (prefs.wallpaperKind()) {
            WallpaperKind.STATIC, WallpaperKind.GIF -> decodeDownscaled(file, 128)
            WallpaperKind.VIDEO -> {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(0L)
                } finally {
                    runCatching { retriever.release() }
                }
            }
            WallpaperKind.NONE -> null
        }
    }.getOrNull() ?: return null

    return runCatching {
        val small = if (bitmap.width == 64 && bitmap.height == 64) bitmap
        else Bitmap.createScaledBitmap(bitmap, 64, 64, true)
        val pixels = IntArray(64 * 64)
        small.getPixels(pixels, 0, 64, 0, 0, 64, 64)
        dominantSeed(pixels)
    }.getOrNull()
}

/** Saturation-weighted average color; near-gray pixels are skipped when enough saturated ones exist. */
private fun dominantSeed(pixels: IntArray): Color? {
    if (pixels.isEmpty()) return null

    val sats = FloatArray(pixels.size)
    var satCount = 0
    for (i in pixels.indices) {
        val p = pixels[i]
        val r = AndroidColor.red(p)
        val g = AndroidColor.green(p)
        val b = AndroidColor.blue(p)
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val s = if (mx == 0) 0f else (mx - mn).toFloat() / mx
        sats[i] = s
        if (s >= 0.2f) satCount++
    }

    val saturatedOnly = satCount >= pixels.size / 20 // at least ~5% saturated
    var wSum = 0.0
    var rSum = 0.0
    var gSum = 0.0
    var bSum = 0.0
    for (i in pixels.indices) {
        val s = sats[i]
        if (saturatedOnly && s < 0.2f) continue
        val w = if (saturatedOnly) s.toDouble() else 0.1 + s
        val p = pixels[i]
        wSum += w
        rSum += AndroidColor.red(p) * w
        gSum += AndroidColor.green(p) * w
        bSum += AndroidColor.blue(p) * w
    }
    if (wSum == 0.0) return null

    val r = (rSum / wSum).toInt().coerceIn(0, 255)
    val g = (gSum / wSum).toInt().coerceIn(0, 255)
    val b = (bSum / wSum).toInt().coerceIn(0, 255)

    // Mild normalization so the seed stays usable as a theme source color.
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(AndroidColor.rgb(r, g, b), hsv)
    hsv[1] = min(1f, hsv[1] * 1.25f + 0.05f)
    hsv[2] = hsv[2].coerceIn(0.35f, 0.9f)
    return Color(AndroidColor.HSVToColor(hsv))
}

/** Decodes [file] with a power-of-two sample size so the largest dimension is at most ~[maxDim]. */
private fun decodeDownscaled(file: File, maxDim: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    val largest = max(bounds.outWidth, bounds.outHeight)
    while (largest / sample > maxDim) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    BitmapFactory.decodeFile(file.absolutePath, opts)
}.getOrNull()

// ---------------------------------------------------------------------------
// Settings UI
// ---------------------------------------------------------------------------

private val PresetSeedColors: List<Color> = listOf(
    Color(0xFF3482FF), // Miuix blue
    Color(0xFF14B8A6), // teal
    Color(0xFF34C759), // green
    Color(0xFFFF9500), // orange
    Color(0xFFFF3B30), // red
    Color(0xFFAF52DE), // purple
    Color(0xFFFF2D55)  // pink
)

private fun kindLabelRes(kind: WallpaperKind): Int = when (kind) {
    WallpaperKind.STATIC -> R.string.ambasu_wallpaper_image
    WallpaperKind.GIF -> R.string.ambasu_wallpaper_gif
    WallpaperKind.VIDEO -> R.string.ambasu_wallpaper_video
    WallpaperKind.NONE -> R.string.ambasu_wallpaper_none
}

@Composable
private fun themeModeSummary(mode: ThemeColorMode, seed: Color?): String {
    val hex = seed?.let { " · " + "#%06X".format(it.toArgb() and 0xFFFFFF) } ?: ""
    return when (mode) {
        ThemeColorMode.DEFAULT -> stringResource(R.string.ambasu_theme_default)
        ThemeColorMode.DYNAMIC -> stringResource(R.string.ambasu_theme_dynamic)
        ThemeColorMode.CUSTOM -> stringResource(R.string.ambasu_theme_custom_color_hex, hex)
        ThemeColorMode.WALLPAPER -> stringResource(R.string.ambasu_theme_from_wallpaper_hex, hex)
    }
}

/**
 * Wallpaper + theme-color settings rows, meant to sit inside a Card Column
 * on the Customization screen.
 */
@Composable
fun WallpaperSection() {
    val context = LocalContext.current
    val prefs = remember(context) { CustomizePrefs.prefs(context) }
    val scope = rememberCoroutineScope()
    val snackBarHost = LocalSnackbarHost.current

    val kind = CustomizeRuntime.wallpaperKind
    val fileName = CustomizeRuntime.wallpaperFileName
    val opacity = CustomizeRuntime.wallpaperOpacity

    var importing by remember { mutableStateOf(false) }

    val wallpaperLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                importing = true
                val result = importWallpaper(context, uri)
                importing = false
                snackBarHost.showSnackbar(
                    context.getString(if (result == WallpaperKind.NONE) R.string.ambasu_wallpaper_failed else R.string.ambasu_wallpaper_updated)
                )
            }
        }
    }

    val wallpaperSummary = when {
        importing -> stringResource(R.string.ambasu_wallpaper_importing)
        kind == WallpaperKind.NONE -> stringResource(R.string.ambasu_wallpaper_none)
        else -> "${stringResource(kindLabelRes(kind))} · ${fileName.orEmpty()}".trim()
    }

    ArrowPreference(
        title = stringResource(R.string.ambasu_wallpaper),
        summary = wallpaperSummary,
        startAction = { Icon(Icons.Filled.Wallpaper, stringResource(R.string.ambasu_wallpaper)) },
        enabled = !importing,
        onClick = {
            wallpaperLauncher.launch(arrayOf("image/*", "video/mp4", "video/quicktime"))
        }
    )

    if (kind != WallpaperKind.NONE) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ambasu_wallpaper_opacity))
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${(opacity * 100).toInt()}%",
                    color = MiuixTheme.colorScheme.primary
                )
            }
            Slider(
                value = opacity,
                onValueChange = { value ->
                    CustomizeRuntime.wallpaperOpacity = value
                    prefs.edit { putFloat(CustomizePrefs.KEY_WALLPAPER_OPACITY, value) }
                },
                valueRange = 0.1f..1f,
                modifier = Modifier.fillMaxWidth()
            )

            val blur = CustomizeRuntime.wallpaperBlur
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ambasu_wallpaper_blur))
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${blur.toInt()}dp",
                    color = MiuixTheme.colorScheme.primary
                )
            }
            Slider(
                value = blur,
                onValueChange = { value ->
                    CustomizeRuntime.wallpaperBlur = value
                    prefs.edit { putFloat(CustomizePrefs.KEY_WALLPAPER_BLUR, value) }
                },
                valueRange = 0f..25f,
                modifier = Modifier.fillMaxWidth()
            )
            if (Build.VERSION.SDK_INT < 31) {
                Text(
                    text = stringResource(R.string.ambasu_wallpaper_blur_unsupported),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }

        ArrowPreference(
            title = stringResource(R.string.ambasu_wallpaper_remove),
            startAction = { Icon(Icons.Filled.Delete, stringResource(R.string.ambasu_wallpaper_remove)) },
            onClick = {
                removeWallpaper(context)
                scope.launch { snackBarHost.showSnackbar(context.getString(R.string.ambasu_wallpaper_removed)) }
            }
        )
    }
}

/**
 * AmbaSU7: theme color split out of WallpaperSection so the
 * Customization menu can group it under Theme.
 */
@Composable
fun ThemeColorSection() {
    val context = LocalContext.current
    val prefs = remember(context) { CustomizePrefs.prefs(context) }
    val scope = rememberCoroutineScope()
    val snackBarHost = LocalSnackbarHost.current

    val themeMode = CustomizeRuntime.themeColorMode
    val themeSeed = CustomizeRuntime.themeSeed

    var showThemeSheet by remember { mutableStateOf(false) }

    fun setThemeMode(mode: ThemeColorMode) {
        prefs.edit { putString(CustomizePrefs.KEY_THEME_COLOR_MODE, mode.name) }
        CustomizeRuntime.themeColorMode = mode
    }

    fun setSeed(color: Color) {
        prefs.edit { putInt(CustomizePrefs.KEY_THEME_SEED, color.toArgb()) }
        CustomizeRuntime.themeSeed = color
    }

    ArrowPreference(
        title = stringResource(R.string.ambasu_theme_color),
        summary = themeModeSummary(themeMode, themeSeed),
        startAction = { Icon(Icons.Filled.Palette, stringResource(R.string.ambasu_theme_color)) },
        onClick = { showThemeSheet = true }
    )

    if (showThemeSheet) {
        com.rifsxd.ksunext.ui.customize.AmbaGlassSheet(
            show = true,
            title = stringResource(R.string.ambasu_theme_color),
            onDismissRequest = { showThemeSheet = false }
        ) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                RadioButtonPreference(
                    title = stringResource(R.string.ambasu_theme_default),
                    selected = themeMode == ThemeColorMode.DEFAULT,
                    onClick = { setThemeMode(ThemeColorMode.DEFAULT) },
                    radioButtonLocation = RadioButtonLocation.End
                )
                RadioButtonPreference(
                    title = stringResource(R.string.ambasu_theme_dynamic),
                    selected = themeMode == ThemeColorMode.DYNAMIC,
                    onClick = { setThemeMode(ThemeColorMode.DYNAMIC) },
                    radioButtonLocation = RadioButtonLocation.End
                )
                RadioButtonPreference(
                    title = stringResource(R.string.ambasu_theme_custom_color),
                    selected = themeMode == ThemeColorMode.CUSTOM,
                    onClick = {
                        setThemeMode(ThemeColorMode.CUSTOM)
                        if (CustomizeRuntime.themeSeed == null) {
                            setSeed(PresetSeedColors.first())
                        }
                    },
                    radioButtonLocation = RadioButtonLocation.End
                )
                RadioButtonPreference(
                    title = stringResource(R.string.ambasu_theme_from_wallpaper),
                    selected = themeMode == ThemeColorMode.WALLPAPER,
                    onClick = {
                        scope.launch {
                            val seed = withContext(Dispatchers.IO) {
                                extractSeedColor(context)
                            }
                            if (seed == null) {
                                snackBarHost.showSnackbar(context.getString(R.string.ambasu_theme_set_wallpaper_first))
                            } else {
                                setThemeMode(ThemeColorMode.WALLPAPER)
                                setSeed(seed)
                            }
                        }
                    },
                    radioButtonLocation = RadioButtonLocation.End
                )

                if (themeMode == ThemeColorMode.CUSTOM) {
                    val seed = themeSeed ?: PresetSeedColors.first()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            PresetSeedColors.forEach { preset ->
                                val selected = seed.toArgb() == preset.toArgb()
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(preset)
                                        .border(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) {
                                                MiuixTheme.colorScheme.primary
                                            } else {
                                                MiuixTheme.colorScheme.onSurface
                                                    .copy(alpha = 0.15f)
                                            },
                                            shape = CircleShape
                                        )
                                        .clickable { setSeed(preset) }
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        ColorPicker(
                            color = seed,
                            onColorChanged = { setSeed(it) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                        )
                    }
                }
            }
        }
    }
}
