package com.dailypaper.app.data.remote

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import javax.xml.parsers.DocumentBuilderFactory

data class ArxivPaperMetadata(
    val arxivId: String,
    val title: String,
    val authors: List<String>,
    val abstractText: String,
    val categories: List<String>,
    val publishedDate: String,
    val pdfUrl: String,
    val arxivUrl: String
)

class ArxivClient(
    private val httpClient: OkHttpClient,
    private val baseUrl: String = "https://export.arxiv.org",
    private val pdfBaseUrl: String = "https://arxiv.org",
    private val minIntervalMs: Long = 3_100L
) {
    private val rateLimitMutex = Mutex()
    private var lastRequestAtMs: Long = 0L

    private suspend fun throttle() {
        if (minIntervalMs <= 0L) return
        rateLimitMutex.withLock {
            val now = System.currentTimeMillis()
            val elapsed = now - lastRequestAtMs
            if (elapsed < minIntervalMs) {
                delay(minIntervalMs - elapsed)
            }
            lastRequestAtMs = System.currentTimeMillis()
        }
    }

    suspend fun fetchById(arxivId: String): ArxivPaperMetadata? {
        val cleanId = normalizeArxivId(arxivId)
        val url = "$baseUrl/api/query?id_list=${URLEncoder.encode(cleanId, StandardCharsets.UTF_8)}"
        val xml = executeGet(url) ?: return null
        return parseAtomFeed(xml).firstOrNull()
    }

    suspend fun searchCandidates(
        categories: Set<String>,
        start: Int,
        maxResults: Int = 25,
        sortBy: String = "submittedDate",
        sortOrder: String = "descending"
    ): List<ArxivPaperMetadata> {
        if (categories.isEmpty()) return emptyList()
        val catQuery = categories.joinToString("+OR+") { "cat:$it" }
        val url = "$baseUrl/api/query?search_query=$catQuery&start=$start&max_results=$maxResults&sortBy=$sortBy&sortOrder=$sortOrder"
        val xml = executeGet(url) ?: return emptyList()
        return parseAtomFeed(xml)
    }

    suspend fun downloadPdf(pdfUrl: String, destination: File): Boolean {
        val resolvedUrl = if (pdfUrl.startsWith("http")) pdfUrl else "$pdfBaseUrl/pdf/$pdfUrl"
        throttle()
        val request = Request.Builder()
            .url(resolvedUrl)
            .header("User-Agent", "DailyPaperAndroid/1.0 (personal-reader)")
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return false
                val body = response.body ?: return false
                destination.parentFile?.mkdirs()
                val temp = File(destination.parentFile, "${destination.name}.tmp")
                body.byteStream().use { input ->
                    temp.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                if (temp.length() < 1024L) {
                    temp.delete()
                    return false
                }
                if (destination.exists()) destination.delete()
                temp.renameTo(destination)
            }
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun executeGet(url: String): String? {
        throttle()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "DailyPaperAndroid/1.0 (personal-reader)")
            .build()
        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.string()
            }
        } catch (_: Exception) {
            null
        }
    }

    fun parseAtomFeed(xml: String): List<ArxivPaperMetadata> {
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
            }
            val doc = factory.newDocumentBuilder()
                .parse(ByteArrayInputStream(xml.toByteArray(StandardCharsets.UTF_8)))
            val entries = doc.getElementsByTagNameNS(ATOM_NS, "entry")
            val result = mutableListOf<ArxivPaperMetadata>()

            for (i in 0 until entries.length) {
                val entry = entries.item(i) as? Element ?: continue
                val rawId = childText(entry, "id") ?: continue
                val arxivId = normalizeArxivId(rawId)
                val title = childText(entry, "title")?.replace(Regex("\\s+"), " ")?.trim() ?: continue
                val summary = childText(entry, "summary")?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                val published = childText(entry, "published")?.take(10).orEmpty()

                val authors = mutableListOf<String>()
                val authorNodes = entry.getElementsByTagNameNS(ATOM_NS, "author")
                for (a in 0 until authorNodes.length) {
                    val authorEl = authorNodes.item(a) as? Element ?: continue
                    childText(authorEl, "name")?.trim()?.let { authors.add(it) }
                }

                val categories = mutableListOf<String>()
                val catNodes = entry.getElementsByTagNameNS(ATOM_NS, "category")
                for (c in 0 until catNodes.length) {
                    val catEl = catNodes.item(c) as? Element ?: continue
                    catEl.getAttribute("term").takeIf { it.isNotBlank() }?.let { categories.add(it) }
                }

                var pdfUrl = "$pdfBaseUrl/pdf/$arxivId.pdf"
                val linkNodes = entry.getElementsByTagNameNS(ATOM_NS, "link")
                for (l in 0 until linkNodes.length) {
                    val linkEl = linkNodes.item(l) as? Element ?: continue
                    if (linkEl.getAttribute("title") == "pdf") {
                        linkEl.getAttribute("href").takeIf { it.isNotBlank() }?.let { pdfUrl = it }
                    }
                }

                result.add(
                    ArxivPaperMetadata(
                        arxivId = arxivId,
                        title = title,
                        authors = authors,
                        abstractText = summary,
                        categories = categories,
                        publishedDate = published,
                        pdfUrl = pdfUrl,
                        arxivUrl = "https://arxiv.org/abs/$arxivId"
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun childText(parent: Element, localName: String): String? {
        val nodes = parent.getElementsByTagNameNS(ATOM_NS, localName)
        if (nodes.length == 0) return null
        val node = nodes.item(0)
        return if (node.nodeType == Node.ELEMENT_NODE) node.textContent else null
    }

    companion object {
        private const val ATOM_NS = "http://www.w3.org/2005/Atom"

        fun normalizeArxivId(raw: String): String {
            val afterAbs = raw.substringAfter("/abs/", raw)
            val afterPrefix = afterAbs.substringAfter("arXiv:", afterAbs)
            return afterPrefix.replace(Regex("v\\d+$"), "").trim()
        }
    }
}
