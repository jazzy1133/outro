package com.opus.music.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.opus.music.player.EngineHolder
import com.opus.music.player.PlayerService

/**
 * Renders the home-screen widget from the live player state.
 * Reads [EngineHolder.exoPlayer] directly so it works whether or not the
 * app's UI (and its MediaController binding) is alive.
 *
 * Resource IDs are resolved via [Resources.getIdentifier] because this app's
 * own R class is generated after Kotlin compilation, so Kotlin sources cannot
 * reference R directly.
 */
object WidgetUpdater {

    private data class Ids(
        val layout: Int,
        val layoutLarge: Int,
        val root: Int,
        val text: Int,
        val title: Int,
        val artist: Int,
        val prev: Int,
        val playPause: Int,
        val next: Int,
        val playIcon: Int,
        val pauseIcon: Int,
        val art: Int,
        val favorite: Int,
        val heartIcon: Int,
        val heartBorderIcon: Int
    )

    @Volatile
    private var cached: Ids? = null
    @Volatile private var artCacheKey: String? = null
    @Volatile private var artCacheBitmap: android.graphics.Bitmap? = null
    @Volatile private var artLoadingKey: String? = null

    private fun ids(res: Resources, pkg: String): Ids =
        cached ?: synchronized(this) {
            cached ?: Ids(
                layout = res.getIdentifier("widget_outro", "layout", pkg),
                layoutLarge = res.getIdentifier("widget_outro_large", "layout", pkg),
                root = res.getIdentifier("widget_root", "id", pkg),
                text = res.getIdentifier("widget_text", "id", pkg),
                title = res.getIdentifier("widget_title", "id", pkg),
                artist = res.getIdentifier("widget_artist", "id", pkg),
                prev = res.getIdentifier("widget_prev", "id", pkg),
                playPause = res.getIdentifier("widget_play_pause", "id", pkg),
                next = res.getIdentifier("widget_next", "id", pkg),
                playIcon = res.getIdentifier("ic_widget_play", "drawable", pkg),
                pauseIcon = res.getIdentifier("ic_widget_pause", "drawable", pkg),
                art = res.getIdentifier("widget_art", "id", pkg),
                favorite = res.getIdentifier("widget_favorite", "id", pkg),
                heartIcon = res.getIdentifier("ic_widget_heart", "drawable", pkg),
                heartBorderIcon = res.getIdentifier("ic_widget_heart_border", "drawable", pkg)
            ).also { cached = it }
        }

    fun refresh(context: Context) {
        try {
            val appContext = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appContext)
            val smallIds = mgr.getAppWidgetIds(
                ComponentName(appContext, OutroWidgetProvider::class.java)
            )
            val largeIds = mgr.getAppWidgetIds(
                ComponentName(appContext, OutroWidgetProviderLarge::class.java)
            )
            if (smallIds.isEmpty() && largeIds.isEmpty()) return
            val player = EngineHolder.exoPlayer
            // While casting the speaker owns playback; the local player
            // is paused and would make the widget lie.
            val cast = com.opus.music.cast.CastManager.playback.value
            val playing = cast?.isPlaying ?: (player?.isPlaying == true)
            val meta = player?.currentMediaItem?.mediaMetadata
            val title = cast?.song?.title?.takeIf { it.isNotBlank() }
                ?: meta?.title?.toString()?.takeIf { it.isNotBlank() } ?: "Outro"
            val artist = cast?.song?.artist ?: meta?.artist?.toString().orEmpty()
            val currentId = cast?.song?.id ?: player?.currentMediaItem?.mediaId
            val queueSong = com.opus.music.player.PlayerManager.queueSongs.value
                .firstOrNull { it.id == currentId } ?: cast?.song
            val isFavorite = queueSong?.starred != null
            val artKey = queueSong?.coverArt ?: meta?.artworkUri?.toString()
            val bitmap = artworkBitmap(appContext, queueSong?.coverArt, meta?.artworkUri, artKey)
            val r = ids(appContext.resources, appContext.packageName)
            if (r.layout == 0 || r.title == 0) return
            val targets = smallIds.map { it to r.layout } +
                largeIds.map { it to (if (r.layoutLarge != 0) r.layoutLarge else r.layout) }
            for ((id, layoutRes) in targets) {
                val views = RemoteViews(appContext.packageName, layoutRes)
                views.setTextViewText(r.title, title)
                views.setTextViewText(r.artist, artist)
                if (bitmap != null && r.art != 0) {
                    views.setImageViewBitmap(r.art, bitmap)
                }
                if (r.favorite != 0) {
                    val heart = if (isFavorite) r.heartIcon else r.heartBorderIcon
                    if (heart != 0) views.setImageViewResource(r.favorite, heart)
                    views.setContentDescription(
                        r.favorite,
                        if (isFavorite) "Remove from favorites" else "Add to favorites"
                    )
                    views.setOnClickPendingIntent(
                        r.favorite,
                        serviceIntent(appContext, WidgetActions.ACTION_FAVORITE, id, 4)
                    )
                }
                val icon = if (playing) r.pauseIcon else r.playIcon
                if (icon != 0) views.setImageViewResource(r.playPause, icon)
                views.setContentDescription(
                    r.playPause,
                    if (playing) "Pause" else "Play"
                )
                views.setOnClickPendingIntent(
                    r.prev,
                    serviceIntent(appContext, WidgetActions.ACTION_PREV, id, 1)
                )
                views.setOnClickPendingIntent(
                    r.playPause,
                    serviceIntent(appContext, WidgetActions.ACTION_TOGGLE, id, 2)
                )
                views.setOnClickPendingIntent(
                    r.next,
                    serviceIntent(appContext, WidgetActions.ACTION_NEXT, id, 3)
                )
                // Tapping the text opens the app.
                val launch = appContext.packageManager
                    .getLaunchIntentForPackage(appContext.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    views.setOnClickPendingIntent(
                        r.text,
                        PendingIntent.getActivity(
                            appContext, id, launch,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                    )
                }
                mgr.updateAppWidget(id, views)
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Widget artwork: cached download art instantly; otherwise fetch the
     * metadata artwork URI once on a background thread and refresh.
     * Bitmaps are downscaled — RemoteViews has a strict size budget.
     */
    private fun artworkBitmap(
        context: Context,
        coverArt: String?,
        artworkUri: android.net.Uri?,
        key: String?
    ): android.graphics.Bitmap? {
        if (key.isNullOrBlank()) return null
        if (artCacheKey == key) return artCacheBitmap
        try {
            com.opus.music.Graph.init(context)
            val file = com.opus.music.Graph.downloads.cachedArtFile(coverArt)
            if (file != null) {
                val bmp = decodeScaled(file.absolutePath)
                if (bmp != null) { artCacheKey = key; artCacheBitmap = bmp; return bmp }
            }
        } catch (_: Exception) { }
        val uri = artworkUri ?: return null
        if (artLoadingKey == key) return null
        artLoadingKey = key
        Thread {
            try {
                val bmp = if (uri.scheme == "file") {
                    decodeScaled(uri.path ?: "")
                } else {
                    val conn = java.net.URL(uri.toString()).openConnection()
                    conn.connectTimeout = 5000; conn.readTimeout = 5000
                    conn.getInputStream().use { input ->
                        val bytes = input.readBytes()
                        if (bytes.size > 2_000_000) null
                        else decodeScaledBytes(bytes)
                    }
                }
                if (bmp != null) {
                    artCacheKey = key; artCacheBitmap = bmp
                    refresh(context)
                }
            } catch (_: Exception) {
            } finally {
                if (artLoadingKey == key) artLoadingKey = null
            }
        }.apply { isDaemon = true }.start()
        return null
    }

    private fun decodeScaled(path: String): android.graphics.Bitmap? = try {
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }
        val bmp = android.graphics.BitmapFactory.decodeFile(path, opts) ?: return null
        android.graphics.Bitmap.createScaledBitmap(bmp, 156, 156, true)
    } catch (_: Exception) { null }

    private fun decodeScaledBytes(bytes: ByteArray): android.graphics.Bitmap? = try {
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }
        val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            ?: return null
        android.graphics.Bitmap.createScaledBitmap(bmp, 156, 156, true)
    } catch (_: Exception) { null }

    private fun serviceIntent(
        context: Context,
        action: String,
        widgetId: Int,
        salt: Int
    ): PendingIntent {
        val intent = Intent(context, PlayerService::class.java).setAction(action)
        return PendingIntent.getService(
            context,
            widgetId * 31 + salt,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Entry point used by [OutroWidgetProvider] for transport taps. */
    fun sendAction(context: Context, action: String) {
        try {
            val svc = Intent(context, PlayerService::class.java).setAction(action)
            ContextCompat.startForegroundService(context, svc)
        } catch (_: Exception) {
            // Last resort: open the app so the user can control playback.
            try {
                val launch = context.packageManager
                    .getLaunchIntentForPackage(context.packageName)
                    ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (launch != null) context.startActivity(launch)
            } catch (_: Exception) {
            }
        }
    }
}
