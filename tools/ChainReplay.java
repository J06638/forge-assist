package com.forge.assist;

import java.io.*;
import java.nio.*;

/** Replay the app's RGBA path on identical input with fastRight off and on. */
public final class ChainReplay {
    static final int W=1584;
    static boolean guard(boolean real,int n){
        return !real && ((n>=1237&&n<1558)||(n>=2647&&n<2858)||(n>=3720&&n<3925)||
            (n>=4984&&n<5179)||(n>=6051&&n<6299)||(n>=6916&&n<7108));
    }
    public static void main(String[] args)throws Exception{
        boolean real=args[0].equals("real");
        boolean cards=args.length>1 && args[1].equals("cards");
        int cropWidth=real?1188:1584,start=real?243:324,end=real?525:699;
        int num=real?1904:9407;
        int modes=real?8:6;
        Tracker[] pair=new Tracker[modes+1];
        for(int k=0;k<pair.length;k++){
            pair[k]=new Tracker();pair[k].fastRight=cards || k%2==1 || k==modes;
            pair[k].preferGreat=cards && (k%2==1 || k==modes);
            pair[k].bounds(456,439,1146,604,1420,553);
        }
        int[] hits=new int[modes+1],fast=new int[modes+1];
        long[] last=new long[modes+1];
        byte[] frame=new byte[(end-start)*cropWidth*3];
        int[] pixels=TimingReplay.input;
        ByteBuffer low=TimingReplay.low,full=TimingReplay.b;
        IntBuffer ints=real?TimingReplay.small32:TimingReplay.full32;
        try(BufferedInputStream f=new BufferedInputStream(new FileInputStream(real?"live540.rgb":"v222_full.rgb"),2<<20);
            BufferedReader time=new BufferedReader(new FileReader(real?"real.pts":"pts.txt"));
            BufferedReader ref=new BufferedReader(new FileReader(real?"reference-real.csv":"reference.csv"));
            PrintWriter out=new PrintWriter((cards?"cards-":"chain-")+args[0]+".csv")){
            ref.readLine();
            out.println("i,ms,mode,state,x,v,pred,left,right,quick,good,hx,hy,kind");
            for(int i=0;i<num;i++){
                if(f.readNBytes(frame,0,frame.length)!=frame.length)throw new EOFException();
                long ms=Math.round(Double.parseDouble(time.readLine()));
                String[] labels=ref.readLine().split(",");
                int rowPitch=real?1200:1600;
                for(int y=start,j=0;y<end;y++){
                    int ptr=real?0:y*W;
                    for(int x=0;x<cropWidth;x++)
                        pixels[ptr+x]=frame[j++]<<24|(frame[j++]&255)<<16|(frame[j++]&255)<<8|255;
                    ints.position(y*rowPitch);
                    ints.put(pixels,ptr,cropWidth);
                }
                if(!real)TimingReplay.scale();
                for(int k=0;k<=modes;k++){
                    int option=k==modes?0:k/2;
                    if(option==1 && (i&1)!=0)continue;
                    if(real && option==2 && i%2==0)continue;
                    if(real && option==3 && i%6!=0 && i%6!=1 && i%6!=3)continue;
                    Tracker a=pair[k];
                    boolean light=real || option!=2;
                    boolean fire=light?a.stepRGBA(low,1188,540,4800,W,ms,50):a.stepRGBA(full,W,720,6400,W,ms,50);
                    if(fire){
                        if(labels[3].equals("0") || guard(real,i) ||
                            (labels[2].equals("0") && (real || i<266 || i>314)))throw new AssertionError("scene "+i+" mode="+k);
                        if(a.hx<W*.815 || a.hx>W*.95 || a.hy<508 || a.hy>599)throw new AssertionError("location");
                        if(k!=modes && hits[k]>0 && ms-last[k]<135)throw new AssertionError("spacing");
                        last[k]=ms;hits[k]++;
                        if(a.usedFastRight){
                            if(!a.fastRight||a.velocity<=0)throw new AssertionError("direction");
                            fast[k]++;
                        }
                        if(k==modes){
                            a.unsubmitted(ms);
                            if(a.count!=0 || a.recovered!=0)throw new AssertionError("unsubmitted");
                        }
                    }
                    if(k==modes)continue;
                    out.println(i+","+ms+","+k+","+a.state+","+a.actualX(a.marker)+","+Math.round(1000*a.velocity)+","+
                        a.actualX((int)Math.round(a.predicted))+","+a.actualX(a.left)+","+a.actualX(a.right)+","+
                        (a.usedFastRight?1:0)+","+a.good+","+a.hx+","+a.hy+","+a.kind);
                }
                if(i%500==0)out.flush();
            }
            if(time.readLine()!=null||f.read()!=-1)throw new AssertionError("frame count");
            if(fast[modes]<1 || fast[1]<1)throw new AssertionError("fast branch not exercised");
            for(int j=0;j<=modes;j++)
                System.out.printf("%s mode=%d count=%d fast=%d%n",args[0],j,hits[j],fast[j]);
        }
    }
}
