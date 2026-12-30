package com.example.ggufchat

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class WebResult(val title: String, val snippet: String, val url: String)

object WebSearch {
    suspend fun search(query: String): List<WebResult> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        require(cleanQuery.isNotEmpty()) { "Enter a search query." }
        val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
        val connection = (URL("https://html.duckduckgo.com/html/?q=$encoded").openConnection() as HttpURLConnection)
        connection.connectTimeout = 3500
        connection.readTimeout = 4500
        connection.requestMethod = "GET"
        connection.instanceFollowRedirects = true
        connection.useCaches = false
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
        connection.setRequestProperty("Accept", "text/html,application/xhtml+xml")
        try {
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) throw IOException("Search service returned HTTP $responseCode.")
            val html = connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            val document = Jsoup.parse(html)
            document.select(".result").mapNotNull { item ->
                val anchor = item.selectFirst("a.result__a") ?: return@mapNotNull null
                val title = anchor.text().trim()
                val destination = unwrapUrl(anchor.attr("href"))
                if (title.isBlank() || !destination.startsWith("http")) return@mapNotNull null
                val snippet = item.selectFirst(".result__snippet")?.text()?.trim().orEmpty()
                WebResult(title, snippet, destination)
            }.distinctBy { it.url }.take(8)
        } finally {
            connection.disconnect()
        }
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
