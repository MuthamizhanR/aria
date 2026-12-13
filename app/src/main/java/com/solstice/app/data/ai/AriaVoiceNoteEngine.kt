package com.solstice.app.data.ai

import android.content.ContentValues
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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
import java.util.Locale
import java.util.concurrent.TimeUnit

data class VoiceNoteResult(
    val filePath: String,
    val durationSec: Int
)

internal data class WavHeaderInfo(
    val sampleRate: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val dataOffset: Int,
    val dataSize: Int
)

/**
 * Header-aware Singleton PCM/WAV Voice Note Player outside Compose lifecycle:
 * - Reads actual WAV header sampleRate/channels/data offset (supports both 24kHz Gemini audio & device TTS WAVs).
 * - Requests transient audio focus so background music ducks cleanly while playing.
 * - Never cuts off when scrolling or receiving new messages.
 */
object AriaVoiceNotePlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var playJob: Job? = null
    private var currentTrack: AudioTrack? = null
    private var audioManagerRef: AudioManager? = null
    private var focusRequestRef: AudioFocusRequest? = null

    private val _playingPath = MutableStateFlow<String?>(null)
    val playingPath: StateFlow<String?> = _playingPath.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    internal fun parseWavHeader(bytes: ByteArray): WavHeaderInfo? {
        if (bytes.size < 44) return null
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val wave = String(bytes, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || wave != "WAVE") return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var offset = 12
        var channels = 1
        var sampleRate = 24000
        var bitsPerSample = 16
        while (offset + 8 <= bytes.size) {
            val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = bb.getInt(offset + 4).coerceAtLeast(0)
            val chunkDataStart = offset + 8
            if (chunkId == "fmt " && chunkDataStart + 16 <= bytes.size) {
                channels = bb.getShort(chunkDataStart + 2).toInt().coerceIn(1, 2)
                sampleRate = bb.getInt(chunkDataStart + 4).coerceIn(8000, 48000)
                bitsPerSample = bb.getShort(chunkDataStart + 14).toInt().coerceIn(8, 32)
            } else if (chunkId == "data") {
                val safeSize = minOf(chunkSize, bytes.size - chunkDataStart).coerceAtLeast(0)
                return WavHeaderInfo(sampleRate, channels, bitsPerSample, chunkDataStart, safeSize)
            }
            offset = chunkDataStart + chunkSize + (chunkSize % 2)
        }
        return WavHeaderInfo(sampleRate, channels, bitsPerSample, 44, (bytes.size - 44).coerceAtLeast(0))
    }

    fun togglePlay(filePath: String, context: Context? = null) {
        if (_playingPath.value == filePath) {
            stop()
            return
        }
        stop()
        val file = File(filePath)
        if (!file.exists() || file.length() <= 44L) return

        val appCtx = context?.applicationContext
        _playingPath.value = filePath
        _progress.value = 0f

        playJob = scope.launch {
            val am = appCtx?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            audioManagerRef = am
            var focusReq: AudioFocusRequest? = null
            if (am != null) {
                runCatching {
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                            .setAudioAttributes(attrs)
                            .build()
                        focusRequestRef = focusReq
                        am.requestAudioFocus(focusReq!!)
                    } else {
                        @Suppress("DEPRECATION")
                        am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    }
                }
            }

            runCatching {
                val allBytes = file.readBytes()
                val info = parseWavHeader(allBytes) ?: return@runCatching
                if (info.dataSize <= 0) return@runCatching
                val channelMask = if (info.channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
                val encoding = if (info.bitsPerSample == 8) AudioFormat.ENCODING_PCM_8BIT else AudioFormat.ENCODING_PCM_16BIT
                val bytesPerSec = (info.sampleRate * info.channels * (info.bitsPerSample / 8)).coerceAtLeast(16000)
                val minBuf = AudioTrack.getMinBufferSize(info.sampleRate, channelMask, encoding)
                    .coerceAtLeast(bytesPerSec / 10)

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(encoding)
                            .setSampleRate(info.sampleRate)
                            .setChannelMask(channelMask)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                currentTrack = track
                track.play()

                val endOffset = (info.dataOffset + info.dataSize).coerceAtMost(allBytes.size)
                var cursor = info.dataOffset
                val step = (bytesPerSec / 10).coerceAtLeast(2048) // ~100ms chunks
                while (isActive && cursor < endOffset && _playingPath.value == filePath) {
                    val toWrite = minOf(step, endOffset - cursor)
                    val written = track.write(allBytes, cursor, toWrite)
                    if (written <= 0) break
                    cursor += written
                    _progress.value = ((cursor - info.dataOffset).toFloat() / info.dataSize.toFloat()).coerceIn(0f, 1f)
                }
                if (isActive && _playingPath.value == filePath) {
                    kotlinx.coroutines.delay(240L)
                }
            }
            if (_playingPath.value == filePath) {
                _playingPath.value = null
                _progress.value = 0f
            }
            runCatching { currentTrack?.stop(); currentTrack?.release() }
            currentTrack = null
            releaseFocus()
        }
    }

    private fun releaseFocus() {
        val am = audioManagerRef ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequestRef?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        }
        focusRequestRef = null
    }

    fun stop() {
        _playingPath.value = null
        _progress.value = 0f
        playJob?.cancel()
        playJob = null
        runCatching { currentTrack?.pause(); currentTrack?.flush(); currentTrack?.stop(); currentTrack?.release() }
        currentTrack = null
        releaseFocus()
    }
}

/**
 * Generates real, playable human voice messages (.wav) for Aria:
 * 1. Gemini REST TTS (`gemini-2.5-flash-preview-tts` / `gemini-2.5-pro-preview-tts`) across all keys in pool.
 * 2. Gemini Live Native Audio 1-turn WebSocket synthesis fallback (with automatic sample-rate detection).
 * 3. Guaranteed On-Device Android `TextToSpeech.synthesizeToFile` fallback so voice notes NEVER silently fail!
 */
object AriaVoiceNoteEngine {
    const val MARKER_PREFIX = "[VOICE_NOTE:"
    private val INLINE_VOICE_MARKER_REGEX = Regex("\\[VOICE_NOTE:[^\\]]*]\\s*", RegexOption.IGNORE_CASE)
    private val SAMPLE_RATE_REGEX = Regex("rate=(\\d{4,5})", RegexOption.IGNORE_CASE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    fun isUserAskingForVoiceNote(text: String): Boolean {
        val lower = text.lowercase()
        return listOf(
            "voice note", "voice message", "voice msg", "audio note", "audio message",
            "send voice", "send a voice", "send me a voice", "send me voice", "another voice",
            "hear your voice", "voice anupu", "speak to me", "talk to me in voice"
        ).any { lower.contains(it) } || Regex("\\bvn\\b").containsMatchIn(lower)
    }

    fun formatVoiceMessageText(filePath: String, durationSec: Int, caption: String = ""): String {
        val cleanCaption = stripAnyInlineVoiceMarkers(caption).trim()
        return if (cleanCaption.isNotBlank()) {
            "[VOICE_NOTE:$filePath|$durationSec]\n$cleanCaption"
        } else {
            "[VOICE_NOTE:$filePath|$durationSec]"
        }
    }

    fun stripAnyInlineVoiceMarkers(raw: String): String =
        raw.replace(INLINE_VOICE_MARKER_REGEX, "").replace(Regex("\\n{3,}"), "\n\n").trim()

    /**
     * Converts a stored voice-note message into clean natural history text so LLMs NEVER see raw
     * `/data/user/0/...wav` file paths and NEVER hallucinate fake `[VOICE_NOTE:...]` tags!
     */
    fun toHistorySafeText(rawText: String): String {
        val parsed = parseVoiceMarker(rawText)
        if (parsed != null) {
            val (_, dur, transcript) = parsed
            return if (transcript.isNotBlank()) {
                "(sent a ${dur}s voice note saying: $transcript)"
            } else {
                "(sent a ${dur}s voice note)"
            }
        }
        return stripAnyInlineVoiceMarkers(rawText)
    }

    fun parseVoiceMarker(rawText: String): Triple<String, Int, String>? {
        val trimmed = rawText.trimStart()
        if (!trimmed.startsWith(MARKER_PREFIX)) return null
        val closeIdx = trimmed.indexOf(']')
        if (closeIdx <= MARKER_PREFIX.length) return null
        val payload = trimmed.substring(MARKER_PREFIX.length, closeIdx)
        val parts = payload.split("|")
        val path = parts.getOrNull(0)?.trim().orEmpty()
        if (path.isBlank()) return null
        val dur = parts.getOrNull(1)?.trim()?.toIntOrNull()?.coerceIn(1, 300) ?: 5
        val remainder = stripAnyInlineVoiceMarkers(trimmed.substring(closeIdx + 1))
        return Triple(path, dur, remainder)
    }

    /** Trims cleanly at a complete sentence boundary (up to 650 chars) so speech NEVER cuts mid-word! */
    internal fun prepareFullSpokenScript(raw: String, maxChars: Int = 650): String {
        val stripped = stripAnyInlineVoiceMarkers(raw)
            .replace(Regex("\\*[^*\\n]+\\*"), "")
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("[\\uD83C-\\uDBFF\\uDC00-\\uDFFF]+"), "") // drop surrogate emojis so TTS doesn't read "white heart"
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
        if (cleanText.isBlank()) return@withContext null

        val chosenVoice = voiceName.ifBlank { "Leda" }

        if (validKeys.isNotEmpty()) {
            // 1. Try Gemini REST TTS models across all keys in pool
            val restPayload = buildJsonObject {
                put("contents", buildJsonArray {
                    add(buildJsonObject {
                        put("parts", buildJsonArray {
                            add(buildJsonObject {
                                put("text", cleanText)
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
                    val pcmPair = requestTtsPcm(model, key, restPayload)
                    if (pcmPair != null && pcmPair.first.size > 2400) {
                        return@withContext saveWavWithTailPad(context, pcmPair.first, pcmPair.second)
                    }
                }
            }

            // 2. Fallback: 1-turn Gemini Live Native Audio WebSocket synthesis
            for (key in validKeys) {
                val pcmPair = synthesizeViaGeminiLiveWs(key, cleanText, chosenVoice)
                if (pcmPair != null && pcmPair.first.size > 2400) {
                    return@withContext saveWavWithTailPad(context, pcmPair.first, pcmPair.second)
                }
            }
        }

        // 3. Guaranteed on-device Android TTS WAV fallback so voice notes ALWAYS work even without Gemini quota!
        synthesizeViaDeviceTts(context, cleanText)
    }

    private suspend fun synthesizeViaDeviceTts(context: Context, cleanText: String): VoiceNoteResult? =
        withTimeoutOrNull(18_000L) {
            val dir = File(context.filesDir, "aria_voice_notes").apply { mkdirs() }
            val outFile = File(dir, "aria_vn_${System.currentTimeMillis()}.wav")
            val done = CompletableDeferred<Boolean>()
            var ttsRef: TextToSpeech? = null
            try {
                withContext(Dispatchers.Main) {
                    ttsRef = TextToSpeech(context.applicationContext) { status ->
                        if (status != TextToSpeech.SUCCESS) {
                            if (!done.isCompleted) done.complete(false)
                            return@TextToSpeech
                        }
                        val engine = ttsRef ?: run {
                            if (!done.isCompleted) done.complete(false)
                            return@TextToSpeech
                        }
                        val inLocale = Locale("en", "IN")
                        val langRes = engine.setLanguage(inLocale)
                        if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                            engine.setLanguage(Locale.US)
                        }
                        engine.setPitch(1.06f)
                        engine.setSpeechRate(0.95f)
                        // Prefer a female local voice if available
                        runCatching {
                            val femaleVoice = engine.voices?.firstOrNull { v ->
                                !v.isNetworkConnectionRequired &&
                                    v.locale.language == "en" &&
                                    (v.name.contains("female", true) || v.name.contains("-f-", true) || v.name.contains("in-x-enc", true))
                            }
                            if (femaleVoice != null) engine.voice = femaleVoice
                        }
                        val utteranceId = "aria_vn_${System.currentTimeMillis()}"
                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(id: String?) {}
                            override fun onDone(id: String?) {
                                if (!done.isCompleted) done.complete(true)
                            }
                            @Deprecated("Deprecated in Java")
                            override fun onError(id: String?) {
                                if (!done.isCompleted) done.complete(false)
                            }
                            override fun onError(id: String?, errorCode: Int) {
                                if (!done.isCompleted) done.complete(false)
                            }
                        })
                        val res = engine.synthesizeToFile(cleanText, Bundle(), outFile, utteranceId)
                        if (res != TextToSpeech.SUCCESS && !done.isCompleted) {
                            done.complete(false)
                        }
                    }
                }
                val ok = done.await()
                if (!ok || !outFile.exists() || outFile.length() <= 1024L) {
                    runCatching { outFile.delete() }
                    return@withTimeoutOrNull null
                }
                val header = AriaVoiceNotePlayer.parseWavHeader(outFile.readBytes())
                val bytesPerSec = if (header != null) {
                    (header.sampleRate * header.channels * (header.bitsPerSample / 8)).coerceAtLeast(16000)
                } else 44100
                val dataBytes = header?.dataSize ?: (outFile.length().toInt() - 44).coerceAtLeast(bytesPerSec)
                val durationSec = (dataBytes / bytesPerSec).coerceAtLeast(1)
                VoiceNoteResult(outFile.absolutePath, durationSec)
            } finally {
                withContext(Dispatchers.Main) {
                    runCatching { ttsRef?.stop(); ttsRef?.shutdown() }
                }
            }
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

    private fun saveWavWithTailPad(context: Context, pcmBytes: ByteArray, sampleRate: Int = 24000): VoiceNoteResult {
        val dir = File(context.filesDir, "aria_voice_notes").apply { mkdirs() }
        val outFile = File(dir, "aria_vn_${System.currentTimeMillis()}.wav")
        val bytesPerSec = sampleRate * 2 // 16-bit mono
        val tailPadBytes = (bytesPerSec * 3) / 10 // 300ms silence pad
        val paddedPcm = ByteArrayOutputStream(pcmBytes.size + tailPadBytes).apply {
            write(pcmBytes)
            write(ByteArray(tailPadBytes))
        }.toByteArray()
        val wav = wrapPcmAsWav(paddedPcm, sampleRate = sampleRate, channels = 1, bitsPerSample = 16)
        outFile.writeBytes(wav)
        val durationSec = (pcmBytes.size / bytesPerSec).coerceAtLeast(1)
        return VoiceNoteResult(outFile.absolutePath, durationSec)
    }

    private suspend fun synthesizeViaGeminiLiveWs(
        apiKey: String,
        cleanText: String,
        voiceName: String
    ): Pair<ByteArray, Int>? = withTimeoutOrNull(35_000L) {
        val result = CompletableDeferred<Pair<ByteArray, Int>?>()
        val pcmBuffer = ByteArrayOutputStream()
        var detectedRate = 24000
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
                                    put("text", "You are Aria recording a loving WhatsApp voice note in natural English or Tamil/Thanglish. Speak EVERY SINGLE WORD of the requested script softly and completely until the very end without stopping early or adding commentary.")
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
                            SAMPLE_RATE_REGEX.find(mime)?.groupValues?.get(1)?.toIntOrNull()?.let {
                                detectedRate = it.coerceIn(16000, 48000)
                            }
                            pcmBuffer.write(Base64.decode(b64, Base64.DEFAULT))
                        }
                    }
                    if (sc["turnComplete"]?.jsonPrimitive?.contentOrNull == "true") {
                        ws.close(1000, "done")
                        if (!result.isCompleted) result.complete(pcmBuffer.toByteArray() to detectedRate)
                    }
                }
            }

            override fun onMessage(ws: WebSocket, text: String) = handleFrame(ws, text)
            override fun onMessage(ws: WebSocket, bytes: ByteString) = handleFrame(ws, bytes.utf8())
            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                val arr = pcmBuffer.toByteArray()
                if (!result.isCompleted) result.complete(arr.takeIf { it.size > 2400 }?.let { it to detectedRate })
            }
            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                val arr = pcmBuffer.toByteArray()
                if (!result.isCompleted) result.complete(arr.takeIf { it.size > 2400 }?.let { it to detectedRate })
            }
        })
        try {
            result.await()
        } finally {
            runCatching { ws.close(1000, "cleanup") }
        }
    }

    private fun requestTtsPcm(model: String, apiKey: String, payload: String): Pair<ByteArray, Int>? = runCatching {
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
            var detectedRate = 24000
            for (part in parts) {
                val inlineData = part.jsonObject["inlineData"]?.jsonObject ?: continue
                val mime = inlineData["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                SAMPLE_RATE_REGEX.find(mime)?.groupValues?.get(1)?.toIntOrNull()?.let {
                    detectedRate = it.coerceIn(16000, 48000)
                }
                val b64 = inlineData["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (b64.isNotBlank()) {
                    out.write(Base64.decode(b64, Base64.DEFAULT))
                }
            }
            out.toByteArray().takeIf { it.size > 2400 }?.let { it to detectedRate }
        }
    }.getOrNull()

    internal fun wrapPcmAsWav(pcm: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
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
