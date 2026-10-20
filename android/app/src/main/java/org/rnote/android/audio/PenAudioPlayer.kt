package org.rnote.android.audio

import android.content.Context
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import kotlin.random.Random

/**
 * Plays the upstream Rnote pen samples while an ink stroke moves. The brush
 * sample loops from a random offset; marker samples are chosen at random. Like
 * the desktop app it stays silent in silent mode and stops shortly after the
 * stroke stops moving.
 */
class PenAudioPlayer(context: Context) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val stopRunnable = Runnable { stop() }

    private var player: MediaPlayer? = null
    private var currentMarker: Boolean? = null
    private var enabled = false
    private var volume = 0.5f

    fun update(enabled: Boolean, volume: Float) {
        this.enabled = enabled
        this.volume = volume.coerceIn(0f, 1f)
        player?.setVolume(this.volume, this.volume)
        if (!enabled) stop()
    }

    /** Called while a pen or marker stroke moves. */
    fun moved(marker: Boolean) {
        if (!enabled || isSilent()) {
            stop()
            return
        }
        if (player == null || currentMarker != marker) start(marker)
        player?.setVolume(volume, volume)
        handler.removeCallbacks(stopRunnable)
        handler.postDelayed(stopRunnable, IDLE_MS)
    }

    fun stop() {
        handler.removeCallbacks(stopRunnable)
        player?.let { media ->
            runCatching { media.stop() }
            runCatching { media.release() }
        }
        player = null
        currentMarker = null
    }

    fun release() = stop()

    private fun start(marker: Boolean) {
        stop()
        val name = if (marker) {
            String.format("marker_%02d", Random.nextInt(MARKER_SAMPLES))
        } else {
            "brush"
        }
        val resourceId = appContext.resources.getIdentifier(name, "raw", appContext.packageName)
        if (resourceId == 0) return
        val media = runCatching { MediaPlayer.create(appContext, resourceId) }.getOrNull() ?: return
        media.isLooping = true
        if (!marker) media.seekTo(BRUSH_OFFSETS[Random.nextInt(BRUSH_OFFSETS.size)])
        media.setVolume(volume, volume)
        runCatching { media.start() }.onFailure {
            runCatching { media.release() }
            return
        }
        player = media
        currentMarker = marker
    }

    private fun isSilent(): Boolean {
        val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return false
        return audio.ringerMode != AudioManager.RINGER_MODE_NORMAL
    }

    private companion object {
        const val IDLE_MS = 120L
        const val MARKER_SAMPLES = 15
        val BRUSH_OFFSETS = intArrayOf(0, 910, 4129, 6000, 8560)
    }
}
