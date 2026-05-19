package com.lyratmini.jarvis

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

class AudioPlayer {
    private var audioTrack: AudioTrack? = null

    fun start(onError: (String) -> Unit = {}) {
        if (audioTrack != null) return
        val sampleRate = 24_000
        val minBufferSize = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBufferSize <= 0) {
            onError("AudioTrack buffer size is invalid: $minBufferSize")
            return
        }
        audioTrack = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setBufferSizeInBytes(minBufferSize * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
                .also { it.play() }
        }.getOrElse { error ->
            onError(error.message ?: "Could not start speaker")
            null
        }
    }

    fun play(pcm: ByteArray) {
        runCatching {
            audioTrack?.write(pcm, 0, pcm.size, AudioTrack.WRITE_NON_BLOCKING)
        }
    }

    fun clearQueuedAudio() {
        audioTrack?.runCatching {
            pause()
            flush()
            play()
        }
    }

    fun stop() {
        val track = audioTrack
        audioTrack = null
        track?.runCatching {
            pause()
            flush()
            stop()
            release()
        }
    }
}
