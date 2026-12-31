package com.forge.assist

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 前台服务：控制栏 + 截图授权 + 识别循环 + 点击。
 * 创建逻辑按连点器简化：onCreate 直接建通知、前台化、加悬浮窗。
 */
class CaptureService : Service() {

    companion object {
        private const val TAG = "CaptureService"
        const val ACTION_ACTIVATE = "com.forge.assist.ACTIVATE"
        const val ACTION_PERMISSION_DENIED = "com.forge.assist.PERMISSION_DENIED"
        const val ACTION_STOP = "com.forge.assist.STOP"
        const val ACTION_TOGGLE = "com.forge.assist.TOGGLE"
        const val ACTION_TOGGLE_DRAW = "com.forge.assist.TOGGLE_DRAW"
        const val ACTION_SELF_CHECK = "com.forge.assist.SELF_CHECK"
        const val CHANNEL_ID = "forge_assist"
        const val NOTI_ID = 1001
        const val PREF_NAME = "forge_roi"

        @Volatile var instance: CaptureService? = null
        @Volatile var pendingProjection: MediaProjection? = null
        @Volatile var pendingRc: Int = -1
        @Volatile var pendingData: Intent? = null
        /** 唯一坐标基准：物理屏像素。框选/裁图/绘制/点击全部换算到它，
         *  不再依赖任何 View 实测宽，也不假设各窗口宽度恰好相等。 */
        @Volatile var physW = 0
        @Volatile var physH = 0
        /** 全屏 overlay 窗口在物理屏上的原点偏移（刘海/挖孔安全区平移）。
         *  状态行会显示它，真机一眼可核对。 */
        @Volatile var originX = 0
        @Volatile var originY = 0
        @Volatile var originVw = 0
        @Volatile var originVh = 0
        @Volatile var cutoutX = 0
        @Volatile var cutoutY = 0

        /** 刘海屏：overlay 窗口默认会被系统避开 cutout，横屏表现为整体右移
         *  （华为「应用顶扩显示」关闭时尤其明显），竖屏表现为下移。
         *  API30+ 用 ALWAYS，28/29 用 SHORT_EDGES 主动声明延伸到耳朵区。 */
        fun applyCutoutMode(lp: WindowManager.LayoutParams) {
            if (Build.VERSION.SDK_INT >= 30) {
                lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= 28) {
                lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        /** 求「本 View 左上角在物理屏上的坐标」。
         *  不单独信 getLocationOnScreen()（官方明确：刘海/letterbox 下窗口原点≠屏幕原点，
         *  且部分 ROM 的屏幕坐标系本身以安全区为原点）。组合三种信息：
         *   ① 屏幕系与窗口系之差 = 窗口被整体平移的量（两者作用于同一 View，可靠）；
         *   ② 窗口宽高与 physW/physH 之差 = 被裁到安全区的量；
         *   ③ DisplayCutout 的 safeInsetLeft/Top（横屏左 / 竖屏上，旋转时系统自动互换）。
         *  最终 offX/offY 同时写回诊断字段，状态行可见。 */
        fun resolveOrigin(v: View): IntArray {
            val pw = physW; val ph = physH
            val vw = v.width; val vh = v.height
            var ox = 0; var oy = 0
            var cx = 0; var cy = 0
            if (pw > 0 && ph > 0) {
                if (Build.VERSION.SDK_INT >= 28) {
                    try {
                        val dc = v.rootWindowInsets?.displayCutout
                        if (dc != null) { cx = dc.safeInsetLeft; cy = dc.safeInsetTop }
                    } catch (_: Throwable) {}
                }
                val ls = IntArray(2); val lw = IntArray(2)
                try { v.getLocationOnScreen(ls) } catch (_: Throwable) {}
                try { v.getLocationInWindow(lw) } catch (_: Throwable) {}
                val dx = ls[0] - lw[0]
                val dy = ls[1] - lw[1]
                when {
                    dx != 0 || dy != 0 -> { ox = dx; oy = dy }
                    vw > 0 && vh > 0 && (vw < pw - 1 || vh < ph - 1) -> {
                        ox = cx; oy = cy
                        if (ox == 0 && oy == 0) {
                            // 低版本厂商私有刘海：用尺寸差兜底（只可能是左/上）
                            ox = Math.max(0, pw - vw); oy = Math.max(0, ph - vh)
                        }
                    }
                }
            }
            originX = ox; originY = oy; originVw = vw; originVh = vh
            cutoutX = cx; cutoutY = cy
            return intArrayOf(ox, oy)
        }

    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val captureThread = HandlerThread("forge-capture")
    private lateinit var captureHandler: Handler

    private var wm: WindowManager? = null
    private var panel: ControlPanel? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var serviceDraw: RoiDrawOverlay? = null
    private var serviceDrawParams: WindowManager.LayoutParams? = null
    private var editorView: BoxEditorView? = null
    private var editorParams: WindowManager.LayoutParams? = null

    @Volatile var running = false
        private set
    private val inFlight = AtomicBoolean(false)
    // Capture thread owns the tracker. The UI publishes immutable normalized geometry.
    private val tracker=Tracker()
    @Volatile private var economy=true
    private var logicalW=1584
    private val defaultRoi=floatArrayOf(.288f,.61f,.724f,.84f)
    private val defaultCross=floatArrayOf(.897f,.7694f)
    @Volatile private var roi=defaultRoi.copyOf()
    @Volatile private var cross=defaultCross.copyOf()
    @Volatile private var boxEditing=false
    @Volatile private var drawVisible=false
    @Volatile private var selected=""
    @Volatile private var preview=true
    @Volatile private var manualCross=false
    @Volatile private var tuning=false
    @Volatile private var baseLead=50
    @Volatile private var lead=50
    @Volatile private var attempts=0
    @Volatile private var completed=0
    @Volatile private var blocked=0
    @Volatile private var lastFocusChange=0L
    @Volatile private var layoutAllowed=true
    private var checkAt=0L
    private var inGame=false
    private var lastFrame=-1L
    private var awaiting=-1L
    private var lastUi=-1L
    private var lastStage=""
    @Volatile private var projection: MediaProjection? = null
    private var mpCallback: MediaProjection.Callback? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null

    private var screenW = 0
    private var screenH = 0
    private var densityDpi = 1

    private var fgStarted = false
    private var fgType = 0
    private var permissionPending = false
    private var permissionTimeout: Runnable? = null
    @Volatile private var statusText = "未开始"
    private var lastFrameStatus = ""


    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        captureThread.start()
        captureHandler = Handler(captureThread.looper)
        instance = this
        loadRoiPrefs()
        createChannel()
        ensureControlForeground()
        addPanel()
        updateNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if(projection==null)ensureControlForeground()
        when (intent?.action) {
            ACTION_TOGGLE -> toggleEngine()
            ACTION_STOP -> shutdownAll("已停止")
            ACTION_TOGGLE_DRAW -> toggleDrawVisible()
            ACTION_SELF_CHECK -> selfCheck()
            ACTION_PERMISSION_DENIED -> onCaptureDenied()
            ACTION_ACTIVATE -> {
                addPanel()
                val p = pendingProjection
                val rc = pendingRc
                val data = pendingData
                if (p != null) {
                    pendingProjection = null; pendingRc = -1; pendingData = null
                    activateProjection(p)
                } else if (rc == android.app.Activity.RESULT_OK && data != null) {
                    pendingRc = -1; pendingData = null
                    onCaptureConsent(rc, data)
                }
            }
            else -> { addPanel(); updatePanel() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        instance = null
        running = false
        inFlight.set(false)
        clearPending()
        removeBoxEditor()
        mainHandler.removeCallbacksAndMessages(null)
        removeDrawOverlayNow()
        removePanel()
        captureHandler.post { releaseCapture() }
        releaseProjection()
        try { captureThread.quitSafely() } catch (_: Throwable) {}
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Throwable) {}
        fgStarted = false; fgType = 0
        super.onDestroy()
    }

    // ================= 前台服务 =================

    private fun ensureControlForeground() {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ensureForeground(type)
    }

    private fun ensureProjectionForeground() {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        ensureForeground(type)
    }

    private fun ensureForeground(type: Int) {
        if (fgStarted && fgType == type) return
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTI_ID, buildNotification(), type)
            else startForeground(NOTI_ID, buildNotification())
            fgStarted = true; fgType = type
        } catch (t: Throwable) {
            Log.w(TAG, "startForeground failed type=$type", t)
            try { startForeground(NOTI_ID, buildNotification()); fgStarted = true; fgType = 0 } catch (_: Throwable) {}
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "锻造助手", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun buildNotification(): Notification {
        val pi = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val toggle = PendingIntent.getService(this, 1, Intent(this, CaptureService::class.java).setAction(ACTION_TOGGLE), pi)
        val stop = PendingIntent.getService(this, 2, Intent(this, CaptureService::class.java).setAction(ACTION_STOP), pi)
        val content = PendingIntent.getActivity(this, 3, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), pi)
        val b = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if(preview) "锻造助手 · 只识别" else "锻造助手 · 自动出锤")
            .setContentText(statusText)
            .setContentIntent(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, if (running) "暂停" else "开始", toggle)
            .addAction(0, "停止", stop)
        if (permissionPending) {
            val auth = PendingIntent.getActivity(this, 4, Intent(this, PermissionBridgeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), pi)
            b.addAction(0, "去授权", auth)
        }
        return b.build()
    }

    private fun updateNotification() {
        try {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTI_ID, buildNotification())
        } catch (_: Throwable) {}
    }

    // ================= 控制栏 =================

    /** 全屏 overlay 一律显式钉死为「物理屏尺寸 + 原点 (0,0)」。
     *  MATCH_PARENT 会被 ROM 按安全区解释（刘海横屏右移），正是偏移来源。 */
    private fun fullW() = screenW.takeIf { it > 0 } ?: physW.takeIf { it > 0 }
        ?: WindowManager.LayoutParams.MATCH_PARENT
    private fun fullH() = screenH.takeIf { it > 0 } ?: physH.takeIf { it > 0 }
        ?: WindowManager.LayoutParams.MATCH_PARENT

    private fun applyFullScreenGeometry(lp: WindowManager.LayoutParams) {
        lp.width = fullW(); lp.height = fullH()
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = 0; lp.y = 0
        applyCutoutMode(lp)
    }

    private fun addPanel() {
        if (panel != null) return
        try {
            val w = wm ?: (getSystemService(WINDOW_SERVICE) as WindowManager).also { wm = it }
            refreshMetrics()
            val p = ControlPanel(this,
                onToggle = { toggleEngine() },
                onClose = { shutdownAll("已关闭") },
                onBoxToggle = { toggleBox() },
                onDrawToggle = { toggleDrawVisible() },
                onCalibrate = { calibrateBar() },
                onAuto = { enableAutomatic() })
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            lp.gravity = Gravity.TOP or Gravity.START
            lp.x = dp(12)
            lp.y = dp(22)
            // 控制栏不是全屏窗口，但同样要声明 cutout 模式，否则横屏被系统右移后
            // parkPanelOutsideRoi 的物理坐标计算也会跟着错。
            applyCutoutMode(lp)
            w.addView(p, lp)
            panel = p; panelParams = lp
            updatePanel()
        } catch (t: Throwable) {
            Log.e(TAG, "addPanel failed", t)
            setStatus("控制栏创建失败：" + (t.message ?: ""), true)
            toast("控制栏创建失败：" + (t.message ?: ""))
        }
    }

    private fun removePanel() {
        val v = panel ?: return
        panel = null; panelParams = null
        try { wm?.removeViewImmediate(v) } catch (_: Throwable) {}
    }

    /** 第二道保险：部分 ROM 会忽略 setExcludeFromCapture。与其事后按颜色擦，
     *  不如让常驻控制栏根本不落在用户框选的 ROI 里。只在相交时才挪，
     *  用户自己拖到安全位置时完全无感。 */
    private fun parkPanelOutsideRoi() {
        val v = panel ?: return
        val lp = panelParams ?: return
        val pw = physW.takeIf { it > 0 } ?: return
        val ph = physH.takeIf { it > 0 } ?: return
        val vw = (v.width.takeIf { it > 0 } ?: dp(200)).toFloat()
        val vh = (v.height.takeIf { it > 0 } ?: dp(56)).toFloat()
        val rx0 = roi[0] * pw; val ry0 = roi[1] * ph
        val rx1 = roi[2] * pw; val ry1 = roi[3] * ph
        val cx = lp.x.toFloat(); val cy = lp.y.toFloat()
        val hit = cx < rx1 && cx + vw > rx0 && cy < ry1 && cy + vh > ry0
        if (!hit && cx+vw<=pw && cy+vh<=ph) return
        val rightX = (pw - vw - dp(8)).coerceAtLeast(0f).toInt()
        val bottomY = (ph - vh - dp(8)).coerceAtLeast(0f).toInt()
        val topRightHit = rx1 > rightX && ry0 < vh + dp(8)
        lp.x = rightX
        lp.y = if (topRightHit) bottomY else 0
        try { wm?.updateViewLayout(v, lp) } catch (t: Throwable) { Log.w(TAG, "parkPanelOutsideRoi failed", t) }
    }

    /** 编辑层是全屏窗口，会盖住控制栏；把控制栏重新加一遍即可回到最上层。 */
    private fun bringPanelToFront() {
        val v = panel ?: return
        val lp = panelParams ?: return
        try {
            wm?.removeViewImmediate(v)
            wm?.addView(v, lp)
        } catch (t: Throwable) {
            Log.w(TAG, "bringPanelToFront failed", t)
        }
    }

    private fun enableAutomatic(){
        if(!preview || boxEditing)return
        // The change is an explicit action on the visible control, never triggered by a frame.
        invalidateFocus()
        preview=false
        drawVisible=false
        tuning=getSharedPreferences(PREF_NAME,MODE_PRIVATE).getBoolean("tuning",false)
        captureHandler.post{tracker.reset();checkAt=0;inGame=false;awaiting=-1}
        removeDrawOverlayNow()
        setStatus(if(running)"自动 · 重新定位" else "自动 · 点 ▶ 开始")
        updatePanel()
        toast("已转自动出锤，选卡由你操作")
    }
    private fun updatePanel() {
        panel?.setPreview(preview)
        panel?.setRunning(running)
        panel?.setStatus(statusText)
        panel?.setDrawEnabled(drawVisible)
    }

    private fun setStatus(msg: String, error: Boolean = false) {
        if (Looper.myLooper() != Looper.getMainLooper()) { mainHandler.post { setStatus(msg, error) }; return }
        lastFrameStatus = ""
        statusText = msg
        panel?.setStatus(msg, error)
        updateNotification()
    }

    // ================= 启停 =================

    private fun toggleEngine() {
        if (running) pauseEngine() else startEngine()
    }

    private fun startEngine() {
        if (running) return
        if (TapService.instance == null) {
            setStatus("无障碍未连接，无法自动点击", true)
            toast("请先开启无障碍服务")
            openAccessibilitySettings()
            return
        }
        if(selected.isBlank() || boxEditing || panel==null){toast("请先选择游戏并完成框选");return}
        val p = projection
        if (p == null) { requestCapturePermission(); return }
        ensureProjectionForeground()
        running = true
        updatePanel()
        setStatus(if(preview)"只识别 · 等待游戏" else "自动 · 等待游戏")
        parkPanelOutsideRoi()
        captureHandler.post { doStartCapture(p) }
    }

    private fun pauseEngine() {
        if (!running) return
        running = false
        inFlight.set(false)
        // Keep the same VirtualDisplay while paused, but detach its image sink.
        // A projection token cannot be used to create a second display on Android 14+.
        captureHandler.post {
            try{virtualDisplay?.surface=null}catch(_:Throwable){}
            latestResult=null
            tracker.reset()
        }
        removeDrawOverlayNow()
        setStatus("已暂停 · 点 ▶ 继续")
        updatePanel()
    }


    private fun shutdownAll(reason: String) {
        running = false
        inFlight.set(false)
        clearPending()
        captureHandler.post { releaseCapture() }
        mainHandler.post {
            removeBoxEditor()
            removeDrawOverlayNow()
            releaseProjection()
            removePanel()
            try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Throwable) {}
            fgStarted = false; fgType = 0
            if (instance === this) instance = null
            toast(reason)
            stopSelf()
        }
    }

    fun onTapServiceGone() {
        if (!running) return
        pauseEngine()
        setStatus("无障碍服务已断开", true)
    }

    // ================= 截图授权 =================

    private fun requestCapturePermission() {
        if (permissionPending) return
        permissionPending = true
        setStatus("等待录屏授权…")
        updateNotification()
        val timeout = Runnable {
            if (permissionPending) { clearPending(); setStatus("录屏授权超时，请重试", true) }
        }
        permissionTimeout = timeout
        mainHandler.postDelayed(timeout, 30_000)
        launchBridge()
    }

    private fun launchBridge() {
        try {
            startActivity(Intent(this, PermissionBridgeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
        } catch (t: Throwable) {
            setStatus("无法打开授权页：" + (t.message ?: ""), true)
            toast("请从通知栏点“去授权”")
        }
    }

    fun onCaptureConsent(resultCode: Int, data: Intent) {
        mainHandler.post {
            clearPending()
            ensureProjectionForeground()
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val p = try { mpm.getMediaProjection(resultCode, data) } catch (t: Throwable) { Log.e(TAG, "getMediaProjection", t); null }
            if (p == null) {
                ensureControlForeground()
                setStatus("截图授权失败，请重试", true)
                toast("截图授权失败：请再点一次开始")
                return@post
            }
            activateProjection(p)
        }
    }

    fun onCaptureDenied() {
        clearPending()
        ensureControlForeground()
        setStatus("未授权截图")
        toast("未授权截图")
    }

    fun activateProjection(p: MediaProjection) {
        if (running) { try { p.stop() } catch (_: Throwable) {} ; return }
        releaseProjection()
        projection = p
        registerProjectionCallback(p)
        ensureProjectionForeground()
        addPanel()
        startEngine()
    }

    private fun registerProjectionCallback(p: MediaProjection) {
        if (mpCallback != null) return
        val cb = object : MediaProjection.Callback() {
            override fun onStop() { if(projection===p)onProjectionStopped(p) }
            override fun onCapturedContentResize(width:Int,height:Int){
                if(projection!==p || width<1 || height<1)return
                layoutAllowed = physH>0 && width>height && kotlin.math.abs(width.toFloat()/height - physW.toFloat()/physH)<.035f
                invalidateFocus()
            }
        }
        p.registerCallback(cb, mainHandler)
        mpCallback = cb
    }

    private fun onProjectionStopped(p: MediaProjection) {
        if (projection !== p) return
        running = false
        inFlight.set(false)
        captureHandler.post { releaseCapture() }
        removeDrawOverlayNow()
        releaseProjection()
        ensureControlForeground()
        setStatus("截图权限被系统收回，请重新开始", true)
        toast("截图被系统停止，请重新点开始")
        updatePanel()
    }

    private fun releaseProjection() {
        val p = projection ?: return
        projection = null
        try { mpCallback?.let { p.unregisterCallback(it) } } catch (_: Throwable) {}
        mpCallback = null
        try { p.stop() } catch (_: Throwable) {}
    }

    private fun clearPending() {
        permissionPending = false
        permissionTimeout?.let { mainHandler.removeCallbacks(it) }
        permissionTimeout = null
    }

    // ================= 截图与识别 =================

    private fun doStartCapture(p: MediaProjection) {
        try {
            if (!running || projection !== p) return
            refreshMetrics()
            // Keep calibration, pointer speed and hit geometry on a common 720-high grid.
            logicalW=(360f*maxOf(screenW,screenH)/minOf(screenW,screenH).coerceAtLeast(1)+.5f).toInt()*2
            if(logicalW !in 1190..1770)throw IllegalArgumentException("暂不支持这个屏幕比例")
            val ch=if(economy)540 else 720
            val cw=(logicalW*ch/1440f+.5f).toInt()*2
            tracker.reset(); awaiting=-1; lastFrame=-1; checkAt=0; inGame=false
            layoutAllowed=screenW>screenH
            invalidateFocus()
            val old=imageReader
            val reader=ImageReader.newInstance(cw,ch,PixelFormat.RGBA_8888,3)
            reader.setOnImageAvailableListener({ r -> processImage(r) },captureHandler)
            imageReader=reader
            val vd=virtualDisplay
            try{
                if(vd==null){
                    virtualDisplay=p.createVirtualDisplay("forge-capture",cw,ch,densityDpi.coerceAtLeast(1),
                        android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                        reader.surface,null,captureHandler) ?: throw IllegalStateException("创建共享画面失败")
                }else{
                    vd.resize(cw,ch,densityDpi.coerceAtLeast(1))
                    vd.surface=reader.surface
                }
            }finally{old?.close()}
            mainHandler.post {
                if (running) {
                    applyDrawVisibility()
                    setStatus("识别中…")
                    updatePanel()
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "start capture failed", t)
            running = false
            releaseCapture()
            mainHandler.post { releaseProjection(); ensureControlForeground(); removeDrawOverlayNow(); setStatus("启动失败：" + (t.message ?: ""), true); updatePanel() }
        }
    }

    private fun releaseCapture() {
        try { imageReader?.setOnImageAvailableListener(null, null) } catch (_: Throwable) {}
        try { virtualDisplay?.release() } catch (_: Throwable) {}
        virtualDisplay = null
        try { imageReader?.close() } catch (_: Throwable) {}
        imageReader = null
        latestResult=null
        tracker.reset()
    }

    @Volatile private var latestResult: RoiEngine.Result?=null
    private val drawRunnable=Runnable {
        val r=latestResult ?: return@Runnable
        if(!running || boxEditing)return@Runnable
        if(drawVisible)showResult(r)
        if(r.reason!=lastFrameStatus){
            lastFrameStatus=r.reason
            statusText=r.reason
            panel?.setStatus(r.reason)
        }
    }

    fun readout()=if(preview)"只识别 · 预判 $attempts 次，未点击"
        else "自动 · 手势完成 $completed 次，拦截或取消 $blocked 次。手势完成不代表命中。"
    fun invalidateFocus(){lastFocusChange=SystemClock.uptimeMillis()}
    fun canDispatch(x:Float,y:Float):Boolean{
        return instance===this && running && !preview && !boxEditing && layoutAllowed &&
            physW>physH && x/physW in .815f.. .95f && y/physH in .705f.. .833f &&
            SystemClock.uptimeMillis()-lastFocusChange>190
    }
    fun gamePackage()=selected
    private fun publish(now:Long,stage:String,show:Boolean=false){
        // Throttle text and optional guides, never the capture loop.
        val interval=when {
            drawVisible && show -> 48L
            stage==lastStage -> 350L
            else -> 110L
        }
        if(lastUi>=0 && now-lastUi<interval)return
        lastUi=now;lastStage=stage
        val t=tracker
        val r=RoiEngine.Result()
        val a=roi
        val dx=(a[2]-a[0]).coerceAtLeast(.01f)
        val dy=(a[3]-a[1]).coerceAtLeast(.01f)
        fun x(n:Int)=(n.toFloat()/t.width-a[0])/dx
        fun y(n:Int)=(n/720f-a[1])/dy
        if(show && t.marker>=0 && t.width>0){
            r.ok=true;r.pointerConf=1f;r.pointerX=x(t.actualX(t.marker))
            r.judgeY0=y(t.actualY(t.cy-18));r.judgeY1=y(t.actualY(t.cy+18))
            if(t.left>0 && t.state>=Tracker.TRACK){r.greatX0=x(t.actualX(t.left));r.greatX1=x(t.actualX(t.right))}
        }else r.hold=true
        r.reason=(if(preview)"只识别 $attempts" else "自动 $completed") + " · " + stage
        latestResult=r
        mainHandler.removeCallbacks(drawRunnable)
        mainHandler.post(drawRunnable)
    }
    private fun idle(now:Long,msg:String){
        tracker.reset();awaiting=-1;lastFrame=-1
        publish(now,msg)
    }
    private fun processImage(reader: ImageReader) {
        val img=try{reader.acquireLatestImage()}catch(_:Throwable){null} ?: return
        try{
            if(!running || reader!==imageReader || boxEditing){tracker.reset();return}
            val now=SystemClock.uptimeMillis()
            if(!layoutAllowed || physW<=physH || kotlin.math.abs(img.width.toFloat()/img.height-physW.toFloat()/physH)>.035f){
                idle(now,"等待全屏横屏");return
            }
            if(now-lastFocusChange<190){inGame=false;checkAt=0;idle(now,"切换窗口");return}
            val service=TapService.instance
            if(service==null){idle(now,"无障碍已断开");return}
            val checkedHere=now>=checkAt
            if(checkedHere){
                inGame=service.inGame(selected)
                checkAt=now+240L
            }
            if(!inGame){idle(now,"等待指定游戏");return}
            val p=img.planes.firstOrNull()?:return
            if(p.pixelStride!=4 || p.rowStride%4!=0 || (img.height!=540 && img.height!=720)){
                idle(now,"画面格式不支持");return
            }
            val stamp=img.timestamp/1_000_000L
            val age=System.nanoTime()/1_000_000L-stamp
            if(age in 81L..9999L){idle(now,"画面延迟");return}
            // Compare clocks after foreground IPC so it cannot backdate this frame.
            val sampled=SystemClock.uptimeMillis()
            val frame=if(age in 0L..80L) sampled-age else now
            if(frame<=lastFrame)return
            if(lastFrame>=0 && frame-lastFrame>105){tracker.reset();awaiting=-1}
            lastFrame=frame
            val t=tracker
            val a=roi
            val target=cross
            t.bounds((a[0]*logicalW).toInt(),(a[1]*720).toInt(),(a[2]*logicalW).toInt(),(a[3]*720).toInt(),
                (target[0]*logicalW).toInt(),(target[1]*720).toInt())
            val fire=t.stepRGBA(p.buffer,img.width,img.height,p.rowStride,logicalW,frame,lead)
            if(t.state==Tracker.WAIT){awaiting=-1;publish(now,t.reason.ifEmpty{"未见判定条"});return}
            val tx=if(manualCross)target[0] else (t.hx+.5f)/t.width
            val ty=if(manualCross)target[1] else (t.hy+.5f)/720f
            val x=tx*physW;val y=ty*physH
            val dx=tx*t.width-t.hx;val dy=ty*720-t.hy
            if(t.state>=Tracker.SEEK && (dx*dx+dy*dy>54*54 || tx !in .815f.. .95f || ty !in .705f.. .833f)){
                idle(now,"十字偏 · 长按标");return
            }
            if(awaiting>=0){
                val lag=frame-awaiting
                if(lag !in 0L..165L)awaiting=-1
                else if(t.state==Tracker.COOL && lag>=18){
                    if(tuning){
                        val delay=(lag.toInt()-16).coerceIn((baseLead-30).coerceAtLeast(0),(baseLead+30).coerceAtMost(135))
                        lead=(lead*.76+delay*.24+.5).toInt()
                    }
                    awaiting=-1
                }
            }
            var submitted=false
            if(fire && running && !boxEditing && now-lastFocusChange>190){
                attempts++
                if(!preview && inFlight.compareAndSet(false,true)){
                    val expiry=Runnable {inFlight.set(false)}
                    mainHandler.postDelayed(expiry,160)
                    // One live foreground check per firing frame. Never accept a cached package alone.
                    if(canDispatch(x,y) && (checkedHere || service.inGame(selected)) && SystemClock.uptimeMillis()-now<=34 &&
                        service===TapService.instance && canDispatch(x,y)){
                        awaiting=frame
                        submitted=service.tap(x,y){ok->
                            mainHandler.removeCallbacks(expiry);inFlight.set(false)
                            if(ok)completed++ else blocked++
                        }
                    }else{
                        mainHandler.removeCallbacks(expiry);inFlight.set(false);blocked++
                        inGame=false;checkAt=0
                    }
                }
            }
            if(fire && !preview && !submitted){
                // No gesture was accepted. Re-evaluate the next fresh frame normally.
                t.unsubmitted(frame)
                if(awaiting==frame)awaiting=-1
            }
            val stage=when{
                !preview && blocked>=2 && completed==0 -> "点击受阻"
                else -> when(t.state){
                Tracker.COOL->"右锤未亮"
                Tracker.TRACK,Tracker.FIRE->when(t.kind){
                    Tracker.ALL_ORANGE -> "全橙判定"
                    Tracker.ALL_YELLOW -> "全黄判定"
                    Tracker.ORANGE_ONLY -> "纯橙 "+lead+"ms"
                    Tracker.YELLOW_ONLY -> "纯黄 "+lead+"ms"
                    else -> (if(t.preferGreat || !t.fastRight)"橙优先 " else "快敲 ")+lead+"ms"
                }
                else->t.reason.ifEmpty{"定位中"}
                }
            }
            publish(now,stage,true)
        }catch(e:Exception){
            idle(SystemClock.uptimeMillis(),"取帧中断");Log.w(TAG,"frame rejected",e)
        }finally{img.close()}
    }

    private fun loadRoiPrefs() {
        val p=getSharedPreferences(PREF_NAME,MODE_PRIVATE)
        selected=p.getString("game","").orEmpty()
        preview=p.getBoolean("preview",true)
        economy=p.getBoolean("economy",true)
        tracker.adjustCadence=p.getBoolean("cadence",true)
        tracker.fastRight=p.getBoolean("fastRight",true)
        tracker.preferGreat=p.getBoolean("preferGreat",true)
        drawVisible=preview
        baseLead=p.getInt("lead",50).coerceIn(0,120);lead=baseLead
        tuning=p.getBoolean("tuning",false) && !preview
        parseFloats(p.getString("roi",""),4)?.let { roi=it }
        parseFloats(p.getString("cross",""),2)?.let { cross=it }
        manualCross=p.getBoolean("manualCross",!cross.contentEquals(defaultCross))
        statusText=if(preview)"只识别 · 不点击" else "自动 · 点 ▶ 开始"
    }

    private fun saveRoiPrefs() {
        try {
            getSharedPreferences(PREF_NAME, MODE_PRIVATE).edit()
                .putString("roi", roi.joinToString(","))
                .putString("cross", cross.joinToString(","))
                .putBoolean("manualCross",manualCross)
                .apply()
        } catch (_: Throwable) {
        }
    }

    private fun parseFloats(s: String?, n: Int): FloatArray? {
        if (s.isNullOrBlank()) return null
        val a = s.split(',').mapNotNull { it.toFloatOrNull() }
        return if (a.size == n) FloatArray(n) { a[it] } else null
    }

    private fun calibrateBar() {
        if(boxEditing){boxEditing=false;removeBoxEditor()}
        roi=defaultRoi.copyOf();cross=defaultCross.copyOf();manualCross=false;saveRoiPrefs()
        invalidateFocus()
        captureHandler.post{tracker.reset()}
        applyDrawVisibility()
        setStatus("已恢复默认框位")
    }

    // ================= 框位编辑 + 绘制层 =================

    /** 「框」按钮：切换「用户拖框模式」与「识别运行模式」。不碰 running/悬浮球暂停。 */
    private fun toggleBox() {
        if(!boxEditing && physW<=physH){toast("进入游戏横屏后再标定");return}
        invalidateFocus()
        boxEditing = !boxEditing
        if (boxEditing) {
            removeDrawOverlayNow()
            addBoxEditor()
            bringPanelToFront()
            setStatus("框选中 · 已停手")
        } else {
            removeBoxEditor()
            saveRoiPrefs()
            captureHandler.post{tracker.reset()}
            applyDrawVisibility()
            setStatus("框位已保存，识别恢复")
        }
        updatePanel()
    }

    private fun addBoxEditor() {
        if (editorView != null) return
        try {
            val w = wm ?: (getSystemService(WINDOW_SERVICE) as WindowManager).also { wm = it }
            val v = BoxEditorView(this,
                onRoiChanged = { r -> roi = r; saveRoiPrefs() },
                onCrossChanged = { c -> cross = c; manualCross=true; saveRoiPrefs() },
                onRequestFinish = { if (boxEditing) toggleBox() },
            ).apply { roi = this@CaptureService.roi.copyOf(); cross = this@CaptureService.cross.copyOf() }
            val lp = WindowManager.LayoutParams(
                fullW(), fullH(),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            applyFullScreenGeometry(lp)
            w.addView(v, lp)
            editorView = v; editorParams = lp
        } catch (t: Throwable) {
            Log.w(TAG, "addBoxEditor failed", t)
            toast("框位编辑层创建失败：" + (t.message ?: ""))
        }
    }

    private fun removeBoxEditor() {
        val v = editorView ?: return
        editorView = null; editorParams = null
        try { wm?.removeViewImmediate(v) } catch (_: Throwable) {}
    }

    /** 「框开/框关」：只切绘制层，引擎/点击/取帧照常跑。
     *  按钮文字与状态提示严格同义：框开↔绘制已开启，框关↔绘制已关闭。 */
    private fun toggleDrawVisible() {
        drawVisible = !drawVisible
        if (drawVisible) applyDrawVisibility() else removeDrawOverlayNow()
        setStatus(if (drawVisible) "绘制已开启" else "绘制已关闭 · 引擎继续运行")
        updatePanel()
    }

    private fun applyDrawVisibility() {
        if (!running || boxEditing || !drawVisible) { removeDrawOverlayNow(); return }
        // 以前 tap 存在时只 showDraw、不移除已挂的 serviceDraw，
        // 两个不同窗口的绘制层同时存在 → 两条青线各自等自己的 VSync → 看着像"追不上"。
        removeServiceDrawOnly()
        val tap = TapService.instance
        if (tap != null) tap.showDraw(roi) else addServiceDrawOverlay()
    }

    private fun removeServiceDrawOnly() {
        serviceDraw?.let { try { wm?.removeViewImmediate(it) } catch (_: Throwable) {} }
        serviceDraw = null; serviceDrawParams = null
    }

    private fun showResult(r: RoiEngine.Result) {
        // 只更新真正在显示的那一份，绝不两条路径都喂。
        if (serviceDraw != null) {
            serviceDraw?.let {
                it.result = r
                it.roi = roi.copyOf()
                it.invalidate()
            }
        } else {
            TapService.instance?.updateDraw(r, roi)
        }
    }

    private fun addServiceDrawOverlay() {
        if (serviceDraw != null) return
        try {
            val w = wm ?: (getSystemService(WINDOW_SERVICE) as WindowManager).also { wm = it }
            val v = RoiDrawOverlay(this).apply {
                roi = this@CaptureService.roi.copyOf()
            }
            val lp = WindowManager.LayoutParams(
                fullW(), fullH(),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            applyFullScreenGeometry(lp)
            // 绝对不能设窗口 alpha：0.79 会把所有"纯色调试线"混成非纯色，
            // View 背景是透明的，不画背景的地方本来就不遮挡画面，alpha 保持 1 是安全的。
            w.addView(v, lp)
            serviceDraw = v; serviceDrawParams = lp
        } catch (t: Throwable) { Log.w(TAG, "addServiceDrawOverlay failed", t) }
    }

    private fun removeDrawOverlayNow() {
        TapService.instance?.hideDraw()
        serviceDraw?.let { try { wm?.removeViewImmediate(it) } catch (_: Throwable) {} }
        serviceDraw = null; serviceDrawParams = null
    }

    // ================= 自检/辅助 =================

    private fun selfCheck() {
        addPanel()
        val ov = PermCheck.overlayStatus(this)
        val a11y = PermCheck.a11yOk(this)
        val msg = "控制栏:${if (panel != null) "已显示" else "失败"} 无障碍:${if (a11y) "已连接" else "未连接"} $ov.detail"
        setStatus(msg)
        toast(msg)
    }

    override fun onConfigurationChanged(newConfig:android.content.res.Configuration){
        super.onConfigurationChanged(newConfig)
        onConfigChanged()
    }
    private fun onConfigChanged() {
        invalidateFocus()
        mainHandler.post {
            refreshMetrics()
            // 横竖屏切换后 cutout 的 safeInsetLeft/Top 会互换、物理宽高也会变，
            // 已挂载的 overlay 必须重新钉到新的物理尺寸，否则又用上一朝向的窗口 → 左偏。
            refreshOverlayGeometry()
            val p = projection
            invalidateFocus()
            if (running && p != null) captureHandler.post { if (running) doStartCapture(p) }
            parkPanelOutsideRoi()
        }
    }

    private fun refreshOverlayGeometry() {
        val w = wm ?: return
        val pairs = arrayOf<Pair<WindowManager.LayoutParams?, View?>>(
            editorParams to editorView, serviceDrawParams to serviceDraw)
        for ((lp, v) in pairs) {
            if (lp == null || v == null) continue
            try {
                applyFullScreenGeometry(lp)
                w.updateViewLayout(v, lp)
                v.invalidate()
            } catch (t: Throwable) { Log.w(TAG, "refresh overlay geometry failed", t) }
        }
        TapService.instance?.refreshDrawGeometry(fullW(), fullH())
    }

    @Suppress("DEPRECATION")
    private fun refreshMetrics() {
        val windowManager = wm ?: (getSystemService(WINDOW_SERVICE) as WindowManager).also { wm = it }
        val m = DisplayMetrics()
        try { windowManager.defaultDisplay.getRealMetrics(m) } catch (_: Throwable) { windowManager.defaultDisplay.getMetrics(m) }
        var pw = m.widthPixels
        var ph = m.heightPixels
        // 只在"当前是横屏但 metrics 报了竖屏尺寸"时才互换，反之亦然。
        // 旧版无条件 pw<ph 就交换，竖屏设备上会把 VirtualDisplay 建成横屏，
        // 整帧被压扁，框选与裁图彻底对不上。
        val rot = try { windowManager.defaultDisplay.rotation } catch (_: Throwable) { 0 }
        val landscape = rot == android.view.Surface.ROTATION_90 || rot == android.view.Surface.ROTATION_270
        if (pw > 0 && ph > 0 && ((landscape && pw < ph) || (!landscape && pw > ph))) {
            val t = pw; pw = ph; ph = t
        }
        // doStartCapture 把宽高偶数化后建 ImageReader；框选/绘制/点击的基准必须
        // 用同一份偶数化值，否则裁图与绿框之间永远差 0~1px。
        if (pw > 0) screenW = pw - (pw % 2)
        if (ph > 0) screenH = ph - (ph % 2)
        physW = screenW
        physH = screenH
        if (m.densityDpi > 0) densityDpi = m.densityDpi
    }

    private fun openAccessibilitySettings() {
        try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) {}
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun toast(msg: String) {
        mainHandler.post { try { Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show() } catch (_: Throwable) {} }
    }
}
