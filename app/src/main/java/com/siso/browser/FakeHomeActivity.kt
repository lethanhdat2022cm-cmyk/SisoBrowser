package com.siso.browser

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle

/**
 * Mục HOME tạm (mặc định tắt) chỉ để "Chọn lại mặc định" trong OsActivity hoạt động:
 * thêm/bớt một launcher làm hệ thống bỏ lựa chọn cũ và hiện lại bảng chọn màn hình chính.
 * Nếu lỡ chọn mục này thì nó mở SISO OS PE rồi tự tắt.
 */
class FakeHomeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            startActivity(Intent(this, OsActivity::class.java)
                .putExtra(OsActivity.EXTRA_MODE, "pe")
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { }
        try {
            packageManager.setComponentEnabledSetting(ComponentName(this, FakeHomeActivity::class.java),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        } catch (e: Exception) { }
        finish()
    }
}
