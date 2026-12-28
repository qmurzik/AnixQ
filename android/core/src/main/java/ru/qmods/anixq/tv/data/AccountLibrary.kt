package ru.qmods.anixq.tv.data

import org.json.JSONArray
import org.json.JSONObject

/** Gist v1 migration + CAS conflict merge. Credentials and legacy relay keys never enter the new API. */
internal object AccountLibrary {
    private val names = listOf("titles", "progress", "watched", "bookmarks", "hidden", "prefs")
    private val forbidden = setOf("token", "refresh", "password", "cookie", "cookies", "csrf", "authorization", "secret", "key")
    private fun scrub(v: Any?): Any? = when (v) {
        is JSONObject -> JSONObject().apply {
            v.keys().forEach { k -> if (k.lowercase() !in forbidden) put(k, scrub(v.opt(k))) }
        }
        is JSONArray -> JSONArray().apply { for (i in 0 until v.length()) put(scrub(v.opt(i))) }
        else -> v
    }
    fun clean(d: JSONObject): JSONObject = JSONObject().put("v", 1).apply {
        names.forEach { k -> put(k, scrub(d.optJSONObject(k) ?: JSONObject())) }
    }
    private fun byTimestamp(a: Any?, b: Any?): Any? {
        if (a !is JSONObject) return b
        if (b !is JSONObject) return a
        val ta=a.optDouble("at",0.0);val tb=b.optDouble("at",0.0)
        // Equal timestamps must converge rather than repeatedly flip on different devices.
        return when { tb>ta->b;ta>tb->a;canonical(b)>canonical(a)->b;else->a }

    }
    private fun union(a: JSONObject, b: JSONObject, combine: (Any?, Any?) -> Any?): JSONObject =
        JSONObject().apply { (a.keys().asSequence().toSet() + b.keys().asSequence().toSet()).sorted().forEach { put(it, combine(a.opt(it), b.opt(it))) } }
    fun merge(remote: JSONObject, local: JSONObject): JSONObject {
        val a = clean(remote); val b = clean(local)
        fun map(k: String) = a.getJSONObject(k) to b.getJSONObject(k)
        return JSONObject().put("v", 1).apply {
            map("titles").let { (x,y) -> put("titles", union(x,y) { u,v -> if(u==null) v else if(v==null) u else if(canonical(v)>canonical(u)) v else u }) }
            for (k in listOf("progress","bookmarks")) map(k).let { (x,y) -> put(k, union(x,y,::byTimestamp)) }
            map("hidden").let { (x,y) ->
                put("hidden", union(x,y) { u,v -> maxOf((u as? Number)?.toDouble() ?: 0.0, (v as? Number)?.toDouble() ?: 0.0) })
            }
            map("watched").let { (x,y) ->
                put("watched", union(x,y) { u,v ->
                    val first = u as? JSONObject; val second = v as? JSONObject
                    val episodes = linkedSetOf<String>()
                    listOfNotNull(first,second).forEach { item ->
                        val list = item.optJSONArray("eps") ?: JSONArray()
                        for (i in 0 until list.length()) episodes.add(list.optString(i))
                    }
                    JSONObject().put("eps",JSONArray(episodes.sorted())).put("at",maxOf(first?.optDouble("at",0.0) ?: 0.0, second?.optDouble("at",0.0) ?: 0.0))
                })
            }
            map("prefs").let { (x,y) ->
                val selected = JSONObject((byTimestamp(x,y) as JSONObject).toString())
                byTimestamp(x.optJSONObject("player"),y.optJSONObject("player"))?.let { selected.put("player",it) }
                put("prefs",selected)
            }
        }
    }
    /** JSONObject key ordering is not significant. Normalise JSON for no-op write detection. */
    fun canonical(v: Any?): String = when(v) {
        is JSONObject -> v.keys().asSequence().sorted().joinToString(prefix="{", postfix="}", separator=",") { JSONObject.quote(it)+":"+canonical(v.opt(it)) }
        is JSONArray -> (0 until v.length()).joinToString(prefix="[",postfix="]",separator=",") { canonical(v.opt(it)) }
        is String -> JSONObject.quote(v)
        is Number -> runCatching { java.math.BigDecimal(v.toString()).stripTrailingZeros().toPlainString() }.getOrDefault(v.toString())
        null, JSONObject.NULL -> "null"
        else -> v.toString()
    }
}
