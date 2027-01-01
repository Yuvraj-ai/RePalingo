package com.dailypaper.app.data.remote

import com.dailypaper.app.data.local.PaperEntity
import com.dailypaper.app.data.local.PdfStorage
import com.dailypaper.app.data.local.UserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.max
import kotlin.random.Random

sealed class PaperSelectionResult {
    data class Success(val paper: PaperEntity, val fromFallback: Boolean) : PaperSelectionResult()
    data class Failure(val reason: String) : PaperSelectionResult()
}

class PaperSelector(
    private val arxivClient: ArxivClient,
    private val openAlexClient: OpenAlexClient,
    private val pdfStorage: PdfStorage,
    private val random: Random = Random.Default
) {
    suspend fun selectAndDownloadPaper(
        prefs: UserPreferences,
        seenIds: Set<String>,
        effectiveApiKey: String
    ): PaperSelectionResult = withContext(Dispatchers.IO) {
        val preferRecent = random.nextBoolean()
        val candidate = trySelectFromArxivAndOpenAlex(
            prefs = prefs,
            seenIds = seenIds,
            preferRecent = preferRecent,
            apiKey = effectiveApiKey
        ) ?: trySelectFromFallback(
            prefs = prefs,
            seenIds = seenIds,
            apiKey = effectiveApiKey
        )

        if (candidate == null) {
            return@withContext PaperSelectionResult.Failure(
                "Could not find an unseen paper matching your topics. Check your internet connection or adjust minimum citations."
            )
        }

        val pdfFile = pdfStorage.pdfFileFor(candidate.arxivId)
        val downloaded = if (pdfStorage.hasPdf(candidate.arxivId)) {
            true
        } else {
            arxivClient.downloadPdf(candidate.pdfUrl, pdfFile)
        }

        if (!downloaded) {
            return@withContext PaperSelectionResult.Failure(
                "Failed to download PDF from arXiv. Will retry when online."
            )
        }

        PaperSelectionResult.Success(candidate, fromFallback = false)
    }

    private suspend fun trySelectFromArxivAndOpenAlex(
        prefs: UserPreferences,
        seenIds: Set<String>,
        preferRecent: Boolean,
        apiKey: String
    ): PaperEntity? {
        val startOffset = if (preferRecent) {
            random.nextInt(0, 60)
        } else {
            random.nextInt(80, 1500)
        }
        val sortBy = if (preferRecent) "submittedDate" else "relevance"

        val candidates = arxivClient.searchCandidates(
            categories = prefs.enabledCategories,
            start = startOffset,
            maxResults = 25,
            sortBy = sortBy,
            sortOrder = "descending"
        ).filter { it.arxivId !in seenIds }

        if (candidates.isEmpty()) return null

        val citations = openAlexClient.fetchCitationCounts(
            arxivIds = candidates.map { it.arxivId },
            apiKey = apiKey
        )

        if (citations.isEmpty()) {
            // OpenAlex unavailable or rate-limited -> fall back to curated list
            return null
        }

        val recentCutoffYear = LocalDate.now().year - 2
        val passing = candidates.filter { meta ->
            val count = citations[meta.arxivId] ?: 0
            val pubYear = meta.publishedDate.take(4).toIntOrNull() ?: 0
            val threshold = if (pubYear >= recentCutoffYear) {
                max(10, prefs.minCitations / 4)
            } else {
                prefs.minCitations
            }
            count >= threshold
        }

        val chosen = passing.randomOrNull(random) ?: return null
        val citationCount = citations[chosen.arxivId] ?: 0
        return chosen.toEntity(citationCount)
    }

    private suspend fun trySelectFromFallback(
        prefs: UserPreferences,
        seenIds: Set<String>,
        apiKey: String
    ): PaperEntity? {
        val unseen = FallbackPapers.LIST.filter { it.arxivId !in seenIds }
        if (unseen.isEmpty()) return null

        val matchingTopics = unseen.filter { fp ->
            fp.categories.any { it in prefs.enabledCategories } &&
                fp.approxCitations >= prefs.minCitations
        }
        val pool = matchingTopics.ifEmpty {
            unseen.filter { it.approxCitations >= prefs.minCitations }.ifEmpty { unseen }
        }
        val picked = pool.random(random)

        val liveMeta = arxivClient.fetchById(picked.arxivId) ?: return null
        val liveCitations = openAlexClient.fetchCitationCounts(listOf(picked.arxivId), apiKey)[picked.arxivId]
            ?: picked.approxCitations
        return liveMeta.toEntity(liveCitations)
    }

    private fun ArxivPaperMetadata.toEntity(citationCount: Int): PaperEntity = PaperEntity(
        arxivId = arxivId,
        title = title,
        authors = authors.joinToString(", "),
        abstractText = abstractText,
        categories = categories.joinToString(", "),
        publishedDate = publishedDate,
        citationCount = citationCount,
        pdfUrl = pdfUrl,
        arxivUrl = arxivUrl
    )
}
