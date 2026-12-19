package com.sinjunyoung.omega.update

import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/** An answer other than 200: [code] says whether asking again can help (a 4xx other than 408 and 429 can't). */
class HttpStatusException(val code: Int, url: String) : IOException("HTTP $code for $url") {
    val retryable: Boolean get() = code !in 400..499 || code == 408 || code == 429
}

object Http {
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_ATTEMPTS = 3
    private const val RETRY_DELAY_MS = 2_000L

    fun getText(url: String, timeoutMs: Int = CONNECT_TIMEOUT_MS): String {
        val connection = open(url, timeoutMs)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw HttpStatusException(connection.responseCode, url)
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun download(url: String, destination: File, onProgress: (Float) -> Unit) =
        downloadBytes(url, destination) { received, total ->
            if (total > 0) {
                onProgress(received.toFloat() / total)
            }
        }

    /**
     * [download] reporting bytes: [onBytes] gets what has arrived and the size, or 0 when the server doesn't say it
     * (a chunked response, as GitHub's and GitLab's archives on the fly). A retry starts again from 0.
     */
    suspend fun downloadBytes(url: String, destination: File, onBytes: (received: Long, total: Long) -> Unit) {
        var lastError: IOException? = null
        repeat(MAX_ATTEMPTS) { attempt ->
            try {
                fetch(url, destination, onBytes)
                return
            } catch (e: IOException) {
                // A file that isn't there (404) or not allowed (403) is the same the next time: no waiting for it.
                if (e is HttpStatusException && !e.retryable) {
                    throw e
                }
                lastError = e
                if (attempt < MAX_ATTEMPTS - 1) {
                    delay(RETRY_DELAY_MS * (attempt + 1))
                }
            }
        }
        throw lastError ?: IOException("Download failed: $url")
    }

    private suspend fun fetch(url: String, destination: File, onBytes: (Long, Long) -> Unit) {
        val connection = open(url, CONNECT_TIMEOUT_MS)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw HttpStatusException(connection.responseCode, url)
            }
            val total = connection.contentLengthLong.coerceAtLeast(0L)
            var received = 0L
            onBytes(0L, total)
            destination.parentFile?.mkdirs()
            connection.inputStream.use { input ->
                destination.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) {
                            break
                        }
                        output.write(buffer, 0, read)
                        received += read
                        onBytes(received, total)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String, timeoutMs: Int): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = timeoutMs
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/vnd.github+json, */*")
            setRequestProperty("User-Agent", "Omega")
        }
}
