package com.siso.browser

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Quay video màn hình (MediaProjection + MediaRecorder), chạy như dịch vụ nền để không rời game.
 * Bắt đầu: RecordActivity xin quyền một lần rồi giao cho dịch vụ này. Dừng: bấm nút trong bảng nổi, hoặc nút Dừng ở thông báo.
 * Video lưu vào Phim / SisoRec (Android 10 trở lên) hoặc thư mục riêng của app (Android 9 trở xuống).
 */
class RecordService : Service() {
    companion object {
        const val ACTION_START = "com.siso.browser.REC_START"
        const val ACTION_STOP = "com.siso.browser.REC_STOP"
        const val CHAN = "siso_rec"
        const val NOTIF = 4109

        @Volatile var recording = false
        @Volatile var startedAt = 0L

        fun stop(c: Context) {
            try { c.startService(Intent(c, RecordService::class.java).setAction(ACTION_STOP)) } catch (e: Throwable) { }
        }
    }

    private val ui = Handler(Looper.getMainLooper())
    private var recorder: MediaRecorder? = null
    private var projection: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var pfd: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var projCb: MediaProjection.Callback? = null
    private var savedPath = ""

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        when (i?.action) {
            ACTION_START -> {
                startFg()
                val code = i.getIntExtra("code", 0)
                @Suppress("DEPRECATION")
                val data: Intent? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra("data", Intent::class.java) else i.getParcelableExtra("data")
                if (data == null || !begin(code, data)) {
                    toast("Không bắt đầu quay được video")
                    stopForeground(true); stopSelf()
                }
            }
            else -> finishRec()
        }
        return START_NOT_STICKY
    }

    private fun toast(s: String) { ui.post { Toast.makeText(this, s, Toast.LENGTH_LONG).show() } }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel(CHAN, "Quay video màn hình", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 3, Intent(this, RecordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n: Notification = NotificationCompat.Builder(this, CHAN)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("Đang quay video màn hình")
            .setContentText("Chạm Dừng để lưu video")
            .addAction(0, "Dừng", stop)
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(NOTIF, n)
    }

    @Suppress("DEPRECATION")
    private fun begin(code: Int, data: Intent): Boolean {
        try {
            val wmgr = getSystemService(WINDOW_SERVICE) as WindowManager
            var w: Int; var h: Int
            if (Build.VERSION.SDK_INT >= 30) { val b = wmgr.currentWindowMetrics.bounds; w = b.width(); h = b.height() }
            else { val pt = Point(); wmgr.defaultDisplay.getRealSize(pt); w = pt.x; h = pt.y }
            val short = minOf(w, h)
            if (short > 1080) { val f = 1080f / short; w = (w * f).toInt(); h = (h * f).toInt() }
            w = w and 1.inv(); h = h and 1.inv()
            val mic = GameAssist.sp(this).getBoolean("rec_mic", false) &&
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

            val name = "Siso_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
            val rec = MediaRecorder()
            if (mic) rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues()
                cv.put(MediaStore.Video.Media.DISPLAY_NAME, name)
                cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                cv.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/SisoRec")
                cv.put(MediaStore.Video.Media.IS_PENDING, 1)
                val u = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv) ?: return false
                uri = u
                val p = contentResolver.openFileDescriptor(u, "w") ?: return false
                pfd = p
                rec.setOutputFile(p.fileDescriptor)
                savedPath = "Phim/SisoRec"
            } else {
                val dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
                dir.mkdirs()
                val f = File(dir, name)
                rec.setOutputFile(f.absolutePath)
                savedPath = f.absolutePath
            }
            rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            if (mic) { rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); rec.setAudioEncodingBitRate(128000); rec.setAudioSamplingRate(44100) }
            rec.setVideoSize(w, h)
            rec.setVideoFrameRate(30)
            rec.setVideoEncodingBitRate((w * h * 4).coerceIn(4_000_000, 16_000_000))
            rec.prepare()
            recorder = rec

            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val mp = mpm.getMediaProjection(code, data)
            projection = mp
            val cb = object : MediaProjection.Callback() { override fun onStop() { ui.post { finishRec() } } }
            projCb = cb
            mp.registerCallback(cb, ui)
            vd = mp.createVirtualDisplay("siso-rec", w, h, resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, rec.surface, null, null)
            rec.start()
            startedAt = System.currentTimeMillis()
            recording = true
            return true
        } catch (e: Throwable) {
            recording = true   // để finishRec dọn sạch và xoá file hỏng
            finishRec(quiet = true)
            return false
        }
    }

    private fun finishRec(quiet: Boolean = false) {
        if (!recording) { stopForeground(true); stopSelf(); return }
        recording = false
        var ok = true
        try { recorder?.stop() } catch (e: Throwable) { ok = false }
        try { recorder?.release() } catch (e: Throwable) { }
        recorder = null
        try { vd?.release() } catch (e: Throwable) { }
        vd = null
        try { projCb?.let { projection?.unregisterCallback(it) } } catch (e: Throwable) { }
        try { projection?.stop() } catch (e: Throwable) { }
        projection = null
        try { pfd?.close() } catch (e: Throwable) { }
        pfd = null
        val u = uri
        if (Build.VERSION.SDK_INT >= 29 && u != null) {
            try {
                if (ok) { val cv = ContentValues(); cv.put(MediaStore.Video.Media.IS_PENDING, 0); contentResolver.update(u, cv, null, null) }
                else contentResolver.delete(u, null, null)
            } catch (e: Throwable) { }
        }
        uri = null
        if (!quiet) toast(if (ok) "Đã lưu video vào $savedPath" else "Video quá ngắn hoặc bị lỗi, không lưu được")
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        if (recording) finishRec(quiet = true)
        super.onDestroy()
    }
}
