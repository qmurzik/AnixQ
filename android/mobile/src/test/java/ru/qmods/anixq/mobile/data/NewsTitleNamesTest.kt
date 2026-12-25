package ru.qmods.anixq.mobile.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NewsTitleNamesTest {
    private fun ref(id: Int, name: String, ru: String?, type: String = "anime") =
        NewsTitleNames.Ref(NewsTitleNames.Key(type, id), name, ru)

    @Test fun exactNamesInSeveralQuoteStyles() {
        val refs = listOf(ref(1,"Spy x Family","Семья шпиона"), ref(2,"Witch Watch","Ведьмнадзор"))
        assertEquals("Анонс «Семья шпиона» и «Ведьмнадзор»",
            NewsTitleNames.headline("Анонс «Spy x Family» и “Witch Watch”", refs))
        assertTrue(NewsTitleNames.exactUntranslated("Анонс «Other»", refs))
        assertFalse(NewsTitleNames.exactUntranslated("Анонс «Spy x Family»", refs))
    }

    @Test fun editorialAliasResolvesToSameCatalogueIdentity() {
        val key = NewsTitleNames.Key("manga", 198870)
        val raw = NewsTitleNames.Ref(key, aliases = listOf("Original Title English Alternative"))
        val catalogue = mapOf(key to NewsTitleNames.Ref(key, "Original Title", "Русское название"))
        val resolved = NewsTitleNames.mergeRefs(listOf(raw), catalogue)
        assertEquals("Манга «Русское название» получит аниме-адаптацию",
            NewsTitleNames.headline("Манга «Original Title English Alternative» получит аниме-адаптацию", resolved))
    }

    @Test fun seasonalSuffixesAndFranchiseReferences() {
        assertEquals("Аниме «Магия вернувшегося должна быть особенной» получит новый сезон",
            NewsTitleNames.headline("Аниме «Kikansha no Mahou wa Tokubetsu desu» получит новый сезон",
                listOf(ref(57612,"Kikansha no Mahou wa Tokubetsu desu 2nd Season","Магия вернувшегося должна быть особенной 2"))))
        assertEquals("Месяц премьеры второй части 2-го сезона аниме «Ао Аси»",
            NewsTitleNames.headline("Месяц премьеры второй части 2-го сезона аниме «Ao Ashi»",
                listOf(ref(65766,"Ao Ashi Season 2 Part 2","Ао Аси 2. Часть 2"),ref(61603,"Ao Ashi Season 2","Ао Аси 2"))))
        assertEquals("Анонсирован новый проект по франшизе «Сила тысячи»",
            NewsTitleNames.headline("Анонсирован новый проект по франшизе «Ikkitousen»",
                listOf(ref(65816,"Ikkitousen: Archetype Advent","Сила тысячи: Пришествие архетипа"),ref(257,"Ikkitousen","Сила тысячи"))))
        assertEquals("Месяц премьеры 2-го сезона «Тёмное собрание»",
            NewsTitleNames.headline("Месяц премьеры 2-го сезона «Dark Gathering»",
                listOf(ref(62865,"Dark Gathering: Kyoto - Shiigyaku Kikyou-hen","Тёмное собрание 2"))))
    }

    @Test fun abbreviatedTitleAndConflict() {
        val headline = "Аниме «Tsuihou sareta Cheat Fuyo Majutsushi wa Kimama na Second Life wo Ouka suru. ....» получит продолжение"
        val titles = listOf(ref(63431,"Tsuihou sareta Cheat Fuyo Majutsushi wa Kimama na Second Life wo Ouka suru. Ore wa Buki","Изгнанный читер-чародей"))
        assertTrue(NewsTitleNames.headline(headline, titles).contains("«Изгнанный читер-чародей»"))
        val conflict = listOf(ref(1,"Same","Первый"),ref(2,"Same","Второй"))
        assertEquals("Анонс «Same»", NewsTitleNames.headline("Анонс «Same»", conflict))
        assertEquals("Анонс «Unknown»", NewsTitleNames.headline("Анонс «Unknown»", titles))
        assertEquals("Изгнанный читер-чародей", NewsTitleNames.related("Анонс «Unknown»", titles))
        assertEquals("Анонс «Уже русский»", NewsTitleNames.headline("Анонс «Уже русский»", titles))
    }
}
