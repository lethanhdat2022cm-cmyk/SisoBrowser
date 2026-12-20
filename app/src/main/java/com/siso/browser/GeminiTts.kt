package com.siso.browser

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Giọng đọc AI của Gemini (đọc văn bản → âm thanh), dùng chung cho đọc dịch giọng video và đọc dịch chữ game.
 * Người dùng chọn nguồn giọng: "Máy" (bộ đọc của hệ thống) hoặc "Gemini" (nhiều giọng nam / nữ, cần mạng + tốn lượt Gemini).
 * Lỗi mạng / hết lượt thì nơi gọi tự quay về giọng của máy.
 */
internal object GeminiTts {
    const val KEY_ENGINE = "tts_engine"      // "sys" (mặc định) | "gemini"
    private val MODELS = listOf("gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts")

    /** Giọng dựng sẵn của Gemini, chia theo giọng nam / nữ (chỉ liệt kê những giọng nghe rõ để chọn cho dễ). */
    val FEMALE = listOf("Kore", "Zephyr", "Aoede", "Leda", "Sulafat", "Despina")
    val MALE = listOf("Puck", "Charon", "Fenrir", "Orus", "Algenib", "Iapetus")
    private val ALL = FEMALE.zip(MALE).flatMap { listOf(it.first, it.second) }

    fun enabled(c: Context): Boolean = GameAssist.sp(c).getString(KEY_ENGINE, "sys") == "gemini"

    fun toggleEngine(c: Context) {
        val sp = GameAssist.sp(c)
        sp.edit().putString(KEY_ENGINE, if (enabled(c)) "sys" else "gemini").apply()
    }

    // slot 0 = giọng chung, 1 = giọng nam, 2 = giọng nữ
    private fun key(slot: Int) = when (slot) { 1 -> "tts_gv_m"; 2 -> "tts_gv_f"; else -> "tts_gv" }
    private fun pool(slot: Int) = when (slot) { 1 -> MALE; 2 -> FEMALE; else -> ALL }
    private fun default(slot: Int) = when (slot) { 1 -> "Puck"; else -> "Kore" }

    fun voice(c: Context, slot: Int): String {
        val v = GameAssist.sp(c).getString(key(slot), "") ?: ""
        return if (v in pool(slot)) v else default(slot)
    }

    /** Giọng cho người nói g ('M' / 'F'); không biết giới tính thì dùng giọng chung. Chỉ theo giới tính khi bật "Nhận giọng nam/nữ". */
    fun voiceFor(c: Context, g: Char?): String {
        val byGender = g != null && GameAssist.sp(c).getBoolean("vt_gender", true)
        return voice(c, if (byGender) (if (g == 'M') 1 else 2) else 0)
    }

    fun label(c: Context, slot: Int): String = voice(c, slot)

    fun cycle(c: Context, slot: Int) {
        val p = pool(slot)
        val next = (p.indexOf(voice(c, slot)) + 1) % p.size
        GameAssist.sp(c).edit().putString(key(slot), p[next]).apply()
    }

    /** Gọi Gemini, trả về PCM 16-bit mono 24 kHz. Ném GeminiHttpException / Exception khi lỗi. */
    fun synth(c: Context, text: String, voice: String): ByteArray {
        try {
            return viaModels(text, voice, Coach.key(c, Coach.SKILL))
        } catch (e: GeminiHttpException) {
            if (e.code != 401 || !Coach.usingEmbedded(c)) throw e
            val cur = Coach.embeddedIdx(c)
            var last: GeminiHttpException = e
            for (i in EmbeddedKeys.VARIANTS.indices) {
                if (i == cur) continue
                try {
                    val r = viaModels(text, voice, EmbeddedKeys.VARIANTS[i])
                    Coach.setEmbeddedIdx(c, i)
                    return r
                } catch (e2: GeminiHttpException) { last = e2; if (e2.code != 401) throw e2 }
            }
            throw last
        }
    }

    private fun viaModels(text: String, voice: String, key: String): ByteArray {
        var last: GeminiHttpException? = null
        for (m in MODELS) {
            try { return call(m, text, voice, key) }
            catch (e: GeminiHttpException) {
                last = e
                if (e.code != 404 && e.code != 500 && e.code != 503 && e.code != 504) throw e
            }
        }
        throw last ?: GeminiHttpException(0, "no model")
    }

    private fun call(model: String, text: String, voice: String, key: String): ByteArray {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))))
            .put("generationConfig", JSONObject()
                .put("responseModalities", JSONArray().put("AUDIO"))
                .put("speechConfig", JSONObject().put("voiceConfig",
                    JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)))))
        val con = url.openConnection() as HttpURLConnection
        try {
            con.requestMethod = "POST"
            con.connectTimeout = 8000
            con.readTimeout = 30000
            con.doOutput = true
            con.setRequestProperty("Content-Type", "application/json")
            con.setRequestProperty("x-goog-api-key", key)
            con.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = con.responseCode
            val resp = (if (code in 200..299) con.inputStream else con.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw GeminiHttpException(code, resp.take(800))
            val parts = JSONObject(resp).optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts") ?: throw GeminiHttpException(0, "no audio")
            for (i in 0 until parts.length()) {
                val inl = parts.getJSONObject(i).optJSONObject("inlineData") ?: parts.getJSONObject(i).optJSONObject("inline_data") ?: continue
                val data = Base64.decode(inl.optString("data"), Base64.DEFAULT)
                if (data.isEmpty()) continue
                // generateContent trả WAV đủ header (44 byte); nếu là PCM thô thì dùng nguyên
                return if (data.size > 44 && data[0] == 'R'.code.toByte() && data[1] == 'I'.code.toByte() && data[2] == 'F'.code.toByte() && data[3] == 'F'.code.toByte())
                    data.copyOfRange(44, data.size) else data
            }
            throw GeminiHttpException(0, "no audio")
        } finally {
            try { con.disconnect() } catch (e: Throwable) { }
        }
    }
}

/**
 * Hàng đợi đọc bằng giọng Gemini: tải âm thanh rồi phát lần lượt trên một luồng nền riêng (ưu tiên thấp).
 * usage = kiểu phát: dịch giọng video dùng USAGE_ASSISTANT (không bị thu lại để dịch tiếp), dịch chữ game dùng kiểu trợ năng.
 */
internal class GeminiSpeaker(private val c: Context, private val usage: Int) {
    private val ex = Executors.newSingleThreadExecutor(java.util.concurrent.ThreadFactory { r ->
        Thread { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }
    })
    @Volatile private var gen = 0
    @Volatile private var track: AudioTrack? = null
    private val pending = AtomicInteger(0)

    fun backlog(): Int = pending.get()

    /** onDone: đọc xong bình thường (không gọi khi bị dừng/đè). onFail: tải hoặc phát lỗi. */
    fun speak(text: String, g: Char?, flush: Boolean, onDone: (() -> Unit)? = null, onFail: ((Throwable) -> Unit)? = null) {
        if (flush) stop()
        val my = gen
        pending.incrementAndGet()
        try {
            ex.execute {
                try {
                    if (my != gen) return@execute
                    val pcm = GeminiTts.synth(c, text.take(3500), GeminiTts.voiceFor(c, g))
                    if (my != gen) return@execute
                    play(pcm, my)
                    if (my == gen) onDone?.invoke()
                } catch (e: Throwable) {
                    if (my == gen) onFail?.invoke(e)
                } finally { pending.decrementAndGet() }
            }
        } catch (e: Throwable) { pending.decrementAndGet(); onFail?.invoke(e) }
    }

    fun stop() {
        gen++
        val t = track; track = null
        if (t != null) { try { t.pause(); t.flush(); t.release() } catch (e: Throwable) { } }
    }

    fun shutdown() { stop(); try { ex.shutdownNow() } catch (e: Throwable) { } }

    private fun play(pcm: ByteArray, my: Int) {
        val rate = 24000
        val frames = pcm.size / 2
        if (frames == 0) return
        val at = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size)
            .build()
        try {
            at.write(pcm, 0, pcm.size)
            at.setVolume(TtsPrefs.volume(c))
            val speed = TtsPrefs.rate(c)
            try { at.playbackParams = android.media.PlaybackParams().setSpeed(speed).setPitch(1f) } catch (e: Throwable) { }
            track = at
            if (my != gen) return
            at.play()
            val limit = System.currentTimeMillis() + (frames * 1000L / rate / speed).toLong() + 2500L
            while (my == gen && at.playbackHeadPosition < frames && System.currentTimeMillis() < limit) Thread.sleep(40)
        } finally {
            if (track === at) track = null
            try { at.stop() } catch (e: Throwable) { }
            try { at.release() } catch (e: Throwable) { }
        }
    }
}
