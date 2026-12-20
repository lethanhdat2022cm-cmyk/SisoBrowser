package com.siso.browser

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Huấn luyện viên AI (Gemini): cấu hình dùng chung, gọi Gemini, và bám vận tốc để bù độ trễ.
 * Hai luồng độc lập, mỗi luồng một khóa riêng (mỗi khóa có hạn mức riêng): MOVE = hướng đi của địch, SKILL = hướng skill.
 * Chỉ dựa vào ảnh chụp màn hình đang hiển thị: không đọc bộ nhớ game, không can thiệp game.
 */
object Coach {
    // Nếu model bị ngừng, đổi ở đây hoặc lưu "coach_model" trong cấu hình.
    const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
    /** Thử lần lượt khi model đang dùng trả 404 (đã bị ngừng / đổi tên). */
    val FALLBACK_MODELS = listOf("gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-2.5-flash-lite")
    const val MOVE = 0
    const val SKILL = 1

    private fun sp(c: Context) = GameAssist.sp(c)
    private fun prefKey(kind: Int) = if (kind == MOVE) "coach_key_move" else "coach_key_skill"

    fun savedKey(c: Context, kind: Int): String = sp(c).getString(prefKey(kind), "")?.trim().orEmpty()
    fun saveKey(c: Context, kind: Int, k: String) { sp(c).edit().putString(prefKey(kind), k.trim()).apply() }

    private fun legacyKey(c: Context): String = sp(c).getString("coach_key", "")?.trim().orEmpty()

    /** Người dùng đã tự dán khóa của mình (ở bất kỳ ô nào). Khi đó khóa nhúng sẵn bị tắt hoàn toàn. */
    fun hasUserKey(c: Context): Boolean =
        savedKey(c, MOVE).isNotEmpty() || savedKey(c, SKILL).isNotEmpty() || legacyKey(c).isNotEmpty()

    /** Khóa của luồng này: khóa người dùng dán (luồng kia, rồi khóa cũ) luôn thắng; chỉ khi chưa dán gì mới dùng khóa nhúng sẵn. */
    fun key(c: Context, kind: Int): String {
        val own = savedKey(c, kind)
        if (own.isNotEmpty()) return own
        val other = savedKey(c, 1 - kind)
        if (other.isNotEmpty()) return other
        val legacy = legacyKey(c)
        if (legacy.isNotEmpty()) return legacy
        return builtIn(c, kind)
    }

    /** Khóa đóng gói sẵn lúc build cho từng luồng (rơi về khóa chung nếu không đặt riêng). */
    fun embeddedIdx(c: Context): Int = sp(c).getInt("emb_idx", 0).coerceIn(0, EmbeddedKeys.VARIANTS.size - 1)
    fun setEmbeddedIdx(c: Context, i: Int) { sp(c).edit().putInt("emb_idx", i).apply() }

    fun builtIn(c: Context, kind: Int): String =
        EmbeddedKeys.VARIANTS.getOrNull(embeddedIdx(c))
            ?: (if (kind == MOVE) BuildConfig.GEMINI_API_KEY_MOVE else BuildConfig.GEMINI_API_KEY_SKILL)
                .trim().ifEmpty { BuildConfig.GEMINI_API_KEY.trim() }

    /** Đang dùng khóa nhúng sẵn (người dùng chưa dán khóa nào trong app). */
    fun usingEmbedded(c: Context): Boolean = !hasUserKey(c) && EmbeddedKeys.VARIANTS.isNotEmpty()

    fun hasKey(c: Context) = key(c, MOVE).isNotEmpty()
    fun sameKey(c: Context) = key(c, MOVE) == key(c, SKILL)

    /** Model 2.0 / 2.5 Flash / 2.5 Pro đã ngừng: bỏ qua giá trị cũ đã lưu và dùng mặc định. */
    private fun retired(m: String) = m.startsWith("gemini-2.0") || m.startsWith("gemini-1.") ||
        (m.startsWith("gemini-2.5") && !m.contains("lite"))

    fun model(c: Context): String {
        val m = sp(c).getString("coach_model", "")?.trim().orEmpty()
        return if (m.isEmpty() || retired(m)) DEFAULT_MODEL else m
    }

    fun saveModel(c: Context, m: String) { sp(c).edit().putString("coach_model", m).apply() }
}

/** Cổng chụp màn hình dùng chung (Coach + Dự đoán): Android chỉ cho ~1 lần chụp / 333ms trên toàn hệ thống, chụp dày hơn sẽ lỗi (3). */
object ShotGate {
    @Volatile var last = 0L        // lần chụp gần nhất của bất kỳ dịch vụ nào (uptimeMillis)
    @Volatile var coachWant = 0L   // Coach đang tới lượt gọi Gemini: Dự đoán nhường đến mốc này

    const val MIN_GAP = 400L
}

/** Một điểm địch do Dự đoán đang bám (toạ độ 0..1; dx,dy = quãng sẽ đi trong "nhìn trước", cùng đơn vị). Coach dùng để ghi hướng đi chính xác hơn. */
class PredPt(val x: Float, val y: Float, val dx: Float, val dy: Float, val moving: Boolean, val label: String, val t: Long)

object PredShare {
    @Volatile var items: List<PredPt> = emptyList()
}

/**
 * Tính hướng bay của chiêu bằng hình học (đạn bay thẳng):
 *  1) refine: đạn đi theo đường thẳng từ NGƯỜI TUNG tới viên đạn, nên hướng ≈ (đạn − người tung); trộn với hướng Gemini báo để bớt sai.
 *  2) threat: khoảng cách từ người chơi tới ĐƯỜNG THẲNG bay = |D × R| (tích có hướng), vị trí dọc đường = D · R (tích vô hướng).
 *     Trúng khi D · R > 0 (đang bay tới) và |D × R| < bán kính va chạm. Hướng né = phần của R vuông góc với D (đi ra xa đường bay).
 * Mọi toạ độ ở đây là điểm ảnh (cùng tỉ lệ hai trục), D là vector đơn vị.
 */
object SkillMath {
    /** casters: toạ độ chuẩn hoá 0..1; ar = cao/rộng màn hình để đổi về cùng tỉ lệ. Trả về hướng đơn vị (dx, dy). */
    fun refine(sx: Float, sy: Float, dx: Float, dy: Float, casters: List<CoachPt>, name: String, ar: Float): Pair<Float, Float> {
        if (casters.isEmpty()) return Pair(dx, dy)
        val c = (if (name.isNotEmpty()) casters.firstOrNull { it.name == name } else null)
            ?: casters.minByOrNull { hypot(sx - it.x, (sy - it.y) * ar) } ?: return Pair(dx, dy)
        val vx = sx - c.x; val vy = (sy - c.y) * ar
        val n = hypot(vx, vy)
        if (n < 0.05f) return Pair(dx, dy)             // đạn còn dính người tung: hướng suy ra chưa tin được
        val ux = vx / n; val uy = vy / n
        if (dx * ux + dy * uy < 0.77f) return Pair(dx, dy)   // lệch quá ~40°: nhiều khả năng bắt nhầm người tung, giữ hướng Gemini
        val rx = dx + ux; val ry = dy + uy
        val rn = hypot(rx, ry)
        if (rn < 1e-3f) return Pair(dx, dy)
        return Pair(rx / rn, ry / rn)
    }

    /** hit: chiêu đang bay tới và đường bay lướt qua vòng va chạm quanh người chơi. (nx, ny): hướng né (đơn vị, ra xa đường bay). */
    class Threat(val hit: Boolean, val along: Float, val perp: Float, val nx: Float, val ny: Float)

    fun threat(sx: Float, sy: Float, dx: Float, dy: Float, mx: Float, my: Float, rHit: Float, maxAlong: Float): Threat {
        val rx = mx - sx; val ry = my - sy
        val along = dx * rx + dy * ry                      // D · R
        val cross = dx * ry - dy * rx                      // D × R
        val perp = Math.abs(cross)
        val px = rx - dx * along; val py = ry - dy * along // phần của R vuông góc với đường bay
        val pl = hypot(px, py)
        val nx = if (pl > 1e-3f) px / pl else -dy
        val ny = if (pl > 1e-3f) py / pl else dx
        return Threat(along > 0f && along < maxAlong && perp < rHit, along, perp, nx, ny)
    }
}

class GeminiHttpException(val code: Int, msg: String) : Exception(msg)

object GeminiApi {
    private const val MOVE_PROMPT =
        "You analyze a screenshot of a mobile game. Return ONLY JSON: " +
        "{\"me\":{\"x\":n,\"y\":n}|null," +
        "\"enemies\":[{\"x\":n,\"y\":n,\"name\":\"...\",\"bar\":{\"x\":n,\"y\":n}|null}]," +
        "\"marker\":{\"x\":n,\"y\":n}|null}. " +
        "Coordinates are normalized 0..1 (x from left, y from top), at the center of the character's body. " +
        "'me' is the player's own character. " +
        "'enemies' are ONLY characters of the opposing team that are currently visible. NEVER include teammates: " +
        "decide team membership from the game's own team colors (for example health bars or name colors). " +
        "'name' is the nickname text shown above that character's head, copied exactly as displayed; use an empty string if unreadable. " +
        "'bar' is the center of that enemy's own health bar (or team-colored ring) drawn above the character, a flat solid team color; use null if it is not visible. " +
        "'marker' is the objective or waypoint marker if present. " +
        "Ignore the HUD and any arrows drawn by an overlay. Use null or an empty list when not visible."

    private const val SKILL_PROMPT =
        "You analyze a screenshot of a mobile game. Return ONLY JSON: " +
        "{\"skills\":[{\"x\":n,\"y\":n,\"dx\":n,\"dy\":n,\"owner\":\"me\"|\"enemy\",\"name\":\"...\"}]}. " +
        "'skills' are projectiles or skill effects currently in flight. Coordinates are normalized 0..1 (x from left, y from top). " +
        "(dx,dy) is the unit vector of the direction of travel. " +
        "Only include skills cast by the player (owner 'me') or by the opposing team (owner 'enemy'); NEVER include teammates' skills. " +
        "'name' is the nickname of the caster if it is readable on screen, otherwise an empty string. " +
        "Ignore the HUD and any arrows drawn by an overlay. Use an empty list when there are none."

    /** Gọi đồng bộ, phải chạy trên luồng nền. Trả về chuỗi JSON do model sinh ra. */
    fun analyze(c: Context, jpeg: ByteArray, kind: Int): String {
        try {
            return analyzeModels(c, jpeg, kind, Coach.key(c, kind))
        } catch (e: GeminiHttpException) {
            if (e.code != 401 || !Coach.usingEmbedded(c)) throw e
            // khóa nhúng bị từ chối: thử các cách đọc I/l còn lại
            val cur = Coach.embeddedIdx(c)
            var last: GeminiHttpException = e
            for (i in EmbeddedKeys.VARIANTS.indices) {
                if (i == cur) continue
                try {
                    val r = analyzeModels(c, jpeg, kind, EmbeddedKeys.VARIANTS[i])
                    Coach.setEmbeddedIdx(c, i)
                    return r
                } catch (e2: GeminiHttpException) { last = e2; if (e2.code != 401) throw e2 }
            }
            throw last
        }
    }

    private fun analyzeModels(c: Context, jpeg: ByteArray, kind: Int, key: String): String {
        val first = Coach.model(c)
        try {
            return analyzeWith(c, jpeg, kind, first, key)
        } catch (e: GeminiHttpException) {
            // 404 = model đã ngừng; 500/503/504 = model đang quá tải. Cả hai: thử model dự phòng.
            if (e.code != 404 && e.code != 500 && e.code != 503 && e.code != 504) throw e
            var last: GeminiHttpException = e
            for (m in Coach.FALLBACK_MODELS) {
                if (m == first) continue
                try {
                    val r = analyzeWith(c, jpeg, kind, m, key)
                    if (e.code == 404) Coach.saveModel(c, m)   // quá tải chỉ là tạm thời, không đổi model lâu dài
                    return r
                } catch (e2: GeminiHttpException) {
                    last = e2
                    if (e2.code != 404 && e2.code != 500 && e2.code != 503 && e2.code != 504) throw e2
                }
            }
            throw last
        }
    }

    private fun analyzeWith(c: Context, jpeg: ByteArray, kind: Int, model: String, key: String): String {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray()
                .put(JSONObject().put("text", if (kind == Coach.MOVE) MOVE_PROMPT else SKILL_PROMPT))
                .put(JSONObject().put("inline_data", JSONObject()
                    .put("mime_type", "image/jpeg")
                    .put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP)))))))
            .put("generationConfig", JSONObject()
                .put("responseMimeType", "application/json")
                .put("temperature", 0.1))
        val con = url.openConnection() as HttpURLConnection
        try {
            con.requestMethod = "POST"
            con.connectTimeout = 8000
            con.readTimeout = 20000
            con.doOutput = true
            con.setRequestProperty("Content-Type", "application/json")
            con.setRequestProperty("x-goog-api-key", key)
            con.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = con.responseCode
            val text = (if (code in 200..299) con.inputStream else con.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw GeminiHttpException(code, text.take(800))
            val parts = JSONObject(text).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val pt = parts.getJSONObject(i)
                if (!pt.optBoolean("thought", false) && pt.has("text")) sb.append(pt.getString("text"))
            }
            return sb.toString()
        } finally {
            try { con.disconnect() } catch (e: Throwable) { }
        }
    }
}

class CoachPt(val x: Float, val y: Float, val name: String = "")

/**
 * Ảnh chụp bất biến một đối tượng đang bám (toạ độ chuẩn hoá 0..1, thời điểm = lúc CHỤP ảnh).
 * (vx, vy) là vận tốc so với NỀN (đã trừ chuyển động của camera/người chơi), nên chỉ khác 0 khi chính đối tượng di chuyển.
 * state: UNSURE = chưa chắc hướng, STILL = đứng yên, MOVING = chắc chắn đang di chuyển (mới được vẽ mũi tên).
 */
class CoachTrack(
    val x: Float, val y: Float, val t: Long, val vx: Float, val vy: Float, val hits: Int,
    val name: String, val cx: Float, val cy: Float, val state: Int
) {
    /** Vị trí trên màn hình tại now + ahead: bù độ trễ gọi Gemini và bù phần nền đã trượt từ lúc chụp tới giờ. */
    fun at(now: Long, ahead: Long): CoachPt {
        val dt = (now - t + ahead) / 1000f
        return CoachPt(x + vx * dt + (CoachMotion.camX - cx), y + vy * dt + (CoachMotion.camY - cy), name)
    }

    companion object { const val UNSURE = 0; const val STILL = 1; const val MOVING = 2 }
}

class CoachSkill(val x: Float, val y: Float, val dx: Float, val dy: Float, val enemy: Boolean, val name: String)

class CoachSnap(
    val me: CoachTrack? = null,
    val enemies: List<CoachTrack> = emptyList(),
    val marker: CoachPt? = null,
    val capCamX: Float = 0f,
    val capCamY: Float = 0f,
    val skills: List<CoachSkill> = emptyList(),
    val skillsAt: Long = 0L
)

object CoachState {
    @Volatile var snap: CoachSnap = CoachSnap()
    @Volatile var statusMove: String = ""
    @Volatile var statusSkill: String = ""
    val status: String get() = listOf(statusMove, statusSkill).filter { it.isNotEmpty() }.joinToString("  |  ")

    @Synchronized fun setMove(me: CoachTrack?, enemies: List<CoachTrack>, marker: CoachPt?, camX: Float, camY: Float) {
        val o = snap
        snap = CoachSnap(me, enemies, marker, camX, camY, o.skills, o.skillsAt)
    }

    @Synchronized fun setSkills(skills: List<CoachSkill>, at: Long) {
        val o = snap
        snap = CoachSnap(o.me, o.enemies, o.marker, o.capCamX, o.capCamY, skills, at)
    }

    @Synchronized fun clear() {
        snap = CoachSnap(); statusMove = ""; statusSkill = ""
    }
}

/**
 * Ước lượng chuyển động chung của nền giữa hai khung hình liên tiếp (tịnh tiến), để biết phần nào do camera/người chơi di chuyển.
 * camX/camY: tổng độ trượt của nền trên màn hình tính từ lúc bật (đơn vị: bề rộng / chiều cao màn hình).
 * bad: số lần ước lượng không chắc (nền phẳng, camera quay nhanh, cảnh thay đổi mạnh). Giữa hai lần chụp mà bad đổi thì không kết luận hướng.
 */
object CoachMotion {
    private const val GW = 64
    private const val GH = 36
    private const val RX = 10
    private const val RY = 7

    @Volatile var camX = 0f
    @Volatile var camY = 0f
    @Volatile var bad = 0
    private var prev: IntArray? = null

    @Synchronized fun reset() { prev = null; camX = 0f; camY = 0f; bad = 0 }

    /** cur: lưới độ sáng GW x GH của khung hiện tại. */
    @Synchronized fun feed(cur: IntArray) {
        val pv = prev
        prev = cur
        if (pv == null || cur.size != GW * GH || pv.size != cur.size) return
        val x0 = 12; val x1 = 52; val y0 = 8; val y1 = 28      // chỉ so vùng giữa, bỏ rìa nơi hay có nút bấm đứng yên
        var zero = 0
        var best = Int.MAX_VALUE; var bsx = 0; var bsy = 0
        var sum = 0L; var n = 0
        for (sy in -RY..RY) for (sx in -RX..RX) {
            var c = 0
            for (y in y0 until y1) {
                val row = y * GW; val prow = (y - sy) * GW
                for (x in x0 until x1) c += abs(cur[row + x] - pv[prow + x - sx])
            }
            if (sx == 0 && sy == 0) zero = c
            if (c < best) { best = c; bsx = sx; bsy = sy }
            sum += c; n++
        }
        val cnt = ((x1 - x0) * (y1 - y0)).toFloat()
        val zeroMean = zero / cnt
        val bestMean = best / cnt
        val avgMean = sum.toFloat() / n / cnt
        when {
            zeroMean < 3f -> { }   // cảnh gần như đứng yên: nền không dịch
            bestMean < 20f && bestMean < avgMean * 0.6f && abs(bsx) < RX && abs(bsy) < RY -> {
                camX += bsx / GW.toFloat(); camY += bsy / GH.toFloat()
            }
            else -> bad++          // không chắc: không đoán bừa
        }
    }
}

/** Ghép đối tượng giữa các lần nhận diện (ưu tiên cùng tên, rồi điểm gần nhất) và tính vận tốc so với nền. Không còn trên màn hình thì bỏ. */
class CoachTracker(private val maxJump: Float = 0.25f) {
    private class T(var x: Float, var y: Float, var t: Long, var name: String, var cx: Float, var cy: Float, var cbad: Int) {
        var vx = 0f; var vy = 0f; var hits = 1; var sure = 0; var hasV = false
        var state = CoachTrack.UNSURE
    }
    private val list = ArrayList<T>()
    private val moveThr = 0.03f   // bề rộng màn hình / giây, so với nền

    @Synchronized fun clear() = list.clear()

    @Synchronized fun update(points: List<CoachPt>, tCapture: Long, camX: Float, camY: Float, bad: Int, ar: Float): List<CoachTrack> {
        val free = ArrayList(list)
        val next = ArrayList<T>()
        fun dist(t: T, p: CoachPt) = hypot(t.x + (camX - t.cx) - p.x, t.y + (camY - t.cy) - p.y)
        for (p in points) {
            var best: T? = null
            if (p.name.isNotEmpty()) {
                best = free.filter { it.name == p.name }.minByOrNull { dist(it, p) }
                if (best != null && dist(best, p) >= maxJump * 2) best = null
            }
            if (best == null) {
                best = free.minByOrNull { dist(it, p) }
                if (best != null && dist(best, p) >= maxJump) best = null
            }
            if (best != null) {
                free.remove(best)
                val dt = (tCapture - best.t) / 1000f
                if (dt > 0.2f) {
                    // nền ước lượng không chắc giữa hai lần chụp: vẫn tính hướng nhưng chỉ cho ra mũi tên mờ (UNSURE), không tăng độ chắc
                    val reliable = bad == best.cbad
                    // dịch chuyển thật = dịch chuyển trên màn hình trừ phần nền đã trượt
                    val dx = p.x - best.x - (camX - best.cx)
                    val dy = p.y - best.y - (camY - best.cy)
                    val nvx = dx / dt; val nvy = dy / dt
                    val spd = hypot(nvx, nvy * ar)
                    if (spd >= moveThr) {
                        val cons = !best.hasV ||
                            (best.vx * nvx + best.vy * nvy * ar * ar) > 0.3f * hypot(best.vx, best.vy * ar) * spd
                        if (reliable) best.sure = if (cons) best.sure + 1 else 1
                        else if (!cons) best.sure = 0
                        if (best.hasV) { best.vx = best.vx * 0.4f + nvx * 0.6f; best.vy = best.vy * 0.4f + nvy * 0.6f }
                        else { best.vx = nvx; best.vy = nvy }
                        best.hasV = true
                        best.state = if (reliable && best.sure >= 2) CoachTrack.MOVING else CoachTrack.UNSURE
                    } else if (reliable) {
                        best.sure = 0; best.vx = 0f; best.vy = 0f; best.hasV = false
                        best.state = CoachTrack.STILL
                    } else {
                        best.sure = 0; best.vx = 0f; best.vy = 0f; best.hasV = false
                        best.state = CoachTrack.UNSURE
                    }
                    best.hits++
                }
                best.x = p.x; best.y = p.y; best.t = tCapture
                best.cx = camX; best.cy = camY; best.cbad = bad
                if (p.name.isNotEmpty()) best.name = p.name
                next.add(best)
            } else next.add(T(p.x, p.y, tCapture, p.name, camX, camY, bad))
        }
        list.clear(); list.addAll(next)
        return next.map { CoachTrack(it.x, it.y, it.t, it.vx, it.vy, it.hits, it.name, it.cx, it.cy, it.state) }
    }
}
