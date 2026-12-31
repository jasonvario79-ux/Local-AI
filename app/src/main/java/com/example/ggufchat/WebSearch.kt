package com.example.ggufchat

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import org.jsoup.Jsoup
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class WebResult(val title: String, val snippet: String, val url: String)

object WebSearch {
    // Short-lived in-memory cache prevents repeated identical searches from waiting on the network.
    private val cache = LinkedHashMap<String, Pair<Long, List<WebResult>>>(16, 0.75f, true)
    private const val CACHE_TTL_MS = 45_000L
    private const val MAX_CACHE_ENTRIES = 24
    private const val MAX_HTML_CHARS = 1_000_000

    suspend fun search(query: String, connectTimeoutMs: Int = 4500, readTimeoutMs: Int = 7500, cacheTtlMs: Long = CACHE_TTL_MS, maxResults: Int = 5, retryOnce: Boolean = false): List<WebResult> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        require(cleanQuery.isNotEmpty()) { "Enter a search query." }
        val cacheKey = cleanQuery.lowercase()
        val now = android.os.SystemClock.elapsedRealtime()
        synchronized(cache) {
            val cached = cache[cacheKey]
            if (cached != null && now - cached.first < cacheTtlMs) return@withContext cached.second.take(maxResults.coerceIn(1, 10))
            if (cached != null) cache.remove(cacheKey)
        }

        val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
        var connection: HttpURLConnection? = null
        var attempt = 0
        while (true) {
        try {
            connection = URL("https://html.duckduckgo.com/html/?q=$encoded").openConnection() as HttpURLConnection
            // Fail fast on slow mobile-network handshakes and stalled responses.
            connection.connectTimeout = connectTimeoutMs.coerceIn(1000, 15000)
            connection.readTimeout = readTimeoutMs.coerceIn(1000, 20000)
            connection.requestMethod = "GET"
            connection.instanceFollowRedirects = true
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
            connection.setRequestProperty("Accept", "text/html,application/xhtml+xml")
            connection.setRequestProperty("Accept-Language", "en-US,en;q=0.9,bn;q=0.8")

            val responseCode = connection.responseCode
            if (responseCode !in 200..299) throw IOException("Search service returned HTTP $responseCode.")
            val html = connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                buildString {
                    val buffer = CharArray(8192)
                    while (length < MAX_HTML_CHARS) {
                        val count = reader.read(buffer, 0, minOf(buffer.size, MAX_HTML_CHARS - length))
                        if (count < 0) break
                        append(buffer, 0, count)
                    }
                }
            }
            val document = Jsoup.parse(html)
            val results = document.select(".result").mapNotNull { item ->
                val anchor = item.selectFirst("a.result__a") ?: return@mapNotNull null
                val title = anchor.text().trim()
                val destination = unwrapUrl(anchor.attr("href"))
                if (title.isBlank() || !destination.startsWith("http")) return@mapNotNull null
                val snippet = item.selectFirst(".result__snippet")?.text()?.trim().orEmpty()
                WebResult(title, snippet, destination)
            }.distinctBy { it.url }.take(10)

            synchronized(cache) {
                cache[cacheKey] = android.os.SystemClock.elapsedRealtime() to results
                while (cache.size > MAX_CACHE_ENTRIES) {
                    val oldest = cache.entries.iterator()
                    if (oldest.hasNext()) { oldest.next(); oldest.remove() } else break
                }
            }
            return@withContext results.take(maxResults.coerceIn(1, 10))
        } catch (error: Exception) {
            if (retryOnce && attempt == 0 && error !is kotlinx.coroutines.CancellationException) {
                attempt++
                connection?.disconnect()
                connection = null
                delay(300)
                continue
            }
            if (error is SocketTimeoutException) throw IOException("Search timed out. Try again or check your connection.", error)
            throw error
        } finally {
            connection?.disconnect()
        }
        }
        throw IOException("Search failed without a response.")
    }

    private fun unwrapUrl(raw: String): String {
        if (raw.startsWith("http://") || raw.startsWith("https://")) {
            val uddg = Regex("[?&]uddg=([^&]+)").find(raw)?.groupValues?.getOrNull(1)
            return if (uddg != null) runCatching { URLDecoder.decode(uddg, "UTF-8") }.getOrDefault(raw) else raw
        }
        if (raw.startsWith("//")) return "https:$raw"
        val uddg = Regex("[?&]uddg=([^&]+)").find(raw)?.groupValues?.getOrNull(1)
        return if (uddg != null) runCatching { URLDecoder.decode(uddg, "UTF-8") }.getOrDefault(raw)
        else Uri.parse(raw).toString()
    }
}
