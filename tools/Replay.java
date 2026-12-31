package com.forge.assist;
import java.io.*;
import java.util.*;
public class Replay {
    static final int[][] ROIS={{532,442,1084,602},{1160,364,1252,466},{1296,434,1540,670},{562,602,1078,676}};
    public static void main(String[] args)throws Exception{
        int lead=Integer.parseInt(args[0]),skip=Integer.parseInt(args[1]);
        int[] p=new int[1584*720];
        Tracker t=new Tracker();
        int len=0;
        for(int[] q:ROIS)len+=(q[2]-q[0])*(q[3]-q[1])*3;
        byte[] tmp=new byte[len];
        int[] stats=new int[6];
        try(DataInputStream raw=new DataInputStream(new BufferedInputStream(new FileInputStream("scan.rgb")));
             BufferedReader pts=new BufferedReader(new FileReader("pts.txt"));
             PrintWriter out=new PrintWriter("trace"+lead+"_"+skip+".csv")){
            out.println("i,t,state,cx,cy,hx,marker,score,left,right,center,span,v,predicted,good");
            int i=-1;
            for(String line;(line=pts.readLine())!=null;){
                i++;long now=Math.round(Double.parseDouble(line));
                raw.readFully(tmp);if(i%skip!=0)continue;
                int k=0;
                for(int[] q:ROIS)
                    for(int y=q[1];y<q[3];y++)
                        for(int j=y*1584+q[0],end=y*1584+q[2];j<end;j++){
                            p[j]=(tmp[k++]<<24)|((tmp[k++]&255)<<16)|((tmp[k++]&255)<<8)|255;
                        }
                t.step(p,1584,1584,now,lead);stats[t.state]++;
                out.println(i+","+now+","+t.state+","+t.cx+","+t.cy+","+t.hx+","+t.marker+","+t.score+","+t.left+","+t.right+","+Math.round(t.center)+","+Math.round(t.span)+","+Math.round(t.velocity*1000)+","+Math.round(t.predicted)+","+t.good);
            }
            System.out.println(Arrays.toString(stats));
        }
    }
}
