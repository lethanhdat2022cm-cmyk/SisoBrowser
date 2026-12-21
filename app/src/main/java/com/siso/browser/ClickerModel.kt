package com.siso.browser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Hằng số và dữ liệu của Auto Click. */
object Clk {
    const val TAP = 0
    const val SWIPE = 1
    const val HOLD = 2

    const val M_SINGLE = 0
    const val M_MULTI = 1
    const val M_SYNC = 2
    const val M_RECORD = 3
    const val M_HOLD = 4
    const val M_ALL = 5

    val MODE_NAMES = arrayOf(
        "Chế độ Điểm đơn", "Chế độ Điểm đa", "Chế độ Đồng bộ",
        "Chế độ Ghi lại", "Chế độ Nhấn và Giữ", "Chế độ Tất cả trong một"
    )
    val MODE_HELP = arrayOf(
        "1. Bấm BẮT ĐẦU, thanh điều khiển và một điểm nhấp sẽ hiện trên màn hình.\n2. Kéo điểm nhấp đến vị trí cần nhấp.\n3. Bấm ▶︎ để nhấp lặp lại liên tục, bấm II để dừng.\n4. Chạm vào điểm (không kéo) để chỉnh thời gian nghỉ, thời gian chạm và số lần nhấp.",
        "1. Bấm + để thêm điểm nhấp, bấm ↗︎ để thêm một đường vuốt (có điểm đầu và điểm cuối).\n2. Kéo các điểm đến đúng vị trí, số trên điểm là thứ tự chạy.\n3. Bấm ▶︎ để chạy lần lượt từng điểm rồi lặp lại.\n4. Chạm vào điểm để chỉnh thời gian nghỉ riêng.",
        "1. Bấm + để thêm nhiều điểm nhấp.\n2. Khi bấm ▶︎, tất cả các điểm được nhấp cùng một thời điểm (tối đa 10 điểm, giới hạn của Android).\n3. Khoảng nghỉ giữa các lượt lấy từ Cài đặt chung.",
        "1. Bấm ● để bắt đầu ghi, rồi chạm, vuốt hoặc giữ trên màn hình như bình thường.\n2. Bấm ■ để dừng ghi, các thao tác hiện thành điểm có thể chỉnh.\n3. Bấm ▶︎ để phát lại, bấm 💾 để lưu kịch bản.",
        "1. Bấm + để thêm điểm nhấn giữ (màu tím).\n2. Kéo điểm đến vị trí cần giữ.\n3. Thời gian giữ mặc định đặt ở Cài đặt chung, hoặc chạm vào điểm để chỉnh riêng.",
        "1. Dùng + (nhấp), ↗︎ (vuốt) và ◉ (nhấn giữ) để trộn mọi loại thao tác trong cùng một kịch bản.\n2. Kéo từng điểm đến vị trí mong muốn.\n3. Bấm ▶︎ để chạy lần lượt từ điểm 1 đến hết rồi lặp lại."
    )
    val MODE_DESC = arrayOf(
        "Đặt các điểm nhấp, chạy lần lượt và lặp lại ở các vị trí khác nhau",
        "Đặt một chuỗi nhấp hoặc vuốt tại các vị trí khác nhau",
        "Đặt nhiều điểm nhấp, tất cả nhấp cùng một thời điểm",
        "Bạn nhấp và vuốt trên màn hình, app ghi lại rồi phát lại",
        "Đặt các điểm nhấn giữ trong một khoảng thời gian xác định",
        "Gồm mọi hành động: nhấp, vuốt, nhấn giữ trong cùng một kịch bản"
    )
}

data class Act(
    var type: Int,
    var x: Float,
    var y: Float,
    var x2: Float = 0f,
    var y2: Float = 0f,
    var dur: Long = 50L,
    var delay: Long = 300L,
    var repeat: Int = 1
) {
    fun toJson(): JSONObject = JSONObject()
        .put("t", type).put("x", x.toDouble()).put("y", y.toDouble())
        .put("x2", x2.toDouble()).put("y2", y2.toDouble()).put("d", dur).put("w", delay).put("r", repeat)

    companion object {
        fun from(o: JSONObject) = Act(
            o.optInt("t"), o.optDouble("x").toFloat(), o.optDouble("y").toFloat(),
            o.optDouble("x2").toFloat(), o.optDouble("y2").toFloat(),
            o.optLong("d", 50L), o.optLong("w", 300L), o.optInt("r", 1).coerceAtLeast(1)
        )
    }
}

class Script(var name: String, var mode: Int, val acts: MutableList<Act> = mutableListOf())

/** Lưu kịch bản và cài đặt Auto Click trong SharedPreferences. */
class ClickerStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("clicker", Context.MODE_PRIVATE)

    fun int(k: String, d: Int) = sp.getInt(k, d)
    fun bool(k: String, d: Boolean) = sp.getBoolean(k, d)
    fun putInt(k: String, v: Int) { sp.edit().putInt(k, v).apply() }
    fun putBool(k: String, v: Boolean) { sp.edit().putBoolean(k, v).apply() }
    /** 0 = chạy đến khi bấm dừng, 1 = đếm ngược, 2 = lặp lại N lần. Máy cũ chưa lưu thì suy ra từ cài đặt cũ. */
    fun runMode(): Int = when {
        sp.contains("runMode") -> sp.getInt("runMode", 0)
        sp.getInt("loops", 0) > 0 -> 2
        sp.getInt("stopAfter", 0) > 0 -> 1
        else -> 0
    }

    fun str(k: String, d: String) = sp.getString(k, d) ?: d
    fun putStr(k: String, v: String) { sp.edit().putString(k, v).apply() }

    var current: String
        get() = sp.getString("cur", "") ?: ""
        set(v) { sp.edit().putString("cur", v).apply() }

    fun scripts(): MutableList<Script> {
        val out = mutableListOf<Script>()
        try {
            val a = JSONArray(sp.getString("scripts", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val s = Script(o.optString("n"), o.optInt("m"))
                val arr = o.optJSONArray("a") ?: JSONArray()
                for (j in 0 until arr.length()) s.acts.add(Act.from(arr.getJSONObject(j)))
                out.add(s)
            }
        } catch (e: Exception) { }
        return out
    }

    private fun saveAll(l: List<Script>) {
        val a = JSONArray()
        l.forEach { s ->
            val arr = JSONArray()
            s.acts.forEach { arr.put(it.toJson()) }
            a.put(JSONObject().put("n", s.name).put("m", s.mode).put("a", arr))
        }
        sp.edit().putString("scripts", a.toString()).apply()
    }

    fun save(s: Script) {
        val l = scripts()
        val i = l.indexOfFirst { it.name == s.name }
        if (i >= 0) l[i] = s else l.add(s)
        saveAll(l)
    }

    fun delete(name: String) = saveAll(scripts().filter { it.name != name })
}
