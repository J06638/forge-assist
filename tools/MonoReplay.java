package com.forge.assist;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/** Compare 2.2.3 against 2.2.4 using the two single-color recordings. */
public final class MonoReplay {
    public static void main(String[] args)throws Exception{
        String name=(args.length>0 && args[0].equals("yellow"))?"yellow":"orange";
        final int w=1188, pitch=1200;
        ByteBuffer b=ByteBuffer.allocateDirect(pitch*540*4).order(ByteOrder.BIG_ENDIAN);
        IntBuffer ib=b.asIntBuffer();
        PreviousTracker old=new PreviousTracker();
        old.fastRight=true;old.bounds(456,439,1146,604,1420,553);
        Tracker[] test=new Tracker[7];
        int[] steps={50,50,50,50,45,55,50};
        for(int m=0;m<test.length;m++){
            Tracker a=test[m]=new Tracker();
            a.fastRight=m!=6;a.preferGreat=true;
            a.bounds(456,439,1146,604,1420,553);
        }
        List<String> times=Files.readAllLines(Path.of(name+".pts"));
        byte[] raw=new byte[w*282*3];
        try(DataInputStream f=new DataInputStream(new BufferedInputStream(new FileInputStream(name+"540.rgb"),2<<20));
            PrintWriter out=new PrintWriter(name+"-test.csv")){
            out.println("i,ms,mode,state,x,v,aim,left,right,kind,quick,missing");
            for(int i=0;i<times.size();i++){
                long ms=Math.round(Double.parseDouble(times.get(i)));
                f.readFully(raw);
                for(int y=243,j=0;y<525;y++){
                    ib.position(y*pitch);
                    for(int x=0;x<w;x++)ib.put(raw[j++]<<24 |(raw[j++]&255)<<16 |(raw[j++]&255)<<8 |255);
                }
                old.stepRGBA(b,w,540,pitch*4,1584,ms,50);
                out.println(i+","+ms+",0,"+old.state+","+old.actualX(old.marker)+","+Math.round(old.velocity*1000)+","+
                    old.actualX((int)Math.round(old.predicted))+","+old.actualX(old.left)+","+old.actualX(old.right)+",0,0,"+
                    (old.reason.equals("未见橙区")?1:0));
                for(int m=0;m<test.length;m++){
                    if((m==1 && i%2==1)||(m==2 && i%2==0)||(m==3 && i%6!=0 && i%6!=1 && i%6!=3))continue;
                    Tracker a=test[m];
                    boolean hit=a.stepRGBA(b,w,540,pitch*4,1584,ms,steps[m]);
                    if(hit && (a.hx<1290 || a.hx>1505 || a.hy<508 || a.hy>599))
                        throw new AssertionError("target coordinates");
                    out.println(i+","+ms+","+(m+1)+","+a.state+","+a.actualX(a.marker)+","+Math.round(a.velocity*1000)+","+
                        a.actualX((int)Math.round(a.predicted))+","+a.actualX(a.left)+","+a.actualX(a.right)+","+a.kind+","+
                        (a.usedFastRight?1:0)+","+(a.reason.equals("等待判定色带")?1:0));
                }
            }
            if(f.read()!=-1)throw new AssertionError("timestamp mismatch");
        }
        System.out.println(times.size()+" frames. 2.2.3="+old.count+" new="+test[0].count);
    }
}
