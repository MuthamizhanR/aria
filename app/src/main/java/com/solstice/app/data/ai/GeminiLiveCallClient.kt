package com.solstice.app.data.ai

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

/**
 * Hands-Free Real-Time Bi-Directional Voice Call Client for Google's Gemini Live WebSocket API.
 * - Uses `MediaRecorder.AudioSource.MIC` + `realtimeInput.audio` (`audio/pcm;rate=16000`) so
 *   continuous hands-free speaking works reliably on Android tablets & phones.
 * - Enables `inputAudioTranscription` and `outputAudioTranscription` so BOTH your words and
 *   Aria's words are transcribed in real time and permanently saved to Aria's multi-year memory!
 * - Handles both binary (`ByteString.utf8()`) and text frames with automatic model & key failover.
 */
class GeminiLiveCallClient(
    private val onStatusChanged: (String) -> Unit,
    private val onSpeakingChanged: (Boolean) -> Unit,
    private val onUserTranscript: (String) -> Unit,
    private val onAriaTranscript: (String) -> Unit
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
    private var micJob: Job? = null
    @Volatile private var isMicMuted = false
    @Volatile private var isSpeakerMuted = false
    @Volatile private var manuallyClosed = false
    @Volatile private var setupCompleted = false

    fun setMicMuted(muted: Boolean) {
        isMicMuted = muted
    }

    fun setSpeakerMuted(muted: Boolean) {
        isSpeakerMuted = muted
    }

    fun connect(
        apiKeys: List<String>,
        preferredModelId: String = "gemini-2.5-flash-native-audio-preview-12-2025",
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

        initAudioPlayback()
        tryConnectAttempt(attempts, 0, systemInstruction, scope)
    }

    private fun tryConnectAttempt(
        attempts: List<Pair<String, String>>,
        index: Int,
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
                            put("speechConfig", buildJsonObject {
                                put("voiceConfig", buildJsonObject {
                                    put("prebuiltVoiceConfig", buildJsonObject {
                                        put("voiceName", "Aoede")
                                    })
                                })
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
                        tryConnectAttempt(attempts, next, systemInstruction, scope)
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
                        tryConnectAttempt(attempts, next, systemInstruction, scope)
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
                onStatusChanged("Connected · Listening")
                startMicStreaming(scope)
                val greet = buildJsonObject {
                    put("clientContent", buildJsonObject {
                        put("turns", buildJsonArray {
                            add(buildJsonObject {
                                put("role", "user")
                                put("parts", buildJsonArray {
                                    add(buildJsonObject {
                                        put("text", "Hey, I just picked up your voice call! Say hi warmly in one short natural sentence.")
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

            // Capture real-time transcription of what YOU spoke aloud
            serverContent["inputTranscription"]?.jsonObject
                ?.get("text")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?.let { onUserTranscript(it) }

            // Capture real-time transcription of what ARIA spoke aloud
            serverContent["outputTranscription"]?.jsonObject
                ?.get("text")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?.let { onAriaTranscript(it) }

            val modelTurn = serverContent["modelTurn"]?.jsonObject
            val parts = modelTurn?.get("parts")?.jsonArray.orEmpty()
            var playedAudio = false
            parts.forEach { el ->
                val obj = el.jsonObject
                obj["text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { caption ->
                    onAriaTranscript(caption)
                }
                val inlineData = obj["inlineData"]?.jsonObject
                val mime = inlineData?.get("mimeType")?.jsonPrimitive?.contentOrNull.orEmpty()
                val b64 = inlineData?.get("data")?.jsonPrimitive?.contentOrNull.orEmpty()
                if (mime.startsWith("audio/pcm") && b64.isNotBlank()) {
                    if (!isSpeakerMuted) {
                        val pcm = Base64.decode(b64, Base64.DEFAULT)
                        audioTrack?.write(pcm, 0, pcm.size)
                    }
                    playedAudio = true
                }
            }
            if (playedAudio) onSpeakingChanged(true)
            if (serverContent["turnComplete"]?.jsonPrimitive?.contentOrNull == "true" ||
                serverContent["interrupted"]?.jsonPrimitive?.contentOrNull == "true"
            ) {
                onSpeakingChanged(false)
            }
        }
    }

    private fun initAudioPlayback() {
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(8192)
        audioTrack = AudioTrack.Builder()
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
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .apply { play() }
    }

    @SuppressLint("MissingPermission")
    private fun startMicStreaming(scope: CoroutineScope) {
        micJob?.cancel()
        micJob = scope.launch(Dispatchers.IO) {
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(3200)

            // Use MIC source (not VOICE_COMMUNICATION) so Android tablets don't mute the mic while USAGE_MEDIA plays!
            val sources = listOf(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.VOICE_RECOGNITION)
            var recorder: AudioRecord? = null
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
            val chunk = ByteArray(3200) // 100ms of 16kHz 16-bit PCM mono
            runCatching {
                recorder.startRecording()
                while (isActive && !manuallyClosed && webSocket != null) {
                    val read = recorder.read(chunk, 0, chunk.size)
                    if (read > 0 && !isMicMuted) {
                        val b64 = Base64.encodeToString(chunk, 0, read, Base64.NO_WRAP)
                        // Send canonical Gemini 2.5 Live `realtimeInput.audio` frame
                        val msg = buildJsonObject {
                            put("realtimeInput", buildJsonObject {
                                put("audio", buildJsonObject {
                                    put("mimeType", "audio/pcm;rate=16000")
                                    put("data", b64)
                                })
                            })
                        }.toString()
                        webSocket?.send(msg)
                    }
                }
            }
        }
    }

    fun disconnect() {
        manuallyClosed = true
        setupCompleted = false
        micJob?.cancel()
        micJob = null
        runCatching { audioRecord?.stop(); audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.stop(); audioTrack?.release() }
        audioTrack = null
        runCatching { webSocket?.close(1000, "call ended") }
        webSocket = null
        onSpeakingChanged(false)
    }
}
