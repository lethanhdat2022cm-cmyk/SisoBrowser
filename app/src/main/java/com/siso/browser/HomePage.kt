package com.siso.browser

object HomePage {
    fun html(dark: Boolean, hasBg: Boolean, ts: Long, engine: String, dials: List<Triple<String, String, String>>, news: Boolean, accent: String): String {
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
        val feed = if (news) {
            val chips = StringBuilder()
            News.CATS.forEachIndexed { i, c -> chips.append("<a onclick=\"loadNews(").append(i).append(")\">").append(c.first).append("</a>") }
            "<div id=\"feed\"><div id=\"tabs\">$chips</div><div id=\"list\"></div></div>"
        } else ""
        return TEMPLATE.replace("%FG%", fg).replace("%FIELD%", field).replace("%SHADE%", shade)
            .replace("%BG%", bg).replace("%SCHEME%", scheme).replace("%ENGINE%", engine).replace("%DIALS%", tiles.toString()).replace("%FEED%", feed).replace("%ACC%", accent).replace("%NEWSJS%", if (news) NEWS_JS else "")
    }


    private const val TEMPLATE = """<!DOCTYPE html><html lang="vi"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><meta name="color-scheme" content="%SCHEME%">
<title>Siso Browser</title><style>
*{box-sizing:border-box;margin:0;padding:0;-webkit-tap-highlight-color:transparent;-webkit-user-select:none;user-select:none;-webkit-touch-callout:none}
input{-webkit-user-select:text;user-select:text}
html,body{min-height:100%;font-family:sans-serif;color:%FG%}
body{background:%BG%;min-height:100vh;display:flex;align-items:center;justify-content:center;padding:24px 24px 96px}
.shade{position:fixed;left:0;top:0;right:0;bottom:0;background:%SHADE%}
.c{position:relative;width:100%;max-width:520px;text-align:center}
.brand{font-size:56px;font-weight:300;letter-spacing:1px;margin-bottom:6px}
.clock{font-size:22px;opacity:.8}
#d{opacity:.75;margin-top:4px;text-transform:capitalize}
form{margin:26px 0 8px;position:relative}
.lens{position:absolute;right:6px;top:6px;width:40px;height:40px;border-radius:50%;display:flex;align-items:center;justify-content:center;font-size:22px;color:%ACC%;text-decoration:none;background:rgba(127,127,127,.15)}
input{width:100%;height:52px;border-radius:26px;border:0;padding:0 56px 0 22px;font-size:16px;background:%FIELD%;color:%FG%;outline:none}
input::placeholder{color:%FG%;opacity:.55}
#sg{display:none;margin:0 0 8px;border-radius:20px;background:%FIELD%;overflow:hidden;text-align:left}
#sg div{display:flex;align-items:center;height:46px;padding:0 6px 0 4px}
#sg b{width:36px;text-align:center;font-weight:400;opacity:.7;flex:none}
#sg span{flex:1;min-width:0;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;font-size:15px}
#sg em{display:block;font-style:normal;font-size:11.5px;opacity:.6;overflow:hidden;text-overflow:ellipsis}
.on .grid,.on #feed{display:none}
.grid{display:grid;grid-template-columns:repeat(4,1fr);gap:14px;margin-top:28px}
.grid a{display:flex;flex-direction:column;align-items:center;text-decoration:none;color:%FG%;font-size:12px}
.grid i{width:56px;height:56px;border-radius:50%;background:%FIELD%;display:flex;align-items:center;justify-content:center;font-style:normal;font-size:26px;margin-bottom:7px;overflow:hidden}
.grid i img{width:100%;height:100%;object-fit:cover;transform:scale(1.2);pointer-events:none}
#feed{margin-top:26px;border-radius:24px;background:%FIELD%;padding:14px 0 4px;text-align:left}
#tabs{display:flex;gap:8px;overflow-x:auto;padding:0 14px 12px;scrollbar-width:none}
#tabs::-webkit-scrollbar{display:none}
#tabs a{flex:none;padding:9px 16px;border-radius:20px;font-size:14px;font-weight:600;background:rgba(127,127,127,.18)}
#tabs a.sel{background:%ACC%;color:#fff}
.n{display:block;padding:14px;color:%FG%;text-decoration:none;border-top:1px solid rgba(127,127,127,.2)}
.n h3{font-size:16px;font-weight:500;line-height:1.4}
.n small{display:block;margin-top:6px;font-size:12px;opacity:.65}
.n.big img{width:100%;aspect-ratio:16/9;object-fit:cover;border-radius:16px;display:block;margin-bottom:10px;background:rgba(127,127,127,.18)}
.n.row{display:flex;gap:12px;align-items:flex-start}
.n.row div{flex:1;min-width:0}
.n.row img{width:96px;height:72px;object-fit:cover;border-radius:12px;flex:none;background:rgba(127,127,127,.18)}
.msg{padding:18px 14px;text-align:center;opacity:.7;font-size:14px}
.qb{position:fixed;left:0;right:0;bottom:0;display:flex;justify-content:center;gap:12px;padding:10px 16px calc(12px + env(safe-area-inset-bottom,0px));pointer-events:none}
.qb a{pointer-events:auto;display:flex;align-items:center;gap:8px;height:46px;padding:0 22px;border-radius:23px;background:%FIELD%;color:%FG%;text-decoration:none;font-size:14.5px;font-weight:600;-webkit-backdrop-filter:blur(10px);backdrop-filter:blur(10px)}
.qb a b{color:%ACC%;font-size:17px;font-weight:700}
.qb a:active{opacity:.6}
body.sgo .qb{display:none}
</style></head><body><div class="shade"></div><div class="c">
<div class="brand">Siso</div><div class="clock" id="t"></div><div id="d"></div>
<form onsubmit="go();return false"><input id="q" type="search" oninput="ask()" placeholder="Tìm bằng %ENGINE% hoặc nhập địa chỉ" autocomplete="off"><a class="lens" href="https://siso.home/lens" aria-label="Tìm bằng ảnh">&#9678;</a></form>
<div id="sg"></div>
<div class="grid">%DIALS%
</div>%FEED%</div>
<div class="qb"><a href="https://siso.home/files"><b>&#9635;</b>Tệp</a><a href="https://siso.home/game"><b>&#9654;</b>Game mode</a></div>
<script>function p(n){return n<10?'0'+n:n}
function tick(){var n=new Date();document.getElementById('t').textContent=p(n.getHours())+':'+p(n.getMinutes());document.getElementById('d').textContent=n.toLocaleDateString('vi-VN',{weekday:'long',day:'numeric',month:'long'})}
tick();setInterval(tick,10000);
var lp=0,tm=0;function dn(i){tm=setTimeout(function(){lp=1;tm=0;location.href='https://siso.home/del?i='+i},650)}function up(){if(tm){clearTimeout(tm);tm=0}}
function go(){var q=document.getElementById('q').value;if(q)location.href='https://siso.home/go?q='+encodeURIComponent(q)}
var sq=0,sgT=0,sgEl=document.getElementById('sg'),box=document.querySelector('.c');
function hideSg(){sgEl.style.display='none';sgEl.textContent='';box.className='c';document.body.className=''}
function ask(){var v=document.getElementById('q').value.trim();clearTimeout(sgT);sq++;if(!v){hideSg();return}var n=sq;sgT=setTimeout(function(){try{Siso.suggest(v,n)}catch(x){}},120)}
function pick(t){location.href='https://siso.home/go?q='+encodeURIComponent(t)}
window.__sg=function(n,a){if(n!==sq)return;sgEl.textContent='';if(!a||!a.length){hideSg();return}
a.forEach(function(s){var r=document.createElement('div'),i=document.createElement('b'),t=document.createElement('span');
i.textContent=s.k==1?'\u21BA':s.k==2?'\u2605':'\u2315';t.textContent=s.t;
if(s.u){var e=document.createElement('em');e.textContent=s.u.replace(/^https?:\/\/(www\.)?/,'');t.appendChild(e)}
r.appendChild(i);r.appendChild(t);var tg=s.u||s.t;r.onclick=function(){pick(tg)};sgEl.appendChild(r)});
sgEl.style.display='block';box.className='c on';document.body.className='sgo'};
%NEWSJS%</script></body></html>"""

    private const val NEWS_JS = """
var cat=0,nq=0;
function msg(l,t,f){var d=document.createElement('div');d.className='msg';d.textContent=t;if(f)d.onclick=f;l.appendChild(d)}
function loadNews(i){cat=i;nq++;var n=nq,t=document.querySelectorAll('#tabs a'),l=document.getElementById('list');
for(var k=0;k<t.length;k++)t[k].className=k==i?'sel':'';
l.textContent='';msg(l,'Đang tải tin tức...');try{Siso.news(i,n)}catch(x){l.textContent='';msg(l,'Không tải được tin')}}
window.__news=function(n,a){if(n!==nq)return;var l=document.getElementById('list');l.textContent='';
if(!a||!a.length){msg(l,'Không tải được tin. Chạm để thử lại',function(){loadNews(cat)});return}
a.forEach(function(s,k){var e=document.createElement('a');e.href=s.u;
var h=document.createElement('h3');h.textContent=s.t;var m=document.createElement('small');m.textContent=s.s;
function img(){var im=document.createElement('img');im.src=s.i;im.loading='lazy';im.referrerPolicy='no-referrer';im.onerror=function(){im.style.display='none'};return im}
if(k==0&&s.i){e.className='n big';e.appendChild(img());e.appendChild(h);e.appendChild(m)}
else if(s.i){e.className='n row';var d=document.createElement('div');d.appendChild(h);d.appendChild(m);e.appendChild(d);e.appendChild(img())}
else{e.className='n';e.appendChild(h);e.appendChild(m)}
l.appendChild(e)})};
loadNews(0);
"""
}
