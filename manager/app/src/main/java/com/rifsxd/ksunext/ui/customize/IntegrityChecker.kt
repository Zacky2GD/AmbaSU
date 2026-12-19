package com.rifsxd.ksunext.ui.customize

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Base64
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.IntegrityServiceException
import com.google.android.play.core.integrity.IntegrityTokenRequest
import com.google.android.play.core.integrity.model.IntegrityErrorCode
import com.rifsxd.ksunext.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import kotlin.coroutines.resume

/**
 * AmbaSU15: read-only Play Integrity status checker.
 *
 * Runs a classic Play Integrity verdict-token request against
 * Google Play services and reports the request outcome plus the
 * device environment facts the verdict is based on. Google
 * encrypts verdicts for server-side decoding (only a backend
 * linked to the app's Play Console project can decode them), so
 * the MEETS_* rows stay "awaiting server decode" on-device and
 * the token is offered for copy/share instead. This checker never
 * spoofs, injects, or alters verdicts in any way.
 */
object IntegrityChecker {

    sealed interface TokenResult {
        data class Success(val token: String, val checkedAtMs: Long) : TokenResult
        data class Failure(val errorCode: Int?, val message: String, val checkedAtMs: Long) :
            TokenResult
    }

    data class EnvFacts(
        val verifiedBootState: String?,
        val bootloaderLocked: Boolean?,
        val vbmetaDigest: String?,
        val fingerprint: String,
        val securityPatch: String,
        val playServicesVersion: String?,
        val device: String,
    )

    private fun systemProperty(key: String): String? = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        val get = clazz.getMethod("get", String::class.java, String::class.java)
        (get.invoke(null, key, "") as? String)?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun environmentFacts(context: Context): EnvFacts {
        val gmsVersion = runCatching {
            val info = if (Build.VERSION.SDK_INT >= 33) {
                context.packageManager.getPackageInfo(
                    "com.google.android.gms",
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo("com.google.android.gms", 0)
            }
            info.versionName
        }.getOrNull()
        return EnvFacts(
            verifiedBootState = systemProperty("ro.boot.verifiedbootstate"),
            bootloaderLocked = systemProperty("ro.boot.flash.locked")?.let { it == "1" },
            vbmetaDigest = systemProperty("ro.boot.vbmeta.digest"),
            fingerprint = Build.FINGERPRINT ?: "",
            securityPatch = Build.VERSION.SECURITY_PATCH ?: "",
            playServicesVersion = gmsVersion,
            device = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
        )
    }

    /** Short, non-sensitive token fingerprint for display/logs. */
    fun tokenFingerprint(token: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(token.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    /**
     * Short, human-readable message resource for a Play Integrity
     * error code. The raw code and Google's message stay available
     * in small text on the checker screen.
     */
    fun errorMessageRes(errorCode: Int?): Int = when (errorCode) {
        IntegrityErrorCode.API_NOT_AVAILABLE -> R.string.ambasu_integrity_err_api_unavailable
        IntegrityErrorCode.PLAY_STORE_NOT_FOUND -> R.string.ambasu_integrity_err_store_missing
        IntegrityErrorCode.NETWORK_ERROR -> R.string.ambasu_integrity_err_network
        IntegrityErrorCode.PLAY_STORE_ACCOUNT_NOT_FOUND -> R.string.ambasu_integrity_err_account
        IntegrityErrorCode.APP_NOT_INSTALLED -> R.string.ambasu_integrity_err_app_not_installed
        IntegrityErrorCode.PLAY_SERVICES_NOT_FOUND -> R.string.ambasu_integrity_err_gms_missing
        IntegrityErrorCode.APP_UID_MISMATCH -> R.string.ambasu_integrity_err_uid_mismatch
        IntegrityErrorCode.TOO_MANY_REQUESTS -> R.string.ambasu_integrity_err_too_many
        IntegrityErrorCode.CANNOT_BIND_TO_SERVICE -> R.string.ambasu_integrity_err_bind
        IntegrityErrorCode.NONCE_TOO_SHORT -> R.string.ambasu_integrity_err_nonce_short
        IntegrityErrorCode.NONCE_TOO_LONG -> R.string.ambasu_integrity_err_nonce_long
        IntegrityErrorCode.GOOGLE_SERVER_UNAVAILABLE -> R.string.ambasu_integrity_err_server
        IntegrityErrorCode.NONCE_IS_NOT_BASE64 -> R.string.ambasu_integrity_err_nonce_base64
        IntegrityErrorCode.PLAY_STORE_VERSION_OUTDATED -> R.string.ambasu_integrity_err_store_outdated
        IntegrityErrorCode.PLAY_SERVICES_VERSION_OUTDATED -> R.string.ambasu_integrity_err_gms_outdated
        IntegrityErrorCode.CLOUD_PROJECT_NUMBER_IS_INVALID -> R.string.ambasu_integrity_err_project
        IntegrityErrorCode.CLIENT_TRANSIENT_ERROR -> R.string.ambasu_integrity_err_transient
        IntegrityErrorCode.INTERNAL_ERROR -> R.string.ambasu_integrity_err_internal
        else -> R.string.ambasu_integrity_err_unknown
    }

    /** Web-safe base64 alphabet check (Play Integrity nonce format). */
    private val webSafeBase64 = Regex("^[A-Za-z0-9_-]+={0,2}$")

    /**
     * Parses a Google Cloud project number from user input.
     * Valid: digits only, 6-20 characters. Returns null otherwise.
     * Play Integrity rejects requests without a valid project
     * number with CLOUD_PROJECT_NUMBER_IS_INVALID (-16).
     */
    fun parseProjectNumber(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.length !in 6..20) return null
        if (!trimmed.all { it.isDigit() }) return null
        return trimmed.toLongOrNull()
    }

    suspend fun requestToken(context: Context, cloudProjectNumber: Long): TokenResult =
        suspendCancellableCoroutine { continuation ->
            val nonceBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            // Play Integrity requires the nonce as base64 web-safe,
            // no-wrap. Plain NO_WRAP uses the standard alphabet
            // (+ and /) and fails with NONCE_IS_NOT_BASE64 (-13).
            val nonce = Base64.encodeToString(
                nonceBytes,
                Base64.URL_SAFE or Base64.NO_WRAP
            )
            DiagLog.log(
                "integrity",
                "nonce web-safe=${webSafeBase64.matches(nonce)} len=${nonce.length}"
            )
            DiagLog.log("integrity", "token request started project=present")
            val manager = IntegrityManagerFactory.create(context.applicationContext)
            val request = IntegrityTokenRequest.builder()
                .setNonce(nonce)
                .setCloudProjectNumber(cloudProjectNumber)
                .build()
            manager.requestIntegrityToken(request)
                .addOnSuccessListener { response ->
                    val token = response.token()
                    DiagLog.log(
                        "integrity",
                        "token received len=${token.length} sha=${tokenFingerprint(token)}"
                    )
                    if (continuation.isActive) {
                        continuation.resume(
                            TokenResult.Success(token, System.currentTimeMillis())
                        )
                    }
                }
                .addOnFailureListener { error ->
                    val code = (error as? IntegrityServiceException)?.errorCode
                    DiagLog.logError("integrity", "token request failed code=$code", error)
                    if (continuation.isActive) {
                        continuation.resume(
                            TokenResult.Failure(
                                errorCode = code,
                                message = error.message ?: error.javaClass.simpleName,
                                checkedAtMs = System.currentTimeMillis(),
                            )
                        )
                    }
                }
        }

    // ------------------------------------------------------------------
    // AmbaSU18: in-app verdict decoding with the user's own Google
    // Cloud service-account key. The key never leaves the device:
    // it is stored in app-private filesDir, used only to sign the
    // OAuth JWT for Google's decode endpoint, and is never logged.
    // ------------------------------------------------------------------

    data class ServiceAccount(
        val clientEmail: String,
        val privateKeyPem: String,
        val privateKeyId: String,
        val projectId: String,
    )

    data class DecodedVerdicts(
        val meetsBasic: Boolean,
        val meetsDevice: Boolean,
        val meetsStrong: Boolean,
        val appRecognition: String,
        val appLicensing: String,
        val timestampMs: Long,
        val rawJson: String,
    )

    sealed interface DecodeResult {
        data class Success(val verdicts: DecodedVerdicts) : DecodeResult
        data class Failure(val kind: Kind, val message: String) : DecodeResult

        enum class Kind { API_DISABLED, PERMISSION, NETWORK, HTTP, BAD_KEY }
    }

    private fun keyFile(context: Context): File =
        File(File(context.filesDir, "integrity"), "sa_key.json")

    /** Parses a Google Cloud service-account JSON key. Null when invalid. */
    fun parseServiceAccount(jsonText: String): ServiceAccount? = runCatching {
        val json = JSONObject(jsonText)
        val email = json.optString("client_email")
        val pem = json.optString("private_key")
        val keyId = json.optString("private_key_id")
        val projectId = json.optString("project_id")
        if (email.isBlank() || !pem.contains("PRIVATE KEY") || projectId.isBlank()) {
            null
        } else {
            ServiceAccount(email, pem, keyId, projectId)
        }
    }.getOrNull()

    /** Stores the key JSON in app-private storage. Returns the parsed key. */
    fun storeServiceAccount(context: Context, jsonText: String): ServiceAccount? {
        val parsed = parseServiceAccount(jsonText) ?: return null
        return runCatching {
            val file = keyFile(context)
            file.parentFile?.mkdirs()
            file.writeText(jsonText)
            DiagLog.log("integrity", "service account key stored project=${parsed.projectId}")
            parsed
        }.getOrNull()
    }

    fun loadServiceAccount(context: Context): ServiceAccount? = runCatching {
        val file = keyFile(context)
        if (!file.isFile) null else parseServiceAccount(file.readText())
    }.getOrNull()

    fun removeServiceAccount(context: Context) {
        runCatching { keyFile(context).delete() }
        DiagLog.log("integrity", "service account key removed")
    }

    fun enableApiUrl(projectId: String): String =
        "https://console.cloud.google.com/apis/library/playintegrity.googleapis.com?project=$projectId"

    private fun base64Url(bytes: ByteArray): String =
        java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    /**
     * Builds the RS256 service-account JWT for the Play Integrity
     * OAuth scope. Pure java.* crypto so the exact construction is
     * reproducible off-device.
     */
    internal fun buildServiceAccountJwt(sa: ServiceAccount, nowSeconds: Long): String {
        val header = JSONObject()
            .put("alg", "RS256")
            .put("typ", "JWT")
            .put("kid", sa.privateKeyId)
        val claims = JSONObject()
            .put("iss", sa.clientEmail)
            .put("scope", "https://www.googleapis.com/auth/playintegrity")
            .put("aud", "https://oauth2.googleapis.com/token")
            .put("iat", nowSeconds)
            .put("exp", nowSeconds + 3600)
        val signingInput = base64Url(header.toString().toByteArray(Charsets.UTF_8)) +
            "." + base64Url(claims.toString().toByteArray(Charsets.UTF_8))
        val pemBody = sa.privateKeyPem
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replace("\\s".toRegex(), "")
        val keyBytes = java.util.Base64.getDecoder().decode(pemBody)
        val privateKey = KeyFactory.getInstance("RSA")
            .generatePrivate(PKCS8EncodedKeySpec(keyBytes))
        val signature = Signature.getInstance("SHA256withRSA").apply {
            initSign(privateKey)
            update(signingInput.toByteArray(Charsets.US_ASCII))
        }.sign()
        return signingInput + "." + base64Url(signature)
    }

    private data class HttpReply(val code: Int, val body: String)

    private fun postForm(url: String, formBody: String): HttpReply {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 20000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        conn.outputStream.use { it.write(formBody.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        return HttpReply(code, body)
    }

    private fun postJson(url: String, bearer: String, jsonBody: String): HttpReply {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 20000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer $bearer")
        }
        conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        return HttpReply(code, body)
    }

    /** Parses a decodeIntegrityToken response body. Null when malformed. */
    internal fun parseDecodedPayload(responseJson: String): DecodedVerdicts? = runCatching {
        val payload = JSONObject(responseJson).getJSONObject("tokenPayloadExternal")
        val labels = payload.getJSONObject("deviceIntegrity")
            .optJSONArray("deviceRecognitionVerdict")
        val met = mutableSetOf<String>()
        if (labels != null) {
            for (i in 0 until labels.length()) met.add(labels.optString(i))
        }
        // Google's labels are cumulative: DEVICE implies BASIC
        // criteria met, STRONG implies both.
        val strong = "MEETS_STRONG_INTEGRITY" in met
        val device = strong || "MEETS_DEVICE_INTEGRITY" in met
        val basic = device || "MEETS_BASIC_INTEGRITY" in met
        DecodedVerdicts(
            meetsBasic = basic,
            meetsDevice = device,
            meetsStrong = strong,
            appRecognition = payload.optJSONObject("appIntegrity")
                ?.optString("appRecognitionVerdict", "") ?: "",
            appLicensing = payload.optJSONObject("accountDetails")
                ?.optString("appLicensingVerdict", "") ?: "",
            timestampMs = payload.optJSONObject("requestDetails")
                ?.optString("timestampMillis", "0")?.toLongOrNull() ?: 0L,
            rawJson = JSONObject(responseJson).toString(2),
        )
    }.getOrNull()

    /**
     * Decodes a verdict token through Google's decode endpoint
     * using the stored service-account key. Logs HTTP statuses
     * only — never the key, JWT, or token contents.
     */
    suspend fun decodeToken(
        context: Context,
        sa: ServiceAccount,
        token: String,
    ): DecodeResult = withContext(Dispatchers.IO) {
        try {
            val jwt = buildServiceAccountJwt(sa, System.currentTimeMillis() / 1000)
            val form = "grant_type=" + URLEncoder.encode(
                "urn:ietf:params:oauth:grant-type:jwt-bearer", "UTF-8"
            ) + "&assertion=" + URLEncoder.encode(jwt, "UTF-8")
            val oauth = postForm("https://oauth2.googleapis.com/token", form)
            DiagLog.log("integrity", "decode oauth http=${oauth.code}")
            if (oauth.code !in 200..299) {
                return@withContext DecodeResult.Failure(
                    DecodeResult.Kind.BAD_KEY,
                    "OAuth HTTP ${oauth.code}"
                )
            }
            val accessToken = JSONObject(oauth.body).optString("access_token")
            if (accessToken.isBlank()) {
                return@withContext DecodeResult.Failure(
                    DecodeResult.Kind.BAD_KEY, "OAuth reply missing access_token"
                )
            }
            val packageName = context.packageName
            val decode = postJson(
                "https://playintegrity.googleapis.com/v1/$packageName:decodeIntegrityToken",
                accessToken,
                JSONObject().put("integrityToken", token).toString()
            )
            DiagLog.log("integrity", "decode http=${decode.code}")
            if (decode.code in 200..299) {
                val verdicts = parseDecodedPayload(decode.body)
                if (verdicts != null) {
                    DiagLog.log(
                        "integrity",
                        "decoded basic=${verdicts.meetsBasic} device=${verdicts.meetsDevice}" +
                            " strong=${verdicts.meetsStrong} app=${verdicts.appRecognition}"
                    )
                    return@withContext DecodeResult.Success(verdicts)
                }
                return@withContext DecodeResult.Failure(
                    DecodeResult.Kind.HTTP, "Malformed decode reply"
                )
            }
            val errorText = runCatching {
                JSONObject(decode.body).optJSONObject("error")?.optString("message", "")
            }.getOrNull().orEmpty()
            val kind = when {
                decode.body.contains("SERVICE_DISABLED") -> DecodeResult.Kind.API_DISABLED
                decode.code == 403 -> DecodeResult.Kind.PERMISSION
                else -> DecodeResult.Kind.HTTP
            }
            DecodeResult.Failure(kind, "HTTP ${decode.code} $errorText".trim())
        } catch (e: Exception) {
            DiagLog.logError("integrity", "decode failed", e)
            DecodeResult.Failure(
                DecodeResult.Kind.NETWORK,
                e.message ?: e.javaClass.simpleName
            )
        }
    }
}
