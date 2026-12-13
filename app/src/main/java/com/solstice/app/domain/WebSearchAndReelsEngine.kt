package com.solstice.app.domain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class WebSnippet(
    val title: String,
    val url: String,
    val snippet: String
)

data class InstagramReelResult(
    val title: String,
    val reelUrl: String
)

/**
 * Real-time Internet Access & Live Instagram Reel Discovery Engine.
 * Gives Aria live web awareness and real clickable `https://www.instagram.com/reel/...` links
 * that open natively in Instagram when tapped inside WhatsApp-style chat bubbles.
 */
object WebSearchAndReelsEngine {
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun searchWeb(query: String, maxResults: Int = 3): List<WebSnippet> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        runCatching {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val req = Request.Builder()
                .url("https://html.duckduckgo.com/html/?q=$encoded")
                .addHeader("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
                .get()
                .build()
            val html = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                resp.body?.string().orEmpty()
            }
            parseDuckDuckGoHtml(html, maxResults)
        }.getOrDefault(emptyList())
    }

    suspend fun findRealInstagramReel(topic: String): InstagramReelResult? = withContext(Dispatchers.IO) {
        val cleanTopic = topic.trim().ifBlank { "funny relatable sunset motivation" }
        val queries = listOf(
            "site:instagram.com/reel $cleanTopic",
            "site:instagram.com/reels $cleanTopic"
        )
        for (q in queries) {
            val hits = searchWeb(q, maxResults = 6)
            val reelHit = hits.firstOrNull { hit ->
                hit.url.contains("instagram.com/reel/", ignoreCase = true) ||
                    hit.url.contains("instagram.com/p/", ignoreCase = true)
            }
            if (reelHit != null) {
                val canonical = extractInstagramUrl(reelHit.url) ?: reelHit.url
                return@withContext InstagramReelResult(
                    title = reelHit.title.replace("on Instagram", "").trim().ifBlank { "Instagram Reel" },
                    reelUrl = canonical
                )
            }
        }
        null
    }

    fun extractFirstReelUrl(text: String): String? {
        val regex = Regex("https?://(www\\.)?instagram\\.com/(reel|reels|p)/[A-Za-z0-9_-]+/?")
        return regex.find(text)?.value
    }

    private fun extractInstagramUrl(raw: String): String? {
        val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        return extractFirstReelUrl(decoded)
    }

    private fun parseDuckDuckGoHtml(html: String, maxResults: Int): List<WebSnippet> {
        val results = mutableListOf<WebSnippet>()
        val linkRegex = Regex("""<a[^>]+class="result__a"[^>]+href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
        val snippetRegex = Regex("""<a[^>]+class="result__snippet"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)

        val links = linkRegex.findAll(html).toList()
        val snippets = snippetRegex.findAll(html).toList()

        for (i in links.indices) {
            if (results.size >= maxResults) break
            val rawHref = links[i].groupValues[1]
            val url = if (rawHref.contains("uddg=")) {
                val part = rawHref.substringAfter("uddg=").substringBefore("&")
                runCatching { java.net.URLDecoder.decode(part, "UTF-8") }.getOrDefault(rawHref)
            } else rawHref
            val title = stripHtml(links[i].groupValues[2])
            val snippet = snippets.getOrNull(i)?.groupValues?.getOrNull(1)?.let { stripHtml(it) }.orEmpty()
            if (url.startsWith("http")) {
                results.add(WebSnippet(title = title, url = url, snippet = snippet))
            }
        }
        return results
    }

    private fun stripHtml(s: String): String =
        s.replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#x27;", "'")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim()
}
