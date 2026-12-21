package com.siso.browser

import android.app.NotificationManager
import android.content.Context
import android.hardware.input.InputManager
import android.hardware.usb.UsbManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.view.InputDevice
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Hỗ trợ chơi game: cấu hình dùng chung và các hàm tiện ích (không làm phiền, độ sáng, ping, thiết bị kết nối, gán phím).
 * Màn hình cài đặt: GameActivity. Overlay nổi: GameService. Gán phím + macro: GameKeys (chạy trong ClickerService).
 */
object GameAssist {
    private const val PREFS = "game_assist"

    @Volatile var webFps = 0
    @Volatile var webFpsAt = 0L

    fun sp(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------------------------------------------------------------- Không làm phiền (vẫn nhận cuộc gọi)

    private fun nm(c: Context) = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun hasDndAccess(c: Context) = nm(c).isNotificationPolicyAccessGranted

    fun dndOn(c: Context) = sp(c).getBoolean("dnd_on", false)

    /**
     * Bật: chỉ cho phép cuộc gọi, người gọi lặp lại, báo thức và âm thanh game/nhạc; mọi thông báo khác bị tắt (kể cả hiện đầu màn hình).
     * Tắt: trả lại đúng bộ lọc và chính sách của người dùng trước đó.
     */
    fun setDnd(c: Context, on: Boolean): Boolean {
        val n = nm(c)
        if (!n.isNotificationPolicyAccessGranted) return false
        val p = sp(c)
        try {
            if (on) {
                if (!p.getBoolean("dnd_on", false)) {
                    val old = n.notificationPolicy
                    p.edit()
                        .putInt("dnd_prev_filter", n.currentInterruptionFilter)
                        .putInt("dnd_pc", old.priorityCategories)
                        .putInt("dnd_pcs", old.priorityCallSenders)
                        .putInt("dnd_pms", old.priorityMessageSenders)
                        .putInt("dnd_pve", if (Build.VERSION.SDK_INT >= 28) old.suppressedVisualEffects else 0)
                        .apply()
                }
                var cats = NotificationManager.Policy.PRIORITY_CATEGORY_CALLS or NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS
                if (Build.VERSION.SDK_INT >= 28) cats = cats or NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS or NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA
                n.notificationPolicy = if (Build.VERSION.SDK_INT >= 28)
                    NotificationManager.Policy(cats, NotificationManager.Policy.PRIORITY_SENDERS_ANY, NotificationManager.Policy.PRIORITY_SENDERS_ANY,
                        NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK or NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_ON)
                else NotificationManager.Policy(cats, NotificationManager.Policy.PRIORITY_SENDERS_ANY, NotificationManager.Policy.PRIORITY_SENDERS_ANY)
                n.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                p.edit().putBoolean("dnd_on", true).apply()
            } else {
                if (p.getBoolean("dnd_on", false)) {
                    val pol = if (Build.VERSION.SDK_INT >= 28)
                        NotificationManager.Policy(p.getInt("dnd_pc", 0), p.getInt("dnd_pcs", 0), p.getInt("dnd_pms", 0), p.getInt("dnd_pve", 0))
                    else NotificationManager.Policy(p.getInt("dnd_pc", 0), p.getInt("dnd_pcs", 0), p.getInt("dnd_pms", 0))
                    n.notificationPolicy = pol
                    n.setInterruptionFilter(p.getInt("dnd_prev_filter", NotificationManager.INTERRUPTION_FILTER_ALL))
                }
                p.edit().putBoolean("dnd_on", false).apply()
            }
        } catch (e: Exception) { return false }
        return true
    }

    // ---------------------------------------------------------------- Độ sáng

    fun canWriteSettings(c: Context) = Settings.System.canWrite(c)

    fun brightness(c: Context): Int = try {
        Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128).coerceIn(1, 255)
    } catch (e: Exception) { 128 }

    fun setBrightness(c: Context, v: Int): Boolean {
        if (!Settings.System.canWrite(c)) return false
        return try {
            Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, v.coerceIn(1, 255))
            true
        } catch (e: Exception) { false }
    }

    // ---------------------------------------------------------------- Ping (thời gian kết nối TCP, không cần quyền đặc biệt)

    private val pingHist = ArrayList<Int>()

    fun pingMs(hostPort: String): Int? {
        val i = hostPort.lastIndexOf(':')
        val host = if (i > 0) hostPort.substring(0, i) else hostPort
        val port = if (i > 0) hostPort.substring(i + 1).toIntOrNull() ?: 443 else 443
        val s = Socket()
        val ms = try {
            val t0 = System.nanoTime()
            s.connect(InetSocketAddress(host, port), 1500)
            ((System.nanoTime() - t0) / 1_000_000L).toInt()
        } catch (e: Exception) { null } finally { try { s.close() } catch (e: Exception) { } }
        if (ms != null) synchronized(pingHist) { pingHist.add(ms); while (pingHist.size > 8) pingHist.removeAt(0) }
        return ms
    }

    /** Độ giật mạng (jitter, ms): trung bình chênh lệch giữa các lần đo ping gần nhất. null nếu chưa đủ dữ liệu. */
    fun pingJitterMs(): Int? = synchronized(pingHist) {
        if (pingHist.size < 2) return null
        var sum = 0
        for (k in 1 until pingHist.size) sum += Math.abs(pingHist[k] - pingHist[k - 1])
        sum / (pingHist.size - 1)
    }

    // ---------------------------------------------------------------- Thiết bị kết nối

    class Dev(val glyph: String, val kind: String, val name: String)

    @Suppress("DEPRECATION")
    fun devices(c: Context): List<Dev> {
        val out = ArrayList<Dev>()
        // tay cầm, bàn phím, chuột đang cắm / ghép đôi
        try {
            for (id in InputDevice.getDeviceIds()) {
                val d = InputDevice.getDevice(id) ?: continue
                if (d.isVirtual) continue
                val s = d.sources
                fun has(m: Int) = (s and m) == m
                when {
                    has(InputDevice.SOURCE_GAMEPAD) || has(InputDevice.SOURCE_JOYSTICK) -> out.add(Dev("🎮", "Tay cầm", d.name))
                    has(InputDevice.SOURCE_MOUSE) -> out.add(Dev("🖱", "Chuột", d.name))
                    has(InputDevice.SOURCE_KEYBOARD) && d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC -> out.add(Dev("⌨", "Bàn phím", d.name))
                }
            }
        } catch (e: Exception) { }
        // tai nghe, loa Bluetooth, USB, HDMI
        try {
            val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            for (d in am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                val kind = when (d.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Âm thanh Bluetooth"
                    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Tai nghe có dây"
                    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "Âm thanh USB"
                    AudioDeviceInfo.TYPE_HDMI -> "HDMI"
                    else -> continue
                }
                val nm = d.productName?.toString()?.takeIf { it.isNotBlank() } ?: kind
                out.add(Dev("♪", kind, nm))
            }
        } catch (e: Exception) { }
        // thiết bị USB
        try {
            val um = c.getSystemService(Context.USB_SERVICE) as UsbManager
            for (d in um.deviceList.values) out.add(Dev("⚯", "USB", d.productName ?: d.deviceName))
        } catch (e: Exception) { }
        // mạng
        try {
            val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            if (caps != null) {
                when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                        val wm = c.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                        val sp = try { wm.connectionInfo?.linkSpeed ?: -1 } catch (e: Exception) { -1 }
                        out.add(Dev("≋", "Wi-Fi", if (sp > 0) "Đã kết nối · $sp Mbps" else "Đã kết nối"))
                    }
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> out.add(Dev("▥", "Dữ liệu di động", "Đã kết nối"))
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> out.add(Dev("⇄", "Ethernet", "Đã kết nối"))
                }
            }
        } catch (e: Exception) { }
        return out
    }

    /** Có bàn phím / tay cầm / chuột thật đang kết nối không. */
    fun hasPhysicalInput(): Boolean = try {
        InputDevice.getDeviceIds().any { id ->
            val d = InputDevice.getDevice(id)
            d != null && !d.isVirtual && ((d.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (d.sources and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD && d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC)
        }
    } catch (e: Exception) { false }

    // ---------------------------------------------------------------- Gán phím

    fun keyName(code: Int): String = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> "↑"
        KeyEvent.KEYCODE_DPAD_DOWN -> "↓"
        KeyEvent.KEYCODE_DPAD_LEFT -> "←"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "→"
        KeyEvent.KEYCODE_SPACE -> "Space"
        else -> KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").replace("BUTTON_", "Nút ").replace('_', ' ')
    }

    /** Phím không cho gán: để không khoá mất máy. */
    fun reserved(code: Int) = code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_HOME ||
        code == KeyEvent.KEYCODE_POWER || code == KeyEvent.KEYCODE_APP_SWITCH || code == KeyEvent.KEYCODE_MENU ||
        code == KeyEvent.KEYCODE_UNKNOWN
}

/**
 * Một phím gán: chạm / cần lái 4 phím / chạy macro, hoặc nút ảo hiện trên màn hình (dời chỗ, chạy macro).
 * Toạ độ là tỉ lệ 0..1 của màn hình để xoay ngang dọc vẫn đúng.
 */
class KeyBind(
    val type: Int,
    val keys: IntArray,
    var x: Float = 0.5f,
    var y: Float = 0.5f,
    var r: Float = 0.12f,
    val macro: String = "",
    var tx: Float = 0.5f,          // VBTN: chỗ chạm thật trong game (nút gốc)
    var ty: Float = 0.5f,
    var follow: Boolean = false,   // VBTN: true = kéo ngón theo, điểm chạm thật đi theo (dời cần lái)
    var hit: Float = 1f            // nút ảo: vùng chạm = hình hiển thị × hit (chỉnh riêng từng nút, không đổi hình vẽ)
) {
    /** VBTN (nút thường): các điểm gốc THÊM, chạm 1 nút ảo = chạm cùng lúc điểm gốc (tx, ty) và mọi điểm này. Mỗi phần tử là [x, y] tỉ lệ 0..1. */
    val extra = ArrayList<FloatArray>()

    companion object {
        const val MAX_EXTRA = 8
        const val HIT_MIN = 1f
        const val HIT_MAX = 3f

        const val TAP = 0      // giữ phím = giữ ngón tay, nhả phím = nhấc ngón tay
        const val STICK = 1    // 4 phím (lên, xuống, trái, phải) = kéo cần lái ảo
        const val MACRO = 2    // bấm phím = chạy / dừng macro
        const val VBTN = 3     // nút ảo ở chỗ khác: chạm nút ảo (x, y) = chạm nút gốc của game (tx, ty)
        const val VMACRO = 4   // nút ảo trên màn hình: chạm = chạy / dừng macro

        fun from(o: JSONObject): KeyBind {
            val a = o.optJSONArray("k") ?: JSONArray()
            val kb = KeyBind(o.optInt("t"), IntArray(a.length()) { a.optInt(it) },
                o.optDouble("x", 0.5).toFloat(), o.optDouble("y", 0.5).toFloat(), o.optDouble("r", 0.12).toFloat(), o.optString("m"),
                o.optDouble("tx", 0.5).toFloat(), o.optDouble("ty", 0.5).toFloat(), o.optBoolean("f", false),
                o.optDouble("h", 1.0).toFloat().coerceIn(HIT_MIN, HIT_MAX))
            val e = o.optJSONArray("e")
            if (e != null) for (i in 0 until minOf(e.length(), MAX_EXTRA)) {
                val p = e.optJSONArray(i) ?: continue
                kb.extra.add(floatArrayOf(p.optDouble(0, 0.5).toFloat(), p.optDouble(1, 0.5).toFloat()))
            }
            return kb
        }
    }

    /** Nút ảo hiện trên màn hình (không cần phím vật lý). */
    val isVirtual: Boolean get() = type == VBTN || type == VMACRO

    fun toJson(): JSONObject = JSONObject().put("t", type).put("k", JSONArray(keys.toList()))
        .put("x", x.toDouble()).put("y", y.toDouble()).put("r", r.toDouble()).put("m", macro)
        .put("tx", tx.toDouble()).put("ty", ty.toDouble()).put("f", follow).put("h", hit.toDouble())
        .put("e", JSONArray().also { arr -> extra.forEach { arr.put(JSONArray().put(it[0].toDouble()).put(it[1].toDouble())) } })

    fun label(): String = when (type) {
        STICK -> "Cần lái · " + keys.joinToString(" ") { GameAssist.keyName(it) }
        MACRO -> GameAssist.keyName(keys[0]) + " → macro “$macro”"
        VBTN -> if (follow) "Cần ảo dời chỗ · kéo ngón theo" else "Nút ảo dời chỗ · chạm nút ảo = chạm nút gốc"
        VMACRO -> "Nút ảo → macro “$macro”"
        else -> GameAssist.keyName(keys[0]) + " → chạm"
    }
}

class KeyMapStore(private val ctx: Context) {
    private val sp get() = GameAssist.sp(ctx)

    var enabled: Boolean
        get() = sp.getBoolean("km_on", false)
        set(v) { sp.edit().putBoolean("km_on", v).putInt("km_ver", sp.getInt("km_ver", 0) + 1).apply() }

    /** Chỉ áp dụng khi app này đang mở (rỗng = mọi app). */
    var pkg: String
        get() = sp.getString("km_pkg", "") ?: ""
        set(v) { sp.edit().putString("km_pkg", v).putInt("km_ver", sp.getInt("km_ver", 0) + 1).apply() }

    val version: Int get() = sp.getInt("km_ver", 0)

    fun list(): MutableList<KeyBind> {
        val out = mutableListOf<KeyBind>()
        try {
            val a = JSONArray(sp.getString("km_list", "[]"))
            for (i in 0 until a.length()) {
                val b = KeyBind.from(a.getJSONObject(i))
                if ((b.isVirtual || b.keys.isNotEmpty()) && (b.type != KeyBind.STICK || b.keys.size == 4)) out.add(b)
            }
        } catch (e: Exception) { }
        return out
    }

    fun save(l: List<KeyBind>) {
        val a = JSONArray()
        l.forEach { a.put(it.toJson()) }
        sp.edit().putString("km_list", a.toString()).putInt("km_ver", sp.getInt("km_ver", 0) + 1).apply()
    }
}
