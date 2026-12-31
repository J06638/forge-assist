package com.forge.assist;
import java.io.*;
import java.util.*;
/** Run from work/ against a 1584 x 375 RGB crop beginning at y=324.
 * Individual layout tests use a horizontal and vertical scale around the screen centre.
 * Transformations are only for the offline test and are never applied to the phone. */
public final class ScreenReplay {
  static final int W=1584, H=720, STRIDE=1600;
  public static void main(String[] args)throws Exception{
    String mode=args[0];
    int first=Integer.parseInt(args[1]),end=Integer.parseInt(args[2]);
    float zoom=mode.equals("small")?.92f:mode.equals("large")?1.06f:1f;
    int dx=mode.equals("small")?12:mode.equals("large")?-25:0;
    int dy=mode.equals("small")?12:mode.equals("large")?-18:0;
    int[] p=new int[STRIDE*H], src=new int[W*H], xmap=new int[W];
    for(int u=0;u<W;u++)xmap[u]=Math.round((u-W/2-dx)/zoom+W/2);
    Tracker tr=new Tracker();
    tr.fastRight=args.length>3 && args[3].equals("right");
    byte[] tmp=new byte[W*375*3];
    int[] stats=new int[6];
    int bad=0,menu=0,card=0;
    try(RandomAccessFile in=new RandomAccessFile("v222_full.rgb","r");
        BufferedReader pts=new BufferedReader(new FileReader("pts.txt"));
        BufferedReader ref=new BufferedReader(new FileReader("reference.csv"));
        PrintWriter out=new PrintWriter("test-"+mode+".csv")){
      ref.readLine();
      in.seek((long)first*tmp.length);
      out.println("i,t,state,cx,cy,hx,marker,score,left,right,center,span,v,predicted,good");
      for(int i=0;i<end;i++){
        long now=Math.round(Double.parseDouble(pts.readLine()));
        String[] row=ref.readLine().split(",");
        if(i<first)continue;
        in.readFully(tmp);
        for(int k=0,j=W*324;k<tmp.length;j++)
            src[j]=(tmp[k++]<<24)|((tmp[k++]&255)<<16)|((tmp[k++]&255)<<8)|255;
        for(int y=324;y<699;y++){
            int sy=Math.round((y-H/2-dy)/zoom+H/2);
            if(sy<324||sy>=699)continue;
            if(zoom==1)System.arraycopy(src,sy*W,p,y*STRIDE,W);
            else for(int x=0;x<W;x++){
              int sx=xmap[x];
              if(sx>=0&&sx<W)p[y*STRIDE+x]=src[sy*W+sx];
            }
        }
        if(mode.equals("hidden")||mode.equals("nopause"))for(int y=360;y<470;y++)Arrays.fill(p,y*STRIDE+1140,y*STRIDE+1270,255);
        if(mode.equals("hidden")||mode.equals("nolegend"))for(int y=626;y<685;y++)Arrays.fill(p,y*STRIDE+558,y*STRIDE+1040,255);
        if(mode.equals("nohammer"))for(int y=430;y<681;y++)Arrays.fill(p,y*STRIDE+1290,y*STRIDE+1560,255);
        if(mode.equals("black"))Arrays.fill(p,255);
        if(mode.equals("bgra"))for(int j=324*STRIDE;j<699*STRIDE;j++){
            int c=p[j];p[j]=(c&0xff00ff)|((c&0xff00)<<16)|((c>>>16)&0xff00);
        }
        tr.bounds(456,439,1146,604,1420,553);
        boolean fire=tr.step(p,W,STRIDE,now,50);
        stats[tr.state]++;
        if(fire && !row[2].equals("1"))menu++;
        if(fire && row[3].equals("0"))bad++;
        if(fire && ((i>=1237 && i<1558)||(i>=2647 && i<2858)||(i>=3720 && i<3925)||
            (i>=4984 && i<5179)||(i>=6051 && i<6299)||(i>=6916 && i<7108)))card++;
        out.println(i+","+now+","+tr.state+","+tr.cx+","+tr.cy+","+tr.hx+","+tr.marker+","+tr.score+","+tr.left+","+tr.right+","+Math.round(tr.center)+","+Math.round(tr.span)+","+Math.round(tr.velocity*1000)+","+Math.round(tr.predicted)+","+tr.good);
      }
    }
    System.out.println(mode+" frames="+(end-first)+" states="+Arrays.toString(stats)+" referenceDisagreements="+menu+" cooling="+bad+" card="+card);
    if(bad+card>0)throw new AssertionError("cooldown/card");
    if(menu>0)System.out.println("Inspect predictions outside pause-icon reference separately, including entry animation.");
    if((mode.equals("nohammer")||mode.equals("black")) && stats[5]!=0)throw new AssertionError("missing button");
  }
}
