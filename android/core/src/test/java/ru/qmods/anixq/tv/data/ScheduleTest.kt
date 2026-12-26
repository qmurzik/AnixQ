package ru.qmods.anixq.tv.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class ScheduleTest {
    private val sample = """[
       {"next_episode":2,"next_episode_at":"2026-12-27T09:00:00.000+03:00","anime":{"id":12,"name":"First","russian":"Первый","image":{"preview":"/uploads/poster/12.jpg"},"score":"7.9"}},
       null,
       {"next_episode":5,"next_episode_at":"bad","anime":{"id":99}},
       {"next_episode":3,"next_episode_at":"2026-12-27T06:00:00Z","anime":{"id":13,"name":"Second"}},
       {"next_episode":3,"next_episode_at":"2026-12-27T06:00:00.0Z","anime":{"id":13,"name":"Second"}}
    ]"""

    @Test fun decodeAcceptsActualPosterPathsAndIsoTimestampVariants() {
        val rows = Schedule.decodeCalendar(sample)
        assertEquals(2, rows.size)
        assertEquals(rows[0].at, rows[1].at)
        assertEquals("Первый", rows[0].title)
        assertEquals("https://shikimori.io/uploads/poster/12.jpg", rows[0].image)
        assertEquals("Second", rows[1].title)
        assertEquals(3, rows[1].episode)
    }

    @Test fun actualEmptyArrayIsNotAnErrorButBrokenSchemaIs() {
        assertTrue(Schedule.decodeCalendar("[]").isEmpty())
        assertThrows(java.io.IOException::class.java) { Schedule.decodeCalendar("[{}]") }
    }

    @Test fun httpFailureIsNotParsedAsAnEmptyCalendar() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503).setBody("[]"))
            server.start()
            val failure = runCatching { Schedule.fetchCalendar(OkHttpClient(), server.url("/api/calendar").toString()) }.exceptionOrNull()
            assertNotNull(failure)
            assertTrue(failure?.message.orEmpty().contains("503"))
            val request = server.takeRequest()
            assertEquals("application/json", request.getHeader("Accept"))
            assertEquals("/api/calendar", request.path)
            server.enqueue(MockResponse().setBody(sample))
            val items = Schedule.fetchCalendar(OkHttpClient(), server.url("/api/calendar").toString())
            assertEquals(2, items.size)
        }
    }
}
