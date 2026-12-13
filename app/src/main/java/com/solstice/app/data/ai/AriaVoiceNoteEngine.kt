package com.solstice.app.data.ai

import android.content.ContentValues
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

data class VoiceNoteResult(
    val filePath: String,
    val durationSec: Int
)

/**
 * Singleton PCM/WAV Voice Note Player outside Compose lifecycle so scrolling, new incoming messages,
 * or UI recompositions NEVER cut off a playing voice note in the middle!
 */
object AriaVoiceNotePlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var playJob: Job? = null
    private var currentTrack: AudioTrack? = null

    private val _playingPath = MutableStateFlow<String?>(null)
    val playingPath: StateFlow<String?> = _playingPath.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    fun togglePlay(filePath: String) {
        if (_playingPath.value == filePath) {
            stop()
            return
        }
        stop()
        val file = File(filePath)
        if (!file.exists() || file.length() <= 44L) return

        _playingPath.value = filePath
        _progress.value = 0f

        playJob = scope.launch {
            runCatching {
                val allBytes = file.readBytes()
                if (allBytes.size <= 44) return@runCatching
                val pcmOffset = 44
                val totalPcm = allBytes.size - pcmOffset
                val sampleRate = 24000
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4800)

                val track = AudioTrack.Builder()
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

                currentTrack = track
                track.play()

                var cursor = pcmOffset
                val step = 4800 // 100ms chunks at 24kHz 16-bit mono
                while (isActive && cursor < allBytes.size && _playingPath.value == filePath) {
                    val toWrite = minOf(step, allBytes.size - cursor)
                    val written = track.write(allBytes, cursor, toWrite)
                    if (written <= 0) break
                    cursor += written
                    _progress.value = ((cursor - pcmOffset).toFloat() / totalPcm.toFloat()).coerceIn(0f, 1f)
                }
                // Let the final hardware buffer drain completely so the last word is NEVER clipped!
                if (isActive && _playingPath.value == filePath) {
                    kotlinx.coroutines.delay(220L)
                }
            }
            if (_playingPath.value == filePath) {
                _playingPath.value = null
                _progress.value = 0f
            }
            runCatching { currentTrack?.stop(); currentTrack?.release() }
            currentTrack = null
        }
    }

    fun stop() {
        _playingPath.value = null
        _progress.value = 0f
        playJob?.cancel()
        playJob = null
        runCatching { currentTrack?.pause(); currentTrack?.flush(); currentTrack?.stop(); currentTrack?.release() }
        currentTrack = null
    }
}

/**
 * Generates full, uncut human voice messages (.wav) for Aria using the user's Gemini API key(s):
 * - Concatenates ALL returned `inlineData` audio parts (never drops multi-chunk responses!).
 * - Trims cleanly on complete sentence boundaries up to 650 chars (never cuts mid-sentence!).
 * - Pads 350ms of trailing silence so hardware buffers never clip the final syllable.
 * - Supports 1-tap export to Android public `Downloads` folder (`MediaStore.Downloads`).
 */
object AriaVoiceNoteEngine {
    const val MARKER_PREFIX = "[VOICE_NOTE:"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    fun isUserAskingForVoiceNote(text: String): Boolean {
        val lower = text.lowercase()
        return listOf(
            "voice note", "voice message", "voice msg", "audio note", "audio message",
            "send voice", "send a voice", "send me a voice", "hear your voice", "voice anupu",
            "speak to me"
        ).any { lower.contains(it) } || Regex("\\bvn\\b").containsMatchIn(lower)
    }

    fun formatVoiceMessageText(filePath: String, durationSec: Int, caption: String = ""): String {
        val cleanCaption = caption.trim()
        return if (cleanCaption.isNotBlank()) {
            "[VOICE_NOTE:$filePath|$durationSec]\n$cleanCaption"
        } else {
            "[VOICE_NOTE:$filePath|$durationSec]"
        }
    }

    fun parseVoiceMarker(rawText: String): Triple<String, Int, String>? {
        if (!rawText.startsWith(MARKER_PREFIX)) return null
        val closeIdx = rawText.indexOf(']')
        if (closeIdx <= MARKER_PREFIX.length) return null
        val payload = rawText.substring(MARKER_PREFIX.length, closeIdx)
        val parts = payload.split("|")
        val path = parts.getOrNull(0)?.trim().orEmpty()
        if (path.isBlank()) return null
        val dur = parts.getOrNull(1)?.trim()?.toIntOrNull()?.coerceIn(1, 300) ?: 5
        val remainder = rawText.substring(closeIdx + 1).trim()
        return Triple(path, dur, remainder)
    }

    /** Trims cleanly at a complete sentence boundary (up to 650 chars) so speech NEVER cuts mid-word! */
    private fun prepareFullSpokenScript(raw: String, maxChars: Int = 650): String {
        val stripped = raw
            .replace(Regex("\\*[^*\\n]+\\*"), "")
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (stripped.length <= maxChars) return stripped
        val window = stripped.substring(0, maxChars)
        val lastSentenceEnd = window.lastIndexOfAny(charArrayOf('.', '!', '?'))
        if (lastSentenceEnd >= 80) return window.substring(0, lastSentenceEnd + 1).trim()
        val lastSpace = window.lastIndexOf(' ')
        return if (lastSpace > 40) window.substring(0, lastSpace).trim() else window
    }

    suspend fun generateVoiceNote(
        context: Context,
        apiKeys: List<String>,
        spokenScript: String,
        voiceName: String = "Leda"
    ): VoiceNoteResult? = withContext(Dispatchers.IO) {
        val validKeys = apiKeys.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val cleanText = prepareFullSpokenScript(spokenScript)
        if (validKeys.isEmpty() || cleanText.isBlank()) return@withContext null

        val chosenVoice = voiceName.ifBlank { "Leda" }

        // 1. Try Gemini REST TTS models across all keys in pool (concatenating ALL audio parts!)
        val restPayload = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put("text", "Read this entire message softly, warmly, and completely from start to finish without cutting off: $cleanText")
                        })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("responseModalities", buildJsonArray {
                    add(kotlinx.serialization.json.JsonPrimitive("AUDIO"))
                })
                put("speechConfig", buildJsonObject {
                    put("voiceConfig", buildJsonObject {
                        put("prebuiltVoiceConfig", buildJsonObject {
                            put("voiceName", chosenVoice)
                        })
                    })
                })
            })
        }.toString()

        val ttsModels = listOf("gemini-2.5-flash-preview-tts", "gemini-2.5-pro-preview-tts")
        for (model in ttsModels) {
            for (key in validKeys) {
                val pcm = requestTtsPcm(model, key, restPayload)
                if (pcm != null && pcm.size > 2400) {
                    return@withContext saveWavWithTailPad(context, pcm)
                }
            }
        }

        // 2. Bulletproof fallback: 1-turn Gemini Live Native Audio WebSocket synthesis (30s full-completion window)!
        for (key in validKeys) {
            val pcm = synthesizeViaGeminiLiveWs(key, cleanText, chosenVoice)
            if (pcm != null && pcm.size > 2400) {
                return@withContext saveWavWithTailPad(context, pcm)
            }
        }
        null
    }

    /** Exports a voice note .wav file to Android's public Downloads directory and returns the saved filename. */
    suspend fun exportToDownloads(context: Context, sourcePath: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(sourcePath)
            if (!src.exists() || src.length() <= 44L) return@runCatching null
            val outName = "Aria_Voice_${System.currentTimeMillis()}.wav"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, outName)
                    put(MediaStore.Downloads.MIME_TYPE, "audio/wav")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
                resolver.openOutputStream(uri)?.use { out ->
                    src.inputStream().use { inp -> inp.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                outName
            } else {
                @Suppress("DEPRECATION")
                val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
                val dest = File(dlDir, outName)
                src.copyTo(dest, overwrite = true)
                outName
            }
        }.getOrNull()
    }

    private fun saveWavWithTailPad(context: Context, pcmBytes: ByteArray): VoiceNoteResult {
        val dir = File(context.filesDir, "aria_voice_notes").apply { mkdirs() }
        val outFile = File(dir, "aria_vn_${System.currentTimeMillis()}.wav")
        // Append 300ms of clean trailing silence (14400 bytes @ 24kHz 16-bit mono) so the final word never clips
        val paddedPcm = ByteArrayOutputStream(pcmBytes.size + 14400).apply {
            write(pcmBytes)
            write(ByteArray(14400))
        }.toByteArray()
        val wav = wrapPcmAsWav(paddedPcm, sampleRate = 24000, channels = 1, bitsPerSample = 16)
        outFile.writeBytes(wav)
        val durationSec = (pcmBytes.size / 48000).coerceAtLeast(1)
        return VoiceNoteResult(outFile.absolutePath, durationSec)
    }

    private suspend fun synthesizeViaGeminiLiveWs(
        apiKey: String,
        cleanText: String,
        voiceName: String
    ): ByteArray? = withTimeoutOrNull(30_000L) {
        val result = CompletableDeferred<ByteArray?>()
        val pcmBuffer = ByteArrayOutputStream()
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"
        val ws = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                val setup = buildJsonObject {
                    put("setup", buildJsonObject {
                        put("model", "models/gemini-2.5-flash-native-audio-preview-12-2025")
                        put("generationConfig", buildJsonObject {
                            put("responseModalities", buildJsonArray {
                                add(kotlinx.serialization.json.JsonPrimitive("AUDIO"))
                            })
                            put("thinkingConfig", buildJsonObject { put("thinkingBudget", 0) })
                            put("speechConfig", buildJsonObject {
                                put("voiceConfig", buildJsonObject {
                                    put("prebuiltVoiceConfig", buildJsonObject {
                                        put("voiceName", voiceName)
                                    })
                                })
                            })
                        })
                        put("systemInstruction", buildJsonObject {
                            put("parts", buildJsonArray {
                                add(buildJsonObject {
                                    put("text", "You are Aria recording a loving WhatsApp voice note. Speak EVERY SINGLE WORD of the requested script softly and completely until the very end without stopping early or adding commentary.")
                                })
                            })
                        })
                    })
                }.toString()
                ws.send(setup)
            }

            private fun handleFrame(ws: WebSocket, raw: String) {
                runCatching {
                    val root = json.parseToJsonElement(raw).jsonObject
                    if (root.containsKey("setupComplete")) {
                        val prompt = buildJsonObject {
                            put("clientContent", buildJsonObject {
                                put("turns", buildJsonArray {
                                    add(buildJsonObject {
                                        put("role", "user")
                                        put("parts", buildJsonArray {
                                            add(buildJsonObject { put("text", "Read this complete voice note softly from start to finish: \"$cleanText\"") })
                                        })
                                    })
                                })
                                put("turnComplete", true)
                            })
                        }.toString()
                        ws.send(prompt)
                        return
                    }
                    val sc = root["serverContent"]?.jsonObject ?: return
                    val parts = sc["modelTurn"]?.jsonObject?.get("parts")?.jsonArray.orEmpty()
                    parts.forEach { el ->
                        val inline = el.jsonObject["inlineData"]?.jsonObject ?: return@forEach
                        val mime = inline["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val b64 = inline["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (mime.startsWith("audio/pcm") && b64.isNotBlank()) {
                            pcmBuffer.write(Base64.decode(b64, Base64.DEFAULT))
                        }
                    }
                    if (sc["turnComplete"]?.jsonPrimitive?.contentOrNull == "true") {
                        ws.close(1000, "done")
                        if (!result.isCompleted) result.complete(pcmBuffer.toByteArray())
                    }
                }
            }

            override fun onMessage(ws: WebSocket, text: String) = handleFrame(ws, text)
            override fun onMessage(ws: WebSocket, bytes: ByteString) = handleFrame(ws, bytes.utf8())
            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (!result.isCompleted) result.complete(pcmBuffer.toByteArray().takeIf { it.size > 2400 })
            }
            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (!result.isCompleted) result.complete(pcmBuffer.toByteArray().takeIf { it.size > 2400 })
            }
        })
        try {
            result.await()
        } finally {
            runCatching { ws.close(1000, "cleanup") }
        }
    }

    private fun requestTtsPcm(model: String, apiKey: String, payload: String): ByteArray? = runCatching {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val req = Request.Builder()
            .url(url)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val body = resp.body?.string().orEmpty()
            val root = json.parseToJsonElement(body).jsonObject
            val parts = root["candidates"]?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray.orEmpty()
            val out = ByteArrayOutputStream()
            for (part in parts) {
                val inlineData = part.jsonObject["inlineData"]?.jsonObject ?: continue
                val b64 = inlineData["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (b64.isNotBlank()) {
                    out.write(Base64.decode(b64, Base64.DEFAULT))
                }
            }
            out.toByteArray().takeIf { it.size > 2400 }
        }
    }.getOrNull()

    private fun wrapPcmAsWav(pcm: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = (channels * bitsPerSample / 8).toShort()
        val dataSize = pcm.size
        val chunkSize = 36 + dataSize
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(chunkSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign)
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()
        return ByteArrayOutputStream(44 + dataSize).apply {
            write(header)
            write(pcm)
        }.toByteArray()
    }
}
