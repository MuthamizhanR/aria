package com.solstice.app.data.ai

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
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
 * Generates real, warm human voice messages (.wav) for Aria using the user's Gemini API key(s):
 * 1. Fast REST Gemini TTS (`gemini-2.5-flash-preview-tts`) with Aria's subtle voice (`Leda`).
 * 2. Bulletproof fallback: 1-turn Gemini Live WebSocket synthesis on `gemini-2.5-flash-native-audio-preview-12-2025`
 *    (the exact verified Live voice endpoint that already works on this device!).
 */
object AriaVoiceNoteEngine {
    const val MARKER_PREFIX = "[VOICE_NOTE:"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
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
        val dur = parts.getOrNull(1)?.trim()?.toIntOrNull()?.coerceIn(1, 180) ?: 5
        val remainder = rawText.substring(closeIdx + 1).trim()
        return Triple(path, dur, remainder)
    }

    suspend fun generateVoiceNote(
        context: Context,
        apiKeys: List<String>,
        spokenScript: String,
        voiceName: String = "Leda"
    ): VoiceNoteResult? = withContext(Dispatchers.IO) {
        val validKeys = apiKeys.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val cleanText = spokenScript
            .replace(Regex("\\*[^*\\n]+\\*"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(240)
        if (validKeys.isEmpty() || cleanText.isBlank()) return@withContext null

        val chosenVoice = voiceName.ifBlank { "Leda" }

        // 1. Try fast REST Gemini TTS first
        val restPayload = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put("text", "Say this softly and naturally like a loving girlfriend sending a quick WhatsApp voice note: $cleanText")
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

        for (key in validKeys) {
            val pcm = requestTtsPcm("gemini-2.5-flash-preview-tts", key, restPayload)
            if (pcm != null && pcm.size > 1600) {
                return@withContext saveWav(context, pcm)
            }
        }

        // 2. Bulletproof fallback: 1-turn Gemini Live Native Audio WebSocket synthesis!
        for (key in validKeys) {
            val pcm = synthesizeViaGeminiLiveWs(key, cleanText, chosenVoice)
            if (pcm != null && pcm.size > 1600) {
                return@withContext saveWav(context, pcm)
            }
        }
        null
    }

    private fun saveWav(context: Context, pcmBytes: ByteArray): VoiceNoteResult {
        val dir = File(context.filesDir, "aria_voice_notes").apply { mkdirs() }
        val outFile = File(dir, "aria_vn_${System.currentTimeMillis()}.wav")
        val wav = wrapPcmAsWav(pcmBytes, sampleRate = 24000, channels = 1, bitsPerSample = 16)
        outFile.writeBytes(wav)
        val durationSec = (pcmBytes.size / 48000).coerceAtLeast(1)
        return VoiceNoteResult(outFile.absolutePath, durationSec)
    }

    private suspend fun synthesizeViaGeminiLiveWs(
        apiKey: String,
        cleanText: String,
        voiceName: String
    ): ByteArray? = withTimeoutOrNull(14_000L) {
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
                                    put("text", "You are Aria recording a short, soft, loving WhatsApp voice note. Speak ONLY the exact message requested, naturally and warmly, without adding anything extra.")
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
                                            add(buildJsonObject { put("text", "Say this exact voice note softly: $cleanText") })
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
                if (!result.isCompleted) result.complete(null)
            }
            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (!result.isCompleted) result.complete(pcmBuffer.toByteArray().takeIf { it.size > 1600 })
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
            for (part in parts) {
                val inlineData = part.jsonObject["inlineData"]?.jsonObject ?: continue
                val b64 = inlineData["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (b64.isNotBlank()) {
                    return@runCatching Base64.decode(b64, Base64.DEFAULT)
                }
            }
            null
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
