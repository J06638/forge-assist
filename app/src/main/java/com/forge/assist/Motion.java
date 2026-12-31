package com.forge.assist;

/**
 * A distinct marker position is a game update. The display compositor may
 * present it more than once. Use its first presentation time, independently
 * of the capture rate. An estimate alone never triggers a tap.
 */
final class Motion {
    private final long[] t=new long[16];
    private final int[] x=new int[16];
    private int n,dir;
    double speed,estimate,step;
    // Require three distinct positions so a repeated frame or a turn cannot start a run.
    int direction(long now){
        return n>=3 && now-t[n-1]<=38 && t[n-1]-t[n-3]<=145 ? dir : 0;
    }
    void reset(){n=dir=0;}
    void add(int at,long ms){
        if(n>0){
            int d=at-x[n-1];
            long dt=ms-t[n-1];
            if(dt>82 || dt<0 || Math.abs(d)>dt*1.48+25)reset();
            else if(Math.abs(d)<=4)return;
            else{
                int next=d>0?1:-1;
                if(next!=dir && dir!=0){x[0]=x[n-1];t[0]=t[n-1];n=1;}
                dir=next;
            }
        }
        if(n==x.length){
            System.arraycopy(x,1,x,0,n-1);System.arraycopy(t,1,t,0,n-1);n--;
        }
        x[n]=at;t[n]=ms;n++;
    }
    boolean estimate(long now,int marker,int lead,int cx){
        if(n<3 || dir==0 || now-t[n-1]>38 || Math.abs(x[n-1]-marker)>4)return false;
        int j=n-1;
        while(j>0 && now-t[j-1]<=195)j--;
        int k=n-j;
        if(k<3 || t[n-1]-t[j]<43)return false;
        double sx=0,st=0,sxt=0,stt=0;
        for(int i=j;i<n;i++){
            double u=t[i]-now;
            sx+=x[i];st+=u;sxt+=u*x[i];stt+=u*u;
        }
        double v=(k*sxt-st*sx)/(k*stt-st*st);
        if(!Double.isFinite(v)||v*dir<.33 || v*dir>1.32)return false;
        double fit=(sx-v*st)/k;
        step=Math.min(44,Math.abs(x[n-1]-x[j])/(double)(k-1));
        double err=0;
        for(int i=j;i<n;i++)err+=Math.abs(x[i]-fit-v*(t[i]-now));
        if(err/k>Math.min(9,4+step*.22))return false;
        double atLast=x[n-1]+v*(now-t[n-1]);
        if(Math.abs(fit-atLast)>Math.min(19,step*.7+4))return false;
        double period=(t[n-1]-t[j])/(double)(k-1);
        if(now-t[n-1]>period*1.08)return false;
        // Rely on several samples rather than the most recent quantized displacement.
        // A position is held until the next game update. Recenter the first-presentation
        // fit for this hold time so duplicate frames do not systematically fire early.
        // Fade this correction out at a 60 Hz game cadence.
        double hold=Math.min(step*.40,Math.abs(v)*Math.min(14,Math.max(0,period-18)));
        estimate=fit*.75+atLast*.25+v*lead-dir*hold;speed=v;
        if(estimate<cx-232 || estimate>cx+232)return false;
        return true;
    }
}
