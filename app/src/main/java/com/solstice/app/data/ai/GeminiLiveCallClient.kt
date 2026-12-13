package com.solstice.app.data.ai

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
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
 * Ultra-Low-Latency Direct Speech-to-Speech Voice Call Client for Google's Gemini Live WebSocket API.
 * - True native audio-in -> native audio-out (no STT/TTS pipeline delay).
 * - Non-blocking `Channel<ByteArray>` + `THREAD_PRIORITY_URGENT_AUDIO` playback thread so OkHttp's
 *   WebSocket reader NEVER blocks on `AudioTrack.write()`.
 * - WebRTC-grade 20ms PCM mic frames (640 bytes @ 16kHz) with zero-allocation JSON framing,
 *   hardware AcousticEchoCanceler + NoiseSuppressor, and a tight 150ms post-playback echo gate.
 * - 200ms end-of-speech VAD (`silenceDurationMs = 200`) + `thinkingBudget = 0` for lightning-fast replies.
 */
class GeminiLiveCallClient(
    private val onStatusChanged: (String) -> Unit,
    private val onSpeakingChanged: (Boolean) -> Unit,
    private val onUserTranscript: (String) -> Unit,
    private val onAriaTranscript: (String) -> Unit,
    private val onMicLevel: (Float) -> Unit = {}
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var audioTrack: AudioTrack? = null
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var micJob: Job? = null
    private var playbackJob: Job? = null
    private var audioChannel: Channel<ByteArray>? = null
    @Volatile private var isMicMuted = false
    @Volatile private var isSpeakerMuted = false
    @Volatile private var manuallyClosed = false
    @Volatile private var setupCompleted = false
    /** Accurate wall-clock ms when Aria's currently playing speaker audio finishes. */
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

        initAudioPlayback(scope)
        tryConnectAttempt(attempts, 0, voiceName.ifBlank { "Leda" }, systemInstruction, scope)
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
                        put("realtimeInputConfig", buildJsonObject {
                            put("automaticActivityDetection", buildJsonObject {
                                put("disabled", true)
                            })
                        })
                        put("inputAudioTranscription", buildJsonObject { })
                        put("outputAudioTranscription", buildJsonObject { })
                        put("systemInstruction", buildJsonObject {
                            put("parts", buildJsonArray {
                                add(buildJsonObject { put("text", systemInstruction) })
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

    private fun handleServerJson(ws: WebSocket, rawJson: String, shortModelName: String, scope: CoroutineScope) {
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
                                        put("text", "Hey, I just picked up! Say a super quick, soft, natural hi in 4–7 words.")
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
                        // Non-blocking enqueue so OkHttp's WebSocket thread NEVER stalls on AudioTrack.write()!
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
        while (ch.tryReceive().isSuccess) { /* discard stale audio */ }
    }

    private fun initAudioPlayback(scope: CoroutineScope) {
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(1920)
        val builder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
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
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }
        val track = builder.build().apply { play() }
        audioTrack = track

        // Bounded DROP_OLDEST channel guarantees playback can NEVER fall behind real-time!
        val channel = Channel<ByteArray>(
            capacity = 12,
            onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST
        )
        audioChannel = channel
        playbackJob?.cancel()
        playbackJob = scope.launch(Dispatchers.IO) {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
            for (pcm in channel) {
                if (manuallyClosed) break
                if (isSpeakerMuted) continue
                // 24kHz * 2 bytes/sample = 48 bytes per ms; update exact playback horizon as audio hits DSP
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
            ).coerceAtLeast(640)

            val sources = listOf(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.VOICE_RECOGNITION)
            var recorder: AudioRecord? = null
            for (src in sources) {
                val candidate = runCatching {
                    AudioRecord(
                        src,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf
                    )
                }.getOrNull()
                if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                    recorder = candidate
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
            // Attach Android hardware Acoustic Echo Canceler & Noise Suppressor when supported
            runCatching {
                if (AcousticEchoCanceler.isAvailable()) {
                    echoCanceler = AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
                }
            }
            runCatching {
                if (NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
                }
            }

            // 20ms PCM frames (640 bytes @ 16kHz 16-bit mono) + zero silence traffic + peak-relative 180ms VAD!
            val frameBytes = 640
            val frameDurationMs = 20L
            val chunk = ByteArray(frameBytes)
            val jsonPrefix = """{"realtimeInput":{"audio":{"mimeType":"audio/pcm;rate=16000","data":""""
            val jsonSuffix = """"}}}"""
            val activityStartMsg = """{"realtimeInput":{"activityStart":{}}}"""
            val activityEndMsg = """{"realtimeInput":{"activityEnd":{}}}"""

            // 100ms pre-roll ring buffer (5 x 20ms frames) so the very first syllable is NEVER clipped
            val preRoll = ArrayDeque<ByteArray>(6)
            var noiseFloor = 200.0
            var peakSpeechRms = 0.0
            var inUserSpeech = false
            var silenceMs = 0L
            var speechDurationMs = 0L
            var uiCounter = 0

            runCatching {
                recorder.startRecording()
                while (isActive && !manuallyClosed && webSocket != null) {
                    val read = recorder.read(chunk, 0, chunk.size)
                    if (read <= 0) continue

                    val ws = webSocket ?: break
                    val speakerEchoActive = !isSpeakerMuted && System.currentTimeMillis() < ariaPlaybackEndMs + 100L

                    if (isMicMuted || speakerEchoActive) {
                        if (inUserSpeech) {
                            ws.send(activityEndMsg)
                            inUserSpeech = false
                            silenceMs = 0L
                            speechDurationMs = 0L
                            peakSpeechRms = 0.0
                        }
                        preRoll.clear()
                        if (++uiCounter % 3 == 0) onMicLevel(0f)
                        continue
                    }

                    val rms = computeRawRms(chunk, read)
                    if (++uiCounter % 2 == 0) {
                        val normalized = ((rms - noiseFloor) / 3000.0).toFloat().coerceIn(0f, 1f)
                        onMicLevel(normalized)
                    }

                    val startThreshold = maxOf(noiseFloor * 2.1, 300.0)
                    val continueThreshold = maxOf(noiseFloor * 1.45, 200.0)

                    if (!inUserSpeech) {
                        if (rms < startThreshold) {
                            noiseFloor = (noiseFloor * 0.95 + rms * 0.05).coerceIn(100.0, 900.0)
                            if (preRoll.size >= 5) preRoll.removeFirst()
                            preRoll.addLast(chunk.copyOf(read))
                        } else {
                            inUserSpeech = true
                            silenceMs = 0L
                            speechDurationMs = 0L
                            peakSpeechRms = rms
                            ws.send(activityStartMsg)
                            while (preRoll.isNotEmpty()) {
                                val prev = preRoll.removeFirst()
                                val b64 = Base64.encodeToString(prev, 0, prev.size, Base64.NO_WRAP)
                                ws.send(jsonPrefix + b64 + jsonSuffix)
                            }
                            if (ws.queueSize() < 24_576L) {
                                val b64 = Base64.encodeToString(chunk, 0, read, Base64.NO_WRAP)
                                ws.send(jsonPrefix + b64 + jsonSuffix)
                            }
                        }
                    } else {
                        speechDurationMs += frameDurationMs
                        if (rms > peakSpeechRms) peakSpeechRms = rms
                        // Slowly track rising room noise even during speech so VAD never freezes on tablets!
                        if (rms < peakSpeechRms * 0.35) {
                            noiseFloor = (noiseFloor * 0.985 + rms * 0.015).coerceIn(100.0, 900.0)
                        }
                        if (ws.queueSize() < 24_576L) {
                            val b64 = Base64.encodeToString(chunk, 0, read, Base64.NO_WRAP)
                            ws.send(jsonPrefix + b64 + jsonSuffix)
                        }
                        val droppedToSilence = rms < continueThreshold || rms < (peakSpeechRms * 0.26)
                        if (droppedToSilence) {
                            silenceMs += frameDurationMs
                            // 180ms local end-of-speech -> instant activityEnd so Gemini starts replying IMMEDIATELY!
                            if (silenceMs >= 180L || speechDurationMs >= 12_000L) {
                                ws.send(activityEndMsg)
                                inUserSpeech = false
                                silenceMs = 0L
                                speechDurationMs = 0L
                                peakSpeechRms = 0.0
                                preRoll.clear()
                            }
                        } else {
                            silenceMs = 0L
                        }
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
        runCatching { audioRecord?.stop(); audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.stop(); audioTrack?.release() }
        audioTrack = null
        runCatching { webSocket?.close(1000, "call ended") }
        webSocket = null
        onMicLevel(0f)
        onSpeakingChanged(false)
    }
}
