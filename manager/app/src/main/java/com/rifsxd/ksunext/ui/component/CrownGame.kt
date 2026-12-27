package com.rifsxd.ksunext.ui.component

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.rifsxd.ksunext.R
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.random.Random

/**
 * AmbaSU29: crown-catcher mini-game for the flashing screen. Pure UI-thread
 * Canvas work; the flash itself runs on IO as before and is never touched.
 * The game only advances while [running] (flash in progress); when the
 * flash finishes it freezes and shows the result.
 */
private data class FallingCrown(val x: Float, var y: Float, val speed: Float)

@Composable
fun CrownCatcherGame(running: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }
    var best by remember { mutableIntStateOf(prefs.getInt("crown_game_best", 0)) }
    var score by remember { mutableIntStateOf(0) }
    var lives by remember { mutableIntStateOf(3) }
    var started by remember { mutableStateOf(false) }
    var gameOver by remember { mutableStateOf(false) }
    var catcherX by remember { mutableFloatStateOf(0.5f) }
    val crowns = remember { mutableStateListOf<FallingCrown>() }
    val scheme = MiuixTheme.colorScheme

    fun reset() {
        score = 0
        lives = 3
        crowns.clear()
        gameOver = false
        started = true
    }

    LaunchedEffect(running, gameOver) {
        if (!running || gameOver) return@LaunchedEffect
        if (!started) reset()
        var lastFrame = 0L
        var sinceSpawn = 0L
        while (true) {
            withFrameMillis { frame ->
                if (lastFrame == 0L) {
                    lastFrame = frame
                    return@withFrameMillis
                }
                val dt = (frame - lastFrame).coerceIn(0, 50) / 1000f
                lastFrame = frame
                sinceSpawn += (dt * 1000).toLong()
                val spawnEvery = (750 - score * 12).coerceAtLeast(320)
                if (sinceSpawn >= spawnEvery) {
                    sinceSpawn = 0
                    crowns += FallingCrown(
                        x = Random.nextFloat().coerceIn(0.06f, 0.94f),
                        y = -0.05f,
                        speed = 0.28f + Random.nextFloat() * 0.18f + score * 0.004f,
                    )
                }
                val iterator = crowns.listIterator()
                while (iterator.hasNext()) {
                    val crown = iterator.next()
                    crown.y += crown.speed * dt
                    when {
                        crown.y in 0.86f..0.97f && abs(crown.x - catcherX) < 0.11f -> {
                            iterator.remove()
                            score++
                            if (score > best) {
                                best = score
                                prefs.edit { putInt("crown_game_best", best) }
                            }
                        }
                        crown.y > 1.02f -> {
                            iterator.remove()
                            lives--
                            if (lives <= 0) {
                                gameOver = true
                            }
                        }
                    }
                }
            }
            if (gameOver) break
        }
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.ambasu_game_score, score),
                fontSize = 15.sp,
                color = scheme.onSurface,
            )
            Text(
                text = stringResource(R.string.ambasu_game_lives, lives),
                fontSize = 15.sp,
                color = scheme.onSurface,
            )
            Text(
                text = stringResource(R.string.ambasu_game_best, best),
                fontSize = 15.sp,
                color = scheme.onSurface.copy(alpha = 0.6f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(scheme.surfaceContainerHigh)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        if (gameOver && running) reset()
                        catcherX = (offset.x / size.width).coerceIn(0.06f, 0.94f)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        catcherX = (change.position.x / size.width).coerceIn(0.06f, 0.94f)
                    }
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                // Falling crowns
                for (crown in crowns) {
                    drawCrown(
                        center = Offset(crown.x * w, crown.y * h),
                        sizePx = w * 0.09f,
                        color = Color(0xFFFFC93C),
                    )
                }
                // Catcher: a wide crown tray near the bottom
                val trayY = h * 0.92f
                val trayHalf = w * 0.11f
                val trayPath = Path().apply {
                    moveTo(catcherX * w - trayHalf, trayY)
                    lineTo(catcherX * w - trayHalf * 0.75f, trayY + h * 0.045f)
                    lineTo(catcherX * w + trayHalf * 0.75f, trayY + h * 0.045f)
                    lineTo(catcherX * w + trayHalf, trayY)
                    close()
                }
                drawPath(trayPath, color = Color(0xFF7C4DFF))
                drawCrown(
                    center = Offset(catcherX * w, trayY - h * 0.012f),
                    sizePx = w * 0.07f,
                    color = Color(0xFFFFC93C),
                )
            }
            when {
                gameOver -> GameOverlay(
                    title = stringResource(R.string.ambasu_game_over, score),
                    subtitle = stringResource(R.string.ambasu_game_tap_retry),
                )
                !running && started -> GameOverlay(
                    title = stringResource(R.string.ambasu_game_done, score),
                    subtitle = stringResource(R.string.ambasu_game_best, best),
                )
                !started -> GameOverlay(
                    title = stringResource(R.string.ambasu_game_title),
                    subtitle = stringResource(R.string.ambasu_game_hint),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.ambasu_game_hint),
            fontSize = 13.sp,
            color = scheme.onSurface.copy(alpha = 0.6f),
        )
    }
}

@Composable
private fun GameOverlay(title: String, subtitle: String) {
    val scheme = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.surface.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp),
        ) {
            Text(text = title, fontSize = 22.sp, color = scheme.onSurface)
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                fontSize = 14.sp,
                color = scheme.onSurface.copy(alpha = 0.7f),
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCrown(
    center: Offset,
    sizePx: Float,
    color: Color,
) {
    val half = sizePx / 2f
    val top = center.y - half * 0.7f
    val bottom = center.y + half * 0.7f
    val path = Path().apply {
        moveTo(center.x - half, bottom)
        lineTo(center.x - half, top + half * 0.5f)
        lineTo(center.x - half * 0.45f, top + half * 0.95f)
        lineTo(center.x, top)
        lineTo(center.x + half * 0.45f, top + half * 0.95f)
        lineTo(center.x + half, top + half * 0.5f)
        lineTo(center.x + half, bottom)
        close()
    }
    drawPath(path, color = color)
    // Crown jewels
    drawCircle(Color(0xFFE91E63), radius = sizePx * 0.07f, center = Offset(center.x, center.y + half * 0.25f))
    drawCircle(Color(0xFF2196F3), radius = sizePx * 0.055f, center = Offset(center.x - half * 0.5f, center.y + half * 0.3f))
    drawCircle(Color(0xFF4CAF50), radius = sizePx * 0.055f, center = Offset(center.x + half * 0.5f, center.y + half * 0.3f))
}
