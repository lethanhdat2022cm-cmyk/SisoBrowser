package com.siso.browser

import android.app.Notification
import android.app.PendingIntent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Cần quyền "Truy cập thông báo" để:
 *  - đọc tên bài / ca sĩ của trình phát nhạc cho khu hoạt động của Launcher;
 *  - nhận thông báo của các app khác và hiện trong SISO OS (chạm để mở, vuốt bỏ, xóa hết).
 * Thông báo chỉ giữ trong bộ nhớ của app (tối đa 60, mất khi tắt app), không lưu ra tệp và không gửi đi đâu.
 * Bỏ qua: thông báo đang chạy nền (ongoing), thông báo nhóm gộp, nhạc, và thông báo của chính Siso.
 */
class SisoMediaListener : NotificationListenerService() {

    class Item(
        val key: String, val pkg: String, val app: String,
        val title: String, val text: String, val time: Long,
        val intent: PendingIntent?
    )

    companion object {
        private val items = LinkedHashMap<String, Item>()
        @Volatile private var inst: SisoMediaListener? = null

        @Synchronized fun snapshot(): List<Item> = items.values.sortedByDescending { it.time }
        @Synchronized fun count(): Int = items.size
        @Synchronized fun find(key: String): Item? = items[key]
        @Synchronized private fun put(i: Item) {
            items[i.key] = i
            while (items.size > 60) items.remove(items.keys.first())
        }
        @Synchronized private fun drop(key: String) { items.remove(key) }
        @Synchronized private fun wipe() { items.clear() }

        fun dismiss(key: String) {
            try { inst?.cancelNotification(key) } catch (e: Throwable) { }
            drop(key)
        }

        fun dismissAll() {
            val keys = snapshot().map { it.key }
            try { if (keys.isNotEmpty()) inst?.cancelNotifications(keys.toTypedArray()) } catch (e: Throwable) { }
            wipe()
        }
    }

    private fun take(sbn: StatusBarNotification?) {
        try {
            if (sbn == null) return
            val n = sbn.notification ?: return
            if (sbn.packageName == packageName) return
            if ((n.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
            if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
            if (n.category == Notification.CATEGORY_TRANSPORT) return
            val secret = n.visibility == Notification.VISIBILITY_SECRET
            val ex = n.extras
            val title = if (secret) "" else (ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "")
            val text = if (secret) "Nội dung đã được ẩn" else
                (ex?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                    ?: ex?.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: "")
            if (title.isBlank() && text.isBlank()) return
            val app = try {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
            } catch (e: Throwable) { sbn.packageName }
            put(Item(sbn.key, sbn.packageName, app, title.take(120), text.take(300), sbn.postTime, n.contentIntent))
        } catch (e: Throwable) { }
    }

    override fun onListenerConnected() {
        inst = this
        try { activeNotifications?.forEach { take(it) } } catch (e: Throwable) { }
    }

    override fun onListenerDisconnected() {
        inst = null
        wipe()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) { take(sbn) }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val k = sbn?.key ?: return
        drop(k)
    }
}
