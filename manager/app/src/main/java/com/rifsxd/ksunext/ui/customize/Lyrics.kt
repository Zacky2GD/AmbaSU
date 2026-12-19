package com.rifsxd.ksunext.ui.customize

import android.content.Context
import android.util.Base64
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.Normalizer
import kotlin.math.abs

/**
 * AmbaSU15: multi-source synced lyrics with a fallback chain —
 * lrc.red -> LRCLIB synced -> KuGou -> YouTube Music (plain) ->
 * LRCLIB plain. Synced lines win over plain text from any source.
 * lrc.red TTML carries word timings (karaoke) and, when present,
 * translations keyed by line. Results are cached in app-private
 * storage (cache format v3; older caches are ignored so lrc.red
 * gets a chance and word timings survive). Empty results are not
 * persisted. Failures land in DiagLog without lyric content.
 */
data class WordTiming(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    /** True when whitespace followed this word in the source. */
    val spaceAfter: Boolean = true,
)

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val endMs: Long = 0L,
    val words: List<WordTiming> = emptyList(),
    val translation: String? = null,
)

enum class LyricsSource(val displayName: String) {
    LRCRED("lrc.red"),
    LRCLIB("LRCLIB"),
    KUGOU("KuGou"),
    YOUTUBE("YouTube Music"),
    NONE(""),
}

data class LyricsResult(
    val synced: List<LyricLine>,
    val plain: String?,
    val source: LyricsSource = LyricsSource.NONE,
) {
    val hasLyrics: Boolean get() = synced.isNotEmpty() || !plain.isNullOrBlank()

    /** AmbaSU15: true when any line carries a translation. */
    val hasTranslations: Boolean get() = synced.any { !it.translation.isNullOrBlank() }

    /** Index of the line active at [positionMs], or -1 before the first line. */
    fun activeIndex(positionMs: Long): Int {
        if (synced.isEmpty()) return -1
        var idx = -1
        for (i in synced.indices) {
            if (synced[i].timeMs <= positionMs) idx = i else break
        }
        return idx
    }

    /**
     * AmbaSU15: true during LONG voiceless gaps only — the silence
     * before the next line must span at least 8s (measured from the
     * previous line's end when the source carries one, so a line
     * that is still being sung never counts as a gap). Short gaps
     * just dim the lines; the dots indicator is reserved for real
     * intros and breaks. Playback must also be >2s into the gap
     * and >1.2s away from the next line.
     */
    fun isInstrumental(positionMs: Long, durationMs: Long): Boolean {
        if (synced.isEmpty()) return false
        val idx = activeIndex(positionMs)
        val gapStart = if (idx >= 0) {
            val line = synced[idx]
            if (line.endMs > line.timeMs) line.endMs else line.timeMs
        } else 0L
        val gapEnd = synced.getOrNull(idx + 1)?.timeMs ?: durationMs
        if (gapEnd <= 0L) return false
        return gapEnd - gapStart >= 8_000L &&
            positionMs > gapStart + 2_000L &&
            positionMs < gapEnd - 1_200L
    }

    /**
     * AmbaSU15: fraction (0..1) through the current voiceless gap,
     * or -1 when there is no usable gap. Uses the same end-based
     * gap start as [isInstrumental] so the dots fill across the
     * actual silence.
     */
    fun instrumentalGapFraction(positionMs: Long, durationMs: Long): Float {
        if (synced.isEmpty()) return -1f
        val idx = activeIndex(positionMs)
        val gapStart = if (idx >= 0) {
            val line = synced[idx]
            if (line.endMs > line.timeMs) line.endMs else line.timeMs
        } else 0L
        val gapEnd = synced.getOrNull(idx + 1)?.timeMs ?: durationMs
        if (gapEnd <= gapStart) return -1f
        return ((positionMs - gapStart).toFloat() / (gapEnd - gapStart).toFloat())
            .coerceIn(0f, 1f)
    }

}

object LyricsClient {
    private val memoryCache = mutableMapOf<String, LyricsResult>()
    private const val CACHE_VERSION = 3

    /** Globe-button cycle order (AmbaSU15). */
    val cycleOrder = listOf(
        LyricsSource.LRCRED,
        LyricsSource.LRCLIB,
        LyricsSource.KUGOU,
        LyricsSource.YOUTUBE,
    )

    private fun cacheKey(track: MusicTrack): String {
        val raw = "${track.artist}|${track.title}|${track.durationMs / 1000}"
        return MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    /** Splits "Artist - Title" style titles; returns (artist, title). */
    fun artistTitle(track: MusicTrack): Pair<String, String> {
        if (track.artist.isNotBlank()) return track.artist to track.title
        val sep = track.title.indexOf(" - ")
        return if (sep > 0) {
            track.title.substring(0, sep).trim() to track.title.substring(sep + 3).trim()
        } else {
            "" to track.title
        }
    }

    suspend fun fetch(context: Context, track: MusicTrack): LyricsResult = withContext(Dispatchers.IO) {
        val key = cacheKey(track)
        memoryCache[key]?.let { return@withContext it }
        val cacheFile = File(CustomizePrefs.customizeDir(context), "lyrics/$key.json")
        runCatching {
            if (cacheFile.exists()) {
                val json = JSONObject(cacheFile.readText())
                // AmbaSU15: pre-v3 caches predate lrc.red + word
                // timings; ignore them so the new chain runs.
                if (json.optInt("v", 1) >= CACHE_VERSION) {
                    val parsed = parse(json)
                    if (parsed != null) {
                        memoryCache[key] = parsed
                        return@withContext parsed
                    }
                }
            }
        }
        val (artist, title) = artistTitle(track)
        val result = runCatching {
            // 1) lrc.red (TTML, word timings when available).
            val lrcRed = fetchLrcRed(artist, title, track.durationMs)
            DiagLog.log(
                "lyrics",
                "lrc.red synced=${lrcRed?.synced?.size ?: 0} " +
                    "words=${lrcRed?.synced?.any { it.words.isNotEmpty() } == true} " +
                    "tr=${lrcRed?.hasTranslations == true}"
            )
            if (lrcRed != null && lrcRed.synced.isNotEmpty()) return@runCatching lrcRed

            // 2) LRCLIB (synced preferred).
            val lrclib = fetchLrclib(artist, title, track.durationMs)
            DiagLog.log(
                "lyrics",
                "lrclib synced=${lrclib?.synced?.size ?: 0} plain=${!lrclib?.plain.isNullOrBlank()}"
            )
            if (lrclib != null && lrclib.synced.isNotEmpty()) return@runCatching lrclib

            // 3) KuGou (synced LRC via song hash -> candidate -> download).
            val kugou = fetchKugou(artist, title, track.durationMs)
            DiagLog.log("lyrics", "kugou synced=${kugou?.synced?.size ?: 0}")
            if (kugou != null && kugou.synced.isNotEmpty()) return@runCatching kugou

            // 4) YouTube Music lyrics tab (plain text, YT tracks only).
            val videoId = track.videoId
            if (videoId != null) {
                val ytm = YtMusicClient.lyricsText(context, videoId)
                if (!ytm.isNullOrBlank()) {
                    return@runCatching LyricsResult(emptyList(), ytm, LyricsSource.YOUTUBE)
                }
            }

            // 5) LRCLIB plain text as the last resort.
            if (lrclib != null && lrclib.hasLyrics) return@runCatching lrclib
            LyricsResult(emptyList(), null, LyricsSource.NONE)
        }.onFailure { DiagLog.logError("lyrics", "fetch failed", it) }
            .getOrDefault(LyricsResult(emptyList(), null, LyricsSource.NONE))

        DiagLog.log(
            "lyrics",
            "fetch source=${result.source} synced=${result.synced.size} plain=${!result.plain.isNullOrBlank()}"
        )
        memoryCache[key] = result
        // Only persist hits: an empty result may succeed later once a
        // source adds the track (or the network recovers).
        if (result.hasLyrics) {
            runCatching {
                cacheFile.parentFile?.mkdirs()
                cacheFile.writeText(serialize(result).toString())
            }
        }
        result
    }

    /**
     * AmbaSU15: globe button — re-fetch from the next source after
     * [current] in [cycleOrder], wrapping around. Returns the first
     * synced hit; a plain-only hit is kept as fallback while the
     * rest of the cycle is tried. Null when nothing else has lyrics
     * (the UI keeps the current result then).
     */
    suspend fun cycleSource(
        context: Context,
        track: MusicTrack,
        current: LyricsSource,
    ): LyricsResult? = withContext(Dispatchers.IO) {
        val (artist, title) = artistTitle(track)
        val startIdx = cycleOrder.indexOf(current)
        var plainFallback: LyricsResult? = null
        for (step in 1..cycleOrder.size) {
            val source = cycleOrder[(startIdx + step).mod(cycleOrder.size)]
            val result = runCatching { fetchSource(context, track, artist, title, source) }
                .onFailure { DiagLog.logError("lyrics", "cycle $source failed", it) }
                .getOrNull()
            DiagLog.log(
                "lyrics",
                "cycle try=$source synced=${result?.synced?.size ?: 0} plain=${!result?.plain.isNullOrBlank()}"
            )
            if (result != null && result.synced.isNotEmpty()) {
                memoryCache[cacheKey(track)] = result
                return@withContext result
            }
            if (plainFallback == null && result != null && result.hasLyrics) {
                plainFallback = result
            }
        }
        plainFallback?.also { memoryCache[cacheKey(track)] = it }
    }

    private suspend fun fetchSource(
        context: Context,
        track: MusicTrack,
        artist: String,
        title: String,
        source: LyricsSource,
    ): LyricsResult? = when (source) {
        LyricsSource.LRCRED -> fetchLrcRed(artist, title, track.durationMs)
        LyricsSource.LRCLIB -> fetchLrclib(artist, title, track.durationMs)
        LyricsSource.KUGOU -> fetchKugou(artist, title, track.durationMs)
        LyricsSource.YOUTUBE -> track.videoId?.let { vid ->
            YtMusicClient.lyricsText(context, vid)
                ?.takeIf { it.isNotBlank() }
                ?.let { LyricsResult(emptyList(), it, LyricsSource.YOUTUBE) }
        }
        LyricsSource.NONE -> null
    }

    // -- lrc.red --------------------------------------------------------------
    // Clean-room client for the public lrc.red API (verified live
    // 2026-12-19): search.json -> ISRC -> TTML at /s/{isrc}.ttml.
    // Credit with a link back is shown in the UI per their terms.

    private const val LRCRED_UA = "AmbaSU/1.0 (personal build)"

    private fun fetchLrcRed(artist: String, title: String, durationMs: Long): LyricsResult? {
        val cleanTitle = cleanTitleForSearch(title)
        val primaryArtist = primaryArtist(artist)
        val query = listOf(cleanTitle, primaryArtist).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null
        val search = getJson(
            "https://lrc.red/search.json?q=${enc(query)}",
            sourceTag = "lrc.red",
            userAgent = LRCRED_UA
        ) ?: return null
        val hits = search.optJSONArray("hits") ?: return null
        val trackSec = durationMs / 1000.0
        var bestIsrc: String? = null
        var bestScore = Int.MIN_VALUE
        for (i in 0 until hits.length()) {
            val hit = hits.optJSONObject(i) ?: continue
            val isrc = hit.optString("isrc").takeIf { it.isNotBlank() } ?: continue
            val score = lrcRedMatchScore(
                hitTitle = hit.optString("title"),
                hitArtist = hit.optString("artist"),
                hitDurationSec = hit.optDouble("duration", -1.0),
                title = title,
                artist = artist,
                trackSec = trackSec,
            ) ?: continue
            if (score > bestScore) {
                bestScore = score
                bestIsrc = isrc
            }
        }
        val isrc = bestIsrc ?: run {
            DiagLog.log("lyrics", "lrc.red no match hits=${hits.length()}")
            return null
        }
        val ttml = httpGet(
            "https://lrc.red/s/$isrc.ttml",
            sourceTag = "lrc.red",
            accept = "application/ttml+xml",
            userAgent = LRCRED_UA
        ) ?: return null
        val lines = parseTtml(ttml)
        DiagLog.log("lyrics", "lrc.red isrc=$isrc lines=${lines.size}")
        if (lines.isEmpty()) return null
        return LyricsResult(lines, null, LyricsSource.LRCRED)
    }

    /**
     * Match scoring for lrc.red hits; null rejects the hit.
     * Requires a title match (equal or strong containment) and an
     * artist match; duration must be within 3s when both sides know
     * it. Exact, non-acoustic titles score highest.
     */
    private fun lrcRedMatchScore(
        hitTitle: String,
        hitArtist: String,
        hitDurationSec: Double,
        title: String,
        artist: String,
        trackSec: Double,
    ): Int? {
        val wantTitle = normalizeForMatch(cleanTitleForSearch(title))
        val gotTitle = normalizeForMatch(hitTitle)
        val gotTitleClean = normalizeForMatch(cleanTitleForSearch(hitTitle))
        if (wantTitle.isBlank() || gotTitle.isBlank()) return null
        var score = 0
        when {
            gotTitle == wantTitle -> score += 40
            gotTitleClean == wantTitle -> score += 30
            gotTitle.contains(wantTitle) || wantTitle.contains(gotTitleClean) -> score += 18
            else -> return null
        }
        // Penalize variants the track title does not ask for.
        val variantWords = listOf("acoustic", "live", "remix", "instrumental", "karaoke", "sped up", "slowed")
        for (word in variantWords) {
            if (gotTitle.contains(word) && !wantTitle.contains(word)) score -= 12
        }
        val wantArtists = splitArtists(artist).map { normalizeForMatch(it) }.filter { it.isNotBlank() }
        val gotArtists = splitArtists(hitArtist).map { normalizeForMatch(it) }.filter { it.isNotBlank() }
        if (wantArtists.isNotEmpty() && gotArtists.isNotEmpty()) {
            val artistHit = wantArtists.any { want ->
                gotArtists.any { got -> got == want || got.contains(want) || want.contains(got) }
            }
            if (!artistHit) return null
            score += 20
        }
        if (trackSec > 0 && hitDurationSec > 0) {
            val delta = abs(hitDurationSec - trackSec)
            if (delta > 3.0) return null
            score += (10 - delta.toInt()).coerceAtLeast(0)
        }
        return score
    }

    /** Strips bracketed suffixes and "feat." tails for search. */
    private fun cleanTitleForSearch(title: String): String {
        var cleaned = title
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("\\[[^\\]]*\\]"), " ")
        val featIdx = Regex("(?i)\\b(feat\\.?|ft\\.?|featuring)\\b").find(cleaned)?.range?.first
        if (featIdx != null && featIdx > 0) cleaned = cleaned.substring(0, featIdx)
        return cleaned.replace(Regex("\\s+"), " ").trim().trim('-', ' ')
    }

    private fun splitArtists(artist: String): List<String> =
        artist.split(Regex("(?i)\\s*(,|&|/|\\bx\\b|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bfeaturing\\b|\\bwith\\b)\\s*"))
            .map { it.trim() }
            .filter { it.isNotBlank() }

    private fun primaryArtist(artist: String): String =
        splitArtists(artist).firstOrNull() ?: artist.trim()

    private fun normalizeForMatch(s: String): String {
        val decomposed = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /** TTML clock: "21.247", "1:09.764", "3:42.721", "0:09.845". */
    internal fun parseTtmlTime(raw: String?): Long? {
        val value = raw?.trim()?.removeSuffix("s")?.takeIf { it.isNotBlank() } ?: return null
        val parts = value.split(":")
        return runCatching {
            when (parts.size) {
                1 -> (parts[0].toDouble() * 1000).toLong()
                2 -> parts[0].toLong() * 60_000 + (parts[1].toDouble() * 1000).toLong()
                3 -> parts[0].toLong() * 3_600_000 + parts[1].toLong() * 60_000 +
                    (parts[2].toDouble() * 1000).toLong()
                else -> null
            }
        }.getOrNull()
    }

    private fun attrLocal(parser: XmlPullParser, local: String): String? {
        for (i in 0 until parser.attributeCount) {
            val name = parser.getAttributeName(i) ?: continue
            if (name == local || name.substringAfter(':') == local) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }

    /**
     * Parses lrc.red TTML: <p begin end lrc:key> lines, <span begin
     * end> words when word-timed, and translation/romanization
     * <text for="L1"> entries in metadata when present. Defensive:
     * unknown elements are skipped, empty <translations/> yields no
     * translations.
     */
    internal fun parseTtml(ttml: String): List<LyricLine> {
        data class RawLine(
            val beginMs: Long,
            val endMs: Long,
            val key: String?,
            val text: String,
            val words: List<WordTiming>,
            var inlineTranslation: String? = null,
        )
        val rawLines = mutableListOf<RawLine>()
        val translations = mutableMapOf<String, String>()
        runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(ttml))
            var event = parser.eventType
            var inTranslations = 0
            var inLine = false
            var lineBegin = 0L
            var lineEnd = 0L
            var lineKey: String? = null
            val lineText = StringBuilder()
            val lineWords = mutableListOf<WordTiming>()
            var wordBegin: Long? = null
            var wordEnd: Long? = null
            val wordText = StringBuilder()
            var pendingSpaceAfterWord = false
            var capturingTranslationFor: String? = null
            val translationText = StringBuilder()
            var lineTranslation: String? = null
            var inLineTranslation = false
            val lineTranslationText = StringBuilder()

            fun localName(): String = (parser.name ?: "").substringAfter(':')

            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> when (localName()) {
                        "translations", "romanizations" -> inTranslations++
                        "text" -> if (inTranslations > 0) {
                            capturingTranslationFor = attrLocal(parser, "for") ?: attrLocal(parser, "key")
                            translationText.setLength(0)
                        }
                        "translation", "romanization" -> {
                            if (inLine) {
                                inLineTranslation = true
                                lineTranslationText.setLength(0)
                            } else if (inTranslations > 0) {
                                val key = attrLocal(parser, "for") ?: attrLocal(parser, "key")
                                if (key != null) {
                                    capturingTranslationFor = key
                                    translationText.setLength(0)
                                }
                            }
                        }
                        "p" -> if (inTranslations == 0) {
                            inLine = true
                            lineBegin = parseTtmlTime(attrLocal(parser, "begin")) ?: 0L
                            lineEnd = parseTtmlTime(attrLocal(parser, "end")) ?: 0L
                            lineKey = attrLocal(parser, "key")
                            lineText.setLength(0)
                            lineWords.clear()
                            lineTranslation = null
                            pendingSpaceAfterWord = false
                        }
                        "span" -> if (inLine) {
                            val begin = parseTtmlTime(attrLocal(parser, "begin"))
                            if (begin != null) {
                                wordBegin = begin
                                wordEnd = parseTtmlTime(attrLocal(parser, "end")) ?: begin
                                wordText.setLength(0)
                            }
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val text = parser.text ?: ""
                        when {
                            capturingTranslationFor != null -> translationText.append(text)
                            inLineTranslation -> lineTranslationText.append(text)
                            inLine -> {
                                lineText.append(text)
                                if (wordBegin != null) {
                                    wordText.append(text)
                                } else if (text.isNotBlank()) {
                                    pendingSpaceAfterWord = false
                                } else if (lineWords.isNotEmpty()) {
                                    // Whitespace between spans: the
                                    // previous word is space-separated.
                                    pendingSpaceAfterWord = true
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> when (localName()) {
                        "translations", "romanizations" -> if (inTranslations > 0) inTranslations--
                        "text" -> {
                            val key = capturingTranslationFor
                            if (key != null) {
                                val value = translationText.toString().trim()
                                if (value.isNotBlank()) translations[key] = value
                            }
                            capturingTranslationFor = null
                        }
                        "translation", "romanization" -> {
                            if (inLineTranslation) {
                                lineTranslation = lineTranslationText.toString().trim()
                                    .takeIf { it.isNotBlank() }
                                inLineTranslation = false
                            } else if (capturingTranslationFor != null) {
                                val value = translationText.toString().trim()
                                if (value.isNotBlank()) {
                                    translations[capturingTranslationFor!!] = value
                                }
                                capturingTranslationFor = null
                            }
                        }
                        "span" -> if (inLine && wordBegin != null) {
                            val word = wordText.toString()
                            if (word.isNotBlank()) {
                                lineWords += WordTiming(
                                    startMs = wordBegin!!,
                                    endMs = wordEnd ?: wordBegin!!,
                                    text = word.trim(),
                                    spaceAfter = true,
                                )
                            }
                            wordBegin = null
                            wordEnd = null
                            wordText.setLength(0)
                        }
                        "p" -> if (inLine) {
                            // Fix spaceAfter: a word followed directly
                            // by the next span with no whitespace text
                            // (e.g. "is" + "n't") has no space after.
                            val fixedWords = fixWordSpacing(lineText.toString(), lineWords)
                            val text = lineText.toString().replace(Regex("\\s+"), " ").trim()
                            if (text.isNotBlank()) {
                                rawLines += RawLine(
                                    beginMs = lineBegin,
                                    endMs = lineEnd,
                                    key = lineKey,
                                    text = text,
                                    words = fixedWords,
                                    inlineTranslation = lineTranslation,
                                )
                            }
                            inLine = false
                        }
                    }
                }
                event = parser.next()
            }
        }.onFailure { DiagLog.logError("lyrics", "ttml parse failed", it) }
        val sorted = rawLines.sortedBy { it.beginMs }
        return sorted.mapIndexed { index, raw ->
            val end = when {
                raw.endMs > raw.beginMs -> raw.endMs
                index + 1 < sorted.size -> sorted[index + 1].beginMs
                else -> raw.beginMs
            }
            LyricLine(
                timeMs = raw.beginMs,
                text = raw.text,
                endMs = end,
                words = raw.words,
                translation = raw.inlineTranslation
                    ?: raw.key?.let { translations[it] },
            )
        }
    }

    /**
     * Recomputes each word's spaceAfter from the raw line text: a
     * word keeps its trailing space only when whitespace (or the
     * line end) follows it in the source text.
     */
    private fun fixWordSpacing(rawText: String, words: List<WordTiming>): List<WordTiming> {
        if (words.isEmpty()) return words
        var searchFrom = 0
        return words.map { word ->
            val idx = rawText.indexOf(word.text, searchFrom)
            if (idx < 0) {
                word
            } else {
                val after = idx + word.text.length
                searchFrom = after
                val spaceAfter = after >= rawText.length || rawText[after].isWhitespace()
                word.copy(spaceAfter = spaceAfter)
            }
        }
    }

    // -- LRCLIB ---------------------------------------------------------------

    private fun fetchLrclib(artist: String, title: String, durationMs: Long): LyricsResult? {
        val exact = if (artist.isNotBlank()) {
            val dur = (durationMs / 1000).toInt()
            getJson(
                "https://lrclib.net/api/get?track_name=${enc(title)}&artist_name=${enc(artist)}" +
                    if (dur > 0) "&duration=$dur" else "",
                sourceTag = "lrclib"
            )
        } else null
        val fromExact = exact?.let { parse(it) }
        if (fromExact != null && fromExact.synced.isNotEmpty()) return fromExact
        // Fallback: free-text search, take the first hit with synced lyrics.
        val q = if (artist.isNotBlank()) "$artist $title" else title
        val arr = getJsonArray("https://lrclib.net/api/search?q=${enc(q)}", sourceTag = "lrclib")
        var best: LyricsResult? = fromExact
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val candidate = parse(arr.getJSONObject(i)) ?: continue
                if (candidate.synced.isNotEmpty()) {
                    best = candidate
                    break
                }
                if (best == null && candidate.hasLyrics) best = candidate
            }
        }
        return best
    }

    // -- KuGou ----------------------------------------------------------------
    // Public flow (verified live 2026-12-19):
    //   mobilecdn song search -> hash
    //   lyrics.kugou.com/search?hash=... -> candidates[{id, accesskey}]
    //   lyrics.kugou.com/download?fmt=lrc -> Base64 LRC in "content"

    private fun fetchKugou(artist: String, title: String, durationMs: Long): LyricsResult? {
        val keyword = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (keyword.isBlank()) return null
        val trackSec = durationMs / 1000

        val searchJson = getJson(
            "http://mobilecdn.kugou.com/api/v3/search/song?format=json" +
                "&keyword=${enc(keyword)}&page=1&pagesize=10&showtype=1",
            sourceTag = "kugou"
        ) ?: return null
        val infos = searchJson.optJSONObject("data")?.optJSONArray("info") ?: return null
        var bestHash: String? = null
        var bestDiff = Long.MAX_VALUE
        for (i in 0 until infos.length()) {
            val item = infos.optJSONObject(i) ?: continue
            val hash = item.optString("hash").takeIf { it.isNotBlank() } ?: continue
            val diff = if (trackSec > 0) abs(item.optLong("duration") - trackSec) else i.toLong()
            if (diff < bestDiff) {
                bestDiff = diff
                bestHash = hash
            }
        }
        val hash = bestHash ?: return null

        val lyricsSearch = getJson(
            "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc" +
                "&keyword=${enc(keyword)}&duration=$durationMs&hash=$hash",
            sourceTag = "kugou"
        ) ?: return null
        val candidates = lyricsSearch.optJSONArray("candidates") ?: return null
        var bestId: String? = null
        var bestKey: String? = null
        var bestCandDiff = Long.MAX_VALUE
        for (i in 0 until candidates.length()) {
            val cand = candidates.optJSONObject(i) ?: continue
            val id = cand.optString("id").takeIf { it.isNotBlank() } ?: continue
            val accesskey = cand.optString("accesskey").takeIf { it.isNotBlank() } ?: continue
            val diff = if (durationMs > 0) abs(cand.optLong("duration") - durationMs) else i.toLong()
            if (diff < bestCandDiff) {
                bestCandDiff = diff
                bestId = id
                bestKey = accesskey
            }
        }
        if (bestId == null || bestKey == null) return null

        val download = getJson(
            "https://lyrics.kugou.com/download?ver=1&client=pc&id=$bestId&accesskey=$bestKey&fmt=lrc&charset=utf8",
            sourceTag = "kugou"
        ) ?: return null
        val content = download.optString("content").takeIf { it.isNotBlank() } ?: return null
        val lrc = runCatching {
            String(Base64.decode(content, Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull() ?: return null
        val lines = parseLrc(lrc)
        if (lines.isEmpty()) return null
        return LyricsResult(lines, null, LyricsSource.KUGOU)
    }

    // -- parsing / HTTP ---------------------------------------------------------

    private fun serialize(result: LyricsResult): JSONObject {
        val lines = JSONArray()
        result.synced.forEach { line ->
            val words = JSONArray()
            line.words.forEach { word ->
                words.put(
                    JSONObject()
                        .put("s", word.startMs)
                        .put("e", word.endMs)
                        .put("w", word.text)
                        .put("sp", word.spaceAfter)
                )
            }
            lines.put(
                JSONObject()
                    .put("t", line.timeMs)
                    .put("e", line.endMs)
                    .put("text", line.text)
                    .put("tr", line.translation ?: "")
                    .put("words", words)
            )
        }
        return JSONObject()
            .put("v", CACHE_VERSION)
            .put("source", result.source.name)
            .put("lines", lines)
            .put("plainLyrics", result.plain ?: "")
    }

    private fun parse(json: JSONObject): LyricsResult? {
        val source = runCatching {
            LyricsSource.valueOf(json.optString("source", LyricsSource.LRCLIB.name))
        }.getOrDefault(LyricsSource.LRCLIB)
        val linesArray = json.optJSONArray("lines")
        if (linesArray != null) {
            val lines = buildList {
                for (i in 0 until linesArray.length()) {
                    val obj = linesArray.optJSONObject(i) ?: continue
                    val wordsArray = obj.optJSONArray("words")
                    val words = buildList {
                        if (wordsArray != null) {
                            for (j in 0 until wordsArray.length()) {
                                val w = wordsArray.optJSONObject(j) ?: continue
                                add(
                                    WordTiming(
                                        startMs = w.optLong("s"),
                                        endMs = w.optLong("e"),
                                        text = w.optString("w"),
                                        spaceAfter = w.optBoolean("sp", true),
                                    )
                                )
                            }
                        }
                    }
                    add(
                        LyricLine(
                            timeMs = obj.optLong("t"),
                            text = obj.optString("text"),
                            endMs = obj.optLong("e"),
                            words = words,
                            translation = obj.optString("tr").takeIf { it.isNotBlank() },
                        )
                    )
                }
            }.filter { it.text.isNotBlank() }.sortedBy { it.timeMs }
            val plain = json.optString("plainLyrics").takeIf { it.isNotBlank() }
            if (lines.isEmpty() && plain == null) return null
            return LyricsResult(lines, plain, source)
        }
        val syncedRaw = json.optString("syncedLyrics")
        val plain = json.optString("plainLyrics").takeIf { it.isNotBlank() }
        val lines = parseLrc(syncedRaw)
        if (lines.isEmpty() && plain == null) return null
        return LyricsResult(lines, plain, source)
    }

    private fun parseLrc(raw: String): List<LyricLine> {
        if (raw.isBlank()) return emptyList()
        val timeRegex = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
        val out = mutableListOf<LyricLine>()
        raw.lineSequence().forEach { line ->
            val matches = timeRegex.findAll(line).toList()
            if (matches.isEmpty()) return@forEach
            val text = line.substring(matches.last().range.last + 1).trim()
            if (text.isEmpty()) return@forEach
            matches.forEach { m ->
                val min = m.groupValues[1].toLongOrNull() ?: 0
                val sec = m.groupValues[2].toLongOrNull() ?: 0
                val fracRaw = m.groupValues[3]
                val frac = when (fracRaw.length) {
                    1 -> (fracRaw.toLongOrNull() ?: 0) * 100
                    2 -> (fracRaw.toLongOrNull() ?: 0) * 10
                    3 -> fracRaw.toLongOrNull() ?: 0
                    else -> 0
                }
                out += LyricLine(min * 60_000 + sec * 1000 + frac, text)
            }
        }
        return out.sortedBy { it.timeMs }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun getJson(
        url: String,
        sourceTag: String,
        userAgent: String? = null,
    ): JSONObject? = runCatching {
        val text = httpGet(url, sourceTag, userAgent = userAgent) ?: return null
        JSONObject(text)
    }.getOrNull()

    private fun getJsonArray(url: String, sourceTag: String): JSONArray? = runCatching {
        val text = httpGet(url, sourceTag) ?: return null
        JSONArray(text)
    }.getOrNull()

    private fun httpGet(
        url: String,
        sourceTag: String,
        accept: String = "application/json",
        userAgent: String? = null,
    ): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty(
                "User-Agent",
                userAgent ?: if (sourceTag == "kugou") "Mozilla/5.0"
                else "AmbaSU/15 (KernelSU-Next fork; lyrics lookup)"
            )
            setRequestProperty("Accept", accept)
        }
        return try {
            if (conn.responseCode != 200) {
                DiagLog.log("lyrics", "$sourceTag HTTP ${conn.responseCode}")
                null
            } else {
                conn.inputStream.bufferedReader().use { it.readText() }
            }
        } finally {
            conn.disconnect()
        }
    }
}
