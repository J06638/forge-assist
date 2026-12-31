package com.forge.assist

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/** 用 Android 无障碍手势模拟一次轻触。识别和前台应用检查均通过后才会调用。 */
class TapService : AccessibilityService() {

    companion object {
        private const val TAG = "TapService"

        /** 按压时长。旧版 20ms 在不少游戏里会被判成抖动，本版设为 30ms；需要更快可改回 20 */
        @Volatile
        var tapStrokeMs: Long = 30L

        @Volatile
        var instance: TapService? = null
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var drawView: RoiDrawOverlay? = null
    private var drawWm: WindowManager? = null
    private var drawParams: WindowManager.LayoutParams? = null
    private var gestureWarned = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        // 触发一次重新注册，规避 OEM 缓存旧的 ServiceInfo（丢失 canPerformGestures）导致
        // 升级后"识别到但点不动"。失败不影响主流程。
        try {
            serviceInfo = serviceInfo
        } catch (_: Throwable) {
        }
        // 服务重连时把可能残留的绘制层清掉，保证只有一层
        hideDrawInternal()
    }

    // Read only the active window root package, never its text or descendants.
    @Suppress("DEPRECATION")
    fun inGame(expected:String):Boolean {
        if(expected.isBlank() || instance!==this)return false
        return try{
            val root=rootInActiveWindow ?: return false
            try{root.packageName?.toString()==expected}finally{root.recycle()}
        }catch(_:Exception){false}
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val cap=CaptureService.instance ?: return
        val pkg=event?.packageName?.toString() ?: return
        if(pkg!=packageName && pkg!=cap.gamePackage())cap.invalidateFocus()
    }
    override fun onInterrupt(){CaptureService.instance?.onTapServiceGone()}

    override fun onDestroy() {
        // 同步移除，post 出去可能永远不执行 → 窗口泄漏
        hideDrawInternal()
        val was = instance
        if (instance === this) instance = null
        // 用户在系统设置里关掉无障碍开关 / 被系统解绑 → 让引擎立刻停下来，
        // 不留"还在识别、但永远点不动"的中间态。
        if (was === this) {
            try {
                CaptureService.instance?.onTapServiceGone()
            } catch (_: Throwable) {
            }
        }
        super.onDestroy()
    }

    /** 显示/更新绘制层 */
    fun showDraw(roi: FloatArray) {
        runOnMain { showDrawInternal(roi) }
    }

    fun updateDraw(r: RoiEngine.Result, roi: FloatArray) {
        runOnMain {
            drawView?.let {
                it.result = r
                it.roi = roi.copyOf()
                it.invalidate()
            }
        }
    }

    fun hideDraw() {
        runOnMain { hideDrawInternal() }
    }

    private fun showDrawInternal(roi: FloatArray) {
        val existing = drawView
        if (existing != null && drawWm != null) {
            existing.roi = roi.copyOf()
            existing.invalidate()
            return
        }
        try {
            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            val view = RoiDrawOverlay(this).apply {
                this.roi = roi.copyOf()
            }
            var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            // 刘海/挖孔：TYPE_ACCESSIBILITY_OVERLAY 同样会被系统避开 cutout（横屏右移），
            // 必须显式钉成物理屏尺寸 + 原点(0,0) + cutout 模式，不能依赖 MATCH_PARENT。
            val pw = CaptureService.physW
            val ph = CaptureService.physH
            val lp = WindowManager.LayoutParams(
                if (pw > 0) pw else WindowManager.LayoutParams.MATCH_PARENT,
                if (ph > 0) ph else WindowManager.LayoutParams.MATCH_PARENT,
                // TYPE_ACCESSIBILITY_OVERLAY：不需要悬浮窗权限，且默认在应用层之上
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags,
                android.graphics.PixelFormat.TRANSLUCENT
            )
            lp.gravity = android.view.Gravity.TOP or android.view.Gravity.START
            lp.x = 0; lp.y = 0
            CaptureService.applyCutoutMode(lp)
            // 同 CaptureService：窗口 alpha 必须为 1，否则纯色调试线被混色后无法从裁图扣除。
            wm.addView(view, lp)
            drawWm = wm
            drawView = view
            drawParams = lp
        } catch (t: Throwable) {
            Log.w(TAG, "showDraw failed", t)
            hideDrawInternal()
        }
    }

    /** 横竖屏切换后由 CaptureService 调用：把已挂载的绘制层重新钉到新的物理尺寸。 */
    fun refreshDrawGeometry(w: Int, h: Int) {
        runOnMain {
            val lp = drawParams ?: return@runOnMain
            val v = drawView ?: return@runOnMain
            val wm = drawWm ?: return@runOnMain
            try {
                lp.width = w; lp.height = h
                lp.gravity = android.view.Gravity.TOP or android.view.Gravity.START
                lp.x = 0; lp.y = 0
                CaptureService.applyCutoutMode(lp)
                wm.updateViewLayout(v, lp)
                v.invalidate()
            } catch (t: Throwable) {
                Log.w(TAG, "refreshDrawGeometry failed", t)
            }
        }
    }

    private fun hideDrawInternal() {
        val v = drawView
        val wm = drawWm
        drawView = null
        drawWm = null
        drawParams = null
        if (v != null && wm != null) {
            try {
                wm.removeViewImmediate(v)
            } catch (t: Throwable) {
                Log.w(TAG, "removeDraw failed", t)
            }
        }
    }

    fun tap(x: Float, y: Float, callback: ((Boolean) -> Unit)? = null): Boolean {
        val cap = CaptureService.instance
        if (cap == null || !cap.canDispatch(x,y)) {
            callback?.invoke(false)
            return false
        }

        if (x.isNaN() || y.isNaN() || x < 0f || y < 0f) {
            Log.w(TAG, "tap invalid coords: $x,$y")
            callback?.invoke(false)
            return false
        }

        val path = Path().apply {
            moveTo(x, y)
            // 零长度线段会被部分 ROM 丢弃，加 1px 位移；按钮判定区远大于 1px，不影响命中
            lineTo(x + 1f, y + 1f)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, tapStrokeMs.coerceAtLeast(15L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        val ok = try {
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    callback?.invoke(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    callback?.invoke(false)
                }
            }, null)
        } catch (e: SecurityException) {
            warnGesture("需要在系统设置里重新开启「锻造助手」无障碍开关")
            Log.w(TAG, "dispatchGesture SecurityException", e)
            false
        } catch (e: IllegalStateException) {
            // 服务正在解绑 / 未连接完成
            Log.w(TAG, "dispatchGesture IllegalStateException", e)
            false
        } catch (t: Throwable) {
            Log.w(TAG, "dispatchGesture failed", t)
            false
        }

        if (!ok) callback?.invoke(false)
        return ok
    }

    private fun warnGesture(msg: String) {
        if (gestureWarned) return
        gestureWarned = true
        runOnMain {
            Toast.makeText(applicationContext, "自动点击失败：$msg", Toast.LENGTH_LONG).show()
        }
    }

    private inline fun runOnMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else mainHandler.post { block() }
    }
}
