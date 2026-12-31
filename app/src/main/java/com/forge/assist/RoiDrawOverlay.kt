package com.forge.assist

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** 仅在判定区外侧画刻度，避免线段遮挡金环、橙区、边框及底部图例。 */
class RoiDrawOverlay(context:Context):View(context){
    var result:RoiEngine.Result?=null
    var roi=floatArrayOf(.288f,.61f,.724f,.84f)
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        strokeCap=Paint.Cap.ROUND
        style=Paint.Style.STROKE
    }
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas)
        val r=result ?: return
        if(r.hold || !r.ok || r.pointerConf<=0)return
        val pw=CaptureService.physW.toFloat()
        val ph=CaptureService.physH.toFloat()
        if(pw<=ph)return
        val off=CaptureService.resolveOrigin(this)
        val s=ph/720f
        fun sx(v:Float)=(roi[0]+v*(roi[2]-roi[0]))*pw-off[0]
        fun sy(v:Float)=(roi[1]+v*(roi[3]-roi[1]))*ph-off[1]
        val cy=(sy(r.judgeY0)+sy(r.judgeY1))/2f
        val x=sx(r.pointerX)
        fun line(x1:Float,y1:Float,x2:Float,y2:Float,color:Int){
            pen.strokeWidth=6f*s;pen.color=0xff132238.toInt()
            canvas.drawLine(x1,y1,x2,y2,pen)
            pen.strokeWidth=3f*s;pen.color=color
            canvas.drawLine(x1,y1,x2,y2,pen)
        }
        val top=cy-101*s
        line(x-6*s,top-7*s,x,top,0xff56f5ed.toInt())
        line(x+6*s,top-7*s,x,top,0xff56f5ed.toInt())
        val y=cy+36*s
        if(r.greatX1>r.greatX0){
            val l=sx(r.greatX0);val h=sx(r.greatX1)
            line(l,y,h,y,0xffffbd59.toInt())
            line((l+h)/2f,y-3*s,(l+h)/2f,y+4*s,0xffffffff.toInt())
        }
        val edge=0xff78ef9d.toInt()
        for(z in listOf(sx(0f),sx(1f))){
            line(z,cy-6*s,z,cy+6*s,edge)
        }
    }
}
