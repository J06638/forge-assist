package com.forge.assist;

import java.io.*;
import java.nio.*;

/** Test direct downscaling, frame loss, alternate capture phases and an unaccepted gesture.
 * No device is connected. Input is a 1188 x 282 crop stored at y=243. */
public final class StressReplay {
    static final int W=1188, STRIDE=1200*4, ORIGIN=12;
    static final int[] LEAD={50,54,60};
    static final String[] PHASE={"full","even","odd","irregular"};
    static boolean include(int phase,int i){
        if(phase==0)return true;
        if(phase==1)return i%2==0;
        if(phase==2)return i%2!=0;
        return i%6==0||i%6==1||i%6==3;
    }
    public static void main(String[] args)throws Exception{
        ByteBuffer buffer=ByteBuffer.allocateDirect(ORIGIN+STRIDE*540).order(ByteOrder.BIG_ENDIAN);
        byte[] frame=new byte[W*282*3];
        int[] taps=new int[12],supplement=new int[12];
        Tracker[] v=new Tracker[14];
        for(int i=0;i<v.length;i++){
            v[i]=new Tracker();
            v[i].bounds(456,439,1146,604,1420,553);
        }
        v[13].adjustCadence=false;
        int refused=0;
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream("live540.rgb"),4<<20));
            BufferedReader t=new BufferedReader(new FileReader("real.pts"));
            BufferedReader r=new BufferedReader(new FileReader("reference-real.csv"));
            PrintWriter out=new PrintWriter("stress.csv")){
            out.println("i,ms,mode,center,span,extra");
            r.readLine();
            for(int i=0;i<1904;i++){
                in.readFully(frame);
                long now=Math.round(Double.parseDouble(t.readLine()));
                String[] labels=r.readLine().split(",");
                for(int y=243,j=0;y<525;y++){
                    buffer.position(ORIGIN+y*STRIDE);
                    for(int x=0;x<W;x++)
                        buffer.putInt((frame[j++]<<24)|((frame[j++]&255)<<16)|((frame[j++]&255)<<8)|255);
                }
                buffer.position(ORIGIN);
                for(int m=0;m<v.length;m++){
                    if(m<12&&!include(m%4,i))continue;
                    Tracker a=v[m];
                    if(!a.stepRGBA(buffer,W,540,STRIDE,1584,now,m<12?LEAD[m/4]:50))continue;
                    if(!labels[2].equals("1")||!labels[3].equals("1"))throw new AssertionError("UI guard "+i);
                    if(m==12){
                        a.unsubmitted(now);
                        if(a.count!=0||a.recovered!=0)throw new AssertionError("rollback");
                        refused++;
                    }else if(m==13){
                        if(a.usedCadence||a.recovered!=0)throw new AssertionError("switch off");
                    }else{
                        taps[m]++;
                        if(a.usedCadence)supplement[m]++;
                        out.println(i+","+now+","+m+","+a.actualX((int)Math.round(a.center))+","+Math.round(a.span*a.scale)+","+(a.usedCadence?1:0));
                    }
                }
            }
            if(in.read()!=-1||t.readLine()!=null)throw new AssertionError("trailing frames");
        }
        if(refused==0||v[13].count==0)throw new AssertionError("test not exercised");
        if(v[0].stepRGBA(ByteBuffer.allocateDirect(120),W,540,STRIDE,1584,33000,50))throw new AssertionError("truncated frame");
        System.out.println("rollback="+refused+" precision-only="+v[13].count);
        for(int m=0;m<taps.length;m++)
            System.out.println(LEAD[m/4]+" "+PHASE[m%4]+" signals="+taps[m]+" cadence="+supplement[m]);
    }
}
