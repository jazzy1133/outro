package com.opus.music.data

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Why a server call failed — drives accurate user wording. */
enum class ServerErrorKind { OFFLINE, SLOW, AUTH, SERVER, UNKNOWN }

/**
 * Retry policy for read-only Subsonic calls. A Tailscale Funnel link
 * (~5–8 Mbps, cold TLS, cellular handovers) makes single attempts
 * fail transiently; one failure must never read as "unreachable".
 */
object ServerRetry {
    /** Total attempts including the first. */
    const val MAX_ATTEMPTS = 3

    /** Backoff before attempt 2, then 3. */
    val BACKOFF_MS = listOf(700L, 1800L)

    fun classify(e: Throwable): ServerErrorKind {
        var cur: Throwable? = e
        while (cur != null) {
            when (cur) {
                is SocketTimeoutException -> return ServerErrorKind.SLOW
                is UnknownHostException, is ConnectException ->
                    return ServerErrorKind.OFFLINE
            }
            val msg = cur.message.orEmpty()
            val http = Regex("""HTTP (\d{3})""").find(msg)
                ?.groupValues?.get(1)?.toIntOrNull()
            when {
                http == 401 || http == 403 ||
                    msg.contains("Wrong username or password", true) ||
                    msg.contains("not authorized", true) ->
                    return ServerErrorKind.AUTH
                http != null && http >= 500 -> return ServerErrorKind.SERVER
                msg.contains("timeout", true) ||
                    msg.contains("timed out", true) ->
                    return ServerErrorKind.SLOW
            }
            if (cur is IOException) return ServerErrorKind.OFFLINE
            cur = cur.cause
        }
        return ServerErrorKind.UNKNOWN
    }

    /** Transient failures worth another attempt. Auth never retries. */
    fun isRetryable(e: Throwable): Boolean = when (classify(e)) {
        ServerErrorKind.OFFLINE, ServerErrorKind.SLOW,
        ServerErrorKind.SERVER -> true
        ServerErrorKind.AUTH, ServerErrorKind.UNKNOWN -> false
    }

    fun userMessage(kind: ServerErrorKind): String = when (kind) {
        ServerErrorKind.OFFLINE ->
            "Can't reach your server right now — check your connection. Downloads still play."
        ServerErrorKind.SLOW ->
            "Your server is answering slowly — give it a moment and retry."
        ServerErrorKind.AUTH ->
            "Login was rejected — check the username and password in Settings."
        ServerErrorKind.SERVER ->
            "Your server hit an error — retry in a moment."
        ServerErrorKind.UNKNOWN ->
            "Something went wrong talking to your server — retry."
    }
}
