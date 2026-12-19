package com.siso.browser

object AdBlock {
    private val domains = hashSetOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
        "googletagservices.com", "adservice.google.com", "2mdn.net", "adnxs.com", "adsrvr.org",
        "advertising.com", "taboola.com", "outbrain.com", "criteo.com", "criteo.net",
        "rubiconproject.com", "pubmatic.com", "openx.net", "casalemedia.com", "amazon-adsystem.com",
        "moatads.com", "scorecardresearch.com", "quantserve.com", "adform.net", "smartadserver.com",
        "teads.tv", "yieldmo.com", "sharethrough.com", "contextweb.com", "bidswitch.net",
        "adcolony.com", "applovin.com", "mopub.com", "inmobi.com", "popads.net", "popcash.net",
        "propellerads.com", "exoclick.com", "juicyads.com", "trafficjunky.net", "adsterra.com",
        "revcontent.com", "mgid.com", "zedo.com", "adroll.com", "hotjar.com", "ads.yahoo.com",
        "adtima.vn", "admicro.vn", "eclick.vn"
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

    const val CSS_JS = """(function(){var s=document.createElement('style');s.setAttribute('data-siso','1');s.textContent='.adsbygoogle,ins.adsbygoogle,[id^="google_ads_"],[id^="div-gpt-ad"],iframe[src*="doubleclick.net"],iframe[src*="googlesyndication"],.ad-banner,.ads-banner,.advertisement,[class*="adsbox"],[id*="ad-container"],#onetrust-banner-sdk,#CybotCookiebotDialog,.cookie-banner,.cookie-consent,.cc-window,[id*="cookie-banner"],[class*="cookie-notice"],[id*="cookieconsent"]{display:none!important}';(document.head||document.documentElement).appendChild(s);})();"""
}
