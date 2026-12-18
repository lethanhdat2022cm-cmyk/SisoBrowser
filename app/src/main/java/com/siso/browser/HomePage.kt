package com.siso.browser

object HomePage {
    fun html(dark: Boolean, hasBg: Boolean, ts: Long, engine: String, dials: List<Triple<String, String, String>>): String {
        val tiles = StringBuilder()
        dials.forEachIndexed { i, d ->
            fun esc(x: String) = x.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
            tiles.append("<a href=\"").append(esc(d.third)).append("\" ontouchstart=\"dn(").append(i).append(")\" ontouchend=\"up()\" ontouchmove=\"up()\" onclick=\"if(lp){lp=0;return false}\"><i>").append(if (d.third.contains("soitrangstore.netlify.app")) "<img src=\"https://siso.home/logo\" alt=\"\">" else esc(d.first)).append("</i>").append(esc(d.second)).append("</a>")
        }
        tiles.append("<a href=\"https://siso.home/add\"><i>＋</i>Thêm</a>")
        val fg = if (hasBg) "#ffffff" else if (dark) "#E8ECF5" else "#1B2030"
        val field = if (hasBg) "rgba(0,0,0,.42)" else if (dark) "rgba(255,255,255,.12)" else "#F1F3F4"
        val shade = if (hasBg) "rgba(0,0,0,.30)" else "transparent"
        val bg = if (hasBg) "url(https://siso.home/bg?t=$ts) center/cover no-repeat fixed #0E1220"
        else if (dark) "#000000" else "#FFFFFF"
        val scheme = if (dark || hasBg) "dark" else "light"
        return TEMPLATE.replace("%FG%", fg).replace("%FIELD%", field).replace("%SHADE%", shade)
            .replace("%BG%", bg).replace("%SCHEME%", scheme).replace("%ENGINE%", engine).replace("%DIALS%", tiles.toString())
    }


    private const val TEMPLATE = """<!DOCTYPE html><html lang="vi"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><meta name="color-scheme" content="%SCHEME%">
<title>Siso Browser</title><style>
*{box-sizing:border-box;margin:0;padding:0;-webkit-tap-highlight-color:transparent;-webkit-user-select:none;user-select:none;-webkit-touch-callout:none}
input{-webkit-user-select:text;user-select:text}
html,body{min-height:100%;font-family:sans-serif;color:%FG%}
body{background:%BG%;min-height:100vh;display:flex;align-items:center;justify-content:center;padding:24px}
.shade{position:fixed;left:0;top:0;right:0;bottom:0;background:%SHADE%}
.c{position:relative;width:100%;max-width:520px;text-align:center}
.brand{font-size:56px;font-weight:300;letter-spacing:1px;margin-bottom:6px}
.clock{font-size:22px;opacity:.8}
#d{opacity:.75;margin-top:4px;text-transform:capitalize}
form{margin:26px 0 8px}
input{width:100%;height:52px;border-radius:26px;border:0;padding:0 22px;font-size:16px;background:%FIELD%;color:%FG%;outline:none}
input::placeholder{color:%FG%;opacity:.55}
.grid{display:grid;grid-template-columns:repeat(4,1fr);gap:14px;margin-top:28px}
.grid a{display:flex;flex-direction:column;align-items:center;text-decoration:none;color:%FG%;font-size:12px}
.grid i{width:56px;height:56px;border-radius:50%;background:%FIELD%;display:flex;align-items:center;justify-content:center;font-style:normal;font-size:26px;margin-bottom:7px;overflow:hidden}
.grid i img{width:100%;height:100%;object-fit:cover;transform:scale(1.2);pointer-events:none}
</style></head><body><div class="shade"></div><div class="c">
<div class="brand">Siso</div><div class="clock" id="t"></div><div id="d"></div>
<form onsubmit="go();return false"><input id="q" type="search" placeholder="Tìm bằng %ENGINE% hoặc nhập địa chỉ" autocomplete="off"></form>
<div class="grid">%DIALS%
</div></div>
<script>function p(n){return n<10?'0'+n:n}
function tick(){var n=new Date();document.getElementById('t').textContent=p(n.getHours())+':'+p(n.getMinutes());document.getElementById('d').textContent=n.toLocaleDateString('vi-VN',{weekday:'long',day:'numeric',month:'long'})}
tick();setInterval(tick,10000);
var lp=0,tm=0;function dn(i){tm=setTimeout(function(){lp=1;tm=0;location.href='https://siso.home/del?i='+i},650)}function up(){if(tm){clearTimeout(tm);tm=0}}
function go(){var q=document.getElementById('q').value;if(q)location.href='https://siso.home/go?q='+encodeURIComponent(q)}</script></body></html>"""
}
