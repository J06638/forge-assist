package com.forge.assist

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import java.util.Locale

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences(CaptureService.PREF_NAME, MODE_PRIVATE) }
    private val ink=Color.rgb(242,246,251)
    private val soft=Color.rgb(168,184,203)
    private val amber=Color.rgb(255,188,96)
    private val teal=Color.rgb(122,223,199)
    private val base=Color.rgb(16,22,30)
    private val handler=Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout
    private lateinit var game: Button
    private lateinit var a11y: Button
    private lateinit var overlay: Button
    private lateinit var start: Button
    private lateinit var test: Button
    private lateinit var tune: Switch
    private lateinit var economy: Switch
    private lateinit var cadence: Switch
    private lateinit var fastRight: Switch
    private lateinit var greatFirst: Switch
    private lateinit var value: TextView
    private lateinit var slider: SeekBar
    private lateinit var status: TextView
    private val active get()=CaptureService.instance!=null
    private fun dp(n:Int)=(n*resources.displayMetrics.density+0.5f).toInt()
    private fun rounded(color:Int,radius:Int=14)=GradientDrawable().apply{
        cornerRadius=dp(radius).toFloat()
        setColor(color)
    }
    private fun put(parent:LinearLayout,v:View,top:Int=0,h:Int=-2){
        parent.addView(v,LinearLayout.LayoutParams(-1,if(h>0)dp(h) else h).apply { topMargin=dp(top) })
    }
    private fun label(p:LinearLayout,s:String,size:Int=14,c:Int=soft,bold:Boolean=false,gap:Int=6)=TextView(this).apply{
        text=s;textSize=size.toFloat();setTextColor(c)
        if(bold)setTypeface(typeface,Typeface.BOLD)
        setLineSpacing(dp(2).toFloat(),1f);put(p,this,gap)
    }
    private fun box(name:String)=LinearLayout(this).apply{
        orientation=LinearLayout.VERTICAL;background=rounded(Color.rgb(26,35,47),20)
        setPadding(dp(18),dp(13),dp(18),dp(16));put(root,this,14)
        label(this,name,13,teal,true,0)
    }
    private fun button(p:LinearLayout,s:String,primary:Boolean=false,fn:()->Unit)=Button(this).apply{
        isAllCaps=false;text=s;textSize=if(primary)17f else 15f;setTextColor(if(primary)base else ink)
        gravity=if(primary)Gravity.CENTER else Gravity.CENTER_VERTICAL or Gravity.START
        setPadding(dp(15),dp(10),dp(15),dp(10));minimumHeight=dp(48)
        background=rounded(if(primary)amber else Color.rgb(39,52,68))
        setOnClickListener{fn()};put(p,this,if(primary)18 else 9)
    }
    private fun toggle(p:LinearLayout,s:String,key:String,initial:Boolean)=Switch(this).apply{
        text=s;textSize=16f;setTextColor(ink);isChecked=prefs.getBoolean(key,initial)
        setOnCheckedChangeListener { _,checked->prefs.edit().putBoolean(key,checked).apply();refresh() }
        put(p,this,4,46)
    }
    private fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
    private fun chosen()=prefs.getString("game","").orEmpty()
    private fun notificationsOff()=Build.VERSION.SDK_INT>=33 &&
        checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        val scroll=ScrollView(this).apply { isFillViewport=true; setBackgroundColor(base) }
        root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(20),dp(22),dp(20),dp(34))
        }
        scroll.addView(root,FrameLayout.LayoutParams(-1,-2))
        setContentView(scroll)
        val hero=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER_VERTICAL
        }
        put(root,hero)
        hero.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher)
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LinearLayout.LayoutParams(dp(66),dp(66)))
        val title=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        hero.addView(title,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(14) })
        label(title,"锻造助手",28,ink,true,0)
        label(title,getString(R.string.author_credit),15,amber,true,1)
        label(root,"版本 "+packageManager.getPackageInfo(packageName,0).versionName+"   ·   只敲右锤，选卡和更换由你操作。",13,soft,false,12)
        val scope=box("01    选择游戏")
        game=button(scope,"选择已安装的游戏"){chooseGame()}
        label(scope,"仅在所选应用位于前台时识别。选错版本时不会出锤。",13)
        val mode=box("02    出锤设置")
        greatFirst=toggle(mode,"大成功优先","preferGreat",true)
        label(mode,"橙黄都有时先瞄准橙区，右移错过后才考虑黄区。只有一种颜色时自动瞄准对应色带。",13)
        fastRight=toggle(mode,"从左往右快敲","fastRight",true)
        label(mode,"保留右移衔接。只想瞄准橙区可关闭快敲。想优先次数可开启快敲、关闭大成功优先。纯黄卡在两种模式下都能敲。",13)
        value=label(mode,"",16,ink,true,12)
        slider=SeekBar(this).apply{
            max=24;progress=prefs.getInt("lead",50)/5
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(v:SeekBar,n:Int,user:Boolean){
                    if(user){prefs.edit().putInt("lead",n*5).apply();showLead()}
                }
                override fun onStartTrackingTouch(v:SeekBar){}
                override fun onStopTrackingTouch(v:SeekBar){}
            })
        }
        put(mode,slider,4,38)
        label(mode,"默认 50 ms。总是敲晚就增加 5 ms，敲早则减少 5 ms。",13)
        tune=toggle(mode,"按冷却反馈微调提前量","tuning",false)
        label(mode,"自动出锤时有效。本次运行最多偏移 30 ms。",13)
        economy=toggle(mode,"低负载取帧（540p）","economy",true)
        label(mode,"只降低助手的取帧分辨率。若识别不稳，可关闭后用 720p。",13)
        cadence=toggle(mode,"防漏敲","cadence",true)
        label(mode,"瞄准橙区时若出现重复帧或跳帧，按小锤实际移动速度补判。",13)
        val auth=box("03    设备授权")
        a11y=button(auth,"无障碍"){ open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        overlay=button(auth,"悬浮窗"){ open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:"+packageName))) }
        if(Build.VERSION.SDK_INT>=33)button(auth,"通知权限   ·   可选"){
            if(notificationsOff())requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),71)
            else toast("通知权限已开启")
        }
        label(auth,"无障碍用于核对前台应用包名、绘制标记和模拟轻触。开始时需要共享整个屏幕，画面只在本机内存中处理。",13)
        start=button(root,"自动出锤  ·  打开控制栏",true){startOrStop(false)}
        test=button(root,"只识别  ·  不会点击"){startOrStop(true)}
        test.gravity=Gravity.CENTER
        status=label(root,"",14,teal,true,10)
        label(root,"在游戏内点 ▶ 并授权，点暂停可停手，点 × 结束。长按「标」恢复默认框位。试用时可在悬浮栏点「转自动」。",13)
        label(root,"本修改版由故事予你发布，基于 BixieHimself 的 forge-assist。仅供非商业使用。请遵守游戏规则，模拟点击存在账号风险。",12,soft,false,18)
        label(root,"Required Notice: Copyright (c) 2026 BixieHimself (https://github.com/BixieHimself)",11,soft,false,5)
        button(root,"查看项目源码和使用许可"){ open(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/J06638/forge-assist"))) }
    }
    private fun open(i:Intent){try{startActivity(i)}catch(e:Exception){toast("请在系统设置中手动开启该权限")}}
    @Suppress("DEPRECATION")
    private fun chooseGame(){
        if(active)return
        val q=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val games=packageManager.queryIntentActivities(q,0).mapNotNull {
            val pkg=it.activityInfo.packageName
            val name=it.loadLabel(packageManager).toString()
            val id=(name+" "+pkg).lowercase(Locale.ROOT).replace(" ","")
            if(pkg!=packageName && listOf("蛋仔","蛋崽","eggyparty","eggy","com.netease.party","danzai").any { word->id.contains(word) })
                name to pkg else null
        }.distinctBy { it.second }.sortedBy { it.first }
        if(games.isEmpty()){
            toast("当前用户下没找到蛋仔派对，请确认游戏已安装，且与助手在同一手机用户空间。")
            return
        }
        AlertDialog.Builder(this).setTitle("选择你的游戏版本")
            .setItems(games.map{it.first+"\n"+it.second}.toTypedArray()){_,i->
                prefs.edit().putString("game",games[i].second).putString("label",games[i].first).apply()
                refresh()
            }.setNegativeButton("取消",null).show()
    }
    private fun showLead(){value.text="点击提前量      "+prefs.getInt("lead",50)+" ms"}
    private fun refresh(){
        if(!::start.isInitialized)return
        showLead()
        val live=CaptureService.instance
        val canTap=TapService.instance!=null
        game.text=if(chosen().isEmpty())"点此选择蛋仔派对版本    ›" else prefs.getString("label","蛋仔派对")+"\n"+chosen()
        a11y.text=if(canTap)"无障碍     已连接" else "无障碍     前往开启    ›"
        overlay.text=if(Settings.canDrawOverlays(this))"悬浮窗     已开启" else "悬浮窗     前往开启    ›"
        for(v in listOf<View>(game,test,tune,slider,economy,cadence,fastRight,greatFirst))v.isEnabled=live==null
        start.text=if(live!=null)"结束本次运行" else "自动出锤  ·  打开控制栏"
        test.visibility=if(live==null)View.VISIBLE else View.GONE
        status.text=live?.readout() ?: "要自动点击请选橙色按钮，进游戏后再点 ▶。"
    }
    private val tick=object:Runnable{override fun run(){refresh();handler.postDelayed(this,700)}}
    override fun onResume(){super.onResume();handler.removeCallbacks(tick);tick.run()}
    override fun onPause(){handler.removeCallbacks(tick);super.onPause()}
    private fun startOrStop(preview:Boolean){
        if(active){stopService(Intent(this,CaptureService::class.java));return}
        if(chosen().isBlank()||packageManager.getLaunchIntentForPackage(chosen())==null){chooseGame();return}
        if(TapService.instance==null){toast("请开启「锻造助手 · 逐帧版」无障碍服务并等待连接");return}
        if(!Settings.canDrawOverlays(this)){toast("请先开启悬浮窗权限");return}
        try{
            prefs.edit().putBoolean("preview",preview).apply()
            startForegroundService(Intent(this,CaptureService::class.java))
            toast(if(preview)"只识别模式不会点击。可在浮栏点「转自动」。" else "已选自动出锤，进锻造画面后点 ▶ 并授权")
            finish()
        }catch(e:Exception){toast("无法启动控制栏，请检查权限")}
    }
}
