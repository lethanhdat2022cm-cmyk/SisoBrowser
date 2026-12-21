package com.siso.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.Executors

/** Quản lý ảnh và video: xem dạng lưới, mở, chia sẻ, đổi tên, xóa. */
class MediaLibraryActivity : Activity() {
    private val images = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic")
    private val videos = setOf("mp4", "mkv", "webm", "3gp", "mov", "avi")
    private var all: List<File> = emptyList()
    private var shown: List<File> = emptyList()
    private var video = false
    private val pool = Executors.newFixedThreadPool(3)
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private lateinit var status: TextView
    private val adapter = Thumbs()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF0F1220.toInt()); fitsSystemWindows = true }
        val tabs = LinearLayout(this)
        fun tab(label: String, on: () -> Unit) = tabs.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { on() } },
            LinearLayout.LayoutParams(0, -2, 1f))
        tab("Ảnh") { video = false; filter() }
        tab("Video") { video = true; filter() }
        root.addView(tabs)
        status = TextView(this).apply { setTextColor(0xFFD5DAEA.toInt()); setPadding(24, 8, 24, 16) }
        root.addView(status)
        val grid = GridView(this).apply {
            numColumns = 3
            horizontalSpacing = 4
            verticalSpacing = 4
            adapter = this@MediaLibraryActivity.adapter
            setOnItemClickListener { _, _, i, _ -> open(shown[i]) }
            setOnItemLongClickListener { _, _, i, _ -> menu(shown[i]); true }
        }
        root.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (allowed()) { scan(); return }
        status.text = "Cần quyền truy cập tệp. Chạm vào đây để cấp quyền."
        status.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 30) startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            else requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
        }
    }

    override fun onDestroy() { pool.shutdownNow(); super.onDestroy() }

    private fun allowed() = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun scan() {
        status.text = "Đang quét…"
        status.setOnClickListener(null)
        Thread {
            val root = Environment.getExternalStorageDirectory()
            val found = root.walkTopDown()
                .onEnter { it.path != File(root, "Android").path && !it.name.startsWith(".") }
                .filter { it.isFile && it.extension.lowercase().let { e -> e in images || e in videos } }
                .toList()
                .sortedByDescending { it.lastModified() }
            runOnUiThread { if (!isDestroyed) { all = found; filter() } }
        }.start()
    }

    private fun filter() {
        shown = all.filter { it.extension.lowercase() in (if (video) videos else images) }
        status.text = "${shown.size} ${if (video) "video" else "ảnh"} · giữ để chia sẻ, đổi tên, xóa"
        adapter.notifyDataSetChanged()
    }

    private fun thumb(f: File): Bitmap? = try {
        if (f.extension.lowercase() in videos) {
            @Suppress("DEPRECATION")
            ThumbnailUtils.createVideoThumbnail(f.path, MediaStore.Images.Thumbnails.MINI_KIND)
        } else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var sample = 1
            while (minOf(o.outWidth, o.outHeight) / (sample * 2) >= 240) sample *= 2
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    } catch (e: Throwable) { null }

    private inner class Thumbs : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int): Any = shown[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val side = parent.width / 3
            val cell = (convertView as? FrameLayout) ?: FrameLayout(this@MediaLibraryActivity).apply {
                addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFF1C2133.toInt()) }, FrameLayout.LayoutParams(-1, -1))
                addView(TextView(context).apply { text = "▶"; textSize = 22f; setTextColor(-1); gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
            }
            cell.layoutParams = android.widget.AbsListView.LayoutParams(-1, side)
            val img = cell.getChildAt(0) as ImageView
            cell.getChildAt(1).visibility = if (video) View.VISIBLE else View.GONE
            val f = shown[position]
            img.tag = f.path
            img.setImageBitmap(cache.get(f.path))
            if (cache.get(f.path) == null && !pool.isShutdown) pool.execute {
                if (img.tag != f.path) return@execute
                val bmp = thumb(f) ?: return@execute
                cache.put(f.path, bmp)
                img.post { if (img.tag == f.path) img.setImageBitmap(bmp) }
            }
            return cell
        }
    }

    private fun uri(f: File) = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
    private fun mime(f: File) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase())
        ?: if (f.extension.lowercase() in videos) "video/*" else "image/*"

    private fun send(i: Intent) {
        try {
            startActivity(i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: Exception) {
            status.text = "Không có ứng dụng mở được tệp này."
        }
    }

    private fun open(f: File) = send(Intent(Intent.ACTION_VIEW).setDataAndType(uri(f), mime(f)))

    private fun menu(f: File) {
        AlertDialog.Builder(this).setTitle(f.name).setItems(arrayOf("Chia sẻ", "Đổi tên", "Xóa")) { _, i ->
            when (i) {
                0 -> send(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime(f)).putExtra(Intent.EXTRA_STREAM, uri(f)), "Chia sẻ"))
                1 -> rename(f)
                2 -> AlertDialog.Builder(this).setTitle("Xóa ${f.name}?").setMessage("Xóa hẳn, không lấy lại được.")
                    .setPositiveButton("Xóa") { _, _ -> if (f.delete()) { changed(f) } else { status.text = "Không xóa được." } }
                    .setNegativeButton("Hủy", null).show()
            }
        }.show()
    }

    private fun rename(f: File) {
        val input = android.widget.EditText(this)
        input.setSingleLine()
        input.setText(f.nameWithoutExtension)
        AlertDialog.Builder(this).setTitle("Đổi tên").setView(input)
            .setPositiveButton("Lưu") { _, _ ->
                val name = input.text.toString().trim()
                val to = File(f.parentFile, "$name.${f.extension}")
                if (name.isNotEmpty() && !name.contains('/') && !to.exists() && f.renameTo(to)) {
                    changed(f, to)
                } else {
                    status.text = "Không đổi tên được."
                }
            }
            .setNegativeButton("Hủy", null).show()
    }

    private fun changed(vararg files: File) {
        MediaScannerConnection.scanFile(this, files.map { it.path }.toTypedArray(), null, null)
        scan()
    }
}
