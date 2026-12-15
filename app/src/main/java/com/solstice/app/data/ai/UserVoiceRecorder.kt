package com.solstice.app.data.ai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.sqrt

data class RecordedUserVoiceNote(
    val filePath: String,
    val durationSec: Int
)

/**
 * Native 16kHz Mono PCM -> WAV Voice Note Recorder for WhatsApp/Telegram-style user voice messages.
 * Emits live normalized RMS bar amplitudes for 144Hz audio-reactive waveform UI and writes
 * a standard 44-byte WAV file playable directly by [AriaVoiceNotePlayer] and readable by Gemini.
 */
object UserVoiceRecorder {
    private const val SAMPLE_RATE = 16_000
    private const val MAX_RECORD_SECONDS = 60
    private const val WAVEFORM_BARS = 24

    private val recorderScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var recordJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private val pcmBuffer = ByteArrayOutputStream()
    private var startedAtMs: Long = 0L

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _elapsedSeconds = MutableStateFlow(0)
    val elapsedSeconds: StateFlow<Int> = _elapsedSeconds.asStateFlow()

    private val _amplitudes = MutableStateFlow(List(WAVEFORM_BARS) { 0.14f })
    val amplitudes: StateFlow<List<Float>> = _amplitudes.asStateFlow()

    @SuppressLint("MissingPermission")
    fun startRecording(): Boolean {
        if (_isRecording.value) return true
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)

        val ar = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        }.getOrNull() ?: runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        }.getOrNull() ?: return false

        if (ar.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { ar.release() }
            return false
        }

        synchronized(pcmBuffer) { pcmBuffer.reset() }
        audioRecord = ar
        startedAtMs = System.currentTimeMillis()
        _elapsedSeconds.value = 0
        _amplitudes.value = List(WAVEFORM_BARS) { 0.14f }
        _isRecording.value = true

        runCatching { ar.startRecording() }.onFailure {
            cancelRecording()
            return false
        }

        recordJob = recorderScope.launch {
            val chunk = ShortArray(1024)
            val bytes = ByteArray(chunk.size * 2)
            while (isActive && _isRecording.value) {
                val read = runCatching { ar.read(chunk, 0, chunk.size) }.getOrDefault(-1)
                if (read > 0) {
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = chunk[i].toInt()
                        sumSq += s * s
                        bytes[i * 2] = (s and 0xFF).toByte()
                        bytes[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                    }
                    synchronized(pcmBuffer) {
                        pcmBuffer.write(bytes, 0, read * 2)
                    }
                    val rms = sqrt(sumSq / read.coerceAtLeast(1)).toFloat()
                    val normalized = (rms / 6500f).coerceIn(0.12f, 1f)
                    val prev = _amplitudes.value
                    _amplitudes.value = prev.drop(1) + normalized

                    val secs = ((System.currentTimeMillis() - startedAtMs) / 1000L).toInt().coerceAtLeast(0)
                    _elapsedSeconds.value = secs
                    if (secs >= MAX_RECORD_SECONDS) {
                        _isRecording.value = false
                        break
                    }
                }
            }
        }
        return true
    }

    fun cancelRecording() {
        _isRecording.value = false
        recordJob?.cancel()
        recordJob = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        synchronized(pcmBuffer) { pcmBuffer.reset() }
        _elapsedSeconds.value = 0
        _amplitudes.value = List(WAVEFORM_BARS) { 0.14f }
    }

    fun stopAndSaveWav(context: Context): RecordedUserVoiceNote? {
        if (!_isRecording.value && pcmBuffer.size() == 0) return null
        _isRecording.value = false
        recordJob?.cancel()
        recordJob = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null

        val rawPcm = synchronized(pcmBuffer) {
            val data = pcmBuffer.toByteArray()
            pcmBuffer.reset()
            data
        }
        val durationSec = ((rawPcm.size / 2.0) / SAMPLE_RATE.toDouble()).toInt().coerceAtLeast(1)
        if (rawPcm.size < SAMPLE_RATE / 2) { // < 0.25s accidental tap
            _elapsedSeconds.value = 0
            return null
        }

        val dir = File(context.filesDir, "user_voice_notes").apply { mkdirs() }
        val outFile = File(dir, "user_vn_${System.currentTimeMillis()}.wav")
        val wavBytes = AriaVoiceNoteEngine.wrapPcmAsWav(
            pcm = rawPcm,
            sampleRate = SAMPLE_RATE,
            channels = 1,
            bitsPerSample = 16
        )
        runCatching { outFile.writeBytes(wavBytes) }.onFailure { return null }
        _elapsedSeconds.value = 0
        return RecordedUserVoiceNote(
            filePath = outFile.absolutePath,
            durationSec = durationSec
        )
    }
}
