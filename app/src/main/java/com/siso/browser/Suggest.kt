package com.siso.browser

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Lấy gợi ý từ khoá từ công cụ tìm kiếm đang chọn (định dạng OpenSearch: [truy_vấn, [gợi_ý…]]). */
object Suggest {
    private fun endpoint(engine: String, q: String): String {
        val e = URLEncoder.encode(q, "UTF-8")
        return when (engine) {
            "Bing" -> "https://api.bing.com/osjson.aspx?query=$e"
            "DuckDuckGo" -> "https://duckduckgo.com/ac/?type=list&q=$e"
            // Google và Cốc Cốc đều dùng nguồn gợi ý của Google
            else -> "https://suggestqueries.google.com/complete/search?client=firefox&hl=vi&q=$e"
        }
    }

    /** Chạy trên luồng nền. Trả về danh sách rỗng nếu lỗi hoặc quá chậm. */
    fun remote(engine: String, q: String): List<String> {
        var c: HttpURLConnection? = null
        return try {
            c = URL(endpoint(engine, q)).openConnection() as HttpURLConnection
            c.connectTimeout = 2000
            c.readTimeout = 2000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36")
            if (c.responseCode != 200) return emptyList()
            val text = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONArray(text).getJSONArray(1)
            val out = ArrayList<String>()
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) out.add(s)
            }
            out
        } catch (e: Exception) {
            emptyList()
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }
}
