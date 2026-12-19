package com.siso.browser

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.ContextCompat

/**
 * Màn hình trong suốt, chỉ để Android hỏi quyền quay màn hình một lần rồi tự đóng.
 * Hộp thoại xin quyền hiện ngay trên game; không mở giao diện nào của Siso.
 */
class RecordActivity : Activity() {
    private val reqCap = 7001
    private val reqMic = 7002

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (RecordService.recording) { RecordService.stop(this); finish(); return }
        val mic = GameAssist.sp(this).getBoolean("rec_mic", false)
        if (mic && Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), reqMic)
            return
        }
        ask()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == reqMic) {
            if (grantResults.isEmpty() || grantResults[0] != PackageManager.PERMISSION_GRANTED)
                GameAssist.sp(this).edit().putBoolean("rec_mic", false).apply()
            ask()
        }
    }

    private fun ask() {
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            @Suppress("DEPRECATION")
            startActivityForResult(mpm.createScreenCaptureIntent(), reqCap)
        } catch (e: Throwable) {
            Toast.makeText(this, "Máy này không cho quay màn hình", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqCap) {
            if (resultCode == RESULT_OK && data != null) {
                ContextCompat.startForegroundService(this, Intent(this, RecordService::class.java)
                    .setAction(RecordService.ACTION_START).putExtra("code", resultCode).putExtra("data", data))
            } else Toast.makeText(this, "Đã hủy quay video", Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
