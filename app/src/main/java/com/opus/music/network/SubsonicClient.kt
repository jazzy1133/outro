package com.opus.music.network

import com.opus.music.data.ServerConfig
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID

private const val API_VERSION = "1.16.1"
private const val CLIENT_NAME = "Outro"

/**
 * Adds Subsonic token auth (u/t/s/v/c/f) to every request. The salt and
 * token are computed once per [SubsonicClient] instance and shared with
 * its direct URLs: a fresh salt per call made every cover-art URL string
 * unique, defeating Coil's URL-keyed cache on every recomposition.
 * (Subsonic token auth permits salt reuse; it is not a nonce.)
 */
class AuthInterceptor(
    private val config: ServerConfig,
    private val salt: String,
    private val token: String,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url.newBuilder()
            .addQueryParameter("u", config.username)
            .addQueryParameter("t", token)
            .addQueryParameter("s", salt)
            .addQueryParameter("v", API_VERSION)
            .addQueryParameter("c", CLIENT_NAME)
            .addQueryParameter("f", "json")
            .build()
        return chain.proceed(chain.request().newBuilder().url(url).build())
    }
}

fun md5Hex(input: String): String {
    val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray())
    return digest.joinToString("") { "%02x".format(it) }
}

class SubsonicClient(val config: ServerConfig) {
    val baseUrl: String = config.baseUrl.trim().trimEnd('/') + "/"

    // One salt (and token) for the life of this client, so stream and
    // cover-art URLs are stable per session and Coil can cache by URL.
    private val salt: String = UUID.randomUUID().toString().replace("-", "").take(12)
    private val token: String = md5Hex(config.password + salt)

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    // No HttpLoggingInterceptor: request URLs carry the auth token, so
    // nothing request-shaped is logged in shipped builds.
    // Funnel/cellular links are slow to wake (cold TLS, handover):
    // OkHttp's 10s defaults turned slow into false "unreachable".
    private val http: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(AuthInterceptor(config, salt, token))
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(http)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    fun api(): SubsonicApi = retrofit.create(SubsonicApi::class.java)

    private fun authQuery(extra: String): String {
        val u = URLEncoder.encode(config.username, "UTF-8")
        return "u=$u&t=$token&s=$salt&v=$API_VERSION&c=$CLIENT_NAME$extra"
    }

    /** Direct stream URL for ExoPlayer / downloads (binary response). */
    fun streamUrl(songId: String, maxBitrate: Int = 0): String {
        val bitrateParam = if (maxBitrate > 0) "&maxBitRate=$maxBitrate" else ""
        return "${baseUrl}rest/stream.view?id=${URLEncoder.encode(songId, "UTF-8")}$bitrateParam&" + authQuery("")
    }

    /** Cover art URL for Coil / notifications. */
    fun coverArtUrl(coverArtId: String?, size: Int = 500): String? {
        if (coverArtId.isNullOrBlank()) return null
        // R2 two buckets: thumb / large. HQ toggle switches bucket sizes.
        val hq = try { com.opus.music.Graph.settings.isArtworkHighQuality() } catch (_: Exception) { true }
        // Display-sized buckets (1.5.1): a 52dp row thumb needs ~192px,
        // not 384 — half the bytes + server resize per row while scrolling.
        val bucket = when {
            size <= 200 -> 192
            size <= 300 -> if (hq) 256 else 192
            size <= 500 -> if (hq) 384 else 256
            else -> if (hq) 1024 else 768
        }
        return "${baseUrl}rest/getCoverArt.view?id=${URLEncoder.encode(coverArtId, "UTF-8")}&" +
            authQuery("&size=$bucket")
    }
}
