package com.example.pillminder

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Handler
import android.os.Looper

/**
 * Plays the chosen alarm sound (defaulting to the phone's default alarm sound,
 * or the built-in beep burst) for the configured play duration (default
 * [DEFAULT_PLAY_MS]), then stops and repeats at the configured interval (default
 * [DEFAULT_REPEAT_MS]) until stop() is called. Uses the ALARM volume at max.
 */
class Beeper(context: Context) {
    private val ctx = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var tone: ToneGenerator? = null
    private var player: MediaPlayer? = null

    var running = false
        private set

    private val stopPlayerTask = Runnable { stopPlayer() }

    private val burst = object : Runnable {
        override fun run() {
            if (!running) return
            val store = Store(ctx)
            val saved = store.alarmSound
            val playMs = store.playMs
            val repeatMs = store.repeatMs
            if (saved == Store.SOUND_BEEP) {
                playBeepBurst(playMs)
            } else {
                val uri = saved?.let(Uri::parse)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                if (uri == null || !playRingtoneBurst(uri, playMs)) {
                    playBeepBurst(playMs)
                }
            }
            handler.postDelayed(this, repeatMs)
        }
    }

    fun start() {
        if (running) return
        running = true
        val audio = ctx.getSystemService(AudioManager::class.java)
        try {
            audio.setStreamVolume(
                AudioManager.STREAM_ALARM,
                audio.getStreamMaxVolume(AudioManager.STREAM_ALARM),
                0
            )
        } catch (e: Exception) {
            // e.g. Do Not Disturb blocks volume changes; just carry on.
        }
        handler.post(burst)
    }

    fun stop() {
        if (!running) return
        running = false
        handler.removeCallbacksAndMessages(null)
        stopPlayer()
        tone?.release()
        tone = null
    }

    private fun playRingtoneBurst(uri: Uri, playMs: Long): Boolean {
        stopPlayer()
        return try {
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            mp.setDataSource(ctx, uri)
            mp.isLooping = true
            mp.setOnPreparedListener {
                if (running && player === mp) {
                    mp.start()
                    handler.postDelayed(stopPlayerTask, playMs)
                } else {
                    releasePlayer(mp)
                }
            }
            mp.setOnErrorListener { _, _, _ ->
                if (running && player === mp) {
                    stopPlayer()
                    playBeepBurst(playMs)
                }
                true
            }
            mp.prepareAsync()
            true
        } catch (e: Exception) {
            stopPlayer()
            false
        }
    }

    private fun playBeepBurst(playMs: Long) {
        if (tone == null) {
            tone = try {
                ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME)
            } catch (e: RuntimeException) {
                null
            }
        }
        val beeps = beepsFor(playMs)
        for (i in 0 until beeps) {
            handler.postDelayed({
                if (running) tone?.startTone(ToneGenerator.TONE_DTMF_0, BEEP_MS)
            }, i * GAP_MS)
        }
    }

    private fun stopPlayer() {
        handler.removeCallbacks(stopPlayerTask)
        val mp = player ?: return
        player = null
        releasePlayer(mp)
    }

    private fun releasePlayer(mp: MediaPlayer) {
        try {
            if (mp.isPlaying) mp.stop()
        } catch (e: IllegalStateException) {
            // Already stopped or not yet prepared.
        }
        mp.release()
    }

    companion object {
        const val DEFAULT_PLAY_MS = 7_000L     // default ringtone duration per burst
        const val DEFAULT_REPEAT_MS = 30_000L  // default time between bursts
        const val BEEP_MS = 350                // length of each beep
        const val GAP_MS = 600L                // start-to-start time between beeps

        fun beepsFor(playMs: Long): Int =
            if (playMs <= 0L) 0 else (playMs / GAP_MS).toInt()
    }
}
