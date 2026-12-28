package ru.qmods.anixq.tv.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountLibraryTest {
    @Test fun migrationRetainsHistoryAndRemovals() {
        val server=JSONObject("""{"v":1,"progress":{"12":{"at":40,"pos":8}},"bookmarks":{"s":{"at":50,"status":null}},"watched":{"2":{"at":9,"eps":["2"]}},"hidden":{"9":90},"prefs":{"at":2,"dubs":["x"],"player":{"at":30,"tapSecs":10}}}""")
        val local=JSONObject("""{"v":1,"progress":{"12":{"at":20,"pos":4},"13":{"at":21,"pos":3}},"bookmarks":{"s":{"at":49,"status":1}},"watched":{"2":{"at":10,"eps":["1","2"]}},"hidden":{"9":80},"prefs":{"at":5,"dubs":["y"],"player":{"at":20,"tapSecs":5}},"remote":{"key":"legacy"},"token":"private"}""")
        val merged=AccountLibrary.merge(server,local)
        assertEquals(8,merged.getJSONObject("progress").getJSONObject("12").getInt("pos"))
        assertTrue(merged.getJSONObject("progress").has("13"))
        assertTrue(merged.getJSONObject("bookmarks").getJSONObject("s").isNull("status"))
        assertEquals(2,merged.getJSONObject("watched").getJSONObject("2").getJSONArray("eps").length())
        assertEquals(90.0,merged.getJSONObject("hidden").getDouble("9"),0.0)
        assertEquals("y",merged.getJSONObject("prefs").getJSONArray("dubs").getString(0))
        assertEquals(10,merged.getJSONObject("prefs").getJSONObject("player").getInt("tapSecs"))
        assertFalse(merged.has("remote")); assertFalse(merged.has("token"))
    }
    @Test fun canonicalIgnoresMapOrder() {
        assertEquals(AccountLibrary.canonical(JSONObject("""{"a":1,"b":2}""")),
                     AccountLibrary.canonical(JSONObject("""{"b":2,"a":1}""")))
    }
    @Test fun equalTimestampConflictConverges() {
        val a=JSONObject("""{"v":1,"progress":{"12":{"at":1,"pos":4}}}""")
        val b=JSONObject("""{"v":1,"progress":{"12":{"at":1,"pos":5}}}""")
        assertEquals(AccountLibrary.canonical(AccountLibrary.merge(a,b)),AccountLibrary.canonical(AccountLibrary.merge(b,a)))
        assertEquals(AccountLibrary.canonical(1),AccountLibrary.canonical(1.0))
    }
    @Test fun nestedCredentialsNeverTransferred() {
        val out=AccountLibrary.clean(JSONObject("""{"v":1,"prefs":{"at":1,"Cookie":"abc","player":{"token":"xyz"}},"lib":{"token":"no"}}"""))
        assertFalse(out.toString().contains("abc")); assertFalse(out.toString().contains("xyz")); assertFalse(out.has("lib"))
    }
}
