package com.rifsxd.ksunext.ui.customize

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.view.Surface
import android.view.TextureView
import android.webkit.MimeTypeMap
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.Gif
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.compose.AsyncImage
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.util.LocalSnackbarHost
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.max

/**
 * AmbaSU13: custom loading animation. The user picks the original
 * spinner or their own image / GIF / MP4; the media loops (muted)
 * on the startup splash and in music loading states. The file lives
 * in filesDir/customize/loading/; a missing file falls back to the
 * original spinner.
 */
object LoadingIconStore {

    fun currentFile(context: Context): File? {
        if (CustomizeRuntime.loadingKind == LoadingKind.ORIGINAL) return null
        val name = CustomizeRuntime.loadingFileName ?: return null
        val f = File(CustomizePrefs.loadingDir(context), name)
        return if (f.exists()) f else null
    }

    /** Copies the picked document in; returns the stored kind (ORIGINAL on failure). */
    suspend fun import(context: Context, uri: Uri): LoadingKind = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val mime = resolver.getType(uri)?.lowercase()
            val uriExt = uri.lastPathSegment
                ?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.isNotEmpty() }
            val mimeExt = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            val rawExt = (mimeExt ?: uriExt ?: "").lowercase()
            val (kind, ext) = when {
                mime == "image/gif" || rawExt == "gif" -> LoadingKind.GIF to "gif"
                mime?.startsWith("video/") == true || rawExt in setOf("mp4", "mov", "webm", "mkv") ->
                    LoadingKind.VIDEO to rawExt.ifEmpty { "mp4" }
                mime?.startsWith("image/") == true ->
                    LoadingKind.IMAGE to rawExt.ifEmpty { "png" }
                else -> return@runCatching LoadingKind.ORIGINAL
            }
            val dir = CustomizePrefs.loadingDir(context)
            val tmp = File(dir, "loading.tmp")
            val input = resolver.openInputStream(uri) ?: return@runCatching LoadingKind.ORIGINAL
            input.use { stream -> tmp.outputStream().use { out -> stream.copyTo(out) } }
            if (tmp.length() == 0L) {
                tmp.delete()
                return@runCatching LoadingKind.ORIGINAL
            }
            dir.listFiles()?.forEach { f -> if (f.name.startsWith("loading.")) f.delete() }
            val dest = File(dir, "loading.$ext")
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            CustomizePrefs.prefs(context).edit {
                putString(CustomizePrefs.KEY_LOADING_KIND, kind.name)
                putString(CustomizePrefs.KEY_LOADING_FILE, dest.name)
            }
            withContext(Dispatchers.Main) {
                CustomizeRuntime.loadingKind = kind
                CustomizeRuntime.loadingFileName = dest.name
                CustomizeRuntime.loadingVersion += 1
            }
            kind
        }.getOrDefault(LoadingKind.ORIGINAL)
    }

    fun reset(context: Context) {
        CustomizePrefs.prefs(context).edit {
            putString(CustomizePrefs.KEY_LOADING_KIND, LoadingKind.ORIGINAL.name)
            remove(CustomizePrefs.KEY_LOADING_FILE)
        }
        CustomizeRuntime.loadingKind = LoadingKind.ORIGINAL
        CustomizeRuntime.loadingFileName = null
        CustomizeRuntime.loadingVersion += 1
    }
}

/** Loading indicator honoring the user's custom media choice. */
@Composable
fun AmbaLoadingIndicator(size: Dp = 48.dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val kind = CustomizeRuntime.loadingKind
    val version = CustomizeRuntime.loadingVersion
    val file = remember(kind, version) { LoadingIconStore.currentFile(context) }
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        when {
            file == null || kind == LoadingKind.ORIGINAL -> CircularProgressIndicator(
                modifier = Modifier.size(size)
            )
            kind == LoadingKind.IMAGE -> AsyncImage(
                model = file,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(size / 4))
            )
            kind == LoadingKind.GIF -> key(file.absolutePath, file.lastModified(), version) {
                if (Build.VERSION.SDK_INT >= 28) {
                    GifLoading(file, Modifier.fillMaxSize())
                } else {
                    AsyncImage(
                        model = file,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            kind == LoadingKind.VIDEO -> key(file.absolutePath, file.lastModified(), version) {
                VideoLoading(file, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun GifLoading(file: File, modifier: Modifier = Modifier) {
    val drawable by produceState<Drawable?>(null, file.absolutePath, file.lastModified()) {
        value = withContext(Dispatchers.IO) {
            runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) }.getOrNull()
        }
    }
    val d = drawable ?: run {
        CircularProgressIndicator(modifier = modifier)
        return
    }
    DisposableEffect(d) {
        onDispose { runCatching { (d as? AnimatedImageDrawable)?.stop() } }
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
            modifier = modifier
        )
    }
}

@Composable
private fun VideoLoading(file: File, modifier: Modifier = Modifier) {
    val state = remember(file.absolutePath, file.lastModified()) { VideoLoadingState() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { state.pause() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { state.resume() }
    DisposableEffect(state) { onDispose { state.release() } }
    AndroidView(
        factory = { ctx -> state.createView(ctx, file) },
        modifier = modifier
    )
}

/** Looping muted video in a TextureView, center-cropped via transform matrix. */
private class VideoLoadingState {
    private var player: MediaPlayer? = null
    private var textureView: TextureView? = null
    private var surface: Surface? = null
    private var prepared = false
    private var wantPlay = true
    private var videoWidth = 0
    private var videoHeight = 0

    fun createView(context: Context, file: File): TextureView {
        val view = TextureView(context)
        textureView = view
        val mp = MediaPlayer()
        player = mp
        mp.setOnPreparedListener {
            prepared = true
            if (wantPlay) runCatching { it.start() }
        }
        mp.setOnErrorListener { _, _, _ -> true }
        mp.setOnVideoSizeChangedListener { _, w, h ->
            videoWidth = w
            videoHeight = h
            applyCrop()
        }
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                surface = Surface(st)
                runCatching {
                    mp.setSurface(surface)
                    mp.setDataSource(file.absolutePath)
                    mp.isLooping = true
                    mp.setVolume(0f, 0f)
                    mp.prepareAsync()
                }
                applyCrop()
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                applyCrop()
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                runCatching { mp.setSurface(null) }
                surface?.release()
                surface = null
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        return view
    }

    private fun applyCrop() {
        val view = textureView ?: return
        val w = view.width
        val h = view.height
        if (videoWidth <= 0 || videoHeight <= 0 || w <= 0 || h <= 0) return
        val sx = w.toFloat() / videoWidth
        val sy = h.toFloat() / videoHeight
        val s = max(sx, sy)
        val matrix = Matrix()
        matrix.setScale(s / sx, s / sy, w / 2f, h / 2f)
        view.setTransform(matrix)
    }

    fun pause() {
        wantPlay = false
        runCatching { if (prepared && player?.isPlaying == true) player?.pause() }
    }

    fun resume() {
        wantPlay = true
        runCatching { if (prepared) player?.start() }
    }

    fun release() {
        runCatching { player?.release() }
        player = null
        surface?.release()
        surface = null
        textureView = null
    }
}

/** Customization section: pick original / image / GIF / video + live preview. */
@Composable
fun LoadingIconSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackBarHost = LocalSnackbarHost.current
    val scheme = MiuixTheme.colorScheme
    var importing by remember { mutableStateOf(false) }
    val kind = CustomizeRuntime.loadingKind

    fun launchImport(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            importing = true
            val result = LoadingIconStore.import(context, uri)
            importing = false
            snackBarHost.showSnackbar(
                context.getString(
                    if (result == LoadingKind.ORIGINAL) R.string.ambasu_loading_failed
                    else R.string.ambasu_loading_updated
                )
            )
        }
    }

    val imageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { launchImport(it) }
    val gifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { launchImport(it) }
    val videoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { launchImport(it) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.ambasu_loading_summary),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            fontSize = 13.sp,
            color = scheme.onBackground.copy(alpha = 0.65f)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(scheme.onBackground.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center
            ) {
                AmbaLoadingIndicator(size = 72.dp)
            }
            Spacer(Modifier.width(16.dp))
            Column {
                Text(
                    text = stringResource(
                        R.string.ambasu_loading_current,
                        stringResource(
                            when (kind) {
                                LoadingKind.ORIGINAL -> R.string.ambasu_loading_original
                                LoadingKind.IMAGE -> R.string.ambasu_loading_image
                                LoadingKind.GIF -> R.string.ambasu_loading_gif
                                LoadingKind.VIDEO -> R.string.ambasu_loading_video
                            }
                        )
                    ),
                    fontSize = 15.sp,
                    color = scheme.onBackground
                )
                CustomizeRuntime.loadingFileName?.let { name ->
                    Text(
                        text = name,
                        fontSize = 12.sp,
                        color = scheme.onBackground.copy(alpha = 0.55f)
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        ArrowPreference(
            title = stringResource(R.string.ambasu_loading_original),
            startAction = { Icon(Icons.Filled.Refresh, null) },
            enabled = !importing,
            onClick = { LoadingIconStore.reset(context) }
        )
        ArrowPreference(
            title = stringResource(R.string.ambasu_loading_pick_image),
            startAction = { Icon(Icons.Filled.Image, null) },
            enabled = !importing,
            onClick = { imageLauncher.launch(arrayOf("image/*")) }
        )
        ArrowPreference(
            title = stringResource(R.string.ambasu_loading_pick_gif),
            startAction = { Icon(Icons.Filled.Gif, null) },
            enabled = !importing,
            onClick = { gifLauncher.launch(arrayOf("image/gif")) }
        )
        ArrowPreference(
            title = stringResource(R.string.ambasu_loading_pick_video),
            startAction = { Icon(Icons.Filled.Movie, null) },
            enabled = !importing,
            onClick = { videoLauncher.launch(arrayOf("video/mp4", "video/quicktime", "video/webm")) }
        )
    }
}
