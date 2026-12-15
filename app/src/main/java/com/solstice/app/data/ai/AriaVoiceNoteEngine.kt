package com.solstice.app.data.ai

import android.content.ContentValues
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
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
import kotlinx.coroutines.delay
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
 * Generates real, natural human voice messages (.wav) exclusively via Gemini APIs (never robotic device TTS):
 * 1. Gemini REST TTS (`gemini-2.5-flash-preview-tts` / `gemini-2.5-pro-preview-tts`) across all keys in pool.
 * 2. Gemini Live Native Audio 1-turn WebSocket synthesis fallback across multiple live models.
 * 3. Patient backoff retries on HTTP 429/500/502/503/504 or transient timeouts so real API audio arrives reliably.
 */
object AriaVoiceNoteEngine {
    const val MARKER_PREFIX = "[VOICE_NOTE:"
    private val INLINE_VOICE_MARKER_REGEX = Regex("\\[VOICE_NOTE:[^\\]]*]\\s*", RegexOption.IGNORE_CASE)
    private val SAMPLE_RATE_REGEX = Regex("rate=(\\d{4,5})", RegexOption.IGNORE_CASE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(95, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile
    var lastApiFailureReason: String? = null
        private set

    internal fun isRetryableTtsHttpStatus(code: Int): Boolean =
        code == 429 || code == 500 || code == 502 || code == 503 || code == 504 || code == 408 || code == -1

    private data class TtsAttemptResult(
        val pcm: ByteArray? = null,
        val sampleRate: Int = 24000,
        val httpCode: Int = -1,
        val errorDetail: String = ""
    )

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

    private val HALLUCINATED_VN_WRAPPER = Regex(
        "^\\s*\\(\\s*(?:sent\\s+a\\s+\\d+s\\s+voice\\s+(?:note|message)(?:\\s+saying)?|voice\\s+(?:note|message))\\s*:\\s*([\\s\\S]*?)\\)\\s*$",
        RegexOption.IGNORE_CASE
    )

    fun stripHallucinatedVoiceNoteWrapper(rawText: String): String {
        val trimmed = rawText.trim()
        val match = HALLUCINATED_VN_WRAPPER.matchEntire(trimmed)
        if (match != null) {
            return match.groupValues[1].trim()
        }
        return trimmed
            .replace(Regex("(?i)^\\s*\\(\\s*sent\\s+a\\s+\\d+s\\s+voice\\s+(?:note|message)\\s+saying\\s*:\\s*"), "")
            .trim()
    }

    /**
     * Converts a stored voice-note message into clean natural history text so LLMs NEVER see raw
     * `/data/user/0/...wav` file paths AND never see "(sent a Xs voice note saying: ...)" wrappers
     * that models tend to mimic verbatim as plain text.
     */
    fun toHistorySafeText(rawText: String): String {
        val parsed = parseVoiceMarker(rawText)
        if (parsed != null) {
            val (_, _, transcript) = parsed
            return if (transcript.isNotBlank()) {
                stripHallucinatedVoiceNoteWrapper(transcript)
            } else {
                "Sent you a quick voice note."
            }
        }
        return stripHallucinatedVoiceNoteWrapper(stripAnyInlineVoiceMarkers(rawText))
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

    /** Trims cleanly at a complete sentence boundary (up to 650 chars) with markdown & robotic markers stripped so speech sounds candid! */
    internal fun prepareFullSpokenScript(raw: String, maxChars: Int = 650): String {
        val stripped = stripHallucinatedVoiceNoteWrapper(stripAnyInlineVoiceMarkers(raw))
            .replace(Regex("\\*\\*([^*\\n]+)\\*\\*"), "$1")
            .replace(Regex("__([^_\\n]+)__"), "$1")
            .replace(Regex("`([^`\\n]+)`"), "$1")
            .replace(Regex("~([^~\\n]+)~"), "$1")
            .replace(Regex("\\*[^*\\n]+\\*"), "")
            .replace(Regex("\\((?:laughs|sighs|smiles|giggles|pauses|whispers|softly)[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("(?m)^\\s*[-•*]\\s+"), "")
            .replace(Regex("https?://\\S+"), "")
            .replace("||", ". ")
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
        voiceName: String = com.solstice.app.domain.VoiceProsodyDirector.DEFAULT_ARIA_VOICE,
        prosodyInstruction: String = "",
        onStatusUpdate: ((String) -> Unit)? = null
    ): VoiceNoteResult? = withContext(Dispatchers.IO) {
        lastApiFailureReason = null
        val validKeys = apiKeys.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (validKeys.isEmpty()) {
            lastApiFailureReason = "Add a Gemini API key in Settings to receive real voice messages."
            return@withContext null
        }

        val cleanText = prepareFullSpokenScript(spokenScript)
        if (cleanText.isBlank()) return@withContext null

        val chosenVoice = voiceName.ifBlank { com.solstice.app.domain.VoiceProsodyDirector.DEFAULT_ARIA_VOICE }
        val effectiveProsody = prosodyInstruction.trim().ifBlank {
            com.solstice.app.domain.VoiceProsodyDirector.buildProsodyPlan(
                companionLocalTime = java.time.LocalTime.now(),
                messageText = cleanText
            ).voiceNoteInstruction
        }
        val restPromptText = "$effectiveProsody\n\nMessage to speak verbatim: $cleanText"
        val restPayload = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put("text", restPromptText)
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

        val liveModels = listOf(
            "gemini-2.5-flash-native-audio-preview-12-2025",
            "gemini-2.5-flash-native-audio-preview-09-2025",
            "gemini-3.1-flash-live-preview",
            "gemini-live-2.5-flash-preview",
            "gemini-2.0-flash-live-001"
        )
        val ttsModels = listOf("gemini-2.5-flash-preview-tts", "gemini-2.5-pro-preview-tts")
        val retryDelaysMs = listOf(0L, 4_000L, 8_000L)

        var lastHttpCode = -1
        var lastWsError = ""
        var sawRetryable = false
        var sawAuthFailure = false

        for (round in retryDelaysMs.indices) {
            if (round > 0) {
                val waitSec = (retryDelaysMs[round] / 1000L).toInt()
                onStatusUpdate?.invoke("Voice API busy — retrying in ${waitSec}s (${round}/${retryDelaysMs.lastIndex})...")
                delay(retryDelaysMs[round])
            } else {
                onStatusUpdate?.invoke("Recording voice message...")
            }

            // 1. Try Gemini Live Native Audio WebSocket FIRST (unlimited RPM/RPD, 65k context window, no thinkingConfig!)
            for (liveModel in liveModels) {
                for (key in validKeys) {
                    val wsAttempt = synthesizeViaGeminiLiveWs(key, liveModel, cleanText, chosenVoice, effectiveProsody)
                    if (wsAttempt.pcm != null && wsAttempt.pcm.size > 2400) {
                        lastApiFailureReason = null
                        return@withContext saveWavWithTailPad(context, wsAttempt.pcm, wsAttempt.sampleRate)
                    }
                    if (wsAttempt.errorDetail.isNotBlank()) {
                        lastWsError = wsAttempt.errorDetail
                    }
                    if (wsAttempt.httpCode == 401 || wsAttempt.httpCode == 403 || wsAttempt.errorDetail.contains("API key", ignoreCase = true)) {
                        sawAuthFailure = true
                    } else {
                        sawRetryable = true
                    }
                }
            }

            // 2. Fallback to Gemini REST TTS models across all keys in pool
            onStatusUpdate?.invoke("Trying Gemini REST voice fallback...")
            for (model in ttsModels) {
                for (key in validKeys) {
                    val attempt = requestTtsPcmDetailed(model, key, restPayload)
                    if (attempt.pcm != null && attempt.pcm.size > 2400) {
                        lastApiFailureReason = null
                        return@withContext saveWavWithTailPad(context, attempt.pcm, attempt.sampleRate)
                    }
                    lastHttpCode = attempt.httpCode
                    if (isRetryableTtsHttpStatus(attempt.httpCode)) {
                        sawRetryable = true
                    } else if (attempt.httpCode == 400 || attempt.httpCode == 401 || attempt.httpCode == 403) {
                        sawAuthFailure = true
                    }
                }
            }

            // Stop retrying only if every key was permanently rejected with auth errors
            if (sawAuthFailure && !sawRetryable) break
        }

        lastApiFailureReason = when {
            sawAuthFailure && !sawRetryable ->
                "Gemini API key rejected (${lastWsError.ifBlank { "HTTP $lastHttpCode" }}) — check your key in Settings."
            lastWsError.isNotBlank() ->
                "Voice API issue ($lastWsError) — tap Voice Note to retry."
            lastHttpCode == 429 ->
                "Gemini voice API rate-limited (429) — wait a few seconds and tap Voice Note to retry."
            lastHttpCode > 0 ->
                "Gemini voice API busy (HTTP $lastHttpCode) — tap Voice Note to retry."
            else ->
                "Gemini voice API timed out — tap Voice Note on the message to retry."
        }
        null
    }

    /** Generates a short cheerful live sample clip so the user can audition Aoede, Zephyr, Kore, etc. */
    suspend fun generateVoicePreviewSample(
        context: Context,
        apiKeys: List<String>,
        companionName: String,
        voiceName: String,
        onStatusUpdate: ((String) -> Unit)? = null
    ): VoiceNoteResult? {
        val sampleLine = "Hey! It's $companionName — testing out this voice for you right now. Way brighter and clearer, right?"
        val brightPlan = com.solstice.app.domain.VoiceProsodyDirector.buildProsodyPlan(
            companionLocalTime = java.time.LocalTime.of(14, 0),
            dominantEmotion = com.solstice.app.domain.AriaDominantEmotion.WARM,
            messageText = sampleLine
        )
        return generateVoiceNote(
            context = context,
            apiKeys = apiKeys,
            spokenScript = sampleLine,
            voiceName = voiceName,
            prosodyInstruction = brightPlan.voiceNoteInstruction,
            onStatusUpdate = onStatusUpdate
        )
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

    private fun extractPcmOrStripWav(rawBytes: ByteArray, fallbackRate: Int): Pair<ByteArray, Int> {
        val wavHeader = AriaVoiceNotePlayer.parseWavHeader(rawBytes)
        if (wavHeader != null && wavHeader.dataSize > 0 && wavHeader.dataOffset + wavHeader.dataSize <= rawBytes.size) {
            val pcmOnly = rawBytes.copyOfRange(wavHeader.dataOffset, wavHeader.dataOffset + wavHeader.dataSize)
            return pcmOnly to wavHeader.sampleRate
        }
        return rawBytes to fallbackRate
    }

    private suspend fun synthesizeViaGeminiLiveWs(
        apiKey: String,
        modelName: String,
        cleanText: String,
        voiceName: String,
        prosodyInstruction: String
    ): TtsAttemptResult {
        val outcome = withTimeoutOrNull(28_000L) {
            val result = CompletableDeferred<TtsAttemptResult>()
            val pcmBuffer = ByteArrayOutputStream()
            var detectedRate = 24000
            val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"
            val ws = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
                override fun onOpen(ws: WebSocket, response: Response) {
                    // Clean minimal setup WITHOUT thinkingConfig (avoids WS 1007 Invalid Argument on native audio models!)
                    val setup = buildJsonObject {
                        put("setup", buildJsonObject {
                            put("model", "models/$modelName")
                            put("generationConfig", buildJsonObject {
                                put("responseModalities", buildJsonArray {
                                    add(kotlinx.serialization.json.JsonPrimitive("AUDIO"))
                                })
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
                                        put("text", prosodyInstruction)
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
                                                add(buildJsonObject { put("text", "Speak this complete voice message naturally: \"$cleanText\"") })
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
                            val isAudioChunk = mime.startsWith("audio/pcm", ignoreCase = true) ||
                                mime.startsWith("audio/l16", ignoreCase = true) ||
                                mime.contains("pcm", ignoreCase = true) ||
                                mime.startsWith("audio/wav", ignoreCase = true)
                            if (isAudioChunk && b64.isNotBlank()) {
                                SAMPLE_RATE_REGEX.find(mime)?.groupValues?.get(1)?.toIntOrNull()?.let {
                                    detectedRate = it.coerceIn(16000, 48000)
                                }
                                val decoded = Base64.decode(b64, Base64.DEFAULT)
                                val (pcmChunk, rate) = extractPcmOrStripWav(decoded, detectedRate)
                                detectedRate = rate
                                pcmBuffer.write(pcmChunk)
                            }
                        }
                        if (sc["turnComplete"]?.jsonPrimitive?.contentOrNull == "true") {
                            ws.close(1000, "done")
                            if (!result.isCompleted) {
                                result.complete(TtsAttemptResult(pcm = pcmBuffer.toByteArray(), sampleRate = detectedRate, httpCode = 200))
                            }
                        }
                    }
                }

                override fun onMessage(ws: WebSocket, text: String) = handleFrame(ws, text)
                override fun onMessage(ws: WebSocket, bytes: ByteString) = handleFrame(ws, bytes.utf8())
                override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                    val arr = pcmBuffer.toByteArray()
                    val code = response?.code ?: -1
                    val err = "${if (code > 0) "HTTP $code " else ""}${t.message?.take(60) ?: "WS error"}".trim()
                    if (!result.isCompleted) {
                        result.complete(
                            if (arr.size > 2400) TtsAttemptResult(pcm = arr, sampleRate = detectedRate, httpCode = 200)
                            else TtsAttemptResult(httpCode = code, errorDetail = err)
                        )
                    }
                }
                override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                    val arr = pcmBuffer.toByteArray()
                    val err = "WS $code${if (reason.isNotBlank()) ": ${reason.take(60)}" else ""}"
                    if (!result.isCompleted) {
                        result.complete(
                            if (arr.size > 2400) TtsAttemptResult(pcm = arr, sampleRate = detectedRate, httpCode = 200)
                            else TtsAttemptResult(httpCode = -1, errorDetail = err)
                        )
                    }
                }
            })
            try {
                result.await()
            } finally {
                runCatching { ws.close(1000, "cleanup") }
            }
        }
        return outcome ?: TtsAttemptResult(httpCode = 408, errorDetail = "$modelName timed out")
    }

    private fun requestTtsPcmDetailed(model: String, apiKey: String, payload: String): TtsAttemptResult {
        return try {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
            val req = Request.Builder()
                .url(url)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return TtsAttemptResult(
                        httpCode = resp.code,
                        errorDetail = body.take(180)
                    )
                }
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
                        val decoded = Base64.decode(b64, Base64.DEFAULT)
                        val (pcmChunk, rate) = extractPcmOrStripWav(decoded, detectedRate)
                        detectedRate = rate
                        out.write(pcmChunk)
                    }
                }
                val audioBytes = out.toByteArray().takeIf { it.size > 2400 }
                TtsAttemptResult(
                    pcm = audioBytes,
                    sampleRate = detectedRate,
                    httpCode = resp.code
                )
            }
        } catch (t: Throwable) {
            TtsAttemptResult(
                httpCode = -1,
                errorDetail = t.message.orEmpty().take(120)
            )
        }
    }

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
