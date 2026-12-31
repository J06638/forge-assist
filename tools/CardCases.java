package com.forge.assist;

import java.io.*;
import java.nio.*;
import java.util.*;

/**
 * Real frames from the second recording with ONLY the judgment rail interior recolored.
 * Inputs below are synthetic card layouts, not observed game outcomes.
 */
public final class CardCases {
    static final int W=1188,H=540,S=1200,LOGICAL=1584;
    static final int ORANGE=0xff8d00ff,YELLOW=0xffed70ff,GRAY=0x8ea2acff;
    static final int[] EXPECTED={4,5,2,3,2,3,0,0,0,0,0,0,1,0};
    static final String[] NAME={"full orange","full yellow","orange only","yellow only","wide orange",
        "wide yellow","gray","weak yellow flash","alternating color","button absent","one-frame yellow",
        "no moving marker","mixed","yellow split by gray"};
    static Tracker fresh(boolean fast){
        Tracker t=new Tracker();
        t.fastRight=fast;t.preferGreat=true;
        t.bounds(456,439,1146,604,1420,553);
        return t;
    }
    static int make(int mode,int i,int dx){
        int d=Math.abs(dx);
        switch(mode){
            case 0:case 9:return ORANGE;
            case 1:case 11:return YELLOW;
            case 2:return d<35?ORANGE:GRAY;
            case 3:return d<43?YELLOW:GRAY;
            case 4:return dx>=-164 && dx<=158?ORANGE:GRAY;
            case 5:return dx>=-178 && dx<=175?YELLOW:GRAY;
            case 7:return d<=6?YELLOW:GRAY;
            case 8:return i%2==0?YELLOW:ORANGE;
            case 10:return i%7==0?YELLOW:GRAY;
            case 12:return d<=34?ORANGE:d<105?YELLOW:GRAY;
            case 13:return d>24 && d<85?YELLOW:GRAY;
            default:return GRAY;
        }
    }
    public static void main(String[] args)throws Exception{
        ByteBuffer b=ByteBuffer.allocateDirect(S*H*4).order(ByteOrder.BIG_ENDIAN);
        IntBuffer plane=b.asIntBuffer();
        int[] base=new int[S*H];
        byte[] raw=new byte[W*282*3];
        // A ready interval spanning a return and an outward sweep; no card screen.
        int begin=206,end=345;
        int[] shots=new int[NAME.length];
        Tracker[][] all=new Tracker[2][NAME.length];
        for(int k=0;k<2;k++)for(int m=0;m<NAME.length;m++)all[k][m]=fresh(k==0);
        try(RandomAccessFile f=new RandomAccessFile("live540.rgb","r")){
            f.seek((long)begin*raw.length);
            List<String> times=java.nio.file.Files.readAllLines(java.nio.file.Path.of("real.pts"));
            for(int i=begin;i<end;i++){
                f.readFully(raw);
                for(int y=243,j=0;y<525;y++)for(int x=0;x<W;x++)
                    base[y*S+x]=raw[j++]<<24 |(raw[j++]&255)<<16 |(raw[j++]&255)<<8 |255;
                long ms=Math.round(Double.parseDouble(times.get(i)));
                for(int m=0;m<NAME.length;m++){
                    plane.position(243*S);plane.put(base,243*S,282*S);
                    for(int y=404;y<=426;y++)for(int x=430;x<=778;x++)
                        plane.put(y*S+x,make(m,i,(int)Math.round(x/0.75-806)));
                    if(m==9)for(int y=316;y<514;y++)for(int x=966;x<1172;x++)plane.put(y*S+x,255);
                    if(m==11)for(int y=337;y<395;y++)for(int x=389;x<800;x++)plane.put(y*S+x,255);
                    for(int k=0;k<2;k++){
                        Tracker tr=all[k][m];
                        if(!tr.stepRGBA(b,W,H,S*4,LOGICAL,ms,50))continue;
                        if(EXPECTED[m]==0||tr.kind!=EXPECTED[m])throw new AssertionError(NAME[m]+" frame "+i+" kind="+tr.kind);
                        if(!tr.fullBand() && (tr.predicted<tr.left || tr.predicted>tr.right))
                            throw new AssertionError("predicted outside "+NAME[m]);
                        if(k==0)shots[m]++;
                    }
                }
            }
        }
        for(int m=0;m<NAME.length;m++){
            System.out.println(NAME[m]+" fast="+shots[m]+" normal="+all[1][m].count);
            if(EXPECTED[m]!=0 && (shots[m]==0 || all[1][m].count==0))throw new AssertionError("never fired "+NAME[m]);
        }
    }
}
