package com.siso.browser

import android.net.Uri

/** Chặn theo dõi: tên miền phân tích/theo dõi và tham số theo dõi trên liên kết. */
object TrackerBlock {
    // Khớp cả tên miền con. Dùng tên miền cụ thể cho dịch vụ có trang quản trị riêng để không làm hỏng chúng.
    private val domains = hashSetOf(
        "google-analytics.com", "googletagmanager.com", "stats.g.doubleclick.net",
        "api.mixpanel.com", "api-js.mixpanel.com", "decide.mixpanel.com", "cdn.mxpnl.com",
        "api.amplitude.com", "api2.amplitude.com", "cdn.amplitude.com",
        "api.segment.io", "cdn.segment.com", "heapanalytics.com",
        "edge.fullstory.com", "rs.fullstory.com", "mouseflow.com", "crazyegg.com", "luckyorange.com",
        "clarity.ms", "hotjar.io", "nr-data.net", "js-agent.newrelic.com",
        "branch.io", "appsflyer.com", "adjust.com", "kochava.com", "singular.net",
        "chartbeat.com", "chartbeat.net", "parsely.com", "comscore.com", "scorecardresearch.com",
        "quantserve.com", "bluekai.com", "krxd.net", "demdex.net", "omtrdc.net", "2o7.net",
        "everesttech.net", "tiqcdn.com", "tealiumiq.com", "mathtag.com", "rlcdn.com", "liadm.com",
        "agkn.com", "tapad.com", "bounceexchange.com", "addthis.com", "sharethis.com",
        "pixel.facebook.com", "an.facebook.com", "static.ads-twitter.com", "ads-twitter.com",
        "analytics.twitter.com", "snap.licdn.com", "px.ads.linkedin.com",
        "analytics.tiktok.com", "ct.pinterest.com", "analytics.yahoo.com", "bat.bing.com",
        "hs-analytics.net", "hsadspixel.net", "mktoresp.com"
    )

    private val params = hashSetOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id", "utm_name",
        "fbclid", "gclid", "gclsrc", "dclid", "wbraid", "gbraid", "msclkid", "yclid", "twclid",
        "ttclid", "li_fat_id", "igshid", "mc_eid", "mc_cid", "_ga", "_gl", "mkt_tok", "vero_id",
        "oly_enc_id", "oly_anon_id", "ref_src", "ref_url", "s_cid"
    )

    fun blocked(host: String): Boolean {
        var h = host.lowercase()
        while (true) {
            if (h in domains) return true
            val i = h.indexOf('.')
            if (i < 0) return false
            h = h.substring(i + 1)
        }
    }

    /** Xoá tham số theo dõi khỏi URL. Trả về chính URL đó nếu không có gì để xoá. */
    fun clean(url: String): String {
        val u = try { Uri.parse(url) } catch (e: Exception) { return url }
        if (!u.isHierarchical || u.encodedQuery.isNullOrEmpty()) return url
        val names = u.queryParameterNames
        if (names.none { it.lowercase() in params }) return url
        val b = u.buildUpon().clearQuery()
        for (n in names) {
            if (n.lowercase() in params) continue
            for (v in u.getQueryParameters(n)) b.appendQueryParameter(n, v)
        }
        return b.build().toString()
    }
}
