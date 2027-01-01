package com.dailypaper.app.data.remote

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test

class RemoteClientsTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `arxivClient parses Atom XML entry accurately`() = runTest {
        val sampleAtom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <id>http://arxiv.org/abs/1706.03762v7</id>
                <published>2017-06-12T17:57:34Z</published>
                <title>Attention Is All
                  You Need</title>
                <summary>The dominant sequence transduction models...</summary>
                <author><name>Ashish Vaswani</name></author>
                <author><name>Noam Shazeer</name></author>
                <link title="pdf" href="http://arxiv.org/pdf/1706.03762v7" rel="related" type="application/pdf"/>
                <category term="cs.CL"/>
                <category term="cs.LG"/>
              </entry>
            </feed>
        """.trimIndent()

        server.enqueue(MockResponse().setBody(sampleAtom).setResponseCode(200))

        val client = ArxivClient(
            httpClient = OkHttpClient(),
            baseUrl = server.url("").toString().trimEnd('/'),
            minIntervalMs = 0L
        )

        val paper = client.fetchById("1706.03762")
        assertNotNull(paper)
        assertEquals("1706.03762", paper!!.arxivId)
        assertEquals("Attention Is All You Need", paper.title)
        assertEquals(listOf("Ashish Vaswani", "Noam Shazeer"), paper.authors)
        assertEquals(listOf("cs.CL", "cs.LG"), paper.categories)
        assertEquals("2017-06-12", paper.publishedDate)
    }

    @Test
    fun `openAlexClient maps ids_arxiv to cited_by_count`() {
        val jsonBody = """
            {
              "results": [
                {
                  "ids": { "arxiv": "https://arxiv.org/abs/1706.03762" },
                  "cited_by_count": 120450
                },
                {
                  "ids": { "arxiv": "https://arxiv.org/abs/1512.03385" },
                  "cited_by_count": 180000
                }
              ]
            }
        """.trimIndent()

        server.enqueue(MockResponse().setBody(jsonBody).setResponseCode(200))

        val client = OpenAlexClient(
            httpClient = OkHttpClient(),
            baseUrl = server.url("").toString().trimEnd('/')
        )

        val counts = client.fetchCitationCounts(listOf("1706.03762", "1512.03385"))
        assertEquals(120450, counts["1706.03762"])
        assertEquals(180000, counts["1512.03385"])
    }
}
