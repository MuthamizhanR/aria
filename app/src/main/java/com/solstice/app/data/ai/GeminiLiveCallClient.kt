package com.solstice.app.data.ai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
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
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Full-Duplex Bi-Directional Voice Call Client for Google's Gemini Live API.
 *
 * Key Android VoIP Reliability Improvements:
 * 1. `AudioFocusRequest` (`AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE`) + `MODE_IN_COMMUNICATION` +
 *    clean Speaker / Earpiece / Headset routing.
 * 2. Smooth 240ms jitter-buffered 24kHz `AudioTrack` (`minBuf * 3`) so voice playback never crackles.
 * 3. Adaptive loudspeaker echo gate with intentional barge-in detection (3 consecutive frames > 2200 RMS)
 *    so Aria never hears herself on speakerphone or cuts herself off.
 * 4. Stable neural VAD (`START_SENSITIVITY_LOW`, `END_SENSITIVITY_LOW`, `silenceDurationMs = 650`) and
 *    explicit English / Indian English / Tamil (Thanglish) language lock + CJK gibberish transcript filter.
 * 5. Conditional `thinkingConfig` (only on 2.5+/3+/4+ models) so `gemini-2.0-flash-live-001` fallback connects cleanly.
 */
class GeminiLiveCallClient(
    private val context: Context,
    private val onStatusChanged: (String) -> Unit,
    private val onSpeakingChanged: (Boolean) -> Unit,
    private val onUserTranscript: (String) -> Unit,
    private val onAriaTranscript: (String) -> Unit,
    private val onMicLevel: (Float) -> Unit = {},
    private val onRolloverContextNeeded: () -> String = { "" },
    private val onLatencyMs: (Long) -> Unit = {}
) {
    companion object {
        // Filter accidental CJK/Hangul hallucinated transcriptions when audio is noisy
        private val UNEXPECTED_CJK_REGEX = Regex("[\\u3040-\\u30FF\\u4E00-\\u9FFF\\uAC00-\\uD7AF]+")

        private val tcpNoDelaySocketFactory = object : SocketFactory() {
            private val delegate = SocketFactory.getDefault()
            private fun tune(s: Socket): Socket = s.apply {
                runCatching { tcpNoDelay = true }
                runCatching { trafficClass = 0x10 } // IPTOS_LOWDELAY
            }
            override fun createSocket(): Socket = tune(delegate.createSocket())
            override fun createSocket(host: String, port: Int): Socket = tune(delegate.createSocket(host, port))
            override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
                tune(delegate.createSocket(host, port, localHost, localPort))
            override fun createSocket(host: InetAddress, port: Int): Socket = tune(delegate.createSocket(host, port))
            override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
                tune(delegate.createSocket(address, port, localAddress, localPort))
        }

        private val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .socketFactory(tcpNoDelaySocketFactory)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }
        private val sharedJson = Json { ignoreUnknownKeys = true; isLenient = true }
        @Volatile private var lastPrewarmMs = 0L

        /** Pre-warms DNS + TCP + TLS pool to Google's Live endpoint before the user taps Call! */
        fun prewarmConnection(scope: CoroutineScope) {
            val now = System.currentTimeMillis()
            if (now - lastPrewarmMs < 60_000L) return
            lastPrewarmMs = now
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val req = Request.Builder()
                        .url("https://generativelanguage.googleapis.com/$discovery/rest?version=v1beta")
                        .head()
                        .build()
                    sharedClient.newCall(req).execute().close()
                }
            }
        }

        private const val discovery = "\$discovery"

        private val keyRotationCursor = java.util.concurrent.atomic.AtomicInteger(0)

        /** Computes adaptive barge-in RMS threshold from measured ambient room noise floor. */
        fun computeAdaptiveBargeInThreshold(ambientRms: Double, speakerphoneOn: Boolean): Double {
            val safeAmbient = ambientRms.coerceIn(60.0, 1200.0)
            return if (speakerphoneOn) {
                maxOf(1650.0, safeAmbient * 3.2).coerceAtMost(3200.0)
            } else {
                maxOf(850.0, safeAmbient * 2.4).coerceAtMost(2100.0)
            }
        }

        /** Pure BidiGenerateContent setup payload builder without thinkingConfig (avoids WS 1007) and with 65k slidingWindow compression. */
        fun buildSetupPayloadJson(
            normalizedModel: String,
            voiceName: String,
            systemInstruction: String,
            minimalSetup: Boolean
        ): String = buildJsonObject {
            put("setup", buildJsonObject {
                put("model", normalizedModel)
                put("generationConfig", buildJsonObject {
                    put("responseModalities", buildJsonArray {
                        add(kotlinx.serialization.json.JsonPrimitive("AUDIO"))
                    })
                    if (!minimalSetup) {
                        // Expressive vocal temperature prevents monotone bright "assistant" prosody
                        put("temperature", 0.92)
                    }
                    put("speechConfig", buildJsonObject {
                        put("voiceConfig", buildJsonObject {
                            put("prebuiltVoiceConfig", buildJsonObject {
                                put("voiceName", voiceName)
                            })
                        })
                    })
                })
                if (!minimalSetup) {
                    // Keep long voice calls smoothly inside the 65k context window via server-side sliding window compression
                    put("contextWindowCompression", buildJsonObject {
                        put("triggerTokens", "28000")
                        put("slidingWindow", buildJsonObject {
                            put("targetTokens", "14000")
                        })
                    })
                    // Snappy, natural human VAD turn-taking (480ms silence) without cutting off mid-thought pauses
                    put("realtimeInputConfig", buildJsonObject {
                        put("automaticActivityDetection", buildJsonObject {
                            put("startOfSpeechSensitivity", "START_SENSITIVITY_LOW")
                            put("endOfSpeechSensitivity", "END_SENSITIVITY_LOW")
                            put("prefixPaddingMs", 180)
                            put("silenceDurationMs", 480)
                        })
                    })
                    put("inputAudioTranscription", buildJsonObject { })
                    put("outputAudioTranscription", buildJsonObject { })
                }
                put("systemInstruction", buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put(
                                "text",
                                "$systemInstruction " +
                                    "LANGUAGE LOCK (STRICT): The user speaks ONLY English (Indian English) or colloquial spoken Tamil/Tanglish (பேச்சுத்தமிழ்). " +
                                    "ALWAYS understand and reply ONLY in natural English or everyday Chennai/Tamil Nadu spoken Tanglish — NEVER formal literary Senthamizh (never நீங்கள்/செய்கிறீர்கள்/வணக்கம்/மகிழ்ச்சி). " +
                                    "NEVER transcribe or respond in Japanese, Chinese, Korean, or any other language. " +
                                    "Ignore background noise, taps, or speaker echo."
                            )
                        })
                    })
                })
            })
        }.toString()
    }

    private val json = sharedJson
    private val client = sharedClient
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun postMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    private var webSocket: WebSocket? = null
    private var audioTrack: AudioTrack? = null
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var autoGainControl: AutomaticGainControl? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var micJob: Job? = null
    private var playbackJob: Job? = null
    private var speakingDrainJob: Job? = null
    private var sessionHealthJob: Job? = null
    private var audioChannel: Channel<ByteArray>? = null

    private var savedAudioMode: Int = AudioManager.MODE_NORMAL
    private var savedSpeakerphoneOn: Boolean = false
    private var audioModeConfigured: Boolean = false

    @Volatile private var hardwareAecActive = false
    @Volatile private var isHeadsetConnected = false
    @Volatile private var isSpeakerphoneEnabled = true
    @Volatile private var isMicMuted = false
    @Volatile private var isSpeakerMuted = false
    @Volatile private var manuallyClosed = false
    @Volatile private var setupCompleted = false
    @Volatile private var isRollingOver = false
    @Volatile private var ariaPlaybackEndMs = 0L
    @Volatile private var sessionConnectedAtMs = 0L
    @Volatile private var sessionTurnCount = 0
    @Volatile private var lastUserTranscriptMs = 0L
    @Volatile private var awaitingFirstAudioLatency = false
    private var activeAttempts: List<Pair<String, String>> = emptyList()
    private var activeAttemptIndex: Int = 0
    private var activeMinimalSetup: Boolean = false
    private var activeVoiceName: String = com.solstice.app.domain.VoiceProsodyDirector.DEFAULT_ARIA_VOICE
    private var activeUserName: String = ""
    private var baseSystemInstruction: String = ""
    private var openingCallCue: String = "The call just connected. Answer casually like a real partner in 2–5 relaxed words ('hey you' or 'hey...') — unhurried, not bubbly."
    @Volatile private var currentVocalRegister: com.solstice.app.domain.CompanionVocalRegister =
        com.solstice.app.domain.CompanionVocalRegister.DRY_CASUAL
    @Volatile private var lastVibeShiftMs: Long = 0L
    @Volatile private var lastTanglishSteerMs: Long = 0L
    private val pendingUserUtterance = StringBuilder()

    fun setMicMuted(muted: Boolean) {
        isMicMuted = muted
        if (muted) postMain { onMicLevel(0f) }
    }

    fun setSpeakerMuted(muted: Boolean) {
        isSpeakerMuted = muted
        if (muted) {
            ariaPlaybackEndMs = 0L
            drainAudioChannel()
        }
    }

    /** Switches call audio cleanly between Loudspeaker and Phone Earpiece (while respecting headsets). */
    fun setSpeakerphone(enabled: Boolean) {
        isSpeakerphoneEnabled = enabled
        if (!audioModeConfigured) return
        applyAudioRouting(preferSpeaker = enabled)
    }

    fun connect(
        apiKeys: List<String>,
        preferredModelId: String = "gemini-2.5-flash-native-audio-preview-12-2025",
        voiceName: String = com.solstice.app.domain.VoiceProsodyDirector.DEFAULT_ARIA_VOICE,
        systemInstruction: String,
        scope: CoroutineScope,
        initialVocalRegister: com.solstice.app.domain.CompanionVocalRegister = com.solstice.app.domain.CompanionVocalRegister.DRY_CASUAL,
        openingCue: String = "",
        userName: String = ""
    ) {
        disconnect()
        manuallyClosed = false
        val validKeys = apiKeys.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (validKeys.isEmpty()) {
            postMain { onStatusChanged("Add your voice key in Settings") }
            return
        }

        // Spread load across all user Gemini keys evenly via round-robin rotation
        val keyStart = Math.floorMod(keyRotationCursor.getAndIncrement(), validKeys.size)
        val rotatedKeys = List(validKeys.size) { idx -> validKeys[(keyStart + idx) % validKeys.size] }

        val candidateModels = listOf(
            preferredModelId.trim(),
            "gemini-2.5-flash-native-audio-preview-12-2025",
            "gemini-2.5-flash-native-audio-preview-09-2025",
            "gemini-3.1-flash-live-preview",
            "gemini-live-2.5-flash-preview",
            "gemini-2.0-flash-live-001"
        ).filter { it.isNotBlank() }.distinct()

        val attempts = buildList {
            for (m in candidateModels) {
                for (k in rotatedKeys) add(m to k)
            }
        }

        // Keep system instruction lean (~800 tokens max) while preserving Tamil phonology & colloquial Tanglish guidance
        val compactSystemInstruction = systemInstruction
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(3_400)

        activeAttempts = attempts
        activeAttemptIndex = 0
        activeMinimalSetup = false
        activeVoiceName = voiceName.ifBlank { com.solstice.app.domain.VoiceProsodyDirector.DEFAULT_ARIA_VOICE }
        activeUserName = userName.trim()
        baseSystemInstruction = compactSystemInstruction
        currentVocalRegister = initialVocalRegister
        lastVibeShiftMs = 0L
        lastTanglishSteerMs = 0L
        pendingUserUtterance.setLength(0)
        if (openingCue.isNotBlank()) {
            openingCallCue = openingCue
        }
        isRollingOver = false

        configureVoipAudioMode()
        initAudioPlayback(scope)
        tryConnectAttempt(
            attempts = attempts,
            index = 0,
            minimalSetup = false,
            voiceName = activeVoiceName,
            systemInstruction = compactSystemInstruction,
            scope = scope,
            lastFailureReason = "",
            isSeamlessRollover = false
        )
    }

    private fun configureVoipAudioMode() {
        runCatching {
            savedAudioMode = audioManager.mode
            @Suppress("DEPRECATION")
            savedSpeakerphoneOn = audioManager.isSpeakerphoneOn

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val focusAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(focusAttrs)
                    .setAcceptsDelayedFocusGain(false)
                    .build()
                audioFocusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    null,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
                )
            }

            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioModeConfigured = true
            applyAudioRouting(preferSpeaker = isSpeakerphoneEnabled)
        }
    }

    private fun applyAudioRouting(preferSpeaker: Boolean) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devices = audioManager.availableCommunicationDevices
                val headset = devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }
                isHeadsetConnected = headset != null
                val speaker = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                val earpiece = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                val target = when {
                    headset != null && !preferSpeaker -> headset
                    preferSpeaker && speaker != null && headset == null -> speaker
                    preferSpeaker && headset != null -> headset // keep Bluetooth/wired headset if plugged in
                    !preferSpeaker && earpiece != null -> earpiece
                    else -> headset ?: speaker ?: earpiece
                }
                target?.let { audioManager.setCommunicationDevice(it) }
            } else {
                val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                isHeadsetConnected = outputs.any {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = preferSpeaker && !isHeadsetConnected
            }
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(null)
            }
        }
        isHeadsetConnected = false
        audioModeConfigured = false
    }

    /** Builds the BidiGenerateContent setup payload without thinkingConfig (avoids WS 1007) and with 65k slidingWindow compression. */
    internal fun buildSetupPayload(
        normalizedModel: String,
        voiceName: String,
        systemInstruction: String,
        minimalSetup: Boolean
    ): String = buildSetupPayloadJson(
        normalizedModel = normalizedModel,
        voiceName = voiceName,
        systemInstruction = systemInstruction,
        minimalSetup = minimalSetup
    )

    private fun tryConnectAttempt(
        attempts: List<Pair<String, String>>,
        index: Int,
        minimalSetup: Boolean,
        voiceName: String,
        systemInstruction: String,
        scope: CoroutineScope,
        lastFailureReason: String,
        isSeamlessRollover: Boolean = false
    ) {
        if (manuallyClosed || index >= attempts.size) {
            if (!manuallyClosed) {
                val detail = lastFailureReason.ifBlank { "check Gemini key / network" }
                postMain { onStatusChanged("Live call failed ($detail) — tap Reconnect") }
            }
            return
        }

        val (rawModel, apiKey) = attempts[index]
        val normalizedModel = if (rawModel.startsWith("models/")) rawModel else "models/$rawModel"
        val shortName = rawModel.removePrefix("models/")
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"
        activeAttemptIndex = index
        activeMinimalSetup = minimalSetup
        setupCompleted = false
        postMain { onStatusChanged(if (isSeamlessRollover) "Reconnecting..." else "Calling...") }

        val request = Request.Builder().url(url).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                val setupPayload = buildSetupPayload(
                    normalizedModel = normalizedModel,
                    voiceName = voiceName,
                    systemInstruction = systemInstruction,
                    minimalSetup = minimalSetup
                )
                ws.send(setupPayload)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                handleServerJson(ws, text, shortName, scope, isSeamlessRollover)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                handleServerJson(ws, bytes.utf8(), shortName, scope, isSeamlessRollover)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (ws != webSocket) return
                postMain { onSpeakingChanged(false) }
                val errDetail = buildString {
                    if (response != null) append("HTTP ${response.code} ")
                    append(t.message?.take(48) ?: "network error")
                }.trim()
                if (!manuallyClosed) {
                    val next = index + 1
                    if (next < attempts.size) {
                        tryConnectAttempt(attempts, next, false, voiceName, systemInstruction, scope, errDetail, isSeamlessRollover)
                    } else {
                        postMain { onStatusChanged("Connection error: $errDetail") }
                    }
                }
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (ws != webSocket) return
                postMain { onSpeakingChanged(false) }
                val errDetail = "WS $code${if (reason.isNotBlank()) ": ${reason.take(48)}" else ""}"
                if (!manuallyClosed && !setupCompleted && code != 1000) {
                    // If server returned 1007 (Invalid Argument) on full config, immediately retry THIS same model with minimal setup!
                    if (code == 1007 && !minimalSetup) {
                        tryConnectAttempt(attempts, index, true, voiceName, systemInstruction, scope, errDetail, isSeamlessRollover)
                        return
                    }
                    val next = index + 1
                    if (next < attempts.size) {
                        tryConnectAttempt(attempts, next, false, voiceName, systemInstruction, scope, errDetail, isSeamlessRollover)
                    } else {
                        postMain { onStatusChanged("Closed ($errDetail)") }
                    }
                } else if (!manuallyClosed && setupCompleted && code != 1000) {
                    // Mid-call drop (e.g., 65k session limit or transient network reset): seamless rollover preserving topic!
                    triggerSeamlessRollover(scope)
                }
            }
        })
    }

    /**
     * Proactively rolls over the WebSocket before Gemini Live's ~10–15 min audio context limit
     * while keeping AudioRecord/AudioTrack/AudioFocus running smoothly and carrying a 4-line
     * continuity handoff so 30+ minute calls stay ultra-low-latency.
     */
    private fun triggerSeamlessRollover(scope: CoroutineScope) {
        if (manuallyClosed || isRollingOver || activeAttempts.isEmpty()) return
        isRollingOver = true
        sessionHealthJob?.cancel()
        val oldWs = webSocket
        webSocket = null
        runCatching { oldWs?.close(1000, "proactive_rollover") }

        val recentContext = runCatching { onRolloverContextNeeded().trim() }.getOrDefault("")
        val rolloverInstruction = buildString {
            append(baseSystemInstruction.take(2_650))
            if (recentContext.isNotBlank()) {
                append(" CONTINUING ACTIVE CALL (seamlessly pick up mid-conversation without saying 'hi' again): ")
                append(recentContext.take(450))
            }
        }.take(3_200)

        scope.launch {
            delay(250L)
            if (!manuallyClosed) {
                tryConnectAttempt(
                    attempts = activeAttempts,
                    index = activeAttemptIndex.coerceIn(0, activeAttempts.lastIndex),
                    minimalSetup = activeMinimalSetup,
                    voiceName = activeVoiceName,
                    systemInstruction = rolloverInstruction,
                    scope = scope,
                    lastFailureReason = "",
                    isSeamlessRollover = true
                )
            }
        }
    }

    private fun startSessionHealthMonitor(scope: CoroutineScope) {
        sessionHealthJob?.cancel()
        sessionHealthJob = scope.launch(Dispatchers.Default) {
            while (isActive && !manuallyClosed) {
                delay(20_000L)
                if (!setupCompleted || isRollingOver) continue
                val elapsedMs = System.currentTimeMillis() - sessionConnectedAtMs
                val needsRollover = elapsedMs >= 540_000L || sessionTurnCount >= 36
                if (needsRollover) {
                    val now = System.currentTimeMillis()
                    val ariaQuiet = now > ariaPlaybackEndMs + 1_200L
                    val userQuiet = now - lastUserTranscriptMs > 1_800L
                    if (ariaQuiet && userQuiet) {
                        triggerSeamlessRollover(scope)
                        break
                    }
                }
            }
        }
    }

    private fun sanitizeTranscriptChunk(raw: String): String {
        val cleaned = raw.replace(UNEXPECTED_CJK_REGEX, "").replace(Regex("\\s{2,}"), " ")
        val meaningfulLetters = cleaned.count { it.isLetterOrDigit() }
        return if (meaningfulLetters == 0) "" else cleaned
    }

    private fun handleServerJson(
        ws: WebSocket,
        rawJson: String,
        @Suppress("UNUSED_PARAMETER") shortModelName: String,
        scope: CoroutineScope,
        isSeamlessRollover: Boolean = false
    ) {
        runCatching {
            val root = json.parseToJsonElement(rawJson).jsonObject

            if (root.containsKey("goAway")) {
                triggerSeamlessRollover(scope)
                return
            }

            if (root.containsKey("setupComplete") && !setupCompleted) {
                setupCompleted = true
                isRollingOver = false
                sessionConnectedAtMs = System.currentTimeMillis()
                sessionTurnCount = 0
                activeAttempts.getOrNull(activeAttemptIndex)?.let { (workingModel, workingKey) ->
                    AriaVoiceNoteEngine.recordWorkingRoute(workingModel, workingKey)
                }
                postMain { onStatusChanged("On call") }
                if (micJob == null || micJob?.isActive != true) {
                    startMicStreaming(scope)
                }
                startSessionHealthMonitor(scope)
                if (!isSeamlessRollover) {
                    val greet = buildJsonObject {
                        put("clientContent", buildJsonObject {
                            put("turns", buildJsonArray {
                                add(buildJsonObject {
                                    put("role", "user")
                                    put("parts", buildJsonArray {
                                        add(buildJsonObject {
                                            put("text", openingCallCue)
                                        })
                                    })
                                })
                            })
                            put("turnComplete", true)
                        })
                    }.toString()
                    ws.send(greet)
                }
                return
            }

            val serverContent = root["serverContent"]?.jsonObject ?: return

            // Instant barge-in: if user interrupts her mid-sentence, drain queued audio & flush playback immediately!
            if (serverContent["interrupted"]?.jsonPrimitive?.contentOrNull == "true") {
                speakingDrainJob?.cancel()
                ariaPlaybackEndMs = 0L
                drainAudioChannel()
                runCatching {
                    audioTrack?.pause()
                    audioTrack?.flush()
                    audioTrack?.play()
                }
                postMain { onSpeakingChanged(false) }
                return
            }

            // Capture real-time transcription of what YOU spoke aloud (filtering accidental CJK noise)
            serverContent["inputTranscription"]?.jsonObject
                ?.get("text")?.jsonPrimitive?.contentOrNull
                ?.let { sanitizeTranscriptChunk(it) }
                ?.takeIf { it.isNotBlank() }
                ?.let { text ->
                    lastUserTranscriptMs = System.currentTimeMillis()
                    awaitingFirstAudioLatency = true
                    pendingUserUtterance.append(' ').append(text)
                    if (pendingUserUtterance.length > 260) {
                        pendingUserUtterance.delete(0, pendingUserUtterance.length - 200)
                    }
                    // Dynamic mid-call vocal shift + live colloquial Tanglish dialect steering
                    val now = System.currentTimeMillis()
                    if (now - lastTanglishSteerMs >= 45_000L &&
                        com.solstice.app.domain.TamilPhoneticsEngine.containsTamilOrTanglish(pendingUserUtterance.toString())
                    ) {
                        lastTanglishSteerMs = now
                        val tanglishSteer = com.solstice.app.domain.TamilPhoneticsEngine.buildMidCallTanglishSteerCue(activeUserName)
                        val langPayload = buildJsonObject {
                            put("clientContent", buildJsonObject {
                                put("turns", buildJsonArray {
                                    add(buildJsonObject {
                                        put("role", "user")
                                        put("parts", buildJsonArray {
                                            add(buildJsonObject { put("text", tanglishSteer) })
                                        })
                                    })
                                })
                                put("turnComplete", false)
                            })
                        }.toString()
                        ws.send(langPayload)
                    }
                    val isUrgentPullback = com.solstice.app.domain.VoiceProsodyDirector.detectBoredomOrPullback(pendingUserUtterance.toString())
                    val vibeCooldownMs = if (isUrgentPullback) 8_000L else 22_000L
                    if (now - lastVibeShiftMs >= vibeCooldownMs) {
                        val shift = com.solstice.app.domain.VoiceProsodyDirector.detectLiveCallVibeShift(
                            userUtterance = pendingUserUtterance.toString(),
                            currentRegister = currentVocalRegister
                        )
                        if (shift != null) {
                            currentVocalRegister = shift.first
                            lastVibeShiftMs = now
                            pendingUserUtterance.setLength(0)
                            val steerPayload = buildJsonObject {
                                put("clientContent", buildJsonObject {
                                    put("turns", buildJsonArray {
                                        add(buildJsonObject {
                                            put("role", "user")
                                            put("parts", buildJsonArray {
                                                add(buildJsonObject { put("text", shift.second) })
                                            })
                                        })
                                    })
                                    put("turnComplete", false)
                                })
                            }.toString()
                            ws.send(steerPayload)
                        }
                    }
                    postMain { onUserTranscript(text) }
                }

            // Capture real-time transcription of what ARIA ACTUALLY SPOKE aloud
            serverContent["outputTranscription"]?.jsonObject
                ?.get("text")?.jsonPrimitive?.contentOrNull
                ?.let { sanitizeTranscriptChunk(it) }
                ?.takeIf { it.isNotBlank() }
                ?.let { text -> postMain { onAriaTranscript(text) } }

            val modelTurn = serverContent["modelTurn"]?.jsonObject
            val parts = modelTurn?.get("parts")?.jsonArray.orEmpty()
            var playedAudio = false
            parts.forEach { el ->
                val obj = el.jsonObject
                val inlineData = obj["inlineData"]?.jsonObject
                val mime = inlineData?.get("mimeType")?.jsonPrimitive?.contentOrNull.orEmpty()
                val b64 = inlineData?.get("data")?.jsonPrimitive?.contentOrNull.orEmpty()
                if (mime.startsWith("audio/pcm") && b64.isNotBlank()) {
                    if (awaitingFirstAudioLatency && lastUserTranscriptMs > 0L) {
                        val rtt = (System.currentTimeMillis() - lastUserTranscriptMs).coerceIn(50L, 12_000L)
                        awaitingFirstAudioLatency = false
                        postMain { onLatencyMs(rtt) }
                    }
                    if (!isSpeakerMuted) {
                        val pcm = Base64.decode(b64, Base64.DEFAULT)
                        audioChannel?.trySend(pcm)
                    }
                    playedAudio = true
                }
            }
            if (playedAudio) {
                speakingDrainJob?.cancel()
                postMain { onSpeakingChanged(true) }
            }
            if (serverContent["turnComplete"]?.jsonPrimitive?.contentOrNull == "true") {
                sessionTurnCount++
                // Wait until the queued audio actually finishes playing out of the speaker before flipping UI state!
                speakingDrainJob?.cancel()
                speakingDrainJob = scope.launch(Dispatchers.Default) {
                    val remaining = (ariaPlaybackEndMs - System.currentTimeMillis()).coerceIn(0L, 6_000L)
                    if (remaining > 40L) delay(remaining)
                    if (!manuallyClosed) {
                        postMain { onSpeakingChanged(false) }
                    }
                }
            }
        }
    }

    private fun drainAudioChannel() {
        val ch = audioChannel ?: return
        while (ch.tryReceive().isSuccess) { /* discard stale audio on barge-in */ }
    }

    private fun initAudioPlayback(scope: CoroutineScope) {
        val sampleRate = 24000
        // Smooth ~240ms jitter buffer (minBuf * 3, >= 11520 bytes @ 24kHz 16-bit mono) prevents choppy robotic audio!
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3840)
        val bufferBytes = (minBuf * 3).coerceAtLeast(11520)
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
        val track = builder.build().apply { play() }
        audioTrack = track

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
                postMain { onStatusChanged("Microphone unavailable — check app permission") }
                return@launch
            }

            audioRecord = recorder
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

            // 20ms PCM reads (640 bytes @ 16kHz 16-bit mono)
            val chunk = ByteArray(640)
            val silenceB64 = Base64.encodeToString(ByteArray(640), Base64.NO_WRAP)
            val jsonPrefix = """{"realtimeInput":{"audio":{"mimeType":"audio/pcm;rate=16000","data":""""
            val jsonSuffix = """"}}}"""
            val silenceFrame = jsonPrefix + silenceB64 + jsonSuffix
            var uiCounter = 0
            var lastSentLevel = 0f
            var consecutiveLoudFrames = 0
            var ambientRms = 180.0
            var quietSamples = 0

            runCatching {
                recorder.startRecording()
                while (isActive && !manuallyClosed && webSocket != null) {
                    val read = recorder.read(chunk, 0, chunk.size)
                    if (read <= 0) continue

                    val ws = webSocket ?: break
                    val now = System.currentTimeMillis()
                    val ariaPlayingNow = !isSpeakerMuted && now < ariaPlaybackEndMs + 280L
                    val rms = computeRawRms(chunk, read)

                    // Continuously calibrate quiet room noise floor when Aria is not speaking
                    if (!ariaPlayingNow && !isMicMuted && rms < 1100.0) {
                        ambientRms = if (quietSamples < 25) {
                            quietSamples++
                            (ambientRms * 0.80) + (rms * 0.20)
                        } else {
                            (ambientRms * 0.96) + (rms * 0.04)
                        }
                    }

                    // Adaptive echo gate: dynamically scales barge-in threshold to room acoustics
                    val needsEchoGuard = ariaPlayingNow && ((!isHeadsetConnected && isSpeakerphoneEnabled) || !hardwareAecActive)
                    val bargeInThreshold = computeAdaptiveBargeInThreshold(ambientRms, isSpeakerphoneEnabled)
                    val echoSuppressed = if (needsEchoGuard) {
                        if (rms >= bargeInThreshold) {
                            consecutiveLoudFrames++
                        } else {
                            consecutiveLoudFrames = 0
                        }
                        consecutiveLoudFrames < 3
                    } else {
                        consecutiveLoudFrames = 0
                        false
                    }

                    if (isMicMuted || echoSuppressed) {
                        if (++uiCounter % 5 == 0 && lastSentLevel > 0.01f) {
                            lastSentLevel = 0f
                            postMain { onMicLevel(0f) }
                        }
                        if (ws.queueSize() < 49_152L) ws.send(silenceFrame)
                        continue
                    }

                    // Throttle UI level updates to 10Hz on Main thread ONLY when delta > 0.04f
                    if (++uiCounter % 5 == 0) {
                        val normalized = ((rms - 120.0) / 2800.0).toFloat().coerceIn(0f, 1f)
                        if (abs(normalized - lastSentLevel) > 0.04f || (normalized == 0f && lastSentLevel != 0f)) {
                            lastSentLevel = normalized
                            postMain { onMicLevel(normalized) }
                        }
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
        isRollingOver = false
        ariaPlaybackEndMs = 0L
        hardwareAecActive = false
        sessionHealthJob?.cancel()
        sessionHealthJob = null
        speakingDrainJob?.cancel()
        speakingDrainJob = null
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
        postMain {
            onMicLevel(0f)
            onSpeakingChanged(false)
        }
    }
}
