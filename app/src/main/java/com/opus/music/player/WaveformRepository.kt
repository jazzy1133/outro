package com.opus.music.player

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.opus.music.Graph
import com.opus.music.Session
import com.opus.music.network.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * On-device loudness contours for the waveform seekbar (Phase F2).
 *
 * The first time a song plays (triggered from Now Playing), its audio
 * is decoded once on a background dispatcher — from the downloaded
 * file when present, otherwise from the stream URL — reduced to
 * [WaveformMath.BUCKETS] RMS buckets and cached as a tiny text file.
 * Until a contour exists the seekbar stays the plain bar. Analysis
 * never runs on the main thread and never blocks playback; failures
 * are silent and retried on a later play.
 */
object WaveformRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val memCache = java.util.concurrent.ConcurrentHashMap<String, FloatArray>()

    private fun cacheFile(context: Context, songId: String): File {
        val dir = File(context.cacheDir, "waveforms").apply { mkdirs() }
        val safe = songId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
        return File(dir, "$safe.txt")
    }

    /** Cached contour for [songId], or null if not analyzed yet. */
    fun peaks(context: Context, songId: String): FloatArray? {
        memCache[songId]?.let { return it }
        return try {
            val f = cacheFile(context, songId)
            if (!f.exists()) return null
            val arr = WaveformMath.decode(f.readText())
            if (arr.isEmpty()) null else arr.also { memCache[songId] = it }
        } catch (_: Exception) { null }
    }

    /** Kick off analysis for [song] if we don't have its contour yet. */
    fun ensure(context: Context, song: Song) {
        if (song.id.isBlank()) return
        if (peaks(context, song.id) != null) return
        if (!inFlight.add(song.id)) return
        val appCtx = context.applicationContext
        scope.launch {
            try {
                val samples = decodeSamples(appCtx, song)
                if (samples != null && samples.isNotEmpty()) {
                    val buckets = WaveformMath.buckets(samples)
                    cacheFile(appCtx, song.id).writeText(WaveformMath.encode(buckets))
                    memCache[song.id] = buckets
                }
            } catch (_: Exception) { }
            inFlight.remove(song.id)
        }
    }

    /**
     * Decode to mono float samples, downsampled to ~50 samples/sec
     * (plenty for 120 buckets over any track length). Caps the work at
     * ~7 minutes of audio. Returns null when decoding isn't possible.
     */
    private fun decodeSamples(context: Context, song: Song): FloatArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            val local = try { Graph.downloads.localUri(song.id) } catch (_: Exception) { null }
            val localPath = local?.let {
                if (it.scheme == "file") it.path else null
            }
            when {
                localPath != null -> extractor.setDataSource(localPath)
                else -> {
                    val url = Session.client?.streamUrl(song.id) ?: return null
                    extractor.setDataSource(url, emptyMap<String, String>())
                }
            }
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
                    track = i
                    format = f
                    break
                }
            }
            if (track < 0 || format == null) return null
            extractor.selectTrack(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            // Keep every Nth frame so we land near 50 samples/sec.
            val stride = maxOf(1, sampleRate / 50)
            val out = ArrayList<Float>(64 * 1024)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var frame = 0L
            val maxFrames = sampleRate.toLong() * 420 // ~7 min cap
            var sawOutputEnd = false
            while (!sawOutputEnd && frame < maxFrames) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx) ?: continue
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(
                                inIdx, 0, 0, 0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                if (outIdx >= 0) {
                    val buf = codec.getOutputBuffer(outIdx)
                    if (buf != null && info.size > 0) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        // 16-bit PCM assumed (decoder output for all
                        // our sources); average channels to mono.
                        while (buf.remaining() >= 2 * channels) {
                            var sum = 0f
                            for (ch in 0 until channels) {
                                val lo = buf.get().toInt() and 0xFF
                                val hi = buf.get().toInt()
                                sum += ((hi shl 8) or lo).toShort() / 32768f
                            }
                            if (frame % stride == 0L) out.add(sum / channels)
                            frame++
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        sawOutputEnd = true
                    }
                }
            }
            return FloatArray(out.size) { out[it] }
        } catch (_: Exception) {
            return null
        } finally {
            try { codec?.stop() } catch (_: Exception) { }
            try { codec?.release() } catch (_: Exception) { }
            try { extractor.release() } catch (_: Exception) { }
        }
    }
}
