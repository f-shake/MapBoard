package com.fshake.mapboard.data.basemap

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber

/**
 * 取一张瓦片。
 *
 * 3 次尝试、失败返回 null：瓦片是“能拿到就画、拿不到就空着”的东西，
 * 绝不能让一张 404 变成地图报错。请求头只带 UA，Referer/Host 这类留给 A6。
 */
class TileFetcher(
    private val client: OkHttpClient,
    private val userAgent: String,
) {
    suspend fun fetch(url: String): ByteArray? = withContext(Dispatchers.IO) {
        for (attempt in 1..MAX_ATTEMPTS) {
            val bytes = tryOnce(url)
            if (bytes != null) {
                return@withContext bytes
            }
            if (attempt < MAX_ATTEMPTS) {
                delay(RETRY_DELAY_MILLIS * attempt)
            }
        }
        null
    }

    private fun tryOnce(url: String): ByteArray? = try {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Timber.d("瓦片请求失败 %s：%s", response.code, url)
                null
            } else {
                response.body?.bytes()
            }
        }
    } catch (e: Exception) {
        Timber.d(e, "瓦片请求异常：%s", url)
        null
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
        const val RETRY_DELAY_MILLIS = 200L
    }
}
