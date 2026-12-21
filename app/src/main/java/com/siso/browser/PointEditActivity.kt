package com.siso.browser

import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** Hộp thoại chỉnh riêng từng điểm nhấp: nghỉ sau điểm, thời gian chạm/vuốt/giữ, số lần nhấp liên tiếp. */
class PointEditActivity : AppCompatActivity() {

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val svc = ClickerService.inst
        val i = intent.getIntExtra("i", -1)
        val a = svc?.actAt(i)
        if (svc == null || a == null) { finish(); return }

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(8), dp(20), 0)

        fun field(label: String, value: Long): EditText {
            col.addView(TextView(this).apply { text = label; textSize = 13f; setPadding(0, dp(10), 0, 0) })
            val et = EditText(this)
            et.inputType = InputType.TYPE_CLASS_NUMBER
            et.setText(value.toString())
            col.addView(et)
            return et
        }

        val durLabel = when (a.type) {
            Clk.SWIPE -> "Thời gian vuốt (ms)"
            Clk.HOLD -> "Thời gian nhấn giữ (ms)"
            else -> "Thời gian chạm (ms)"
        }
        val delay = field("Nghỉ sau điểm này (ms)", a.delay)
        val dur = field(durLabel, a.dur)
        val rep = field("Số lần nhấp liên tiếp tại điểm này", a.repeat.toLong())

        AlertDialog.Builder(this)
            .setTitle("Điểm ${i + 1}")
            .setView(col)
            .setPositiveButton("Lưu") { _, _ ->
                svc.updateAct(
                    i,
                    delay.text.toString().toLongOrNull() ?: a.delay,
                    dur.text.toString().toLongOrNull() ?: a.dur,
                    rep.text.toString().toIntOrNull() ?: a.repeat
                )
            }
            .setNeutralButton("Xóa điểm") { _, _ -> svc.removeAt(i) }
            .setNegativeButton("Hủy", null)
            .setOnDismissListener { finish() }
            .show()
    }
}
