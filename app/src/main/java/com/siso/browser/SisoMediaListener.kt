package com.siso.browser

import android.service.notification.NotificationListenerService

/** Chỉ để được cấp "Truy cập thông báo" -> đọc tên bài / ca sĩ của trình phát nhạc cho khu hoạt động của Launcher. Không đọc nội dung thông báo. */
class SisoMediaListener : NotificationListenerService()
