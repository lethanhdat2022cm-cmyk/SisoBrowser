package com.siso.browser

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Base64
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Dịch giọng nói trong video / livestream sang tiếng Việt, hiện thành phụ đề nổi.
 * Thu âm thanh ĐANG PHÁT của app khác (AudioPlaybackCapture, Android 10+) → cắt thành câu theo khoảng lặng
 * → gửi Gemini nghe và dịch → hiện phụ đề. Không đọc micro. App nào chặn thu âm (cuộc gọi, một số voice chat) thì không dịch được.
 */
class VoiceTranslateService : Service() {
    companion object {
        const val ACTION_START = "com.siso.browser.VT_START"
        const val ACTION_STOP = "com.siso.browser.VT_STOP"
        const val CHAN = "siso_vt"
        const val NOTIF = 4111

        @Volatile var running = false
        @Volatile var inst: VoiceTranslateService? = null

        fun stop(c: Context) {
            if (!running) return
            try { c.startService(Intent(c, VoiceTranslateService::class.java).setAction(ACTION_STOP)) } catch (e: Throwable) { }
        }
    }

    /** Bịt tiếng ngay: dừng câu đang đọc (và mọi câu còn xếp hàng), không đợi đọc xong như trước.
     * Gọi khi người dùng tắt "Đọc dịch giọng" ở menu Hỗ trợ game trong lúc đang đọc dở. */
    fun muteNow() {
        try { gsp?.stop() } catch (e: Throwable) { }
        try { tts?.stop() } catch (e: Throwable) { }
        ttsQueue.set(0)
    }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var projection: MediaProjection? = null
    private var rec: AudioRecord? = null
    private var thread: Thread? = null
    private var sub: TextView? = null
    // mọi việc nền của dịch giọng chạy ưu tiên thấp để không giành CPU với game
    private val exec by lazy {
        Executors.newSingleThreadExecutor(java.util.concurrent.ThreadFactory { r ->
            Thread { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }
        })
    }
    private val pending = AtomicInteger(0)
    private val lines = ArrayList<String>()
    private var tts: android.speech.tts.TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeak: String? = null
    private var pendingGender: Char? = null
    private val ttsQueue = AtomicInteger(0)
    private val clearSub = Runnable { lines.clear(); sub?.visibility = android.view.View.GONE }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (i?.action == ACTION_STOP) { shutdown(); return START_NOT_STICKY }
        if (i?.action != ACTION_START) { stopSelf(); return START_NOT_STICKY }
        startFg()
        if (running) return START_NOT_STICKY
        val code = i.getIntExtra("code", 0)
        @Suppress("DEPRECATION")
        val data = i.getParcelableExtra<Intent>("data")
        if (data == null || !begin(code, data)) { shutdown(); return START_NOT_STICKY }
        return START_NOT_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel(CHAN, "Dịch giọng video", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 6, Intent(this, VoiceTranslateService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n: Notification = NotificationCompat.Builder(this, CHAN)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Đang dịch giọng nói sang tiếng Việt")
            .setContentText("Bấm Tắt để dừng")
            .addAction(0, "Tắt", stop)
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(NOTIF, n)
    }

    private fun toast(s: String) = ui.post { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }

    private fun begin(code: Int, data: Intent): Boolean {
        if (Build.VERSION.SDK_INT < 29) { toast("Cần Android 10 trở lên để thu âm thanh đang phát"); return false }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast("Chưa cấp quyền ghi âm (Android bắt buộc để thu âm thanh đang phát)"); return false
        }
        if (Coach.key(this, Coach.SKILL).isEmpty()) { toast("Chưa có khóa Gemini. Dán khóa ở Cài đặt game → Hỗ trợ (dự đoán)"); return false }
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        return try {
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val mp = mpm.getMediaProjection(code, data)
            projection = mp
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { ui.post { shutdown() } }
            }, ui)
            val cfg = AudioPlaybackCaptureConfiguration.Builder(mp)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            var made: AudioRecord? = null
            var rate = 16000
            for (r in intArrayOf(16000, 44100, 48000)) {
                made = makeRecord(cfg, r)
                if (made != null) { rate = r; break }
            }
            val ar = made
            if (ar == null) { toast("Máy không cho thu âm thanh đang phát"); return false }
            rec = ar
            addOverlay()
            running = true
            inst = this
            showLine("Đang nghe âm thanh đang phát…")
            val t = Thread {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                captureLoop(ar, rate)
            }
            t.isDaemon = true; t.start(); thread = t
            true
        } catch (e: Throwable) {
            toast("Không bật được dịch giọng: " + (e.message ?: e.javaClass.simpleName)); false
        }
    }

    private fun makeRecord(cfg: AudioPlaybackCaptureConfiguration, rate: Int): AudioRecord? {
        return try {
            val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val r = AudioRecord.Builder().setAudioFormat(fmt)
                .setBufferSizeInBytes(maxOf(min, rate * 2))
                .setAudioPlaybackCaptureConfig(cfg).build()
            if (r.state == AudioRecord.STATE_INITIALIZED) r else { r.release(); null }
        } catch (e: Throwable) { null }
    }

    // ---------------------------------------------------------------- thu âm + cắt câu (luồng nền)

    private fun captureLoop(ar: AudioRecord, rate: Int) {
        val frame = rate / 10   // 100ms
        val buf = ShortArray(frame)
        val chunk = ShortArray(rate * 9)
        var n = 0; var speech = 0; var quiet = 0
        try {
            ar.startRecording()
            while (running) {
                val r = ar.read(buf, 0, frame)
                if (r < 0) break
                if (r == 0) continue
                var s = 0.0
                for (i in 0 until r) { val v = buf[i].toDouble(); s += v * v }
                val loud = Math.sqrt(s / r) > 350.0
                if (!loud && speech == 0) continue            // chưa có tiếng: bỏ khoảng lặng đầu
                if (n + r > chunk.size) { n = 0; speech = 0; quiet = 0; continue }
                System.arraycopy(buf, 0, chunk, n, r); n += r
                if (loud) { speech++; quiet = 0 } else quiet++
                val longEnough = n >= rate * 3 && quiet >= 4    // đủ 3s và lặng 0,4s: hết một câu
                if (longEnough || n >= rate * 8) {
                    val eff = maxOf(n - quiet * frame, rate)   // bỏ khoảng lặng cuối câu: bớt giây âm thanh phải trả phí
                    if (speech >= 5 && (!filterOn() || looksLikeSpeech(chunk, eff, rate))) submit(chunk.copyOf(minOf(n, eff + frame)), rate)
                    n = 0; speech = 0; quiet = 0
                }
            }
        } catch (e: Throwable) {
        } finally {
            try { ar.stop() } catch (e: Throwable) { }
            try { ar.release() } catch (e: Throwable) { }
        }
    }

    private val GENDER_TAG = Regex("^[\\s\\[(*]*(male|female|m|f)[\\s\\])*]*[|:：]\\s*", RegexOption.IGNORE_CASE)

    private fun filterOn() = GameAssist.sp(this).getBoolean("vt_filter", true)

    /**
     * Lọc rẻ (không tốn token): tiếng nói có nhiều quãng ngắt giữa các âm tiết và ít "rít"; nhạc nền liền mạch,
     * tiếng nổ / ồn trắng thì phẳng hoặc rít. Ngưỡng đặt dễ dãi để ít bỏ nhầm lời thoại, chỉ loại những đoạn rõ ràng không phải tiếng nói.
     */
    private fun looksLikeSpeech(pcm: ShortArray, n: Int, rate: Int): Boolean {
        val f = rate / 50   // khung 20ms
        val cnt = n / f
        if (cnt < 10) return true
        val rms = DoubleArray(cnt)
        var sum = 0.0; var zc = 0L
        for (k in 0 until cnt) {
            val o = k * f
            var s = 0.0
            for (i in 0 until f) {
                val x = pcm[o + i].toInt()
                s += x.toDouble() * x
                if (i > 0 && (x >= 0) != (pcm[o + i - 1].toInt() >= 0)) zc++
            }
            rms[k] = Math.sqrt(s / f); sum += rms[k]
        }
        val mean = sum / cnt
        if (mean <= 0.0) return false
        val zcr = zc.toDouble() / (cnt.toLong() * f)
        val dips = rms.count { it < 0.3 * mean } / cnt.toDouble()
        return zcr < 0.30 && dips >= 0.06
    }

    private fun submit(pcm: ShortArray, rate: Int) {
        if (pending.get() >= 2) return   // Gemini đang chậm: bỏ bớt, ưu tiên cái mới hơn là dồn hàng
        pending.incrementAndGet()
        val wav = wav(pcm, rate)
        try {
            exec.execute {
                try {
                    val t = VoiceAi.translate(this, wav)
                    // nhãn giới tính chỉ để chọn giọng đọc, KHÔNG bao giờ hiện lên phụ đề: tách hết mọi kiểu Gemini hay trả ("M|", "F |", "[M]:", "Male|"...)
                    var g: Char? = null; var text = t.trim()
                    if (GameAssist.sp(this).getBoolean("vt_gender", true)) {
                        val m = GENDER_TAG.find(text)
                        if (m != null) {
                            g = if (m.groupValues[1].lowercase().startsWith("m")) 'M' else 'F'
                            text = text.substring(m.range.last + 1).trim()
                        }
                    }
                    if (text.isNotBlank()) ui.post { if (running) { showLine(text); speak(text, g) } }
                } catch (e: GeminiHttpException) {
                    ui.post { if (running) showLine(if (e.code == 429) "Gemini báo hết lượt, đợi một chút" else "Lỗi Gemini (${e.code})") }
                } catch (e: Throwable) {
                } finally { pending.decrementAndGet() }
            }
        } catch (e: Throwable) { pending.decrementAndGet() }
    }

    private fun wav(pcm: ShortArray, rate: Int): ByteArray {
        val len = pcm.size * 2
        val bb = ByteBuffer.allocate(44 + len).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()); bb.putInt(36 + len); bb.put("WAVE".toByteArray())
        bb.put("fmt ".toByteArray()); bb.putInt(16)
        bb.putShort(1.toShort()); bb.putShort(1.toShort())
        bb.putInt(rate); bb.putInt(rate * 2)
        bb.putShort(2.toShort()); bb.putShort(16.toShort())
        bb.put("data".toByteArray()); bb.putInt(len)
        for (v in pcm) bb.putShort(v)
        return bb.array()
    }

    // ---------------------------------------------------------------- phụ đề

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun addOverlay() {
        val t = TextView(this)
        t.setTextColor(Color.WHITE); t.textSize = 16f; t.gravity = Gravity.CENTER
        t.setPadding(dp(12), dp(6), dp(12), dp(6))
        val bg = GradientDrawable(); bg.setColor(0xCC000000.toInt()); bg.cornerRadius = dp(10).toFloat()
        t.background = bg
        t.visibility = android.view.View.GONE
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val l = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT, type, f, PixelFormat.TRANSLUCENT)
        l.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        l.horizontalMargin = 0.04f
        l.y = dp(56)
        l.alpha = 0.8f   // Android 12+: overlay không chạm được mà mờ > 0,8 sẽ chặn cảm ứng của app bên dưới
        try { wm.addView(t, l); sub = t } catch (e: Exception) { }
    }

    private fun showLine(s: String) {
        lines.add(s.trim()); while (lines.size > 2) lines.removeAt(0)
        sub?.text = lines.joinToString("\n")
        sub?.visibility = android.view.View.VISIBLE
        ui.removeCallbacks(clearSub)
        ui.postDelayed(clearSub, 7000L)
    }

    /** Đọc to bản dịch bằng giọng tiếng Việt của máy. Phát với usage "trợ năng" để chính tiếng đọc không bị thu lại rồi dịch tiếp. */
    private var gsp: GeminiSpeaker? = null
    private var gFailAt = 0L

    private fun speak(s: String, g: Char? = null) {
        if (!GameAssist.sp(this).getBoolean("vt_speak", false)) return
        // nguồn giọng "Gemini": đọc bằng giọng AI; lỗi (mạng / hết lượt) thì đọc câu đó bằng giọng máy
        if (GeminiTts.enabled(this)) {
            val sp = gsp ?: GeminiSpeaker(this, AudioAttributes.USAGE_ASSISTANT).also { gsp = it }
            sp.speak(s, g, sp.backlog() >= 2, onFail = { e ->
                ui.post {
                    if (running) {
                        val now = android.os.SystemClock.uptimeMillis()
                        if (now - gFailAt > 15000L) { gFailAt = now; toast(if (e is GeminiHttpException && e.code == 429) "Gemini hết lượt đọc, tạm dùng giọng máy" else "Giọng Gemini lỗi, tạm dùng giọng máy") }
                        speakSystem(s, g)
                    }
                }
            })
            return
        }
        speakSystem(s, g)
    }

    private fun speakSystem(s: String, g: Char? = null) {
        if (tts == null) {
            pendingSpeak = s; pendingGender = g
            tts = android.speech.tts.TextToSpeech(this) { st ->
                val t = tts
                if (st != android.speech.tts.TextToSpeech.SUCCESS || t == null) { toast("Máy không có bộ đọc giọng nói"); resetTts(); return@TextToSpeech }
                val r = t.setLanguage(Locale("vi", "VN"))
                ttsReady = r != android.speech.tts.TextToSpeech.LANG_MISSING_DATA && r != android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED
                if (!ttsReady) { toast("Máy chưa có giọng tiếng Việt: cài ở Cài đặt → Chuyển văn bản thành giọng nói"); resetTts(); return@TextToSpeech }
                TtsPrefs.apply(this, t)
                try {
                    t.setAudioAttributes(AudioAttributes.Builder()
                        // USAGE_ASSISTANT: không nằm trong nhóm bị thu lại (MEDIA / GAME / UNKNOWN) nên tiếng đọc không bị dịch lại,
                        // và theo thanh âm lượng phương tiện thông thường (luồng "trợ năng" ở nhiều máy có thanh riêng, hay bị 0)
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                } catch (e: Throwable) { }
                t.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                    override fun onStart(id: String?) { }
                    override fun onDone(id: String?) { if (ttsQueue.decrementAndGet() < 0) ttsQueue.set(0) }
                    @Deprecated("API cũ, vẫn phải khai báo")
                    override fun onError(id: String?) { if (ttsQueue.decrementAndGet() < 0) ttsQueue.set(0) }
                    override fun onError(id: String?, errorCode: Int) { if (ttsQueue.decrementAndGet() < 0) ttsQueue.set(0); ui.post { resetTts() } }
                })
                pendingSpeak?.let { p -> pendingSpeak = null; val pg = pendingGender; ui.post { speakNow(p, pg) } }
            }
            return
        }
        if (ttsReady) speakNow(s, g)
    }

    private fun speakNow(s: String, g: Char? = null) {
        val t = tts ?: return
        // đọc chậm hơn dịch thì bỏ phần dồn lại, đọc câu mới nhất
        val mode = if (ttsQueue.get() >= 2) android.speech.tts.TextToSpeech.QUEUE_FLUSH else android.speech.tts.TextToSpeech.QUEUE_ADD
        if (mode == android.speech.tts.TextToSpeech.QUEUE_FLUSH) ttsQueue.set(0)
        ttsQueue.incrementAndGet()
        TtsPrefs.apply(this, t, g)
        val res = t.speak(s.take(3500), mode, TtsPrefs.params(this), "vt" + System.nanoTime())
        if (res != android.speech.tts.TextToSpeech.SUCCESS) {
            // bộ đọc đã chết (máy dọn dịch vụ nền khi đang xem video nặng): tạo lại rồi đọc câu này
            ttsQueue.set(0); resetTts()
            if (!retrying) { retrying = true; ui.post { try { speak(s, g) } finally { retrying = false } } }
            else toast("Bộ đọc của máy không phát được. Kiểm tra Cài đặt → Chuyển văn bản thành giọng nói")
        }
    }
    private var retrying = false

    private fun resetTts() {
        try { tts?.stop(); tts?.shutdown() } catch (e: Throwable) { }
        tts = null; ttsReady = false; pendingSpeak = null
    }

    private fun shutdown() {
        try { gsp?.shutdown() } catch (e: Throwable) { }
        gsp = null
        try { tts?.stop(); tts?.shutdown() } catch (e: Throwable) { }
        tts = null; ttsReady = false; pendingSpeak = null; ttsQueue.set(0)
        running = false
        inst = null
        ui.removeCallbacks(clearSub)
        try { rec?.stop() } catch (e: Throwable) { }   // đánh thức luồng đang đọc
        rec = null
        try { projection?.stop() } catch (e: Throwable) { }
        projection = null
        sub?.let { try { wm.removeView(it) } catch (e: Throwable) { } }
        sub = null
        try { exec.shutdownNow() } catch (e: Throwable) { }
        try { stopForeground(true) } catch (e: Throwable) { }
        stopSelf()
    }

    override fun onDestroy() {
        if (running) shutdown()
        super.onDestroy()
    }
}

/** Gọi Gemini với âm thanh: nghe, nhận dạng và dịch sang tiếng Việt. Chạy trên luồng nền. */
object VoiceAi {
    // lời nhắc càng ngắn càng tốt: nó bị tính phí cho MỖI đoạn âm thanh gửi lên
    private const val PROMPT =
        "Translate the speech to Vietnamese. Output only the translation. Vietnamese speech: output as is. No clear speech (music, noise, silence): output nothing."
    // bản có nhận giới tính người nói: chỉ thêm vài token mỗi câu
    private const val PROMPT_G =
        "Translate the speech to Vietnamese. Output only G|translation, where G is M if the speaker sounds male, F if female. Vietnamese speech: keep as is. No clear speech (music, noise, silence): output nothing."

    fun translate(c: Context, wav: ByteArray): String {
        val parts = JSONArray()
            .put(JSONObject().put("text", if (GameAssist.sp(c).getBoolean("vt_gender", true)) PROMPT_G else PROMPT))
            .put(JSONObject().put("inline_data", JSONObject()
                .put("mime_type", "audio/wav")
                .put("data", Base64.encodeToString(wav, Base64.NO_WRAP))))
        return generate(c, parts, false)
    }

    /** Gọi Gemini với các phần (text / ảnh / âm thanh) đã dựng sẵn; có thử lại model dự phòng và khóa nhúng. json = ép trả JSON. */
    fun generate(c: Context, parts: JSONArray, json: Boolean): String {
        try {
            return viaModels(c, parts, json, Coach.key(c, Coach.SKILL))
        } catch (e: GeminiHttpException) {
            if (e.code != 401 || !Coach.usingEmbedded(c)) throw e
            val cur = Coach.embeddedIdx(c)
            var last: GeminiHttpException = e
            for (i in EmbeddedKeys.VARIANTS.indices) {
                if (i == cur) continue
                try {
                    val r = viaModels(c, parts, json, EmbeddedKeys.VARIANTS[i])
                    Coach.setEmbeddedIdx(c, i)
                    return r
                } catch (e2: GeminiHttpException) { last = e2; if (e2.code != 401) throw e2 }
            }
            throw last
        }
    }

    private fun viaModels(c: Context, parts: JSONArray, json: Boolean, key: String): String {
        val first = Coach.model(c)
        try {
            return call(parts, json, first, key)
        } catch (e: GeminiHttpException) {
            if (e.code != 404 && e.code != 500 && e.code != 503 && e.code != 504) throw e
            var last: GeminiHttpException = e
            for (m in Coach.FALLBACK_MODELS) {
                if (m == first) continue
                try {
                    val r = call(parts, json, m, key)
                    if (e.code == 404) Coach.saveModel(c, m)
                    return r
                } catch (e2: GeminiHttpException) {
                    last = e2
                    if (e2.code != 404 && e2.code != 500 && e2.code != 503 && e2.code != 504) throw e2
                }
            }
            throw last
        }
    }

    // model nào từ chối thinkingBudget thì nhớ lại, lần sau khỏi gọi hai lần
    private val noThinkCfg = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun call(reqParts: JSONArray, json: Boolean, model: String, key: String): String {
        if (model in noThinkCfg) return callOnce(reqParts, json, model, key, false)
        try {
            return callOnce(reqParts, json, model, key, true)
        } catch (e: GeminiHttpException) {
            if (e.code != 400) throw e
            noThinkCfg.add(model)
            return callOnce(reqParts, json, model, key, false)
        }
    }

    /** lean = giới hạn độ dài trả lời + tắt "suy nghĩ" (token suy nghĩ cũng bị tính phí như token trả lời). */
    private fun callOnce(reqParts: JSONArray, json: Boolean, model: String, key: String, lean: Boolean): String {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
        val cfg = JSONObject().put("temperature", if (json) 0.1 else 0.2)
        if (json) cfg.put("responseMimeType", "application/json")
        cfg.put("maxOutputTokens", if (json) 4096 else 200)
        if (lean) cfg.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", reqParts)))
            .put("generationConfig", cfg)
        val con = url.openConnection() as HttpURLConnection
        try {
            con.requestMethod = "POST"
            con.connectTimeout = 8000
            con.readTimeout = if (json) 40000 else 25000
            con.doOutput = true
            con.setRequestProperty("Content-Type", "application/json")
            con.setRequestProperty("x-goog-api-key", key)
            con.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = con.responseCode
            val text = (if (code in 200..299) con.inputStream else con.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw GeminiHttpException(code, text.take(800))
            val cands = JSONObject(text).optJSONArray("candidates") ?: return ""
            if (cands.length() == 0) return ""
            val parts = cands.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts") ?: return ""
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val pt = parts.getJSONObject(i)
                if (!pt.optBoolean("thought", false) && pt.has("text")) sb.append(pt.getString("text"))
            }
            return sb.toString().trim()
        } finally {
            try { con.disconnect() } catch (e: Throwable) { }
        }
    }
}
