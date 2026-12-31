package com.forge.assist

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View.OnTouchListener
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** 悬浮控制：开始/暂停、「标」=框位编辑、「框开/框关」=绘制显隐、关闭；整条可拖动。 */
class ControlPanel(
    context: Context,
    private val onToggle: () -> Unit,
    private val onClose: () -> Unit,
    private val onBoxToggle: () -> Unit,
    private val onDrawToggle: () -> Unit,
    private val onCalibrate: () -> Unit,
    private val onAuto: () -> Unit,
) : LinearLayout(context) {

    private val ball: TextView
    private val close: TextView
    private val boxBtn: TextView
    private val calBtn: TextView
    private val status: TextView
    private val autoBtn: TextView

    private val density = resources.displayMetrics.density
    private val slop = 8f * density
    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false

    private val dragListener = OnTouchListener { _, ev ->
        val lp = layoutParams as? WindowManager.LayoutParams ?: return@OnTouchListener false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = lp.x; startY = lp.y
                downRawX = ev.rawX; downRawY = ev.rawY
                dragging = false
                true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (!dragging && (abs(dx) > slop || abs(dy) > slop)) dragging = true
                if (dragging) {
                    lp.x = (startX + dx.toInt()).coerceIn(0, (CaptureService.physW-width).coerceAtLeast(0))
                    lp.y = (startY + dy.toInt()).coerceIn(0, (CaptureService.physH-height).coerceAtLeast(0))
                    try {
                        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                            .updateViewLayout(this@ControlPanel, lp)
                    } catch (_: Throwable) {
                    }
                }
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
            else -> false
        }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(4), dp(4), dp(4))
        background = GradientDrawable().apply {
            cornerRadius = dp(22).toFloat()
            setColor(Color.argb(210, 30, 32, 36))
        }

        ball = circleButton("▶", 44) { onToggle() }
        // 「标」单击 = 打开框位/标记编辑界面；长按恢复录屏框位（功能不丢，但不占单击）。
        calBtn = circleButton("标", 34) { onBoxToggle() }.apply { textSize = 12f }
        calBtn.setOnLongClickListener { onCalibrate(); true }
        // 「框开/框关」只控制绘制层显隐，不再打开编辑界面。
        // 初始文字 = 当前状态（drawVisible 由偏好决定 → 显示中 → 「框开」）。
        boxBtn = circleButton("框开", 40) { onDrawToggle() }.apply { textSize = 11f }
        close = circleButton("✕", 34) { onClose() }
        status = TextView(context).apply {
            text = "未开始"
            setTextColor(Color.WHITE)
            textSize = 11f
            maxLines = 1
            layoutParams = LayoutParams(dp(151), LayoutParams.WRAP_CONTENT)
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(6), 0, dp(6), 0)
        }

        addView(ball)
        addView(status)
        autoBtn=TextView(context).apply {
            text="转自动";textSize=12f
            gravity=Gravity.CENTER;setTextColor(Color.rgb(22,28,36))
            background=GradientDrawable().apply { cornerRadius=dp(14).toFloat(); setColor(Color.rgb(255,192,98)) }
            layoutParams=LayoutParams(dp(55),dp(35)).apply {marginEnd=dp(5)}
            setOnClickListener {onAuto()}
            visibility=GONE
        }
        addView(autoBtn)
        addView(calBtn)
        addView(boxBtn)
        addView(close)
        status.setOnTouchListener(dragListener)
        ball.setOnLongClickListener { onClose(); true }
    }

    fun setPreview(preview:Boolean){
        autoBtn.visibility=if(preview) VISIBLE else GONE
    }

    fun setRunning(running: Boolean) {
        ball.text = if (running) "⏸" else "▶"
    }

    fun setStatus(text: String, error: Boolean = false) {
        status.text = text
        status.setTextColor(when{
            error -> Color.parseColor("#FF8A80")
            text.startsWith("自动") -> Color.rgb(135,242,194)
            text.startsWith("只识别") -> Color.rgb(255,200,123)
            else -> Color.WHITE
        })
    }

    /** 按钮文字 = 当前状态，不是下一步动作。
     *  显示中 → 「框开」（白）；已关闭 → 「框关」（灰）。不再用绿色，避免"绿字=开"的歧义。 */
    fun setDrawEnabled(visible: Boolean) {
        boxBtn.text = if (visible) "框开" else "框关"
        boxBtn.setTextColor(if (visible) Color.WHITE else Color.parseColor("#9E9E9E"))
    }

    private fun circleButton(label: String, sizeDp: Int, action: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(255, 66, 72, 82))
            }
            val s = dp(sizeDp)
            layoutParams = LayoutParams(s, s).apply { marginEnd = dp(4) }
            setOnClickListener { action() }
        }

    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()
}
