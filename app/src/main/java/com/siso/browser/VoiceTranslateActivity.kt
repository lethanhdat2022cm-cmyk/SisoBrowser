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

/** Màn hình trong suốt: xin quyền ghi âm + quyền thu màn hình/âm thanh một lần rồi giao cho VoiceTranslateService. */
class VoiceTranslateActivity : Activity() {
    private val reqCap = 7101
    private val reqMic = 7102

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // Màn hình này chỉ để xin quyền: không hiệu ứng chuyển cảnh, và (nhờ taskAffinity riêng trong manifest) không kéo
        // cửa sổ Siso Browser lên trước khi bấm từ menu Hỗ trợ game, nên game vẫn ở nguyên phía sau.
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
        if (VoiceTranslateService.running) { VoiceTranslateService.stop(this); finish(); return }
        if (!android.provider.Settings.canDrawOverlays(this)) {
            // phụ đề là lớp nổi trên app khác nên cần quyền "Hiển thị trên ứng dụng khác"
            Toast.makeText(this, "Cấp quyền Hiển thị trên ứng dụng khác cho Siso rồi bấm lại", Toast.LENGTH_LONG).show()
            try {
                startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")))
            } catch (e: Exception) { }
            finish(); return
        }
        if (Build.VERSION.SDK_INT < 29) {
            Toast.makeText(this, "Cần Android 10 trở lên để thu âm thanh đang phát", Toast.LENGTH_LONG).show(); finish(); return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), reqMic)
            return
        }
        ask()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == reqMic) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) ask()
            else { Toast.makeText(this, "Cần quyền ghi âm để thu âm thanh đang phát", Toast.LENGTH_LONG).show(); finish() }
        }
    }

    private fun ask() {
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            // đã bật Siso Auto Click (Trợ năng) thì tự bấm "Bắt đầu ngay"; chưa bật thì vẫn hiện hộp thoại như cũ
            ClickerService.inst?.armConsent()
            @Suppress("DEPRECATION")
            startActivityForResult(mpm.createScreenCaptureIntent(), reqCap)
        } catch (e: Throwable) {
            Toast.makeText(this, "Máy này không cho thu màn hình/âm thanh", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqCap) {
            if (resultCode == RESULT_OK && data != null) {
                ContextCompat.startForegroundService(this, Intent(this, VoiceTranslateService::class.java)
                    .setAction(VoiceTranslateService.ACTION_START).putExtra("code", resultCode).putExtra("data", data))
            } else Toast.makeText(this, "Đã hủy dịch giọng", Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
