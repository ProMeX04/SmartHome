package com.lyratmini.jarvis

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AudioRecorder(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onError: (String) -> Unit,
    private val onAudio: (ByteArray) -> Unit,
) {
    private var recordJob: Job? = null
    private var recorder: AudioRecord? = null

    fun start() {
        if (recordJob != null) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            onError("Microphone permission is not granted")
            return
        }

        val sampleRate = 16_000
        val minBufferSize = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBufferSize <= 0) {
            onError("AudioRecord buffer size is invalid: $minBufferSize")
            return
        }
        val bufferSize = maxOf(minBufferSize, sampleRate / 5)
        val audioRecord = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize * 2,
            )
        }.getOrElse { error ->
            onError(error.message ?: "Could not create AudioRecord")
            return
        }
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            onError("AudioRecord did not initialize")
            return
        }
        recorder = audioRecord
        runCatching { audioRecord.startRecording() }.getOrElse { error ->
            audioRecord.release()
            recorder = null
            onError(error.message ?: "Could not start microphone")
            return
        }
        recordJob = scope.launch(Dispatchers.IO) {
            val buffer = ByteArray(bufferSize)
            while (isActive) {
                val read = audioRecord.read(buffer, 0, buffer.size)
                if (read > 0) {
                    runCatching { onAudio(buffer.copyOf(read)) }
                        .onFailure { onError(it.message ?: "Could not send audio") }
                }
            }
        }
    }

    fun stop() {
        recordJob?.cancel()
        recordJob = null
        recorder?.runCatching {
            stop()
            release()
        }
        recorder = null
    }
}
