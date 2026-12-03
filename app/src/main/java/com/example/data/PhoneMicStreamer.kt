package com.example.data

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Captures live 16kHz Mono 16-bit PCM audio from the Android phone microphone
 * and packages ~0.95s chunks into standard 44-byte RIFF/WAVE payloads for /call_audio_chunk.
 */
class PhoneMicStreamer {

    private var recordJob: Job? = null

    val isStreaming: Boolean
        get() = recordJob?.isActive == true

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        onWavChunk: suspend (ByteArray) -> Unit,
        onError: (String) -> Unit
    ) {
        stop()
        recordJob = scope.launch(Dispatchers.IO) {
            val sampleRate = 16000
            val channelConfig = AudioFormat.CHANNEL_IN_MONO
            val audioFormat = AudioFormat.ENCODING_PCM_16BIT
            val minBufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
            if (minBufferSize <= 0) {
                onError("Microphone hardware unavailable.")
                return@launch
            }

            val recorder = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRate,
                    channelConfig,
                    audioFormat,
                    minBufferSize * 2
                )
            } catch (e: Exception) {
                onError("Microphone permission required.")
                return@launch
            }

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                onError("Could not initialize microphone.")
                return@launch
            }

            // 16000 samples/sec * 2 bytes/sample * 0.95s ~= 30400 bytes per WAV chunk
            val targetChunkBytes = 30400
            val readBuffer = ByteArray(minBufferSize)
            val pcmAccumulator = ByteArrayOutputStream(targetChunkBytes + minBufferSize)

            try {
                recorder.startRecording()
                while (isActive) {
                    val bytesRead = recorder.read(readBuffer, 0, readBuffer.size)
                    if (bytesRead > 0) {
                        pcmAccumulator.write(readBuffer, 0, bytesRead)
                        if (pcmAccumulator.size() >= targetChunkBytes) {
                            val pcmData = pcmAccumulator.toByteArray()
                            pcmAccumulator.reset()
                            val wavBytes = encodePcmToWav16k(pcmData, sampleRate)
                            onWavChunk(wavBytes)
                        }
                    }
                }
            } catch (_: Exception) {
                // Stopped cleanly
            } finally {
                try {
                    recorder.stop()
                } catch (_: Exception) {
                }
                recorder.release()
            }
        }
    }

    fun stop() {
        recordJob?.cancel()
        recordJob = null
    }

    private fun encodePcmToWav16k(pcmBytes: ByteArray, sampleRate: Int): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + pcmBytes.size)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM subchunk size
            putShort(1) // PCM format
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(sampleRate * 2) // Byte rate = SampleRate * Channels * BitsPerSample/8
            putShort(2) // Block align
            putShort(16) // Bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcmBytes.size)
        }.array()

        return ByteArray(header.size + pcmBytes.size).apply {
            System.arraycopy(header, 0, this, 0, header.size)
            System.arraycopy(pcmBytes, 0, this, header.size, pcmBytes.size)
        }
    }
}
