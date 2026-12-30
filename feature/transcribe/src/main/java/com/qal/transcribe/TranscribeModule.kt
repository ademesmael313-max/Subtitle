package com.qal.transcribe

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Singleton
import com.qal.model.TokenProvider

/**
 * Wiring for the transcription feature.
 *
 * The base URL comes from build configuration rather than a hardcoded string, so a
 * debug build can point at a local server and a release build at the real one
 * without a code change.
 */
@Module
@InstallIn(SingletonComponent::class)
object TranscribeModule {

    @Provides
    @Singleton
    fun provideTranscriptionApi(
        @ApplicationContext context: Context,
        tokenProvider: TokenProvider,
    ): TranscriptionApi = TranscriptionApi(
        baseUrl = BuildConfig.QAL_API_BASE_URL,
        tokenProvider = { tokenProvider.token() },
    )

    @Provides
    @Singleton
    fun provideUploadClient(tokenProvider: TokenProvider): UploadClient = UploadClient(
        baseUrl = BuildConfig.QAL_API_BASE_URL,
        tokenProvider = { tokenProvider.token() },
    )

    @Provides
    @Singleton
    fun provideTokenProvider(
        @ApplicationContext context: Context,
    ): TokenProvider = DevTokenProvider(context)
}

/**
 * A development token provider.
 *
 * Phase 5 has no accounts yet, so this mints a token from the backend's
 * `/v1/tokens` endpoint once per install and caches it. It is deliberately named
 * `Dev` so nobody mistakes it for a real sign-in: replacing it with account-based
 * auth is a single binding change, and the worker and API client never change.
 */
class DevTokenProvider(private val context: Context) : TokenProvider {

    private val prefs by lazy { context.getSharedPreferences("qal_session", Context.MODE_PRIVATE) }
    private val mutex = Mutex()
    @Volatile private var cached: String? = null

    override fun token(): String? {
        cached?.let { return it }
        prefs.getString(KEY_TOKEN, null)?.let { cached = it; return it }
        return runBlocking {
            mutex.withLock {
                cached ?: prefs.getString(KEY_TOKEN, null)?.also { cached = it } ?: mint()?.also {
                    cached = it
                    prefs.edit().putString(KEY_TOKEN, it).apply()
                }
            }
        }
    }

    /**
     * Mints a token from the backend. Phase 5 has no accounts, so the user id is a
     * stable per-install identifier: it gives each device its own quota bucket
     * without pretending to be a login.
     */
    private fun mint(): String? {
        val userId = prefs.getString(KEY_USER, null) ?: java.util.UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_USER, it).apply()
        }
        val connection = (java.net.URL("${BuildConfig.QAL_API_BASE_URL}/v1/tokens").openConnection()
            as java.net.HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json")
            connectTimeout = 15_000
            readTimeout = 30_000
            doOutput = true
            outputStream.use { it.write("{\"user_id\":\"$userId\"}".toByteArray()) }
        }
        return try {
            if (connection.responseCode !in 200..299) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            org.json.JSONObject(body).optString("token").ifBlank { null }
        } catch (error: java.io.IOException) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /** Called once a token has been issued by the backend. */
    fun remember(token: String) {
        cached = token
        prefs.edit().putString(KEY_TOKEN, token).apply()
    }

    fun clear() {
        cached = null
        prefs.edit().remove(KEY_TOKEN).apply()
    }

    companion object {
        private const val KEY_TOKEN = "token"
        private const val KEY_USER = "user_id"
    }
}
