package com.qal.transcribe

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Resumable upload of the compressed audio.
 *
 * The server accepts `Content-Range: bytes <start>-<end>/<total>` and appends, so
 * an interrupted upload continues from the byte it already reached instead of
 * starting over. That matters on mobile networks, where a 60-second clip can cross
 * several connection changes.
 *
 * Retries are bounded and use exponential backoff with jitter, and they only retry
 * what is safe to retry: a timeout or a 5xx. A 4xx is a bug in the request and
 * retrying it just wastes the user's data allowance.
 */
class UploadClient(
    private val baseUrl: String,
    private val tokenProvider: () -> String?,
    private val chunkBytes: Int = DEFAULT_CHUNK,
) {

    sealed interface Outcome {
        data class Done(val received: Long) : Outcome
        data class Failed(val reason: String, val retryable: Boolean) : Outcome
    }

    /**
     * Uploads [file] to [jobId], resuming from whatever the server already has.
     * [onProgress] is called with the number of bytes accepted so far.
     */
    suspend fun upload(
        jobId: String,
        file: File,
        onProgress: (Long, Long) -> Unit,
    ): Outcome = withContext(Dispatchers.IO) {
        val token = tokenProvider() ?: return@withContext Outcome.Failed("not signed in", retryable = false)
        val total = file.length()
        var offset = serverOffset(jobId, token)
        if (offset > total) {
            // The server has more than the file: the file changed underneath us.
            return@withContext Outcome.Failed("server has more bytes than the file", retryable = false)
        }
        onProgress(offset, total)

        var attempt = 0
        while (offset < total) {
            val end = minOf(offset + chunkBytes - 1, total - 1)
            val chunk = readChunk(file, offset, end)
            val result = putChunk(jobId, token, offset, end, total, chunk)
            when (result) {
                is PutResult.Ok -> {
                    offset = result.received
                    attempt = 0
                    onProgress(offset, total)
                }
                is PutResult.Retry -> {
                    attempt += 1
                    if (attempt > MAX_ATTEMPTS) {
                        return@withContext Outcome.Failed("gave up after $attempt attempts: ${result.reason}", retryable = true)
                    }
                    delay(backoffMillis(attempt))
                }
                is PutResult.Fatal -> return@withContext Outcome.Failed(result.reason, retryable = false)
            }
        }
        Outcome.Done(offset)
    }

    /** Asks the server how many bytes it already holds for this job. */
    suspend fun serverOffset(jobId: String, token: String): Long = withContext(Dispatchers.IO) {
        val connection = open("$baseUrl/v1/jobs/$jobId/audio", "GET", token)
        try {
            if (connection.responseCode != 200) return@withContext 0L
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            parseReceived(body)
        } catch (error: IOException) {
            Log.w(TAG, "offset probe failed", error)
            0L
        } finally {
            connection.disconnect()
        }
    }

    private fun putChunk(jobId: String, token: String, start: Long, end: Long, total: Long, chunk: ByteArray): PutResult {
        val connection = open("$baseUrl/v1/jobs/$jobId/audio", "PUT", token)
        return try {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            connection.setRequestProperty("Content-Range", "bytes $start-$end/$total")
            connection.outputStream.use { it.write(chunk) }
            val code = connection.responseCode
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            when (code) {
                200 -> PutResult.Ok(parseReceived(body))
                409 -> PutResult.Retry("range mismatch")
                429, 500, 502, 503, 504 -> PutResult.Retry("server said $code")
                else -> PutResult.Fatal("upload rejected: $code")
            }
        } catch (error: IOException) {
            PutResult.Retry(error.message ?: "network error")
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String, method: String, token: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        return connection
    }

    private fun readChunk(file: File, start: Long, end: Long): ByteArray {
        val length = (end - start + 1).toInt()
        val buffer = ByteArray(length)
        file.inputStream().use { input ->
            input.skip(start)
            var read = 0
            while (read < length) {
                val count = input.read(buffer, read, length - read)
                if (count < 0) break
                read += count
            }
        }
        return buffer.copyOf(read)
    }

    private fun parseReceived(body: String): Long {
        // The server returns {"received": N, "total": M}; parse without a JSON
        // dependency to keep this module free of one.
        val marker = "\"received\":"
        val index = body.indexOf(marker)
        if (index < 0) return 0L
        val rest = body.substring(index + marker.length)
        return rest.takeWhile { it.isDigit() }.toLongOrNull() ?: 0L
    }

    private fun backoffMillis(attempt: Int): Long {
        val base = minOf(BASE_BACKOFF_MS * (1L shl (attempt - 1)), MAX_BACKOFF_MS)
        return base + (0 until JITTER_MS.toInt()).random()
    }

    private sealed interface PutResult {
        data class Ok(val received: Long) : PutResult
        data class Retry(val reason: String) : PutResult
        data class Fatal(val reason: String) : PutResult
    }

    companion object {
        private const val TAG = "UploadClient"
        const val DEFAULT_CHUNK = 256 * 1024
        const val MAX_ATTEMPTS = 5
        const val BASE_BACKOFF_MS = 1_000L
        const val MAX_BACKOFF_MS = 30_000L
        const val JITTER_MS = 500L
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 60_000
    }
}
