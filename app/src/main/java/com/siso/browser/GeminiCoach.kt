package com.siso.browser

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.hypot

/**
 * Huấn luyện viên AI (Gemini): cấu hình dùng chung, gọi Gemini, và bám vận tốc để bù độ trễ.
 * Hai luồng độc lập, mỗi luồng một khóa riêng (mỗi khóa có hạn mức riêng): MOVE = hướng đi của địch, SKILL = hướng skill.
 * Chỉ dựa vào ảnh chụp màn hình đang hiển thị: không đọc bộ nhớ game, không can thiệp game.
 */
object Coach {
    // Nếu model bị ngừng, đổi ở đây hoặc lưu "coach_model" trong cấu hình.
    const val DEFAULT_MODEL = "gemini-2.5-flash"
    const val MOVE = 0
    const val SKILL = 1

    private fun sp(c: Context) = GameAssist.sp(c)
    private fun prefKey(kind: Int) = if (kind == MOVE) "coach_key_move" else "coach_key_skill"

    fun savedKey(c: Context, kind: Int): String = sp(c).getString(prefKey(kind), "")?.trim().orEmpty()
    fun saveKey(c: Context, kind: Int, k: String) { sp(c).edit().putString(prefKey(kind), k.trim()).apply() }

    /** Khóa của luồng này; trống thì dùng khóa của luồng kia, rồi tới khóa đóng gói sẵn lúc build (nếu có). */
    fun key(c: Context, kind: Int): String {
        val own = savedKey(c, kind)
        if (own.isNotEmpty()) return own
        val other = savedKey(c, 1 - kind)
        if (other.isNotEmpty()) return other
        val legacy = sp(c).getString("coach_key", "")?.trim().orEmpty()
        if (legacy.isNotEmpty()) return legacy
        return BuildConfig.GEMINI_API_KEY.trim()
    }

    fun hasKey(c: Context) = key(c, MOVE).isNotEmpty()
    fun sameKey(c: Context) = key(c, MOVE) == key(c, SKILL)

    fun model(c: Context): String =
        sp(c).getString("coach_model", "")?.trim().orEmpty().ifEmpty { DEFAULT_MODEL }
}

class GeminiHttpException(val code: Int, msg: String) : Exception(msg)

object GeminiApi {
    private const val MOVE_PROMPT =
        "You analyze a screenshot of a mobile game. Return ONLY JSON: " +
        "{\"me\":{\"x\":n,\"y\":n}|null," +
        "\"enemies\":[{\"x\":n,\"y\":n,\"name\":\"...\"}]," +
        "\"marker\":{\"x\":n,\"y\":n}|null}. " +
        "Coordinates are normalized 0..1 (x from left, y from top), at the center of the character's body. " +
        "'me' is the player's own character. " +
        "'enemies' are ONLY characters of the opposing team that are currently visible. NEVER include teammates: " +
        "decide team membership from the game's own team colors (for example health bars or name colors). " +
        "'name' is the nickname text shown above that character's head, copied exactly as displayed; use an empty string if unreadable. " +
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
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/${Coach.model(c)}:generateContent")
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
            con.setRequestProperty("x-goog-api-key", Coach.key(c, kind))
            con.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = con.responseCode
            val text = (if (code in 200..299) con.inputStream else con.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw GeminiHttpException(code, text.take(200))
            return JSONObject(text).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
        } finally {
            try { con.disconnect() } catch (e: Throwable) { }
        }
    }
}

class CoachPt(val x: Float, val y: Float, val name: String = "")

/** Ảnh chụp bất biến một đối tượng đang bám (toạ độ chuẩn hoá 0..1, thời điểm = lúc CHỤP ảnh). */
class CoachTrack(val x: Float, val y: Float, val t: Long, val vx: Float, val vy: Float, val hits: Int, val name: String) {
    /** Vị trí tại thời điểm now + ahead: đã bù độ trễ gọi Gemini. */
    fun at(now: Long, ahead: Long): CoachPt {
        val dt = (now - t + ahead) / 1000f
        return CoachPt(x + vx * dt, y + vy * dt, name)
    }
}

class CoachSkill(val x: Float, val y: Float, val dx: Float, val dy: Float, val enemy: Boolean, val name: String)

class CoachSnap(
    val me: CoachTrack? = null,
    val enemies: List<CoachTrack> = emptyList(),
    val marker: CoachPt? = null,
    val skills: List<CoachSkill> = emptyList(),
    val skillsAt: Long = 0L
)

object CoachState {
    @Volatile var snap: CoachSnap = CoachSnap()
    @Volatile var statusMove: String = ""
    @Volatile var statusSkill: String = ""
    val status: String get() = listOf(statusMove, statusSkill).filter { it.isNotEmpty() }.joinToString("  |  ")

    @Synchronized fun setMove(me: CoachTrack?, enemies: List<CoachTrack>, marker: CoachPt?) {
        val o = snap
        snap = CoachSnap(me, enemies, marker, o.skills, o.skillsAt)
    }

    @Synchronized fun setSkills(skills: List<CoachSkill>, at: Long) {
        val o = snap
        snap = CoachSnap(o.me, o.enemies, o.marker, skills, at)
    }

    @Synchronized fun clear() {
        snap = CoachSnap(); statusMove = ""; statusSkill = ""
    }
}

/** Ghép đối tượng giữa các lần nhận diện (ưu tiên cùng tên, rồi điểm gần nhất) và tính vận tốc (EMA). Không còn trên màn hình thì bỏ. */
class CoachTracker(private val maxJump: Float = 0.25f) {
    private class T(var x: Float, var y: Float, var t: Long, var name: String) { var vx = 0f; var vy = 0f; var hits = 1 }
    private val list = ArrayList<T>()

    fun clear() = list.clear()

    fun update(points: List<CoachPt>, tCapture: Long): List<CoachTrack> {
        val free = ArrayList(list)
        val next = ArrayList<T>()
        for (p in points) {
            var best: T? = null
            if (p.name.isNotEmpty()) {
                best = free.filter { it.name == p.name }.minByOrNull { hypot(it.x - p.x, it.y - p.y) }
                if (best != null && hypot(best.x - p.x, best.y - p.y) >= maxJump * 2) best = null
            }
            if (best == null) {
                best = free.minByOrNull { hypot(it.x - p.x, it.y - p.y) }
                if (best != null && hypot(best.x - p.x, best.y - p.y) >= maxJump) best = null
            }
            if (best != null) {
                free.remove(best)
                val dt = (tCapture - best.t) / 1000f
                if (dt > 0.2f) {
                    val nvx = (p.x - best.x) / dt
                    val nvy = (p.y - best.y) / dt
                    if (best.hits == 1) { best.vx = nvx; best.vy = nvy }
                    else { best.vx = best.vx * 0.4f + nvx * 0.6f; best.vy = best.vy * 0.4f + nvy * 0.6f }
                    best.hits++
                }
                best.x = p.x; best.y = p.y; best.t = tCapture
                if (p.name.isNotEmpty()) best.name = p.name
                next.add(best)
            } else next.add(T(p.x, p.y, tCapture, p.name))
        }
        list.clear(); list.addAll(next)
        return next.map { CoachTrack(it.x, it.y, it.t, it.vx, it.vy, it.hits, it.name) }
    }
}
