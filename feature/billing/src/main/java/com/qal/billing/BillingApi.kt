package com.qal.billing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * The client for credits and payments.
 *
 * The app never computes a balance, a price or an entitlement. It asks the server
 * for all three and renders the answer. That is the whole point of the phase: a
 * client that could set its own balance is a client that can give itself credits.
 */
class BillingApi(
    private val baseUrl: String,
    private val tokenProvider: () -> String?,
) {

    data class Balance(
        val total: Int,
        val available: Int,
        val held: Int,
        val buckets: Map<String, Int>,
    )

    data class Product(
        val id: String,
        val title: String,
        val titleAm: String,
        val kind: String,
        val credits: Int,
        val priceMinor: Int,
        val currency: String,
    )

    data class Quote(val sttCredits: Int, val translationCredits: Int, val total: Int)

    /** What the server reported it deleted, and what it deliberately kept. */
    data class DeletionResult(
        val jobs: Int,
        val captions: Int,
        val audioFiles: Int,
        val retained: List<String>,
    )

    data class Payment(
        val reference: String,
        val productId: String?,
        val amountMinor: Int,
        val currency: String,
        val status: String,
        val credits: Int,
    )

    suspend fun balance(): Balance? = withContext(Dispatchers.IO) {
        val json = get("/v1/me/balance") ?: return@withContext null
        val buckets = json.optJSONObject("buckets") ?: JSONObject()
        Balance(
            total = json.optInt("total"),
            available = json.optInt("available"),
            held = json.optInt("held"),
            buckets = buckets.keys().asSequence().associateWith { buckets.optInt(it) },
        )
    }

    suspend fun catalogue(): List<Product> = withContext(Dispatchers.IO) {
        val json = get("/v1/catalog") ?: return@withContext emptyList()
        val array = json.optJSONArray("products") ?: return@withContext emptyList()
        (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            Product(
                id = item.optString("id"),
                title = item.optString("title"),
                titleAm = item.optString("title_am"),
                kind = item.optString("kind"),
                credits = item.optInt("credits"),
                priceMinor = item.optInt("price_minor"),
                currency = item.optString("currency"),
            )
        }
    }

    /** The cost of a job before it starts, so the user can confirm rather than discover. */
    suspend fun quote(language: String, durationMs: Long, targetLanguage: String?): Quote? =
        withContext(Dispatchers.IO) {
            val target = targetLanguage?.let { "&target_language=$it" } ?: ""
            val json = get("/v1/jobs/quote?language=$language&duration_ms=$durationMs$target")
                ?: return@withContext null
            Quote(
                sttCredits = json.optInt("stt_credits"),
                translationCredits = json.optInt("translation_credits"),
                total = json.optInt("total"),
            )
        }

    data class Checkout(val reference: String, val checkoutUrl: String?, val error: String?, val reason: String?)

    suspend fun checkout(productId: String, provider: String? = null): Checkout = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("product_id", productId)
        provider?.let { payload.put("provider", it) }
        val (json, _) = post("/v1/payments/checkout", payload.toString())
        if (json == null) return@withContext Checkout("", null, "network", null)
        Checkout(
            reference = json.optString("reference"),
            checkoutUrl = json.optString("checkout_url").ifBlank { null },
            error = json.optString("error").ifBlank { null },
            reason = json.optString("reason").ifBlank { null },
        )
    }

    /** Asks the server to verify a purchase. The client's success screen is ignored. */
    suspend fun verify(reference: String): Boolean = withContext(Dispatchers.IO) {
        val (json, _) = post("/v1/payments/verify", JSONObject().put("reference", reference).toString())
        json?.optBoolean("credited", false) ?: false
    }

    suspend fun history(): List<Payment> = withContext(Dispatchers.IO) {
        val json = get("/v1/payments") ?: return@withContext emptyList()
        val array = json.optJSONArray("payments") ?: return@withContext emptyList()
        (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            Payment(
                reference = item.optString("reference"),
                productId = item.optString("product_id").ifBlank { null },
                amountMinor = item.optInt("amount_minor"),
                currency = item.optString("currency"),
                status = item.optString("status"),
                credits = item.optInt("credits"),
            )
        }
    }

    /**
     * Delete this user's data from the server.
     *
     * The privacy policy promises an in-app way to do this, and Play requires it,
     * so this is not optional. The counts come back so the UI can say what was
     * actually removed instead of a generic "done".
     *
     * Returns null when the request failed — the caller must then say it failed
     * rather than implying the data is gone.
     */
    suspend fun deleteData(): DeletionResult? = withContext(Dispatchers.IO) {
        val (json, _) = request("DELETE", "/v1/me/data", null)
        val deleted = json?.optJSONObject("deleted") ?: return@withContext null
        DeletionResult(
            jobs = deleted.optInt("jobs"),
            captions = deleted.optInt("captions"),
            audioFiles = deleted.optInt("audio_files"),
            retained = json.optJSONArray("retained")?.let { array ->
                (0 until array.length()).map { array.optString(it) }
            }.orEmpty(),
        )
    }

    private fun get(path: String): JSONObject? = request("GET", path, null).first

    private fun post(path: String, body: String): Pair<JSONObject?, Int> = request("POST", path, body)

    private fun request(method: String, path: String, body: String?): Pair<JSONObject?, Int> {
        val token = tokenProvider() ?: return null to 401
        val connection = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
            connectTimeout = 15_000
            readTimeout = 60_000
            if (body != null) {
                doOutput = true
                outputStream.use { it.write(body.toByteArray()) }
            }
        }
        return try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299 || text.isBlank()) null to code else JSONObject(text) to code
        } catch (error: IOException) {
            null to 0
        } finally {
            connection.disconnect()
        }
    }
}
