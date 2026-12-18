package com.siso.browser

import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale

/** Tin tức cho trang bắt đầu, lấy từ RSS công khai của VnExpress. Không cần máy chủ hay khoá API. */
object News {
    val CATS = listOf(
        "Dành cho bạn" to "https://vnexpress.net/rss/tin-moi-nhat.rss",
        "Thời sự" to "https://vnexpress.net/rss/thoi-su.rss",
        "Thế giới" to "https://vnexpress.net/rss/the-gioi.rss",
        "Kinh doanh" to "https://vnexpress.net/rss/kinh-doanh.rss",
        "Thể thao" to "https://vnexpress.net/rss/the-thao.rss",
        "Giải trí" to "https://vnexpress.net/rss/giai-tri.rss",
        "Công nghệ" to "https://vnexpress.net/rss/khoa-hoc-cong-nghe.rss",
        "Sức khỏe" to "https://vnexpress.net/rss/suc-khoe.rss"
    )

    private val IMG = Regex("<img[^>]+src=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)

    private fun ago(ms: Long): String {
        val m = (System.currentTimeMillis() - ms) / 60000
        return when {
            m < 1 -> "Vừa xong"
            m < 60 -> "$m phút trước"
            m < 1440 -> "${m / 60} giờ trước"
            else -> "${m / 1440} ngày trước"
        }
    }

    private fun https(u: String): String = if (u.startsWith("http://")) "https://" + u.removePrefix("http://") else u

    /** Chạy trên luồng nền. Trả về mảng rỗng nếu lỗi. Mỗi tin: t (tiêu đề), u (liên kết), i (ảnh), s (nguồn và thời gian). */
    fun fetch(index: Int): JSONArray {
        val out = JSONArray()
        var c: HttpURLConnection? = null
        try {
            c = URL(CATS[index.coerceIn(0, CATS.size - 1)].second).openConnection() as HttpURLConnection
            c.connectTimeout = 4000
            c.readTimeout = 4000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36")
            if (c.responseCode != 200) return out
            val p = Xml.newPullParser()
            p.setInput(c.inputStream, null)
            val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US)
            var inItem = false
            var title = ""; var link = ""; var img = ""; var date = 0L
            var ev = p.eventType
            while (ev != XmlPullParser.END_DOCUMENT && out.length() < 20) {
                if (ev == XmlPullParser.START_TAG) {
                    when (p.name) {
                        "item" -> { inItem = true; title = ""; link = ""; img = ""; date = 0L }
                        "title" -> if (inItem) title = p.nextText().trim()
                        "link" -> if (inItem) link = p.nextText().trim()
                        "pubDate" -> if (inItem) date = try { fmt.parse(p.nextText().trim())?.time ?: 0L } catch (e: Exception) { 0L }
                        "enclosure", "media:content" -> if (inItem && img.isEmpty()) img = p.getAttributeValue(null, "url") ?: ""
                        "description" -> if (inItem) {
                            val d = p.nextText()
                            if (img.isEmpty()) img = IMG.find(d)?.groupValues?.get(1) ?: ""
                        }
                    }
                } else if (ev == XmlPullParser.END_TAG && p.name == "item") {
                    inItem = false
                    val l = https(link)
                    if (title.isNotEmpty() && l.startsWith("https://")) {
                        val host = (try { java.net.URI(l).host } catch (e: Exception) { null } ?: "").removePrefix("www.")
                        val im = https(img)
                        out.put(JSONObject()
                            .put("t", title)
                            .put("u", l)
                            .put("i", if (im.startsWith("https://")) im else "")
                            .put("s", if (date > 0) "$host • ${ago(date)}" else host))
                    }
                }
                ev = p.next()
            }
        } catch (e: Exception) {
            // lỗi mạng hoặc XML hỏng: trả về những gì đã đọc được
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
        return out
    }
}
