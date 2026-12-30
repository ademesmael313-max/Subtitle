package com.qal.transcribe

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * The app's client for the Qal backend.
 *
 * It deliberately mirrors only the three calls the app needs: start a job, read its
 * status, fetch its captions. Everything else — idempotency, retries, quotas,
 * provider routing, audio deletion — belongs to the server, and keeping the client
 * thin is what makes that boundary real.
 */
class TranscriptionApi(
    private val baseUrl: String,
    private val tokenProvider: () -> String?,
) {

    data class JobStatus(val state: String, val errorCode: String?, val attempts: Int)

    data class RemoteCaption(
        val text: String,
        val startMs: Long,
        val endMs: Long,
        val confidence: Float?,
        val source: String,
        val stale: Boolean,
        val edited: Boolean,
    )

    /**
     * Creates the backend job and returns its id.
     *
     * The call carries an idempotency key derived from the record, so if the app is
     * killed after the server accepted the job but before the app stored the id, the
     * retry returns the same job instead of creating a second one.
     */
    suspend fun createJob(
        token: String,
        language: String,
        targetLanguage: String,
        durationMs: Long,
        idempotencyKey: String? = null,
    ): String? = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("language", language)
            .put("target_language", targetLanguage)
            .put("duration_ms", durationMs)
        val json = post("/v1/jobs", payload.toString(), token, idempotencyKey) ?: return@withContext null
        json.optString("id").ifBlank { null }
    }

    suspend fun start(jobId: String): Boolean = request("POST", "/v1/jobs/$jobId/start") != null

    suspend fun status(jobId: String): JobStatus = withContext(Dispatchers.IO) {
        val json = request("GET", "/v1/jobs/$jobId") ?: return@withContext JobStatus("unknown", "network", 0)
        JobStatus(
            state = json.optString("status", "unknown"),
            errorCode = json.optString("error_code").ifBlank { null },
            attempts = json.optInt("attempts", 0),
        )
    }

    suspend fun captions(jobId: String): List<RemoteCaption> = withContext(Dispatchers.IO) {
        val json = request("GET", "/v1/jobs/$jobId/captions") ?: return@withContext emptyList()
        val array = json.optJSONArray("captions") ?: return@withContext emptyList()
        (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            RemoteCaption(
                text = item.optString("text"),
                startMs = item.optLong("start_ms"),
                endMs = item.optLong("end_ms"),
                confidence = if (item.isNull("confidence")) null else item.optDouble("confidence").toFloat(),
                source = item.optString("source", "transcript"),
                stale = item.optBoolean("stale", false),
                edited = item.optBoolean("edited", false),
            )
        }
    }

    private fun post(path: String, body: String, token: String, idempotencyKey: String?): JSONObject? {
        val connection = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
            idempotencyKey?.let { setRequestProperty("Idempotency-Key", it) }
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            outputStream.use { it.write(body.toByteArray()) }
        }
        return try {
            val code = connection.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "POST $path failed with $code")
                return null
            }
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            if (text.isBlank()) null else JSONObject(text)
        } catch (error: IOException) {
            Log.w(TAG, "POST $path failed", error)
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun request(method: String, path: String): JSONObject? {
        val token = tokenProvider() ?: return null
        val connection = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            setRequestProperty("Authorization", "Bearer $token")
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            if (method == "POST") {
                doOutput = true
                outputStream.use { it.write("{}".toByteArray()) }
            }
        }
        return try {
            val code = connection.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "$method $path failed with $code")
                return null
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            if (body.isBlank()) null else JSONObject(body)
        } catch (error: IOException) {
            Log.w(TAG, "$method $path failed", error)
            null
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val TAG = "TranscriptionApi"
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 60_000
    }
}
