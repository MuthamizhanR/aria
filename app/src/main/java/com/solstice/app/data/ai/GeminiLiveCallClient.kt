package com.solstice.app.data.ai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Process
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * ChatGPT-Voice-Grade Full-Duplex Bi-Directional Audio Client for Google's Gemini Live API.
 *
 * Key Android VoIP Architecture:
 * 1. Configures `AudioManager.MODE_IN_COMMUNICATION` + loudspeaker routing (`setCommunicationDevice` /
 *    `isSpeakerphoneOn`) paired with `AudioAttributes.USAGE_VOICE_COMMUNICATION` and
 *    `MediaRecorder.AudioSource.VOICE_COMMUNICATION` so Android's hardware DSP Acoustic Echo Canceler
 *    (AEC), Noise Suppressor (NS), and Automatic Gain Control (AGC) engage at full strength.
 * 2. Uses `Channel.UNLIMITED` for incoming 24kHz PCM bursts so NOT A SINGLE AUDIO SAMPLE is ever
 *    dropped or chopped — while draining & flushing `AudioTrack` instantaneously on `interrupted`.
 * 3. Streams clean, unchopped 16kHz PCM (40ms frames) with zero destructive noise-gate chopping,
 *    letting Google's neural VAD (`START_SENSITIVITY_HIGH`, `END_SENSITIVITY_HIGH`, `350ms` silence)
 *    recognize even soft room-distance speech accurately.
 */
class GeminiLiveCallClient(
    private val context: Context,
    private val onStatusChanged: (String) -> Unit,
    private val onSpeakingChanged: (Boolean) -> Unit,
    private val onUserTranscript: (String) -> Unit,
    private val onAriaTranscript: (String) -> Unit,
    private val onMicLevel: (Float) -> Unit = {}
) {
    companion object {
        private val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }
        private val sharedJson = Json { ignoreUnknownKeys = true; isLenient = true }
    }

    private val json = sharedJson
    private val client = sharedClient
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var webSocket: WebSocket? = null
    private var audioTrack: AudioTrack? = null
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var autoGainControl: AutomaticGainControl? = null
    private var micJob: Job? = null
    private var playbackJob: Job? = null
    private var audioChannel: Channel<ByteArray>? = null

    private var savedAudioMode: Int = AudioManager.MODE_NORMAL
    private var savedSpeakerphoneOn: Boolean = false
    private var audioModeConfigured: Boolean = false

    @Volatile private var hardwareAecActive = false
    @Volatile private var isMicMuted = false
    @Volatile private var isSpeakerMuted = false
    @Volatile private var manuallyClosed = false
    @Volatile private var setupCompleted = false
    @Volatile private var ariaPlaybackEndMs = 0L

    fun setMicMuted(muted: Boolean) {
        isMicMuted = muted
        if (muted) onMicLevel(0f)
    }

    fun setSpeakerMuted(muted: Boolean) {
        isSpeakerMuted = muted
        if (muted) {
            ariaPlaybackEndMs = 0L
            drainAudioChannel()
        }
    }

    fun connect(
        apiKeys: List<String>,
        preferredModelId: String = "gemini-2.5-flash-native-audio-preview-12-2025",
        voiceName: String = "Leda",
        systemInstruction: String,
        scope: CoroutineScope
    ) {
        disconnect()
        manuallyClosed = false
        val validKeys = apiKeys.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (validKeys.isEmpty()) {
            onStatusChanged("Add a Gemini API key in Settings to start live voice")
            return
        }

        val candidateModels = listOf(
            preferredModelId.trim(),
            "gemini-2.5-flash-native-audio-preview-12-2025",
            "gemini-2.0-flash-live-001",
            "gemini-live-2.5-flash-preview"
        ).filter { it.isNotBlank() }.distinct()

        val attempts = buildList {
            for (m in candidateModels) {
                for (k in validKeys) add(m to k)
            }
        }

        configureVoipAudioMode()
        initAudioPlayback(scope)
        tryConnectAttempt(attempts, 0, voiceName.ifBlank { "Leda" }, systemInstruction, scope)
    }

    private fun configureVoipAudioMode() {
        runCatching {
            savedAudioMode = audioManager.mode
            @Suppress("DEPRECATION")
            savedSpeakerphoneOn = audioManager.isSpeakerphoneOn
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            // Route voice-call audio cleanly to loudspeaker unless headphones/Bluetooth are connected
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devices = audioManager.availableCommunicationDevices
                val headset = devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }
                val speaker = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                (headset ?: speaker)?.let { audioManager.setCommunicationDevice(it) }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = true
            }
            audioModeConfigured = true
        }
    }

    private fun restoreVoipAudioMode() {
        if (!audioModeConfigured) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = savedSpeakerphoneOn
            }
            audioManager.mode = savedAudioMode
        }
        audioModeConfigured = false
    }

    private fun tryConnectAttempt(
        attempts: List<Pair<String, String>>,
        index: Int,
        voiceName: String,
        systemInstruction: String,
        scope: CoroutineScope
    ) {
        if (manuallyClosed || index >= attempts.size) {
            if (!manuallyClosed) {
                onStatusChanged("Live call unavailable — check Gemini API key")
            }
            return
        }

        val (rawModel, apiKey) = attempts[index]
        val normalizedModel = if (rawModel.startsWith("models/")) rawModel else "models/$rawModel"
        val shortName = rawModel.removePrefix("models/")
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"
        setupCompleted = false
        onStatusChanged("Connecting...")

        val request = Request.Builder().url(url).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                val setupPayload = buildJsonObject {
                    put("setup", buildJsonObject {
                        put("model", normalizedModel)
                        put("generationConfig", buildJsonObject {
                            put("responseModalities", buildJsonArray {
                                add(kotlinx.serialization.json.JsonPrimitive("AUDIO"))
                            })
                            put("thinkingConfig", buildJsonObject {
                                put("thinkingBudget", 0)
                            })
                            put("speechConfig", buildJsonObject {
                                put("voiceConfig", buildJsonObject {
                                    put("prebuiltVoiceConfig", buildJsonObject {
                                        put("voiceName", voiceName)
                                    })
                                })
                            })
                        })
                        // ChatGPT-style natural neural VAD: catches soft speech clearly & responds fast!
                        put("realtimeInputConfig", buildJsonObject {
                            put("automaticActivityDetection", buildJsonObject {
                                put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                                put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                                put("prefixPaddingMs", 100)
                                put("silenceDurationMs", 350)
                            })
                        })
                        put("inputAudioTranscription", buildJsonObject { })
                        put("outputAudioTranscription", buildJsonObject { })
                        put("systemInstruction", buildJsonObject {
                            put("parts", buildJsonArray {
                                add(buildJsonObject {
                                    put("text", "$systemInstruction The user speaks English or Tamil (Thanglish). Ignore ambient room noise.")
                                })
                            })
                        })
                    })
                }.toString()
                ws.send(setupPayload)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                handleServerJson(ws, text, shortName, scope)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                handleServerJson(ws, bytes.utf8(), shortName, scope)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                onSpeakingChanged(false)
                if (!manuallyClosed) {
                    val next = index + 1
                    if (next < attempts.size) {
                        tryConnectAttempt(attempts, next, voiceName, systemInstruction, scope)
                    } else {
                        onStatusChanged("Connection error: ${t.message?.take(44) ?: "offline"}")
                    }
                }
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                onSpeakingChanged(false)
                if (!manuallyClosed && !setupCompleted && code != 1000) {
                    val next = index + 1
                    if (next < attempts.size) {
                        tryConnectAttempt(attempts, next, voiceName, systemInstruction, scope)
                    } else {
                        onStatusChanged("Closed ($code): ${reason.take(44).ifBlank { "check key" }}")
                    }
                }
            }
        })
    }

    private fun handleServerJson(ws: WebSocket, rawJson: String, @Suppress("UNUSED_PARAMETER") shortModelName: String, scope: CoroutineScope) {
        runCatching {
            val root = json.parseToJsonElement(rawJson).jsonObject

            if (root.containsKey("setupComplete") && !setupCompleted) {
                setupCompleted = true
                onStatusChanged("Connected · Live")
                startMicStreaming(scope)
                val greet = buildJsonObject {
                    put("clientContent", buildJsonObject {
                        put("turns", buildJsonArray {
                            add(buildJsonObject {
                                put("role", "user")
                                put("parts", buildJsonArray {
                                    add(buildJsonObject {
                                        put("text", "Hey, I just picked up! Say a quick, soft, warm hi in 4–6 words.")
                                    })
                                })
                            })
                        })
                        put("turnComplete", true)
                    })
                }.toString()
                ws.send(greet)
                return
            }

            val serverContent = root["serverContent"]?.jsonObject ?: return

            // Instant barge-in: if you interrupt her mid-sentence, drain queued audio & flush playback immediately!
            if (serverContent["interrupted"]?.jsonPrimitive?.contentOrNull == "true") {
                ariaPlaybackEndMs = 0L
                drainAudioChannel()
                runCatching {
                    audioTrack?.pause()
                    audioTrack?.flush()
                    audioTrack?.play()
                }
                onSpeakingChanged(false)
                return
            }

            // Capture real-time transcription of what YOU spoke aloud
            serverContent["inputTranscription"]?.jsonObject
                ?.get("text")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?.let { onUserTranscript(it) }

            // Capture real-time transcription of what ARIA ACTUALLY SPOKE aloud
            // (Never read modelTurn.parts[].text — in Native Audio Live, parts[].text is internal <thought>!)
            serverContent["outputTranscription"]?.jsonObject
                ?.get("text")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?.let { onAriaTranscript(it) }

            val modelTurn = serverContent["modelTurn"]?.jsonObject
            val parts = modelTurn?.get("parts")?.jsonArray.orEmpty()
            var playedAudio = false
            parts.forEach { el ->
                val obj = el.jsonObject
                val inlineData = obj["inlineData"]?.jsonObject
                val mime = inlineData?.get("mimeType")?.jsonPrimitive?.contentOrNull.orEmpty()
                val b64 = inlineData?.get("data")?.jsonPrimitive?.contentOrNull.orEmpty()
                if (mime.startsWith("audio/pcm") && b64.isNotBlank()) {
                    if (!isSpeakerMuted) {
                        val pcm = Base64.decode(b64, Base64.DEFAULT)
                        // UNLIMITED channel: never drops a single PCM burst chunk!
                        audioChannel?.trySend(pcm)
                    }
                    playedAudio = true
                }
            }
            if (playedAudio) onSpeakingChanged(true)
            if (serverContent["turnComplete"]?.jsonPrimitive?.contentOrNull == "true") {
                onSpeakingChanged(false)
            }
        }
    }

    private fun drainAudioChannel() {
        val ch = audioChannel ?: return
        while (ch.tryReceive().isSuccess) { /* discard stale audio on barge-in */ }
    }

    private fun initAudioPlayback(scope: CoroutineScope) {
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3840)
        // Smooth jitter buffer (2x minBuf, >= 7680 bytes ~160ms) eliminates audio clicks/cuts completely!
        val bufferBytes = maxOf(minBuf * 2, 7680)
        val builder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }
        val track = builder.build().apply { play() }
        audioTrack = track

        // Channel.UNLIMITED ensures Gemini's fast PCM bursts are NEVER dropped/cut!
        val channel = Channel<ByteArray>(Channel.UNLIMITED)
        audioChannel = channel
        playbackJob?.cancel()
        playbackJob = scope.launch(Dispatchers.IO) {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
            for (pcm in channel) {
                if (manuallyClosed) break
                if (isSpeakerMuted) continue
                val chunkDurationMs = (pcm.size / 48L).coerceAtLeast(15L)
                val now = System.currentTimeMillis()
                ariaPlaybackEndMs = maxOf(ariaPlaybackEndMs, now) + chunkDurationMs
                runCatching { track.write(pcm, 0, pcm.size) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMicStreaming(scope: CoroutineScope) {
        micJob?.cancel()
        micJob = scope.launch(Dispatchers.IO) {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(1280)

            // Prefer VOICE_COMMUNICATION so Android hardware AEC + AGC + NS engage natively (ChatGPT Voice architecture)!
            val sources = listOf(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.VOICE_RECOGNITION
            )
            var recorder: AudioRecord? = null
            var usedVoiceComm = false
            for (src in sources) {
                val candidate = runCatching {
                    AudioRecord(
                        src,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf * 2
                    )
                }.getOrNull()
                if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                    recorder = candidate
                    usedVoiceComm = (src == MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                    break
                } else {
                    runCatching { candidate?.release() }
                }
            }
            if (recorder == null) {
                onStatusChanged("Microphone unavailable — check app permission")
                return@launch
            }

            audioRecord = recorder
            // Engage all 3 hardware Android VoIP audio DSP effects: AEC + NS + AGC!
            hardwareAecActive = false
            runCatching {
                if (AcousticEchoCanceler.isAvailable()) {
                    echoCanceler = AcousticEchoCanceler.create(recorder.audioSessionId)?.apply {
                        enabled = true
                        hardwareAecActive = usedVoiceComm && enabled
                    }
                }
            }
            runCatching {
                if (NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
                }
            }
            runCatching {
                if (AutomaticGainControl.isAvailable()) {
                    autoGainControl = AutomaticGainControl.create(recorder.audioSessionId)?.apply { enabled = true }
                }
            }

            // Clean 40ms PCM frames (1280 bytes @ 16kHz 16-bit mono = 25 frames/sec):
            // ZERO destructive RMS noise-gate chopping so soft consonants & natural speech come through crystal clear!
            val chunk = ByteArray(1280)
            val silenceB64 = Base64.encodeToString(ByteArray(1280), Base64.NO_WRAP)
            val jsonPrefix = """{"realtimeInput":{"audio":{"mimeType":"audio/pcm;rate=16000","data":""""
            val jsonSuffix = """"}}}"""
            val silenceFrame = jsonPrefix + silenceB64 + jsonSuffix
            var uiCounter = 0

            runCatching {
                recorder.startRecording()
                while (isActive && !manuallyClosed && webSocket != null) {
                    val read = recorder.read(chunk, 0, chunk.size)
                    if (read <= 0) continue

                    val ws = webSocket ?: break
                    // If hardware AEC is NOT active on this device, fall back to speaker-playback echo gate
                    val fallbackEchoActive = !hardwareAecActive && !isSpeakerMuted &&
                        System.currentTimeMillis() < ariaPlaybackEndMs + 200L

                    if (isMicMuted || fallbackEchoActive) {
                        if (++uiCounter % 2 == 0) onMicLevel(0f)
                        if (ws.queueSize() < 49_152L) ws.send(silenceFrame)
                        continue
                    }

                    if (++uiCounter % 2 == 0) {
                        val rms = computeRawRms(chunk, read)
                        val normalized = ((rms - 120.0) / 2800.0).toFloat().coerceIn(0f, 1f)
                        onMicLevel(normalized)
                    }

                    if (ws.queueSize() < 49_152L) {
                        val b64 = Base64.encodeToString(chunk, 0, read, Base64.NO_WRAP)
                        ws.send(jsonPrefix + b64 + jsonSuffix)
                    }
                }
            }
        }
    }

    private fun computeRawRms(pcm: ByteArray, length: Int): Double {
        if (length < 2) return 0.0
        var sumSq = 0.0
        var i = 0
        val samples = length / 2
        while (i + 1 < length) {
            val sample = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)).toShort().toDouble()
            sumSq += sample * sample
            i += 2
        }
        return sqrt(sumSq / samples.coerceAtLeast(1))
    }

    fun disconnect() {
        manuallyClosed = true
        setupCompleted = false
        ariaPlaybackEndMs = 0L
        hardwareAecActive = false
        micJob?.cancel()
        micJob = null
        playbackJob?.cancel()
        playbackJob = null
        audioChannel?.close()
        audioChannel = null
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching { autoGainControl?.release() }
        autoGainControl = null
        runCatching { audioRecord?.stop(); audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.stop(); audioTrack?.release() }
        audioTrack = null
        runCatching { webSocket?.close(1000, "call ended") }
        webSocket = null
        restoreVoipAudioMode()
        onMicLevel(0f)
        onSpeakingChanged(false)
    }
}
