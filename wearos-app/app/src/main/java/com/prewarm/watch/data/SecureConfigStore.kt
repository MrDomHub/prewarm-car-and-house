package com.prewarm.watch.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.prewarm.watch.BuildConfig

data class PrewarmConfig(
    val workerUrl: String,
    val apiToken: String,
    val hmacSecret: String = ""
) {
    val isConfigured: Boolean
        get() = workerUrl.isNotBlank() &&
            workerUrl.startsWith("https://", ignoreCase = true) &&
            apiToken.isNotBlank()
}

/**
 * Stores the Cloudflare Worker endpoint URL, Bearer API token, and optional
 * HMAC secret using Android Keystore-backed EncryptedSharedPreferences.
 */
class SecureConfigStore(context: Context) {

    private val prefs: SharedPreferences = run {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        EncryptedSharedPreferences.create(
            context,
            PREFS_FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun load(): PrewarmConfig {
        val savedUrl = prefs.getString(KEY_WORKER_URL, null).orEmpty()
        val savedToken = prefs.getString(KEY_API_TOKEN, null).orEmpty()
        val savedHmac = prefs.getString(KEY_HMAC_SECRET, null).orEmpty()

        return PrewarmConfig(
            workerUrl = savedUrl.ifBlank { BuildConfig.DEFAULT_WORKER_URL },
            apiToken = savedToken.ifBlank { BuildConfig.DEFAULT_API_TOKEN },
            hmacSecret = savedHmac.ifBlank { BuildConfig.DEFAULT_HMAC_SECRET }
        )
    }

    fun save(config: PrewarmConfig) {
        prefs.edit()
            .putString(KEY_WORKER_URL, config.workerUrl.trim().trimEnd('/'))
            .putString(KEY_API_TOKEN, config.apiToken.trim())
            .putString(KEY_HMAC_SECRET, config.hmacSecret.trim())
            .apply()
    }

    companion object {
        private const val PREFS_FILE = "prewarm_secure_prefs"
        private const val KEY_WORKER_URL = "worker_url"
        private const val KEY_API_TOKEN = "api_token"
        private const val KEY_HMAC_SECRET = "hmac_secret"
    }
}
