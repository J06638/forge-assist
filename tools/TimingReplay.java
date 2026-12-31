package com.forge.assist;
import java.io.*;
import java.nio.*;
import java.util.*;
/** Two instrumented recordings. Use v2.2.1 source with class name OldTracker for the baseline. */
public final class TimingReplay{
    static final int W=1584,H=720,BASE=324,END=699;
    static final int SMALL=1188,SS=1200;
    static final int[] input=new int[W*H];
    static final ByteBuffer b=ByteBuffer.allocateDirect(1600*H*4).order(ByteOrder.BIG_ENDIAN);
    static final ByteBuffer low=ByteBuffer.allocateDirect(SS*540*4).order(ByteOrder.BIG_ENDIAN);
    static final IntBuffer full32=b.asIntBuffer(),small32=low.asIntBuffer();
    static int avg(int a,int c,int k){
        return ((a>>>24)*k+(c>>>24)*(6-k)+3)/6<<24 |
                (((a>>16&255)*k+(c>>16&255)*(6-k)+3)/6<<16) |
                (((a>>8&255)*k+(c>>8&255)*(6-k)+3)/6<<8) | 255;
    }
    static void scale(){
        for(int y=243;y<=523;y++){
            int v=y*4/3, fy=5-2*(y%3);
            for(int x=390;x<SMALL;x++){
                int u=x*4/3,fx=5-2*(x%3),j=W*v+u;
                int n=avg(avg(input[j],input[j+1],fx),avg(input[j+W],input[j+W+1],fx),fy);
                small32.put(y*SS+x,n);
            }
        }
    }
    public static void main(String[] args)throws Exception{
        boolean real=args[0].equals("real");
        int step=real?54:50;
        String rawFile=real?"real.rgb":"v222_full.rgb", timeFile=real?"real.pts":"pts.txt";
        String csvFile=real?"reference-real.csv":"reference.csv";
        int start=real?0:BASE, end=real?H:END;
        byte[] tmp=new byte[(end-start)*W*3];
        OldTracker[] older={new OldTracker(),new OldTracker()};
        Tracker[] trackers={new Tracker(),new Tracker(),new Tracker(),new Tracker()};
        for(Tracker tr:trackers)tr.bounds(456,439,1146,604,1420,553);
        for(OldTracker tr:older)tr.bounds(456,439,1146,604,1420,553);
        String[] modes={"old","new","light","oldHalf","newHalf","lightHalf"};
        int[] shots=new int[6],cold=new int[6],menu=new int[6],bonus=new int[6];
        long[] cost=new long[6];
        try(DataInputStream raw=new DataInputStream(new BufferedInputStream(new FileInputStream(rawFile),4<<20));
           BufferedReader times=new BufferedReader(new FileReader(timeFile));BufferedReader ref=new BufferedReader(new FileReader(csvFile));
           PrintWriter out=new PrintWriter("timing-"+args[0]+".csv")){
            out.println("i,ms,mode,state,marker,center,span,left,right,v,pred,extra,cost,score");
            ref.readLine();
            int i=-1;
            for(String s;(s=times.readLine())!=null;){
                i++;long ms=Math.round(Double.parseDouble(s));String[] label=ref.readLine().split(",");
                raw.readFully(tmp);
                for(int y=BASE;y<END;y++){
                    int k=(y-start)*W*3;
                    for(int j=y*W, stop=j+W;j<stop;j++)input[j]=(tmp[k++]<<24)|((tmp[k++]&255)<<16)|((tmp[k++]&255)<<8)|255;
                    full32.position(1600*y);full32.put(input,y*W,W);
                }
                scale();
                for(int j=0;j<(i%2==0?6:3);j++){
                    int idx=j/3;
                    int state,m,c,w,l,r,v,p,z=0,sc;
                    long startTime=System.nanoTime();
                    if(j%3==0){
                        OldTracker a=older[idx];a.step(input,W,W,ms,step);
                        state=a.state;m=a.marker;c=(int)Math.round(a.center);w=(int)Math.round(a.span);
                        l=a.left;r=a.right;v=(int)Math.round(a.velocity*1000);p=(int)Math.round(a.predicted);sc=a.score;
                    }else{
                        boolean light=j%3==2;
                        Tracker a=trackers[2*idx+(light?1:0)];
                        if(light)a.stepRGBA(low,SMALL,540,SS*4,W,ms,step);
                        else a.stepRGBA(b,W,H,1600*4,W,ms,step);
                        state=a.state;m=a.actualX(a.marker);c=a.actualX((int)Math.round(a.center));w=(int)Math.round(a.span*a.scale);
                        l=a.actualX(a.left);r=a.actualX(a.right);v=(int)Math.round(a.velocity*1000);
                        p=a.actualX((int)Math.round(a.predicted));z=a.usedCadence?1:0;sc=a.score;
                    }
                    long duration=System.nanoTime()-startTime;
                    if(i>100)cost[j]+=duration;
                    if(state==5){
                        shots[j]++;bonus[j]+=z;
                        if(label[3].equals("0"))cold[j]++;
                        if(label[2].equals("0") && (real||i<266||i>=315))menu[j]++;
                    }
                    out.println(i+","+ms+","+j+","+state+","+m+","+c+","+w+","+l+","+r+","+v+","+p+","+z+","+duration+","+sc);
                }
                if(i%500==0)out.flush();
            }
            for(int j=0;j<6;j++)System.out.printf("%s %s total=%d extra=%d notReady=%d offscreen=%d%n",args[0],modes[j],shots[j],bonus[j],cold[j],menu[j]);
            if(Arrays.stream(menu).sum()>0||Arrays.stream(cold).sum()>0)throw new AssertionError("check guard");
        }
    }
}
