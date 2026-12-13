package com.solstice.app.data.ai

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
 * Generates real, warm human voice messages (.wav) for Aria using the user's Gemini API key(s)
 * via Gemini 2.5 Flash TTS (`gemini-2.5-flash-preview-tts`), with Aria's selected subtle voice (e.g. Leda).
 */
object AriaVoiceNoteEngine {
    const val MARKER_PREFIX = "[VOICE_NOTE:"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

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
            .take(260)
        if (validKeys.isEmpty() || cleanText.isBlank()) return@withContext null

        val payload = buildJsonObject {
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
                            put("voiceName", voiceName.ifBlank { "Leda" })
                        })
                    })
                })
            })
        }.toString()

        val models = listOf("gemini-2.5-flash-preview-tts", "gemini-2.5-pro-preview-tts")
        for (model in models) {
            for (key in validKeys) {
                val pcmBytes = requestTtsPcm(model, key, payload)
                if (pcmBytes != null && pcmBytes.size > 1600) {
                    val dir = File(context.filesDir, "aria_voice_notes").apply { mkdirs() }
                    val outFile = File(dir, "aria_vn_${System.currentTimeMillis()}.wav")
                    val wav = wrapPcmAsWav(pcmBytes, sampleRate = 24000, channels = 1, bitsPerSample = 16)
                    outFile.writeBytes(wav)
                    val durationSec = (pcmBytes.size / 48000).coerceAtLeast(1)
                    return@withContext VoiceNoteResult(outFile.absolutePath, durationSec)
                }
            }
        }
        null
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
            putInt(16) // PCM fmt chunk size
            putShort(1) // AudioFormat = 1 (PCM)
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
