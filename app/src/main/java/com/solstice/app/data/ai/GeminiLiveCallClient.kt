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
import java.util.concurrent.TimeUnit

/**
 * Real-Time Bi-Directional Audio Client for Google's Gemini Live WebSocket API
 * (`BidiGenerateContent`) — replaces robotic Android TTS with ultra-low-latency,
 * natural human voice during Aria video calls using the user's Gemini API key pool.
 */
class GeminiLiveCallClient(
    private val onStatusChanged: (String) -> Unit,
    private val onSpeakingChanged: (Boolean) -> Unit,
    private val onTranscriptUpdate: (String) -> Unit
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var audioTrack: AudioTrack? = null
    private var audioRecord: AudioRecord? = null
    private var micJob: Job? = null
    private var isMuted = false

    fun setMuted(muted: Boolean) {
        isMuted = muted
    }

    fun connect(
        apiKey: String,
        modelId: String = "models/gemini-2.5-flash-native-audio-preview-12-2025",
        systemInstruction: String,
        scope: CoroutineScope
    ) {
        disconnect()
        if (apiKey.isBlank()) {
            onStatusChanged("Add a Gemini API key in Settings for Gemini Live voice")
            return
        }

        val normalizedModel = if (modelId.startsWith("models/")) modelId else "models/$modelId"
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"
        onStatusChanged("Connecting Gemini Live voice...")

        initAudioPlayback()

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
                        put("systemInstruction", buildJsonObject {
                            put("parts", buildJsonArray {
                                add(buildJsonObject { put("text", systemInstruction) })
                            })
                        })
                    })
                }.toString()
                ws.send(setupPayload)
                onStatusChanged("Gemini Live Connected")
                startMicStreaming(scope)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                runCatching {
                    val root = json.parseToJsonElement(text).jsonObject
                    val serverContent = root["serverContent"]?.jsonObject ?: return
                    val modelTurn = serverContent["modelTurn"]?.jsonObject
                    val parts = modelTurn?.get("parts")?.jsonArray.orEmpty()
                    var playedAudio = false
                    parts.forEach { el ->
                        val obj = el.jsonObject
                        obj["text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { caption ->
                            onTranscriptUpdate(caption)
                        }
                        val inlineData = obj["inlineData"]?.jsonObject
                        val mime = inlineData?.get("mimeType")?.jsonPrimitive?.contentOrNull.orEmpty()
                        val b64 = inlineData?.get("data")?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (mime.startsWith("audio/pcm") && b64.isNotBlank()) {
                            val pcm = Base64.decode(b64, Base64.DEFAULT)
                            audioTrack?.write(pcm, 0, pcm.size)
                            playedAudio = true
                        }
                    }
                    if (playedAudio) onSpeakingChanged(true)
                    if (serverContent["turnComplete"]?.jsonPrimitive?.contentOrNull == "true") {
                        onSpeakingChanged(false)
                    }
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                onSpeakingChanged(false)
                onStatusChanged("Gemini Live reconnecting (${t.message?.take(36) ?: "offline"})")
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                onSpeakingChanged(false)
            }
        })
    }

    private fun initAudioPlayback() {
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        audioTrack = AudioTrack.Builder()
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
            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }.getOrNull() ?: return@launch

            audioRecord = recorder
            val chunk = ByteArray(3200) // ~100ms of 16kHz 16-bit PCM
            runCatching {
                recorder.startRecording()
                while (isActive && webSocket != null) {
                    val read = recorder.read(chunk, 0, chunk.size)
                    if (read > 0 && !isMuted) {
                        val b64 = Base64.encodeToString(chunk, 0, read, Base64.NO_WRAP)
                        val msg = buildJsonObject {
                            put("realtimeInput", buildJsonObject {
                                put("mediaChunks", buildJsonArray {
                                    add(buildJsonObject {
                                        put("mimeType", "audio/pcm;rate=16000")
                                        put("data", b64)
                                    })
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
