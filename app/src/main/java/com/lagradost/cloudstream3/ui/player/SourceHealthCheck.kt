package com.lagradost.cloudstream3.ui.player

import android.media.MediaCodecList
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.R

/**
 * TV lite: the official player already moves to the next source when ExoPlayer throws an error.
 * This catches the cases where a source plays badly without throwing one:
 *  - a heavy video (above 720p, or 10-bit/HDR) that only a software decoder can open. On a TV
 *    that stutters, and 10-bit software output can show as a broken green/purple picture;
 *  - the video track cannot be played at all, so only the sound would play over a black screen;
 *  - buffering that never ends;
 *  - most of the frames being dropped.
 * It reports an [UnhealthySourceException] once; [PlayerView.playerError] then loads the next
 * source, or, when this was the last one, only shows a toast and keeps playing.
 */
class UnhealthySourceException(message: String) : Exception(message)

@OptIn(UnstableApi::class)
class SourceHealthCheck private constructor(
    private val player: ExoPlayer,
    private val onUnhealthy: (UnhealthySourceException) -> Unit,
) : AnalyticsListener {
    companion object {
        private const val TAG = "SourceHealthCheck"
        private const val TICK_MS = 1_000L
        private const val STALL_BEFORE_FIRST_FRAME_MS = 45_000L
        private const val STALL_AFTER_FIRST_FRAME_MS = 60_000L
        private const val DROP_WINDOW_MS = 15_000L
        private const val DROP_RATIO = 0.5
        private const val SOFTWARE_MAX_PIXELS = 1280 * 720

        fun attach(player: ExoPlayer, onUnhealthy: (UnhealthySourceException) -> Unit) {
            val check = SourceHealthCheck(player, onUnhealthy)
            player.addAnalyticsListener(check)
            check.handler.postDelayed(check.tick, TICK_MS)
        }

        private val softwareDecoders = HashMap<String, Boolean>()

        fun isSoftwareDecoder(name: String): Boolean = synchronized(softwareDecoders) {
            softwareDecoders.getOrPut(name) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    try {
                        MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
                            .firstOrNull { it.name == name }?.isSoftwareOnly
                    } catch (_: Throwable) {
                        null
                    }?.let { return@getOrPut it }
                }
                val n = name.lowercase()
                // OMX/C2 names not from Google are vendor (hardware) decoders. Anything else,
                // such as the FFmpeg extension, decodes in software.
                n.startsWith("omx.google.") || n.startsWith("c2.android.") ||
                        n.startsWith("c2.google.") || !(n.startsWith("omx.") || n.startsWith("c2."))
            }
        }

        fun isHighBitDepth(format: Format): Boolean {
            format.colorInfo?.let {
                if (it.lumaBitdepth > 8 || ColorInfo.isTransferHdr(it)) return true
            }
            val parts = format.codecs?.lowercase()?.split('.') ?: return false
            return when (parts.firstOrNull()) {
                // hvc1.2.4.L153.90: profile 2 is Main 10 (an optional A/B/C prefix is the profile space)
                "hvc1", "hev1" -> parts.getOrNull(1)?.trimStart('a', 'b', 'c')?.toIntOrNull() == 2
                // av01.0.08M.10: the 4th part is the bit depth
                "av01" -> (parts.getOrNull(3)?.toIntOrNull() ?: 8) > 8
                // vp09.02.10.10: profile 2/3 or bit depth above 8
                "vp09" -> (parts.getOrNull(1)?.toIntOrNull() ?: 0) >= 2 ||
                        (parts.getOrNull(3)?.toIntOrNull() ?: 8) > 8
                // Dolby Vision
                "dvh1", "dvhe", "dav1" -> true
                else -> false
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var done = false

    private var decoderName: String? = null
    private var videoFormat: Format? = null

    private var firstFrameAtMs = -1L
    private var stallStartMs = -1L
    private var stallPositionMs = -1L

    private val drops = ArrayDeque<Pair<Long, Int>>()

    private val tick = object : Runnable {
        override fun run() {
            if (done) return
            checkStall()
            if (!done) handler.postDelayed(this, TICK_MS)
        }
    }

    private fun string(id: Int): String =
        CloudStreamApp.context?.getString(id) ?: "This source is not playing properly"

    private fun report(reason: String) {
        if (done) return
        done = true
        handler.removeCallbacks(tick)
        Log.w(TAG, "unhealthy source: $reason (decoder=$decoderName, format=$videoFormat)")
        onUnhealthy(UnhealthySourceException(reason))
    }

    private fun stop() {
        done = true
        handler.removeCallbacks(tick)
    }

    private fun checkDecoder() {
        val name = decoderName ?: return
        val format = videoFormat ?: return
        if (!isSoftwareDecoder(name)) return
        val heavy = format.width.toLong() * format.height.toLong() > SOFTWARE_MAX_PIXELS ||
                isHighBitDepth(format)
        if (heavy) report(string(R.string.source_health_software_decoder))
    }

    private fun checkStall() {
        val now = System.currentTimeMillis()
        if (!player.playWhenReady || player.playbackState != Player.STATE_BUFFERING) {
            stallStartMs = -1L
            return
        }
        val position = player.currentPosition
        if (stallStartMs < 0 || position != stallPositionMs) {
            stallStartMs = now
            stallPositionMs = position
            return
        }
        val limit =
            if (firstFrameAtMs < 0) STALL_BEFORE_FIRST_FRAME_MS else STALL_AFTER_FIRST_FRAME_MS
        if (now - stallStartMs >= limit) report(string(R.string.source_health_stalled))
    }

    override fun onVideoDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long
    ) {
        this.decoderName = decoderName
        checkDecoder()
    }

    override fun onVideoInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?
    ) {
        videoFormat = format
        checkDecoder()
    }

    override fun onTracksChanged(eventTime: AnalyticsListener.EventTime, tracks: Tracks) {
        if (tracks.isEmpty) return
        val hasVideo = tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO }
        if (hasVideo && !tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) {
            report(string(R.string.source_health_unsupported))
        }
    }

    override fun onRenderedFirstFrame(
        eventTime: AnalyticsListener.EventTime,
        output: Any,
        renderTimeMs: Long
    ) {
        if (firstFrameAtMs < 0) firstFrameAtMs = System.currentTimeMillis()
    }

    override fun onDroppedVideoFrames(
        eventTime: AnalyticsListener.EventTime,
        droppedFrames: Int,
        elapsedMs: Long
    ) {
        if (firstFrameAtMs < 0) return
        val now = System.currentTimeMillis()
        drops.addLast(now to droppedFrames)
        while (drops.isNotEmpty() && now - drops.first().first > DROP_WINDOW_MS) drops.removeFirst()
        // Wait for a full window of playback before judging
        if (now - firstFrameAtMs < DROP_WINDOW_MS) return
        val fps = videoFormat?.frameRate?.takeIf { it > 0f } ?: 25f
        val expected = fps * (DROP_WINDOW_MS / 1000.0)
        if (drops.sumOf { it.second } >= expected * DROP_RATIO) {
            report(string(R.string.source_health_dropping_frames))
        }
    }

    override fun onPlayerReleased(eventTime: AnalyticsListener.EventTime) {
        stop()
    }
}
