package com.dailypaper.app.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

@Serializable
data class OpenAlexWorksResponse(
    val results: List<OpenAlexWork> = emptyList()
)

@Serializable
data class OpenAlexWork(
    val ids: OpenAlexIds = OpenAlexIds(),
    @SerialName("cited_by_count") val citedByCount: Int = 0
)

@Serializable
data class OpenAlexIds(
    val arxiv: String? = null
)

class OpenAlexClient(
    private val httpClient: OkHttpClient,
    private val baseUrl: String = "https://api.openalex.org"
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Fetches citation counts for a batch of arXiv IDs (up to 50 per call) using OpenAlex's
     * native `ids.arxiv` filter. Returns a map of canonical arXiv ID -> citation count.
     */
    fun fetchCitationCounts(
        arxivIds: List<String>,
        apiKey: String = ""
    ): Map<String, Int> {
        if (arxivIds.isEmpty()) return emptyMap()
        val filterValues = arxivIds.take(50).joinToString("|") { id ->
            val clean = ArxivClient.normalizeArxivId(id)
            "https://arxiv.org/abs/$clean"
        }
        val encodedFilter = URLEncoder.encode("ids.arxiv:$filterValues", StandardCharsets.UTF_8)
        val keyParam = if (apiKey.isNotBlank()) "&api_key=${URLEncoder.encode(apiKey.trim(), StandardCharsets.UTF_8)}" else ""
        val url = "$baseUrl/works?filter=$encodedFilter&select=ids,cited_by_count&per-page=50$keyParam"

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "DailyPaperAndroid/1.0 (mailto:personal@dailypaper.local)")
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyMap()
                val body = response.body?.string() ?: return emptyMap()
                val parsed = json.decodeFromString<OpenAlexWorksResponse>(body)
                parsed.results.mapNotNull { work ->
                    val rawArxiv = work.ids.arxiv ?: return@mapNotNull null
                    ArxivClient.normalizeArxivId(rawArxiv) to work.citedByCount
                }.toMap()
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }
}
