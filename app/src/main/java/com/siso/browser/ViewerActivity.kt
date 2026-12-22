package com.siso.browser

import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.MediaController
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity
import java.io.File

/** Trình xem cơ bản: ảnh, video, nhạc. */
class ViewerActivity : AppCompatActivity() {
    companion object {
        const val EXTRA = "path"
        fun kind(ext: String): String? = when (ext) {
            "jpg", "jpeg", "png", "gif", "webp", "bmp" -> "image"
            "mp4", "mkv", "webm", "3gp", "m4v" -> "media"
            "mp3", "m4a", "aac", "wav", "ogg", "flac", "opus", "amr" -> "media"
            else -> null
        }
    }
    private var video: VideoView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val f = File(intent.getStringExtra(EXTRA) ?: return finish())
        title = f.name
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        if (kind(f.extension.lowercase()) == "image") {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var s = 1
            while (o.outWidth / s > 2048 || o.outHeight / s > 2048) s *= 2
            val img = ImageView(this)
            img.setImageBitmap(BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }))
            root.addView(img, FrameLayout.LayoutParams(-1, -1))
        } else {
            val v = VideoView(this)
            video = v
            v.setVideoPath(f.path)
            val c = MediaController(this)
            c.setAnchorView(v)
            v.setMediaController(c)
            v.setOnPreparedListener { v.start(); c.show() }
            root.addView(v, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        }
        setContentView(root)
    }

    override fun onPause() { super.onPause(); video?.pause() }
}
