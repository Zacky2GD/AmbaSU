package com.rifsxd.ksunext.ui.customize

import android.content.Context
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.rifsxd.ksunext.R
import kotlinx.coroutines.delay
import java.security.MessageDigest
import java.security.SecureRandom
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * AmbaSU10: in-app PIN lock.
 *
 * Storage: salted SHA-256 hash (16-byte random salt, 10k iterations)
 * in app-private prefs — the PIN itself is never stored. Wrong PINs
 * escalate a lockout (5 fails -> 30s, doubling to a 5-minute cap),
 * persisted across process death. Biometric unlock is an optional
 * alternative; the PIN always works as fallback.
 */
object PinLockManager {
    private const val ITERATIONS = 10_000
    private const val FAILS_BEFORE_LOCKOUT = 5

    fun isPinSet(context: Context): Boolean =
        !CustomizePrefs.prefs(context).getString(CustomizePrefs.KEY_PIN_HASH, null).isNullOrBlank()

    fun isBiometricEnabled(context: Context): Boolean =
        CustomizePrefs.prefs(context).getBoolean(CustomizePrefs.KEY_PIN_BIOMETRIC, false)

    fun setBiometricEnabled(context: Context, enabled: Boolean) {
        CustomizePrefs.prefs(context).edit { putBoolean(CustomizePrefs.KEY_PIN_BIOMETRIC, enabled) }
    }

    /** True when the device can do strong biometric auth right now. */
    fun biometricAvailable(context: Context): Boolean =
        BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS

    fun setPin(context: Context, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hash(pin, salt)
        CustomizePrefs.prefs(context).edit {
            putString(CustomizePrefs.KEY_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            putString(CustomizePrefs.KEY_PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            putInt(CustomizePrefs.KEY_PIN_FAILS, 0)
            putLong(CustomizePrefs.KEY_PIN_LOCKOUT_UNTIL, 0L)
        }
        DiagLog.log("pin", "PIN set")
    }

    fun removePin(context: Context) {
        CustomizePrefs.prefs(context).edit {
            remove(CustomizePrefs.KEY_PIN_HASH)
            remove(CustomizePrefs.KEY_PIN_SALT)
            putInt(CustomizePrefs.KEY_PIN_FAILS, 0)
            putLong(CustomizePrefs.KEY_PIN_LOCKOUT_UNTIL, 0L)
        }
        DiagLog.log("pin", "PIN removed")
    }

    /** Seconds remaining in lockout, 0 when entry is open. */
    fun lockoutSecondsLeft(context: Context): Long {
        val until = CustomizePrefs.prefs(context)
            .getLong(CustomizePrefs.KEY_PIN_LOCKOUT_UNTIL, 0L)
        val left = (until - System.currentTimeMillis()) / 1000
        return if (left > 0) left else 0
    }

    /** Verifies [pin]; records failures and arms the lockout. */
    fun verify(context: Context, pin: String): Boolean {
        if (lockoutSecondsLeft(context) > 0) return false
        val p = CustomizePrefs.prefs(context)
        val saltB64 = p.getString(CustomizePrefs.KEY_PIN_SALT, null) ?: return false
        val hashB64 = p.getString(CustomizePrefs.KEY_PIN_HASH, null) ?: return false
        val salt = runCatching { Base64.decode(saltB64, Base64.NO_WRAP) }.getOrNull() ?: return false
        val expected = runCatching { Base64.decode(hashB64, Base64.NO_WRAP) }.getOrNull() ?: return false
        val ok = MessageDigest.isEqual(hash(pin, salt), expected)
        if (ok) {
            p.edit {
                putInt(CustomizePrefs.KEY_PIN_FAILS, 0)
                putLong(CustomizePrefs.KEY_PIN_LOCKOUT_UNTIL, 0L)
            }
        } else {
            val fails = p.getInt(CustomizePrefs.KEY_PIN_FAILS, 0) + 1
            val lockoutSec = if (fails >= FAILS_BEFORE_LOCKOUT) {
                val over = fails - FAILS_BEFORE_LOCKOUT
                minOf(30L shl minOf(over, 4), 300L)
            } else 0L
            p.edit {
                putInt(CustomizePrefs.KEY_PIN_FAILS, fails)
                if (lockoutSec > 0) {
                    putLong(
                        CustomizePrefs.KEY_PIN_LOCKOUT_UNTIL,
                        System.currentTimeMillis() + lockoutSec * 1000
                    )
                }
            }
            DiagLog.log("pin", "wrong PIN (fails=$fails lockout=${lockoutSec}s)")
        }
        return ok
    }

    private fun hash(pin: String, salt: ByteArray): ByteArray {
        var digest = MessageDigest.getInstance("SHA-256").apply {
            update(salt)
            update(pin.toByteArray(Charsets.UTF_8))
        }.digest()
        repeat(ITERATIONS - 1) {
            digest = MessageDigest.getInstance("SHA-256").digest(digest + salt)
        }
        return digest
    }
}

/**
 * Miuix-styled PIN pad: filled dots, 1-9/0 grid, backspace, optional
 * biometric button. [onComplete] fires when [length] digits are entered
 * (or via the confirm action when [requireConfirm] for variable-length
 * PIN entry during setup, where the check button submits).
 */
@Composable
fun PinPad(
    title: String,
    subtitle: String? = null,
    error: String? = null,
    lockedSeconds: Long = 0,
    showBiometric: Boolean = false,
    onBiometric: () -> Unit = {},
    onSubmit: (String) -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    var pin by remember { mutableStateOf("") }
    var secondsLeft by remember { mutableStateOf(lockedSeconds) }

    LaunchedEffect(lockedSeconds) {
        secondsLeft = lockedSeconds
        while (secondsLeft > 0) {
            delay(1000)
            secondsLeft--
        }
    }
    val locked = secondsLeft > 0

    fun press(digit: String) {
        if (locked || pin.length >= 8) return
        pin += digit
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = scheme.onBackground,
            textAlign = TextAlign.Center
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                fontSize = 13.sp,
                color = scheme.onBackground.copy(alpha = 0.65f),
                textAlign = TextAlign.Center
            )
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(8) { i ->
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                i < pin.length -> scheme.primary
                                i < 4 -> scheme.onBackground.copy(alpha = 0.35f)
                                else -> scheme.onBackground.copy(alpha = 0.12f)
                            }
                        )
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = when {
                locked -> stringResource(R.string.ambasu_pin_locked_out, secondsLeft.toInt())
                error != null -> error
                pin.length in 1..3 -> stringResource(R.string.ambasu_pin_too_short)
                else -> ""
            },
            fontSize = 13.sp,
            color = if (locked || error != null) scheme.error else scheme.onBackground.copy(alpha = 0.5f),
            textAlign = TextAlign.Center,
            modifier = Modifier.height(20.dp)
        )
        Spacer(Modifier.height(8.dp))

        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
        )
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                row.forEach { digit ->
                    PinKey(digit, enabled = !locked) { press(digit) }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showBiometric) {
                IconButton(onClick = onBiometric, modifier = Modifier.size(64.dp)) {
                    Icon(
                        Icons.Filled.Fingerprint,
                        stringResource(R.string.ambasu_pin_use_biometric),
                        tint = scheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            } else {
                Spacer(Modifier.width(64.dp))
            }
            PinKey("0", enabled = !locked) { press("0") }
            IconButton(
                onClick = { if (!locked) pin = pin.dropLast(1) },
                modifier = Modifier.size(64.dp)
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Backspace,
                    stringResource(R.string.ambasu_pin_delete),
                    tint = scheme.onBackground.copy(alpha = 0.7f),
                    modifier = Modifier.size(26.dp)
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(
                    if (pin.length >= 4 && !locked) scheme.primary
                    else scheme.onBackground.copy(alpha = 0.12f)
                )
                .clickable(enabled = pin.length >= 4 && !locked) {
                    val entered = pin
                    pin = ""
                    onSubmit(entered)
                }
                .padding(horizontal = 32.dp, vertical = 12.dp)
        ) {
            Text(
                text = stringResource(R.string.ambasu_apply),
                color = if (pin.length >= 4 && !locked) androidx.compose.ui.graphics.Color.White
                else scheme.onBackground.copy(alpha = 0.4f),
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun PinKey(digit: String, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHigh.copy(alpha = if (enabled) 0.6f else 0.25f))
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = digit,
            fontSize = 24.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onBackground.copy(alpha = if (enabled) 1f else 0.4f)
        )
    }
}
