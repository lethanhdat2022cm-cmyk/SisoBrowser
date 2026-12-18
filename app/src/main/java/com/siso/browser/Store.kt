package com.siso.browser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class Store(ctx: Context, name: String) {
    data class Item(val title: String, val url: String)

    private val sp = ctx.getSharedPreferences("store_$name", Context.MODE_PRIVATE)

    fun list(): MutableList<Item> {
        val out = mutableListOf<Item>()
        try {
            val a = JSONArray(sp.getString("items", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Item(o.optString("t"), o.optString("u")))
            }
        } catch (e: Exception) { }
        return out
    }

    private fun save(l: List<Item>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("t", it.title).put("u", it.url)) }
        sp.edit().putString("items", a.toString()).apply()
    }

    fun set(l: List<Item>) = save(l)

    fun has(url: String) = list().any { it.url == url }

    fun add(item: Item, max: Int = 500) {
        val l = list()
        l.removeAll { it.url == item.url }
        l.add(0, item)
        save(l.take(max))
    }

    fun remove(url: String) = save(list().filter { it.url != url })

    fun clear() = sp.edit().clear().apply()
}
