package com.rifsxd.ksunext.ui.customize

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * AmbaSU9: bounded-chunk HTTP fetcher for googlevideo streams.
 *
 * On-device diagnosis (AmbaSU8 shared log): InnerTube resolves fine and
 * a bounded 1KB range probe beyond 1MB returns 206, but ExoPlayer's
 * default open-ended range request (`Range: bytes=0-`) gets an
 * immediate 403 from googlevideo at position 0. googlevideo rejects
 * the open-ended/large-range pattern without a PO token, while
 * explicitly bounded ranges pass — the same workaround yt-dlp uses
 * with chunked downloads.
 *
 * This DataSource therefore fetches googlevideo URIs as a sequence of
 * explicit bounded Range requests (512KB each), mimicking the probe's
 * headers exactly (per-client User-Agent, Accept-Encoding: identity).
 * Non-googlevideo URIs delegate to [fallback].
 */
class ChunkedGoogleVideoDataSource(
    private val userAgentProvider: () -> String,
    private val fallback: DataSource,
) : BaseDataSource(true) {

    private var uri: Uri? = null
    private var currentSpec: DataSpec? = null
    private var connection: HttpURLConnection? = null
    private var stream: InputStream? = null

    /** Absolute position of the next byte to deliver. */
    private var position: Long = 0

    /** Bytes left in the currently open chunk response. */
    private var chunkRemaining: Long = 0

    /** Bytes left to deliver for this open() (C.LENGTH_UNSET = until EOF). */
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()

    /** Total resource length once known from Content-Range. */
    private var totalLength: Long = C.LENGTH_UNSET.toLong()

    private var loggedFirstChunk = false
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        val host = dataSpec.uri.host.orEmpty()
        if (!host.contains("googlevideo.com")) {
            return fallback.open(dataSpec)
        }
        uri = dataSpec.uri
        currentSpec = dataSpec
        position = dataSpec.position
        bytesRemaining = dataSpec.length
        totalLength = C.LENGTH_UNSET.toLong()
        loggedFirstChunk = false
        transferInitializing(dataSpec)
        openChunk(position)
        opened = true
        transferStarted(dataSpec)
        return when {
            bytesRemaining != C.LENGTH_UNSET.toLong() -> bytesRemaining
            totalLength != C.LENGTH_UNSET.toLong() -> totalLength - position
            else -> C.LENGTH_UNSET.toLong()
        }
    }

    private fun openChunk(start: Long) {
        closeChunk()
        val end = start + CHUNK_BYTES - 1
        val conn = (URL(uri.toString()).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgentProvider())
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("Range", "bytes=$start-$end")
        }
        val code = conn.responseCode
        if (!loggedFirstChunk) {
            loggedFirstChunk = true
            DiagLog.log(
                "stream",
                "chunked fetch: first chunk HTTP $code range=$start-$end chunked=true"
            )
        }
        when (code) {
            206 -> {
                // Content-Range: bytes <start>-<end>/<total>
                val contentRange = conn.getHeaderField("Content-Range")
                val total = contentRange?.substringAfter('/')?.toLongOrNull()
                if (total != null) totalLength = total
                chunkRemaining = conn.contentLengthLong.takeIf { it > 0 }
                    ?: (end - start + 1)
                connection = conn
                stream = conn.inputStream
            }
            200 -> {
                // Server ignored the Range header. Only usable from 0.
                if (start != 0L) {
                    conn.disconnect()
                    throw HttpDataSource.InvalidResponseCodeException(
                        code, conn.responseMessage, null, conn.headerFields, currentSpec ?: DataSpec(uri!!), ByteArray(0)
                    )
                }
                totalLength = conn.contentLengthLong
                chunkRemaining = Long.MAX_VALUE
                connection = conn
                stream = conn.inputStream
            }
            else -> {
                val headers = conn.headerFields
                val message = conn.responseMessage
                conn.disconnect()
                DiagLog.log("stream", "chunked fetch: HTTP $code at range=$start-$end")
                throw HttpDataSource.InvalidResponseCodeException(code, message, null, headers, currentSpec ?: DataSpec(uri!!), ByteArray(0))
            }
        }
    }

    private fun closeChunk() {
        runCatching { stream?.close() }
        stream = null
        runCatching { connection?.disconnect() }
        connection = null
        chunkRemaining = 0
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (uri == null) return fallback.read(buffer, offset, length)
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        if (totalLength != C.LENGTH_UNSET.toLong() && position >= totalLength) {
            return C.RESULT_END_OF_INPUT
        }
        if (stream == null || chunkRemaining == 0L) {
            openChunk(position)
        }
        val toRead = minOf(
            length.toLong(),
            chunkRemaining,
            if (bytesRemaining == C.LENGTH_UNSET.toLong()) Long.MAX_VALUE else bytesRemaining,
        ).toInt()
        val input = stream ?: throw IOException("chunk stream not open")
        val read = input.read(buffer, offset, toRead)
        if (read == -1) {
            // Chunk ended early (or resource ended). If more is expected,
            // roll into the next chunk; otherwise report EOF.
            closeChunk()
            val moreExpected = (totalLength == C.LENGTH_UNSET.toLong() || position < totalLength) &&
                (bytesRemaining == C.LENGTH_UNSET.toLong() || bytesRemaining > 0)
            return if (moreExpected) {
                openChunk(position)
                read(buffer, offset, length)
            } else {
                C.RESULT_END_OF_INPUT
            }
        }
        position += read
        chunkRemaining -= read
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) bytesRemaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = uri ?: fallback.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        connection?.headerFields?.filterKeys { it != null }?.mapKeys { it.key!! }
            ?: fallback.responseHeaders

    override fun close() {
        if (uri == null) {
            fallback.close()
            return
        }
        closeChunk()
        uri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    companion object {
        const val CHUNK_BYTES: Long = 512L * 1024L
    }
}
