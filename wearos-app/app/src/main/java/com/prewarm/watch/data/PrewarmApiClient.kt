package com.prewarm.watch.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

enum class PrewarmAction(val path: String, val label: String) {
    BOTH("/both", "Car & House"),
    HOUSE("/house", "House"),
    CAR("/car", "Car")
}

sealed interface PrewarmResult {
    data class Confirmed(val message: String) : PrewarmResult
    data class SentUnconfirmed(val message: String) : PrewarmResult
    data class Failure(val error: String) : PrewarmResult
}

class PrewarmApiClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()
) {

    suspend fun trigger(config: PrewarmConfig, action: PrewarmAction): PrewarmResult =
        withContext(Dispatchers.IO) {
            if (!config.workerUrl.startsWith("https://", ignoreCase = true)) {
                return@withContext PrewarmResult.Failure("Worker URL must use HTTPS")
            }
            if (config.apiToken.isBlank()) {
                return@withContext PrewarmResult.Failure("API token is not configured")
            }

            val baseUrl = config.workerUrl.trim().trimEnd('/')
            val endpoint = "$baseUrl${action.path}"

            val requestBuilder = Request.Builder()
                .url(endpoint)
                .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                .header("Authorization", "Bearer ${config.apiToken.trim()}")
                .header("Accept", "application/json")

            if (config.hmacSecret.isNotBlank()) {
                val timestamp = (System.currentTimeMillis() / 1000L).toString()
                val payload = "$timestamp.POST.${action.path}"
                val signature = hmacSha256Hex(config.hmacSecret.trim(), payload)
                requestBuilder
                    .header("X-Prewarm-Timestamp", timestamp)
                    .header("X-Prewarm-Signature", signature)
            }

            try {
                httpClient.newCall(requestBuilder.build()).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        val acknowledged = parseBooleanField(rawBody, "acknowledged") ?: false
                        val message = parseJsonField(rawBody, "message")
                            ?: if (acknowledged) "${action.label} confirmed" else "${action.label} sent"
                        if (acknowledged) {
                            PrewarmResult.Confirmed(message)
                        } else {
                            PrewarmResult.SentUnconfirmed(message)
                        }
                    } else {
                        val err = parseJsonField(rawBody, "error")
                            ?: "HTTP ${response.code}"
                        PrewarmResult.Failure(err)
                    }
                }
            } catch (e: IOException) {
                PrewarmResult.Failure(e.message ?: "Network error")
            }
        }

    private fun parseJsonField(raw: String, field: String): String? = runCatching {
        val obj = JSONObject(raw)
        obj.optString(field).takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun parseBooleanField(raw: String, field: String): Boolean? = runCatching {
        val obj = JSONObject(raw)
        if (obj.has(field)) obj.getBoolean(field) else null
    }.getOrNull()

    private fun hmacSha256Hex(secret: String, data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val digest = mac.doFinal(data.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
