package com.rifsxd.ksunext.ui.customize

import android.content.Context
import com.rifsxd.ksunext.R
import android.webkit.CookieManager
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Minimal clean-room InnerTube client for YouTube Music streaming
 * (AmbaSU5). Written from the public InnerTube request/response shapes —
 * the same unofficial backend the YouTube Music web app uses. No
 * third-party code; networking is plain HttpURLConnection + org.json so
 * the build needs no new dependencies.
 *
 * Signed-out flow (verified live from the build VM on 2026-12-18):
 *  - visitorData + API key are scraped from the music.youtube.com page.
 *  - Search uses the WEB_REMIX client with the "songs" filter params.
 *  - Stream URLs come from the player clients below, which return
 *    direct adaptiveFormats URLs — no signature deciphering needed.
 *
 * AmbaSU8 stream fix: on-device playback failed while VM tests passed.
 * Live probing found the wall: googlevideo serves only the first ~1MB
 * of ANDROID/IOS-client URLs without a PO token — range requests
 * starting at >=1MB return 403, so ExoPlayer dies mid-track. Some
 * clients/networks are not capped that way (ANDROID_VR historically
 * was not, but datacenter IPs get LOGIN_REQUIRED on it). Resolution
 * therefore walks a client matrix and *probes* each candidate URL
 * with a 1KB range request beyond 1MB; the first client whose URL
 * passes the probe wins. Every attempt is written to [DiagLog] so a
 * shared log shows exactly which wall each client hit. If every
 * client is capped, the first capped URL is returned as a last resort
 * (plays the first ~1MB) and the log says so — the durable fix for
 * that case is BotGuard PO-token generation, tracked for a later
 * revision once a device log confirms the wall.
 *
 * Signed-in flow: cookies captured from a WebView login are stored in
 * app-private prefs and sent with a SAPISIDHASH Authorization header,
 * unlocking library/playlist browsing. Sign-out wipes them.
 *
 * Everything here is best-effort: YouTube can change or block these
 * endpoints at any time. Failures surface as [YtException] with a
 * user-readable message; nothing here may crash the app.
 */

class YtException(message: String) : Exception(message)

data class YtSong(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val thumbnailUrl: String?,
)

/** AmbaSU14: Apple-style search filter chips. ALL behaves as SONGS. */
enum class YtSearchFilter { ALL, SONGS, VIDEOS, ALBUMS, ARTISTS }

data class YtPlaylist(
    val browseId: String,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String?,
)

/** One recommendations shelf: playable songs plus any playlist cards. */
data class YtShelf(
    val title: String,
    val songs: List<YtSong>,
    val playlists: List<YtPlaylist>,
)

object YtMusicClient {
    private const val ORIGIN = "https://music.youtube.com"
    private const val WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val ANDROID_UA = "com.google.android.youtube/21.26.364 (Linux; U; Android 14)"
    private const val IOS_UA =
        "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)"
    private const val ANDROID_VR_UA =
        "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
    private const val ANDROID_MUSIC_UA =
        "com.google.android.apps.youtube.music/8.39.42 (Linux; U; Android 14) gzip"
    private const val VISIONOS_UA =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15"
    // Public web-client key printed in every music.youtube.com page; only
    // used if the page scrape fails. Not a credential.
    private const val FALLBACK_API_KEY = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30"
    private const val SONGS_FILTER_PARAMS = "EgWKAQIIAWoKEAoQAxAEEAkQBQ=="
    // AmbaSU14: standard WEB_REMIX search filter params for the
    // Apple-style chips (videos / albums / artists).
    private const val VIDEOS_FILTER_PARAMS = "EgWKAQIQAWoKEAoQAxAEEAkQBQ=="
    private const val ALBUMS_FILTER_PARAMS = "EgWKAQIYAWoKEAoQAxAEEAkQBQ=="
    private const val ARTISTS_FILTER_PARAMS = "EgWKAQIgAWoKEAoQAxAEEAkQBQ=="

    @Volatile private var appContext: Context? = null

    /** Localized user-facing string; appContext is captured in ensureBootstrap. */
    private fun str(resId: Int, vararg args: Any): String =
        appContext?.getString(resId, *args) ?: ""

    @Volatile private var visitorData: String? = null
    @Volatile private var apiKey: String? = null

    /** A resolved stream plus the client identity ExoPlayer must present. */
    data class ResolvedStream(val url: String, val clientName: String, val userAgent: String)

    // videoId -> (stream, expiryMs)
    private val streamCache = mutableMapOf<String, Pair<ResolvedStream, Long>>()

    /** Name of the client whose stream URL is cached for [videoId], if any. */
    fun cachedStreamClient(videoId: String): String? = streamCache[videoId]?.first?.clientName

    // -- session ------------------------------------------------------------

    fun isSignedIn(context: Context): Boolean =
        !CustomizePrefs.prefs(context).getString(CustomizePrefs.KEY_YT_COOKIES, null).isNullOrBlank()

    fun saveCookies(context: Context, cookies: String) {
        CustomizePrefs.prefs(context).edit { putString(CustomizePrefs.KEY_YT_COOKIES, cookies) }
        DiagLog.log("yt", "signed in (cookies stored, values never logged)")
    }

    fun signOut(context: Context) {
        CustomizePrefs.prefs(context).edit { remove(CustomizePrefs.KEY_YT_COOKIES) }
        runCatching { CookieManager.getInstance().removeAllCookies(null) }
        DiagLog.log("yt", "signed out")
    }

    private fun cookies(context: Context): String? =
        CustomizePrefs.prefs(context).getString(CustomizePrefs.KEY_YT_COOKIES, null)?.takeIf { it.isNotBlank() }

    private fun sapisid(cookieHeader: String): String? {
        val map = cookieHeader.split(";").mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i).trim() to it.substring(i + 1).trim()
        }.toMap()
        return map["SAPISID"] ?: map["__Secure-3PAPISID"] ?: map["__Secure-1PAPISID"]
    }

    private fun authHeader(cookieHeader: String): String? {
        val sid = sapisid(cookieHeader) ?: return null
        val ts = System.currentTimeMillis() / 1000
        val digest = MessageDigest.getInstance("SHA-1")
            .digest("$ts $sid $ORIGIN".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return "SAPISIDHASH ${ts}_$digest"
    }

    // -- bootstrap ----------------------------------------------------------

    private suspend fun ensureBootstrap(context: Context) {
        appContext = context.applicationContext
        if (visitorData != null && apiKey != null) return
        val prefs = CustomizePrefs.prefs(context)
        visitorData = prefs.getString(CustomizePrefs.KEY_YT_VISITOR_DATA, null)
        apiKey = prefs.getString(CustomizePrefs.KEY_YT_API_KEY, null)
        if (visitorData != null && apiKey != null) return
        withContext(Dispatchers.IO) {
            val html = httpGetText(ORIGIN + "/", WEB_UA)
                ?: throw YtException(str(R.string.ambasu_yt_err_unreachable))
            val vd = Regex("\"VISITOR_DATA\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
            val key = Regex("\"INNERTUBE_API_KEY\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
            if (vd != null) visitorData = vd
            apiKey = key ?: FALLBACK_API_KEY
            prefs.edit {
                visitorData?.let { putString(CustomizePrefs.KEY_YT_VISITOR_DATA, it) }
                putString(CustomizePrefs.KEY_YT_API_KEY, apiKey)
            }
        }
        if (visitorData == null) throw YtException(str(R.string.ambasu_yt_err_no_session))
    }

    private fun invalidateBootstrap(context: Context) {
        visitorData = null
        CustomizePrefs.prefs(context).edit { remove(CustomizePrefs.KEY_YT_VISITOR_DATA) }
    }

    // -- HTTP ---------------------------------------------------------------

    private fun httpGetText(url: String, ua: String): String? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", ua)
            setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            conn.inputStream.bufferedReader().use(BufferedReader::readText)
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun httpPostJson(
        url: String,
        body: JSONObject,
        ua: String,
        cookieHeader: String?,
        endpoint: String = "?",
    ): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 25_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("User-Agent", ua)
            setRequestProperty("Origin", ORIGIN)
            setRequestProperty("Referer", "$ORIGIN/")
            visitorData?.let { setRequestProperty("X-Goog-Visitor-Id", it) }
            if (cookieHeader != null) {
                setRequestProperty("Cookie", cookieHeader)
                authHeader(cookieHeader)?.let { setRequestProperty("Authorization", it) }
                setRequestProperty("X-Goog-AuthUser", "0")
            }
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
            DiagLog.log("yt", "POST $endpoint -> HTTP $code")
            if (code !in 200..299) {
                throw YtException(
                    when (code) {
                        400, 403 -> str(R.string.ambasu_yt_err_blocked)
                        429 -> str(R.string.ambasu_yt_err_rate_limited)
                        else -> str(R.string.ambasu_yt_err_http, code)
                    }
                )
            }
            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun webContext(): JSONObject = JSONObject().put(
        "client", JSONObject()
            .put("clientName", "WEB_REMIX")
            .put("clientVersion", "1.20260707.12.00")
            .put("hl", "en")
            .put("gl", "US")
            .put("visitorData", visitorData ?: "")
    )

    private suspend fun innertube(
        context: Context,
        endpoint: String,
        body: JSONObject,
        ua: String = WEB_UA,
        authenticated: Boolean = false,
    ): JSONObject {
        ensureBootstrap(context)
        val key = apiKey ?: FALLBACK_API_KEY
        val cookieHeader = if (authenticated) cookies(context) else null
        if (authenticated && cookieHeader == null) throw YtException(str(R.string.ambasu_yt_err_sign_in_first))
        return withContext(Dispatchers.IO) {
            try {
                httpPostJson("$ORIGIN/youtubei/v1/$endpoint?key=$key&prettyPrint=false", body, ua, cookieHeader, endpoint)
            } catch (e: YtException) {
                // Stale visitorData is the usual cause of sudden 400/403s;
                // refresh once and retry before surfacing the error.
                if (e.message?.contains("blocked") == true) {
                    DiagLog.log("yt", "$endpoint blocked; refreshing visitorData and retrying")
                    invalidateBootstrap(context)
                    ensureBootstrap(context)
                    val newKey = apiKey ?: FALLBACK_API_KEY
                    httpPostJson("$ORIGIN/youtubei/v1/$endpoint?key=$newKey&prettyPrint=false", body, ua, cookieHeader, endpoint)
                } else throw e
            }
        }
    }

    // -- search -------------------------------------------------------------

    suspend fun search(context: Context, query: String): List<YtSong> =
        search(context, query, YtSearchFilter.SONGS)

    /**
     * AmbaSU14: Apple-style search filter chips. SONGS and VIDEOS run
     * the real InnerTube search with the matching filter params
     * (videos parse through the same responsive-item walker and are
     * playable); ALBUMS and ARTISTS return browse items instead —
     * see [searchBrowse].
     */
    suspend fun search(context: Context, query: String, filter: YtSearchFilter): List<YtSong> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val params = when (filter) {
            YtSearchFilter.VIDEOS -> VIDEOS_FILTER_PARAMS
            else -> SONGS_FILTER_PARAMS
        }
        val body = JSONObject()
            .put("context", webContext())
            .put("query", q)
            .put("params", params)
        val resp = innertube(context, "search", body)
        val songs = mutableListOf<YtSong>()
        val seen = mutableSetOf<String>()
        collectSongs(resp, songs, seen)
        DiagLog.log("yt", "search \"$q\" [$filter] -> ${songs.size} songs")
        if (songs.isEmpty()) throw YtException(str(R.string.ambasu_yt_err_no_songs, q))
        return songs
    }

    /**
     * AmbaSU14: browse-item search for the Albums / Artists chips.
     * Returns YtPlaylist-shaped rows (browseId + title + subtitle);
     * album rows open through [playlistTracks], artist rows re-run
     * a songs search for that artist.
     */
    suspend fun searchBrowse(context: Context, query: String, filter: YtSearchFilter): List<YtPlaylist> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val params = when (filter) {
            YtSearchFilter.ALBUMS -> ALBUMS_FILTER_PARAMS
            YtSearchFilter.ARTISTS -> ARTISTS_FILTER_PARAMS
            else -> SONGS_FILTER_PARAMS
        }
        val body = JSONObject()
            .put("context", webContext())
            .put("query", q)
            .put("params", params)
        val resp = innertube(context, "search", body)
        val items = mutableListOf<YtPlaylist>()
        val seen = mutableSetOf<String>()
        collectBrowseItems(resp, items, seen)
        DiagLog.log("yt", "search \"$q\" [$filter] -> ${items.size} browse items")
        if (items.isEmpty()) throw YtException(str(R.string.ambasu_yt_err_no_songs, q))
        return items
    }

    /** Walks a response collecting browse-target responsive items (albums, artists). */
    private fun collectBrowseItems(node: Any?, out: MutableList<YtPlaylist>, seen: MutableSet<String>) {
        when (node) {
            is JSONObject -> {
                val item = node.optJSONObject("musicResponsiveListItemRenderer")
                if (item != null) parseBrowseItem(item)?.let { p ->
                    if (seen.add(p.browseId)) out += p
                }
                val keys = node.keys()
                while (keys.hasNext()) collectBrowseItems(node.opt(keys.next()), out, seen)
            }
            is JSONArray -> for (i in 0 until node.length()) collectBrowseItems(node.opt(i), out, seen)
        }
    }

    private fun parseBrowseItem(item: JSONObject): YtPlaylist? {
        val browseId = item.optJSONObject("navigationEndpoint")
            ?.optJSONObject("browseEndpoint")
            ?.optString("browseId")
            ?.takeIf { it.isNotBlank() } ?: return null
        val columns = item.optJSONArray("flexColumns") ?: return null
        val title = runsText(columns.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")) ?: return null
        val subtitle = runsText(columns.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")).orEmpty()
        val thumb = item.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?.let { arr -> if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null }
        return YtPlaylist(browseId, title, subtitle, thumb?.takeIf { it.isNotBlank() })
    }

    /** Walks any InnerTube response collecting musicResponsiveListItemRenderer songs. */
    private fun collectSongs(node: Any?, out: MutableList<YtSong>, seen: MutableSet<String>) {
        when (node) {
            is JSONObject -> {
                val item = node.optJSONObject("musicResponsiveListItemRenderer")
                if (item != null) parseResponsiveItem(item)?.let { s ->
                    if (seen.add(s.videoId)) out += s
                }
                val keys = node.keys()
                while (keys.hasNext()) collectSongs(node.opt(keys.next()), out, seen)
            }
            is JSONArray -> for (i in 0 until node.length()) collectSongs(node.opt(i), out, seen)
        }
    }

    private fun parseResponsiveItem(item: JSONObject): YtSong? {
        val videoId = findVideoId(item) ?: return null
        val columns = item.optJSONArray("flexColumns") ?: return null
        val title = runsText(columns.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")) ?: return null
        val meta = runsText(columns.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")).orEmpty()
        // Meta runs look like: "Artist • Album • 3:45" (album may be absent).
        val parts = meta.split("•").map { it.trim() }.filter { it.isNotEmpty() }
        val durationPart = parts.lastOrNull { it.matches(Regex("\\d+:\\d{2}(:\\d{2})?")) }
        val artist = parts.firstOrNull { it != durationPart }.orEmpty()
        val thumb = item.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?.let { arr -> if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null }
        return YtSong(videoId, title, artist, parseDurationMs(durationPart), thumb?.takeIf { it.isNotBlank() })
    }

    private fun findVideoId(item: JSONObject): String? {
        item.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() }?.let { return it }
        val overlay = item.optJSONObject("overlay")
            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicPlayButtonRenderer")
            ?.optJSONObject("playNavigationEndpoint")
            ?.optJSONObject("watchEndpoint")
            ?.optString("videoId")
        if (!overlay.isNullOrBlank()) return overlay
        val nav = item.optJSONObject("navigationEndpoint")
            ?.optJSONObject("watchEndpoint")
            ?.optString("videoId")
        return nav?.takeIf { it.isNotBlank() }
    }

    private fun runsText(textObj: JSONObject?): String? {
        val runs = textObj?.optJSONArray("runs") ?: return null
        val sb = StringBuilder()
        for (i in 0 until runs.length()) sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        return sb.toString().trim().takeIf { it.isNotEmpty() }
    }

    private fun parseDurationMs(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        val parts = text.split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]) * 1000
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000
            else -> 0L
        }
    }

    // -- stream resolution ----------------------------------------------------

    private data class ClientSpec(val name: String, val client: JSONObject, val ua: String)

    /**
     * Player-client matrix in preference order (AmbaSU9, BitChord study):
     *
     * 1. VISIONOS — ecosystem consensus anonymous path: direct cipher-free
     *    URLs, no PO token, no n-throttling; its URLs accept plain,
     *    open-ended, and bounded range requests alike.
     * 2. ANDROID_MUSIC — BitChord's fix: this client bypasses PO-token
     *    enforcement on stream fetches, the root cause of 403s on larger
     *    audio requests from other clients.
     * 3. ANDROID / IOS — resolve widely, but their URLs can be PO-token
     *    capped; the bounded-range probe below verifies per network and
     *    the chunked DataSource fetches them in bounded ranges.
     * 4. ANDROID_VR — LOGIN_REQUIRED on many networks now; kept as a
     *    later fallback (its URLs only serve bounded ranges).
     * 5. TV embedded / WEB_REMIX trail (WEB_REMIX formats are ciphered).
     */
    private fun clientMatrix(): List<ClientSpec> = listOf(
        ClientSpec("VISIONOS", visionOsClient(), VISIONOS_UA),
        ClientSpec("ANDROID_MUSIC", androidMusicClient(), ANDROID_MUSIC_UA),
        ClientSpec("ANDROID", androidClient(), ANDROID_UA),
        ClientSpec("IOS", iosClient(), IOS_UA),
        ClientSpec("ANDROID_VR", androidVrClient(), ANDROID_VR_UA),
        ClientSpec("TVHTML5_SIMPLY_EMBEDDED_PLAYER", tvEmbeddedClient(), WEB_UA),
        ClientSpec("WEB_REMIX", webClient(), WEB_UA),
    )

    /**
     * Resolves a playable audio stream for [videoId], walking the client
     * matrix and probing each candidate URL beyond 1MB (see class doc).
     * Results are cached until shortly before the URL's own expiry.
     */
    suspend fun resolveStream(context: Context, videoId: String): ResolvedStream {
        streamCache[videoId]?.let { (stream, expiry) ->
            if (System.currentTimeMillis() < expiry - 5 * 60_000) return stream
        }
        return resolveStreamFresh(context, videoId, skipClient = null)
    }

    /**
     * Re-resolves [videoId] bypassing the cache. When [skipClient] names
     * the client whose URL just failed in the player, that client is
     * tried last. The matrix is exhaustive: every client is attempted
     * (and probed) before giving up, and a capped-but-playable URL is
     * kept as a last resort rather than failing outright.
     */
    suspend fun resolveStreamFresh(
        context: Context,
        videoId: String,
        skipClient: String?,
    ): ResolvedStream {
        DiagLog.log("stream", "resolve $videoId (skip=${skipClient ?: "none"})")
        val clients = clientMatrix().sortedBy { if (it.name == skipClient) 1 else 0 }
        var lastError: String? = null
        var cappedFallback: ResolvedStream? = null
        for (spec in clients) {
            val body = JSONObject()
                .put("context", playerContext(spec))
                .put("videoId", videoId)
                .put("playbackContext", JSONObject().put(
                    "contentPlaybackContext", JSONObject().put("signatureTimestamp", 20000)
                ))
                .put("racyCheckOk", true)
                .put("contentCheckOk", true)
            val resp = runCatching { innertube(context, "player", body, ua = spec.ua) }
                .getOrElse { e ->
                    DiagLog.log("stream", "${spec.name}: request failed: ${e.message}")
                    lastError = e.message
                    continue
                }
            val status = resp.optJSONObject("playabilityStatus")
            val statusName = status?.optString("status").orEmpty()
            if (statusName != "OK") {
                val reason = status?.optString("reason")?.takeIf { it.isNotBlank() }
                    ?: status?.optJSONObject("errorScreen")
                        ?.optJSONObject("playerErrorMessageRenderer")
                        ?.optJSONObject("reason")?.optString("simpleText")
                    ?: "no reason given"
                DiagLog.log("stream", "${spec.name}: playabilityStatus=$statusName reason=$reason")
                lastError = when (statusName) {
                    "LOGIN_REQUIRED" -> str(R.string.ambasu_yt_err_login_required)
                    else -> reason
                }
                continue
            }
            val streaming = resp.optJSONObject("streamingData")
            val formats = streaming?.optJSONArray("adaptiveFormats")
            val pick = pickAudioFormat(formats)
            if (pick == null) {
                val ciphered = countCiphered(formats)
                DiagLog.log(
                    "stream",
                    "${spec.name}: OK but no direct audio URL (ciphered=$ciphered, " +
                        "serverAbr=${streaming?.has("serverAbrStreamingUrl") == true})"
                )
                lastError = str(R.string.ambasu_yt_err_no_stream)
                continue
            }
            // PO token: if the player response minted one, bind it to the
            // stream URL (&pot=). Presence is logged, never the token.
            val poToken = resp.optJSONObject("serviceIntegrityDimensions")
                ?.optString("poToken")?.takeIf { it.isNotBlank() }
            val streamUrl = if (poToken != null) {
                pick.url + "&pot=" + java.net.URLEncoder.encode(poToken, "UTF-8")
            } else pick.url
            val stream = ResolvedStream(streamUrl, spec.name, spec.ua)
            val probe = probeStream(streamUrl, spec.ua)
            DiagLog.log(
                "stream",
                "${spec.name}: OK itag=${pick.itag} ${pick.mime} ${pick.bitrate}bps " +
                    "host=${DiagLog.hostOf(streamUrl)} poToken=${poToken != null} probe>1MB=$probe"
            )
            if (probe == ProbeResult.UNCAPPED) {
                cacheStream(videoId, stream)
                DiagLog.log("stream", "resolved via ${spec.name} (uncapped)")
                return stream
            }
            if (cappedFallback == null) cappedFallback = stream
            lastError = str(R.string.ambasu_yt_err_capped)
        }
        if (cappedFallback != null) {
            // Last resort: plays the first ~1MB, then the player's error
            // path retries. Logged loudly so a shared log names the wall.
            DiagLog.log(
                "stream",
                "ALL CLIENTS CAPPED at 1MB (PO-token wall); returning ${cappedFallback.clientName} URL as last resort"
            )
            cacheStream(videoId, cappedFallback)
            return cappedFallback
        }
        DiagLog.log("stream", "resolve failed for $videoId: $lastError")
        throw YtException(lastError ?: str(R.string.ambasu_yt_err_resolve))
    }

    private fun cacheStream(videoId: String, stream: ResolvedStream) {
        val expiry = Regex("[?&]expire=(\\d+)").find(stream.url)?.groupValues?.get(1)
            ?.toLongOrNull()?.times(1000)
            ?: (System.currentTimeMillis() + 3 * 3600_000)
        streamCache[videoId] = stream to expiry
    }

    private enum class ProbeResult { UNCAPPED, CAPPED, UNKNOWN }

    /**
     * Probes [url] with a 1KB range request starting beyond 1MB.
     * googlevideo answers 206 when the URL is fully usable and 403 when
     * the PO-token byte cap applies (verified live 2026-12-18: ranges
     * starting >=1048576 always 403 on capped URLs, re-resolving does
     * not reset the cap because it is offset-based).
     */
    private suspend fun probeStream(url: String, ua: String): ProbeResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    setRequestProperty("User-Agent", ua)
                    // Match the chunked player's headers exactly so the
                    // probe predicts playback (BitChord: one shared stack).
                    setRequestProperty("Accept-Encoding", "identity")
                    setRequestProperty("Range", "bytes=1048576-1049599")
                }
                try {
                    when (conn.responseCode) {
                        200, 206 -> ProbeResult.UNCAPPED
                        403 -> ProbeResult.CAPPED
                        else -> ProbeResult.UNKNOWN
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrDefault(ProbeResult.UNKNOWN)
        }

    private data class AudioPick(val url: String, val itag: Int, val mime: String, val bitrate: Int)

    private fun pickAudioFormat(formats: JSONArray?): AudioPick? {
        if (formats == null) return null
        val audio = mutableListOf<AudioPick>()
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            val mime = f.optString("mimeType")
            if (!mime.startsWith("audio")) continue
            // Skip OTF (segmented, not progressively playable) and DRM'd
            // formats. Direct adaptive audio carries no ad segments, so
            // playback on this path is ad-free by construction.
            if (f.optString("type") == "FORMAT_STREAM_TYPE_OTF") continue
            if (f.optJSONObject("drmFamilies") != null) continue
            val url = f.optString("url").takeIf { it.isNotBlank() } ?: continue
            audio += AudioPick(url, f.optInt("itag"), mime.substringBefore(';'), f.optInt("bitrate"))
        }
        if (audio.isEmpty()) return null
        // Prefer AAC (decoder-safe everywhere); cap bitrate for data use.
        val aac = audio.filter { it.mime.contains("mp4") }
        val pool = if (aac.isNotEmpty()) aac else audio
        return pool.filter { it.bitrate <= 160_000 }.maxByOrNull { it.bitrate }
            ?: pool.minByOrNull { it.bitrate }
    }

    private fun countCiphered(formats: JSONArray?): Int {
        if (formats == null) return 0
        var n = 0
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            if (f.optString("mimeType").startsWith("audio") && f.has("signatureCipher")) n++
        }
        return n
    }

    private fun playerContext(spec: ClientSpec): JSONObject {
        val ctx = JSONObject().put("client", spec.client)
        if (spec.name == "TVHTML5_SIMPLY_EMBEDDED_PLAYER") {
            ctx.put("thirdParty", JSONObject().put("embedUrl", "https://www.youtube.com/"))
        }
        return ctx
    }

    private fun visionOsClient(): JSONObject = JSONObject()
        .put("clientName", "VISIONOS")
        .put("clientVersion", "1.02")
        .put("deviceMake", "Apple")
        .put("deviceModel", "RealityDevice17,1")
        .put("osName", "visionOS")
        .put("osVersion", "26.5.23O471")
        .put("hl", "en")
        .put("gl", "US")
        .put("visitorData", visitorData ?: "")

    private fun androidMusicClient(): JSONObject = JSONObject()
        .put("clientName", "ANDROID_MUSIC")
        .put("clientVersion", "8.39.42")
        .put("osName", "Android")
        .put("osVersion", "14")
        .put("androidSdkVersion", 34)
        .put("hl", "en")
        .put("gl", "US")
        .put("visitorData", visitorData ?: "")

    private fun androidClient(): JSONObject = JSONObject()
        .put("clientName", "ANDROID")
        .put("clientVersion", "21.26.364")
        .put("osName", "Android")
        .put("osVersion", "14")
        .put("androidSdkVersion", 34)
        .put("hl", "en")
        .put("gl", "US")
        .put("visitorData", visitorData ?: "")

    private fun androidVrClient(): JSONObject = JSONObject()
        .put("clientName", "ANDROID_VR")
        .put("clientVersion", "1.65.10")
        .put("deviceMake", "Oculus")
        .put("deviceModel", "Quest 3")
        .put("osName", "Android")
        .put("osVersion", "12L")
        .put("hl", "en")
        .put("gl", "US")
        .put("visitorData", visitorData ?: "")

    private fun iosClient(): JSONObject = JSONObject()
        .put("clientName", "IOS")
        .put("clientVersion", "21.26.4")
        .put("deviceModel", "iPhone16,2")
        .put("osName", "iOS")
        .put("osVersion", "18.3.2.22D82")
        .put("hl", "en")
        .put("gl", "US")
        .put("visitorData", visitorData ?: "")

    private fun tvEmbeddedClient(): JSONObject = JSONObject()
        .put("clientName", "TVHTML5_SIMPLY_EMBEDDED_PLAYER")
        .put("clientVersion", "2.0")
        .put("hl", "en")
        .put("gl", "US")
        .put("visitorData", visitorData ?: "")

    private fun webClient(): JSONObject = JSONObject()
        .put("clientName", "WEB_REMIX")
        .put("clientVersion", "1.20260707.12.00")
        .put("hl", "en")
        .put("gl", "US")
        .put("visitorData", visitorData ?: "")

    // -- radio / queue continuation -------------------------------------------

    /** Fetches the autoplay radio queue seeded by [videoId] (excludes the seed itself). */
    suspend fun radioQueue(context: Context, videoId: String): List<YtSong> {
        val body = JSONObject()
            .put("context", webContext())
            .put("videoId", videoId)
            .put("playlistId", "RDAMVM$videoId")
            .put("isAudioOnly", true)
        val resp = innertube(context, "next", body)
        val songs = mutableListOf<YtSong>()
        val seen = mutableSetOf(videoId)
        collectPanelSongs(resp, songs, seen)
        return songs
    }

    private fun collectPanelSongs(node: Any?, out: MutableList<YtSong>, seen: MutableSet<String>) {
        when (node) {
            is JSONObject -> {
                val item = node.optJSONObject("playlistPanelVideoRenderer")
                if (item != null) {
                    val vid = item.optString("videoId").takeIf { it.isNotBlank() }
                    val title = runsText(item.optJSONObject("title"))
                    if (vid != null && title != null && seen.add(vid)) {
                        val artist = runsText(item.optJSONObject("shortBylineText"))
                            ?: runsText(item.optJSONObject("longBylineText")).orEmpty()
                        val dur = parseDurationMs(runsText(item.optJSONObject("lengthText")))
                        val thumb = item.optJSONObject("thumbnail")
                            ?.optJSONArray("thumbnails")
                            ?.let { arr -> if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null }
                        out += YtSong(vid, title, artist, dur, thumb?.takeIf { it.isNotBlank() })
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) collectPanelSongs(node.opt(keys.next()), out, seen)
            }
            is JSONArray -> for (i in 0 until node.length()) collectPanelSongs(node.opt(i), out, seen)
        }
    }

    // -- signed-in library ------------------------------------------------------

    /**
     * AmbaSU13: plain lyrics from YouTube Music's own lyrics tab.
     * Flow: `next` for the video -> find the tab titled "Lyrics" ->
     * `browse` its browseId -> musicDescriptionShelfRenderer text.
     * Returns null when the track has no lyrics tab or any step fails;
     * callers treat this as one link in a fallback chain.
     */
    suspend fun lyricsText(context: Context, videoId: String): String? {
        return runCatching {
            val nextBody = JSONObject()
                .put("context", webContext())
                .put("videoId", videoId)
                .put("playlistId", "RDAMVM$videoId")
            val nextResp = innertube(context, "next", nextBody)
            val browseId = findLyricsBrowseId(nextResp)
            if (browseId == null) {
                DiagLog.log("lyrics", "ytm: no lyrics tab for $videoId")
                return@runCatching null
            }
            val browseBody = JSONObject()
                .put("context", webContext())
                .put("browseId", browseId)
            val browseResp = innertube(context, "browse", browseBody)
            val text = findDescriptionShelfText(browseResp)?.trim()
            DiagLog.log("lyrics", "ytm: browse -> ${text?.length ?: 0} chars")
            text?.takeIf { it.isNotBlank() }
        }.onFailure { DiagLog.logError("lyrics", "ytm lyrics failed", it) }
            .getOrNull()
    }

    /** Finds the browseId of the watch-next tab titled "Lyrics". */
    private fun findLyricsBrowseId(node: Any?): String? {
        when (node) {
            is JSONObject -> {
                val tab = node.optJSONObject("tabRenderer")
                if (tab != null) {
                    val title = tab.optString("title")
                    val browseId = tab.optJSONObject("endpoint")
                        ?.optJSONObject("browseEndpoint")
                        ?.optString("browseId")?.takeIf { it.isNotBlank() }
                    if (browseId != null && title.equals("Lyrics", ignoreCase = true)) {
                        return browseId
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    findLyricsBrowseId(node.opt(keys.next()))?.let { return it }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    findLyricsBrowseId(node.opt(i))?.let { return it }
                }
            }
        }
        return null
    }

    /** Concatenates the runs of the first musicDescriptionShelfRenderer. */
    private fun findDescriptionShelfText(node: Any?): String? {
        when (node) {
            is JSONObject -> {
                val shelf = node.optJSONObject("musicDescriptionShelfRenderer")
                if (shelf != null) {
                    val runs = shelf.optJSONObject("description")?.optJSONArray("runs")
                    if (runs != null) {
                        val sb = StringBuilder()
                        for (i in 0 until runs.length()) {
                            sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
                        }
                        if (sb.isNotBlank()) return sb.toString()
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    findDescriptionShelfText(node.opt(keys.next()))?.let { return it }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    findDescriptionShelfText(node.opt(i))?.let { return it }
                }
            }
        }
        return null
    }

    suspend fun libraryPlaylists(context: Context): List<YtPlaylist> {
        val body = JSONObject()
            .put("context", webContext())
            .put("browseId", "FEmusic_library_landing")
        val resp = innertube(context, "browse", body, authenticated = true)
        val out = mutableListOf<YtPlaylist>()
        val seen = mutableSetOf<String>()
        collectPlaylists(resp, out, seen)
        // Liked songs is a playlist too; surface it first when present.
        return out
    }

    private fun collectPlaylists(node: Any?, out: MutableList<YtPlaylist>, seen: MutableSet<String>) {
        when (node) {
            is JSONObject -> {
                for (key in listOf("musicTwoRowItemRenderer", "musicResponsiveListItemRenderer")) {
                    val item = node.optJSONObject(key) ?: continue
                    val browseId = item.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")
                        ?.optString("browseId")?.takeIf { it.isNotBlank() }
                        ?: item.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)
                            ?.optJSONObject("navigationEndpoint")
                            ?.optJSONObject("browseEndpoint")
                            ?.optString("browseId")?.takeIf { it.isNotBlank() }
                    val title = runsText(item.optJSONObject("title"))
                        ?: runsText(item.optJSONArray("flexColumns")?.optJSONObject(0)
                            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                            ?.optJSONObject("text"))
                    if (browseId != null && title != null && seen.add(browseId)) {
                        val subtitle = runsText(item.optJSONObject("subtitle"))
                            ?: runsText(item.optJSONArray("flexColumns")?.optJSONObject(1)
                                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                ?.optJSONObject("text")).orEmpty()
                        val thumb = item.optJSONObject("thumbnailRenderer")
                            ?.optJSONObject("musicThumbnailRenderer")
                            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                            ?.let { arr -> if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null }
                            ?: item.optJSONObject("thumbnail")
                                ?.optJSONObject("musicThumbnailRenderer")
                                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                                ?.let { arr -> if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null }
                        out += YtPlaylist(browseId, title, subtitle, thumb?.takeIf { it.isNotBlank() })
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) collectPlaylists(node.opt(keys.next()), out, seen)
            }
            is JSONArray -> for (i in 0 until node.length()) collectPlaylists(node.opt(i), out, seen)
        }
    }

    // -- recommendations --------------------------------------------------------
    //
    // Live-checked signed-out on 2026-12-18: FEmusic_home returns only
    // sign-in promo shelves (20 two-row cards, zero playable videoIds),
    // while FEmusic_explore returns real shelves (trending songs etc.).
    // Signed-in home is personalized and song-bearing, so: signed-in tries
    // FEmusic_home first, then explore; signed-out goes straight to
    // explore. If both come back without playable songs, fall back to
    // curated search shelves so the feed is never empty.

    suspend fun recommendations(context: Context): List<YtShelf> {
        val shelves = mutableListOf<YtShelf>()
        if (isSignedIn(context)) {
            runCatching { browseShelves(context, "FEmusic_home", authenticated = true) }
                .onSuccess { shelves += it }
        }
        if (shelves.none { it.songs.isNotEmpty() }) {
            runCatching { browseShelves(context, "FEmusic_explore", authenticated = false) }
                .onSuccess { shelves += it }
        }
        if (shelves.none { it.songs.isNotEmpty() }) {
            // Curated search shelves as the last resort.
            for ((title, query) in listOf(
                "Trending now" to "trending songs",
                "Top hits" to "top hits",
                "Chill beats" to "chill beats",
            )) {
                runCatching { search(context, query) }.onSuccess { songs ->
                    if (songs.isNotEmpty()) shelves += YtShelf(title, songs, emptyList())
                }
            }
        }
        val usable = shelves.filter { it.songs.isNotEmpty() || it.playlists.isNotEmpty() }
        if (usable.isEmpty()) throw YtException(str(R.string.ambasu_yt_err_no_recommendations))
        return usable
    }

    private suspend fun browseShelves(
        context: Context,
        browseId: String,
        authenticated: Boolean,
    ): List<YtShelf> {
        val body = JSONObject()
            .put("context", webContext())
            .put("browseId", browseId)
        val resp = innertube(context, "browse", body, authenticated = authenticated)
        val shelves = mutableListOf<YtShelf>()
        collectShelves(resp, shelves)
        return shelves
    }

    private fun collectShelves(node: Any?, out: MutableList<YtShelf>) {
        when (node) {
            is JSONObject -> {
                val shelfObj = node.optJSONObject("musicCarouselShelfRenderer")
                    ?: node.optJSONObject("musicShelfRenderer")
                if (shelfObj != null) {
                    parseShelf(shelfObj)?.let { out += it }
                    return // contents parsed directly; don't recurse into the shelf
                }
                val keys = node.keys()
                while (keys.hasNext()) collectShelves(node.opt(keys.next()), out)
            }
            is JSONArray -> for (i in 0 until node.length()) collectShelves(node.opt(i), out)
        }
    }

    private fun parseShelf(shelf: JSONObject): YtShelf? {
        val title = runsText(
            shelf.optJSONObject("header")
                ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                ?.optJSONObject("title")
        ) ?: runsText(shelf.optJSONObject("title"))
            ?: return null
        val contents = shelf.optJSONArray("contents") ?: return null
        val songs = mutableListOf<YtSong>()
        val playlists = mutableListOf<YtPlaylist>()
        val seenSongs = mutableSetOf<String>()
        val seenPlaylists = mutableSetOf<String>()
        for (i in 0 until contents.length()) {
            val item = contents.optJSONObject(i) ?: continue
            item.optJSONObject("musicResponsiveListItemRenderer")?.let { r ->
                parseResponsiveItem(r)?.let { s -> if (seenSongs.add(s.videoId)) songs += s }
            }
            item.optJSONObject("musicTwoRowItemRenderer")?.let { r ->
                parseTwoRowItem(r, songs, seenSongs, playlists, seenPlaylists)
            }
        }
        if (songs.isEmpty() && playlists.isEmpty()) return null
        return YtShelf(title, songs, playlists)
    }

    private fun parseTwoRowItem(
        item: JSONObject,
        songs: MutableList<YtSong>,
        seenSongs: MutableSet<String>,
        playlists: MutableList<YtPlaylist>,
        seenPlaylists: MutableSet<String>,
    ) {
        val title = runsText(item.optJSONObject("title")) ?: return
        val subtitle = runsText(item.optJSONObject("subtitle")).orEmpty()
        val thumb = item.optJSONObject("thumbnailRenderer")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            ?.let { arr -> if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null }
            ?.takeIf { it.isNotBlank() }
        val videoId = item.optJSONObject("navigationEndpoint")
            ?.optJSONObject("watchEndpoint")?.optString("videoId")?.takeIf { it.isNotBlank() }
            ?: item.optJSONObject("overlay")
                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("musicPlayButtonRenderer")
                ?.optJSONObject("playNavigationEndpoint")
                ?.optJSONObject("watchEndpoint")?.optString("videoId")?.takeIf { it.isNotBlank() }
        if (videoId != null) {
            if (seenSongs.add(videoId)) {
                // Subtitle looks like "Song • Artist" or "Artist • Album".
                val parts = subtitle.split("•").map { it.trim() }.filter { it.isNotEmpty() }
                val artist = parts.firstOrNull { it != "Song" && it != "Video" }.orEmpty()
                songs += YtSong(videoId, title, artist, 0L, thumb)
            }
            return
        }
        val browseId = item.optJSONObject("navigationEndpoint")
            ?.optJSONObject("browseEndpoint")?.optString("browseId")?.takeIf { it.isNotBlank() }
        if (browseId != null && seenPlaylists.add(browseId)) {
            playlists += YtPlaylist(browseId, title, subtitle, thumb)
        }
    }

    suspend fun playlistTracks(context: Context, browseId: String): List<YtSong> {
        val body = JSONObject()
            .put("context", webContext())
            .put("browseId", browseId)
        val resp = innertube(context, "browse", body, authenticated = true)
        val songs = mutableListOf<YtSong>()
        val seen = mutableSetOf<String>()
        collectSongs(resp, songs, seen)
        if (songs.isEmpty()) throw YtException(str(R.string.ambasu_yt_err_playlist_empty))
        return songs
    }
}
