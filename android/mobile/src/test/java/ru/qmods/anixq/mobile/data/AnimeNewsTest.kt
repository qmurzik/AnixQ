package ru.qmods.anixq.mobile.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AnimeNewsTest {
    private val now = AnimeNews.parseMillis("2026-12-25T21:30:00.000+03:00")!!
    private fun topic(head: String, body: String = "", type: String = "Anime") = JSONObject().apply {
        put("id", 101); put("type", "Topics::NewsTopic"); put("topic_title", head)
        put("body", body); put("created_at", "2026-12-25T09:30:00.000+03:00")
        put("linked_type", type); put("linked", JSONObject().apply {
            put("id", 100); put("name", "Example"); put("russian", "Пример")
            put("image", JSONObject().put("preview", "/uploads/poster/animes/100/p.jpeg"))
        })
        put("url", "https://shikimori.one/forum/news/101-example")
    }
    @Test fun allowsRealAnnouncementsAndNames() {
        val row = topic("Аниме «Example» получит продолжение", "[b]Премьера запланирована на 2027 год.[/b]")
        val event = AnimeNews.parseTopic(row, now)!!
        assertEquals(AnimeNews.Kind.ANNOUNCEMENT, event.kind)
        assertTrue(event.headline.contains("Пример"))
        assertTrue(event.detail!!.contains("2027"))
        assertEquals("https://shikimori.io/uploads/poster/animes/100/p.jpeg", event.image)
        assertEquals("https://shikimori.io/forum/news/101-example", event.source)
        assertNotNull(AnimeNews.parseTopic(topic("Анонсирован новый проект по франшизе «Example»"), now))
        assertNotNull(AnimeNews.parseTopic(topic("Манга «Example» получит аниме-адаптацию", "[anime=100]аниме[/anime]", "Manga"), now))
    }
    @Test fun rejectsVisualOnlyAndGeneralGossip() {
        for (head in listOf("Тизер аниме «Example»", "Новый постер аниме «Example»", "Анонсирован трейлер аниме «Example»",
            "Иллюстрация к аниме «Анонс нового сезона»", "Слух: аниме «Example» получит новый сезон",
            "Сэйю аниме «Example» дал интервью")) {
            assertNull(head, AnimeNews.parseTopic(topic(head, "[b]Премьера запланирована на 2027 год.[/b]"), now))
        }
    }
    @Test fun dateWithImageAndRoundupAreSignificant() {
        assertEquals(AnimeNews.Kind.DATE, AnimeNews.parseTopic(topic("Месяц премьеры и постер аниме «Example»"), now)!!.kind)
        assertEquals(AnimeNews.Kind.DATE, AnimeNews.parseTopic(topic("Подробности по франшизе «Example»", "[b]Трансляция начнётся в апреле 2027.[/b]"), now)!!.kind)
        assertEquals(AnimeNews.Kind.DELAY, AnimeNews.parseTopic(topic("Премьера аниме «Example» перенесена"), now)!!.kind)
        assertNull(AnimeNews.parseTopic(topic("Манга «Example» завершится", "", "Manga"), now))
    }
    private fun anime(date: String, status: String, aired: Int, kind: String = "tv") =
        JSONObject().put("id", 100).put("name", "Example").put("kind", kind).put("status", status)
            .put("episodes_aired", aired).put("aired_on", date)
    @Test fun onlyConfirmedRecentPremieres() {
        assertNotNull(AnimeNews.parsePremiere(anime("2026-12-25", "ongoing", 1), now))
        assertNotNull(AnimeNews.parsePremiere(anime("2026-12-23", "released", 0, "movie"), now))
        assertNull(AnimeNews.parsePremiere(anime("2026-12-25", "ongoing", 0), now))
        assertNull(AnimeNews.parsePremiere(anime("2026-12-23", "anons", 0), now))
        assertNull(AnimeNews.parsePremiere(anime("2026-12-26", "ongoing", 1), now))
        assertNull(AnimeNews.parsePremiere(anime("2026-12-01", "ongoing", 1), now))
        assertNull(AnimeNews.parsePremiere(anime("2026-12-23", "released", 1, "music"), now))
    }
    @Test fun deduplicatesStartAndRejectsForeignLinks() {
        val row = topic("Старт показа аниме «Example»").put("url", "https://evil.example/forum/news/101")
        val event = AnimeNews.parseTopic(row, now)!!
        val premiere = AnimeNews.parsePremiere(anime("2026-12-25", "ongoing", 1), now)!!
        assertEquals("https://shikimori.io/forum/news/101", event.source)
        assertEquals(listOf(event), AnimeNews.merge(listOf(event, event, premiere)))
    }
}
