package com.forge.assist;

/** Pure Java. The same code is run on Android and on time-stamped replay frames.
 * Pixels are packed R,G,B,A from the high byte to the low byte. */
public final class OldTracker {
    public static final int WAIT=0, LOCK=1, COOL=2, SEEK=3, TRACK=4, FIRE=5;
    public int state, width, cx, cy, hx, hy, px, py, marker, score, left, right, good, locks;
    public double predicted, velocity, center, span;
    public long count;
    private int[] rgb;
    private int stride;
    private long last=-1000, sent=-1000, changed=-1000;
    private int frames;
    private final int[] xs=new int[9];
    private final long[] ts=new long[9];
    // Bar coordinates are normalized around the detected centre. Button coordinates
    // always refer to the actual captured screen, even when the UI is scaled.
    public float scale=1f;
    public String reason="";
    private boolean adaptive, swap;
    private int xMin=0,yMin=0,xMax=10000,yMax=720;
    private int hintX,hintY;
    public void bounds(int l,int t,int r,int b,int actionX,int actionY){
        xMin=l;yMin=t;xMax=r;yMax=b;hintX=actionX;hintY=actionY;
    }
    public int actualX(int x){return x<0?-1:cx+Math.round((x-cx)*scale);}
    public int actualY(int y){return cy+Math.round((y-cy)*scale);}
    private int raw(int x,int y){
        if(x<0 || x>=width || y<0 || y>=720)return 0;
        int c=rgb[y*stride+x];
        return swap?((c&0x00ff00ff)|((c&0xff00)<<16)|((c>>>16)&0xff00)):c;
    }
    private int get(int x,int y){
        if(scale==1f)return raw(x,y);
        return raw(actualX(x),actualY(y));
    }
    static int r(int c){return c>>>24;}
    static int g(int c){return (c>>>16)&255;}
    static int b(int c){return (c>>>8)&255;}
    static boolean white(int c){return r(c)>217 && g(c)>217 && b(c)>207;}
    static boolean orange(int c){return r(c)>223 && g(c)>100 && g(c)<181 && b(c)<62;}
    static boolean yellow(int c){return r(c)>222 && g(c)>207 && b(c)>62 && b(c)<156;}
    static boolean blue(int c){return r(c)>71 && r(c)<152 && g(c)>132 && g(c)<205 && b(c)>159 && b(c)-r(c)>54;}
    static boolean dark(int c){return r(c)<115 && g(c)<120 && b(c)<148;}
    private boolean legend(int x,int y){
        return orange(get(x-194,y+98)) && yellow(get(x-63,y+98)) && blue(get(x+68,y+98));
    }
    private boolean border(int x,int y){
        int n=0;
        for(int dx=-210;dx<=210;dx+=15){
            if(white(get(x+dx,y-21))) n++;
            if(white(get(x+dx,y+20))) n++;
            if(dark(get(x+dx,y+26))) n++;
        }
        return n>=59;
    }
    private boolean pausedIcon(int x,int y){
        if(!white(get(x-20,y)) || !white(get(x+20,y)) || !white(get(x,y-21)))return false;
        for(int j=-7;j<=7;j+=7){
            int a=get(x-7,y+j),d=get(x+7,y+j);
            if(!dark(a)||!dark(d)||b(a)<66||b(d)<66||!white(get(x,y+j)))return false;
        }
        return true;
    }
    // Search relative to the centre so a cutout or side inset can shift the HUD.
    private boolean locateOriginal(){
        int x0=0,y0=0;
        for(int y=622;y<=678;y+=4){
            for(int x=width/2-276;x<width/2-112;x+=4){
                if(!orange(get(x,y))||!yellow(get(x+131,y))||!blue(get(x+262,y)))continue;
                int l=x,h=x;
                while(l>x-14 && orange(get(l-1,y)))l--;
                while(h<x+14 && orange(get(h+1,y)))h++;
                int mid=(l+h+1)/2,t=y,u=y;
                while(t>y-20 && orange(get(mid,t-1)))t--;
                while(u<y+20 && orange(get(mid,u+1)))u++;
                if(u-t<10 || u-t>25)continue;
                x0=mid+194; y0=(t+u+1)/2-98;
                if(!legend(x0,y0)||!border(x0,y0))continue;
                for(int k=0;k<7;k++){
                    int dy=(k%2==1?1:-1)*((k+1)/2);
                    for(int z=0;z<=46;z++){
                        int dx=(z%2==1?1:-1)*((z+1)/2)*2;
                        int a=x0+401+dx,c=y0-144+dy;
                        if(pausedIcon(a,c)){
                            cx=x0; cy=y0; px=a; py=c;
                            hx=width-163; hy=y0; return true;
                        }
                    }
                }
                return false;
            }
        }
        return false;
    }
    // A missing legend or a slightly displaced pause icon must not block the
    // entire session. Find the actual two white rails, coloured interior and
    // dark lower edge, then independently require the moving glyph and button.
    private static boolean rail(int c){
        int lo=Math.min(r(c),Math.min(g(c),b(c)));
        return lo>=203 && Math.max(r(c),Math.max(g(c),b(c)))-lo<42;
    }
    private static boolean fill(int c){
        int red=r(c),green=g(c),blue=b(c);
        return (red>=96 && red<190 && green>=112 && green<205 &&
                blue>=123 && blue<218 && green-red>=3 && blue-red>=9 && blue-red<=61)
            || (red>=203 && green>=94 && green<=255 && blue<172 && red-blue>69);
    }
    private boolean trackShape(){
        int a=0,d=0,e=0,f=0;
        for(int j=-210;j<=210;j+=14){
            if(rail(get(cx+j,cy-20)))a++;
            if(rail(get(cx+j,cy+20)))d++;
            if(dark(get(cx+j,cy+26)))e++;
            if(fill(get(cx+j,cy)))f++;
        }
        return a>=17 && d>=17 && e>=15 && f>=18;
    }
    private boolean flatBlack(){
        int bright=0;
        for(int y=369;y<=678;y+=31)for(int x=width/5;x<width;x+=55){
            int c=raw(x,y);
            if((r(c)|g(c)|b(c))>32 && ++bright>5)return false;
        }
        return true;
    }
    private boolean findBar(){
        int x0=Math.max(width/2-115,Math.min(width/2+115,(Math.max(0,xMin)+Math.min(width,xMax))/2));
        int top=Math.max(454,yMin-20),bot=Math.min(620,yMax+12);
        for(int y=top;y<=bot;y++){
            int n=0;
            for(int x=x0-142;x<=x0+142;x+=13)if(rail(raw(x,y)))n++;
            if(n<14)continue;
            // Only consider the start of a short white run, not clouds or floors.
            int hi=0;
            for(int x=x0-142;x<=x0+142;x+=13)if(rail(raw(x,y+7)))hi++;
            if(hi>11)continue;
            int middle=0;
            for(int x=x0-142;x<=x0+142;x+=13)if(fill(raw(x,y+20)))middle++;
            if(middle<12)continue;
            int best=0,low=0;
            for(int sep=31;sep<=51;sep++){
                int v=0;
                for(int x=x0-142;x<=x0+142;x+=13){
                    if(rail(raw(x,y+sep)))v++;
                    if(dark(raw(x,y+sep+6)))v++;
                }
                if(v>best){best=v;low=y+sep;}
            }
            if(best<28)continue;
            int yc=(low+y+1)/2;
            int l=x0,h=x0;
            for(int dir=-1;dir<=1;dir+=2){
                int gap=0;
                for(int k=0;k<=400;k++){
                    int x=x0+k*dir;
                    int q=(fill(raw(x,yc))?1:0)+(fill(raw(x,yc-6))?1:0)+(fill(raw(x,yc+6))?1:0);
                    if(q>=2){gap=0;if(dir<0)l=x;else h=x;}
                    else if(++gap>=4 && k>=90)break;
                }
            }
            int len=h-l+1;
            if(len<347||len>596 || Math.abs((low-y)-len*.087)>6)continue;
            int xc=(l+h+1)/2;
            if(Math.abs(xc-width/2)>138)continue;
            int o=0,rev=0;
            for(int x=l+5;x<h-4;x+=4){
                int c=raw(x,yc);
                if(r(c)>202&&b(c)<164)o++;
                if(b(c)>202&&r(c)<164)rev++;
            }
            if(o<4 && rev<4)continue;
            scale=Math.abs(len-466)<=4?1f:len/466f;
            cx=xc;
            // Fine vertical alignment maximizes white-border coverage.
            int topScore=0,aligned=yc;
            for(int row=yc-3;row<=yc+4;row++){
                cy=row;int v=0;
                for(int dx=-202;dx<=202;dx+=16){
                    if(rail(get(cx+dx,cy-20)))v+=2;
                    if(rail(get(cx+dx,cy+20)))v+=2;
                    if(dark(get(cx+dx,cy+26)))v++;
                }
                if(v>topScore || (v==topScore && Math.abs(row-yc)<Math.abs(aligned-yc))){topScore=v;aligned=row;}
            }
            cy=aligned;
            if(trackShape()){
                adaptive=true;hx=width-Math.round(163*scale);hy=cy;return true;
            }
            cx=cy=0;scale=1f;
        }
        return false;
    }
    private boolean locate(){
        adaptive=swap=false;scale=1f;
        if(flatBlack()){reason="共享黑屏";return false;}
        if(locateOriginal())return true;
        if(findBar())return true;
        swap=true;
        if(locateOriginal() || findBar())return true;
        swap=false;
        reason="未见判定条";
        return false;
    }
    private static boolean lit(int a){return r(a)>=198&&g(a)>=198&&b(a)>=190&&Math.abs(r(a)-b(a))<41;}
    private boolean bead(int x,int y,int dx,int dy,float size){
        return lit(raw(x+Math.round(dx*size),y+Math.round(dy*size)));
    }
    private boolean hammerAt(int x,int y,float size){
        if(!lit(raw(x,y)))return false;
        int n=0;
        for(int d=6;d<=54;d+=8)if(bead(x,y,d,d,size))n++;
        if(n<6)return false;
        n=0;
        for(int j=-2;j<=2;j++){
            if(bead(x,y,-29+j*6,-26-j*6,size))n++;
            if(bead(x,y,-40+j*5,-13-j*5,size))n++;
        }
        if(n<7)return false;
        int rim=0;
        for(int k=-1;k<=1;k++){
            if(bead(x,y,k*16,-96,size))rim++;
            if(bead(x,y,k*16,96,size))rim++;
            if(bead(x,y,-96,k*16,size))rim++;
            if(bead(x,y,96,k*16,size))rim++;
        }
        if(rim<8)return false;
        // Solid white panels are not valid hammer controls.
        return !bead(x,y,54,-48,size) || !bead(x,y,-36,58,size);
    }
    private float buttonScale=1;
    private boolean ready(){
        if(hammerAt(hx,hy,buttonScale))return true;
        for(int pass=0;pass<3;pass++){
            float size=pass==1?1f:scale;
            int bx=pass==2?hintX:width-Math.round(163*size),by=pass==2?hintY:cy;
            if(pass==1 && scale==1f)continue;
            if(pass==2 && (bx<width*.81f||by<480))continue;
            for(int i=0;i<=18;i++){
                int x=bx+(i%2==1?1:-1)*((i+1)/2)*4;
                if(x<width*.815f||x>width*.95f)continue;
                for(int j=0;j<=8;j++){
                    int y=by+(j%2==1?1:-1)*((j+1)/2)*4;
                    if(y<497||y>608)continue;
                    if(hammerAt(x,y,size)){hx=x;hy=y;buttonScale=size;return true;}
                }
            }
        }
        return false;
    }
    static int shine(int c){return Math.min(r(c),Math.min(g(c),b(c)+12));}
    static int glow(int c){
        return Math.min(r(c),g(c)+18)-Math.max(0,110-b(c));
    }
    // Two sizes of the breathing ring. Score the white diagonal and the gold
    // perimeter against the darker disk, then check the stem below the bar.
    private int glyph(int x,int y,int radius){
        int a=shine(get(x,y));
        if(a<194)return -1;
        int d=radius==22?8:10;
        int p=shine(get(x-d,y+d)),q=shine(get(x+d,y-d));
        if(p<185||q<177)return -1;
        int c1=shine(get(x-d,y-d)),c2=shine(get(x+d,y+d));
        int contrast=a+p+q-(c1+c2)*3/2;
        if(contrast<54)return -1;
        int diag=radius==22?16:18;
        int ring=glow(get(x-radius,y))+glow(get(x+radius,y))
            +glow(get(x,y-radius))+glow(get(x,y+radius))
            +glow(get(x-diag,y-diag))+glow(get(x+diag,y+diag))
            +glow(get(x-diag,y+diag))+glow(get(x+diag,y-diag));
        if(ring<1600)return -1;
        int stem=get(x,cy+26);
        int shadow=Math.max(0,g(stem)-68);
        return ring+contrast/2+(a+p+q)/2+shadow;
    }
    private void pointer(){
        score=0;marker=-1;
        for(int x=cx-234;x<=cx+234;x++){
            for(int k=0;k<2;k++){
                int y=cy-(k==0?57:63),radius=k==0?22:26;
                for(int j=-2;j<=2;j+=2){
                    int m=glyph(x,y+j,radius);
                    if(m>score){score=m;marker=x;}
                }
            }
        }
        if(score<2220)marker=-1;
    }
    private boolean target(){
        int best=0,l=0,end=0,n=0;
        left=right=-1;
        for(int x=cx-232;x<=cx+232;x++){
            int m=0;
            for(int dy=-12;dy<=12;dy+=6)if(orange(get(x,cy+dy)))m++;
            if(m<3)continue;
            if(n==0||x-end>24){l=x;n=0;}
            n++;end=x;
            if(n>best){best=n;left=l;right=end;}
        }
        int w=right-left+1;
        if(best<15 || w<18 || (w>164 && w<348))return false;
        if(w>=348){left=cx-232;right=cx+232;return best>=310;}
        int sides=0;
        for(int i=12;i<=42;i+=10){
            if(yellow(get(left-i,cy)))sides++;
            if(yellow(get(right+i,cy)))sides++;
        }
        return sides>=3;
    }
    private void addPoint(long time){
        if(frames>0 && (time-ts[frames-1]>72 ||
                Math.abs(marker-xs[frames-1])>(time-ts[frames-1])*1.45+23))frames=0;
        if(frames==xs.length){
            System.arraycopy(xs,1,xs,0,frames-1);System.arraycopy(ts,1,ts,0,frames-1);frames--;
        }
        xs[frames]=marker;ts[frames]=time;frames++;
    }
    private boolean forecast(long time,int lead){
        int first=frames-1;
        while(first>0 && time-ts[first-1]<=104)first--;
        int n=frames-first;
        if(n<3 || time-ts[first]<40)return false;
        double sx=0,st=0,stt=0,stx=0;
        for(int j=first;j<frames;j++){
            double t=ts[j]-time;sx+=xs[j];st+=t;stt+=t*t;stx+=t*xs[j];
        }
        double v=(n*stx-st*sx)/(n*stt-st*st),now=(sx-v*st)/n;
        if(Math.abs(v)<0.33 || Math.abs(v)>1.35 || Math.abs(now-marker)>10)return false;
        double error=0;
        for(int j=first;j<frames;j++)error+=Math.abs(xs[j]-now-(ts[j]-time)*v);
        if(error/n>5.8)return false;
        velocity=v; predicted=now+v*lead;
        if(predicted>cx+233)predicted=2*(cx+233)-predicted;
        if(predicted<cx-233)predicted=2*(cx-233)-predicted;
        return true;
    }
    private void clearTrack(){frames=good=locks=0;center=span=0;}
    public void reset(){clearTrack();state=WAIT;cx=cy=0;last=-1000;scale=buttonScale=1f;adaptive=swap=false;}
    public boolean step(int[] buffer,int w,int pitch,long ms,int lead){
        rgb=buffer;width=w;stride=pitch;reason="";
        marker=left=right=-1;predicted=velocity=score=0;
        if(ms-last>94 || ms<=last)clearTrack();
        last=ms;state=WAIT;
        if(w<1190 || w>1770 || lead<0 || lead>150){clearTrack();return false;}
        if(cx==0 || (adaptive ? !trackShape() : (!legend(cx,cy) || !pausedIcon(px,py) || !border(cx,cy)))){
            clearTrack();cx=cy=0;
            if(!locate()){return false;}
        }
        if(xMin>actualX(cx-207) || xMax<actualX(cx+207) || yMin>actualY(cy-13) || yMax<actualY(cy+13)){
            reason="框偏 · 长按标";clearTrack();return false;
        }
        locks++;state=LOCK;
        pointer();
        if(marker<0){good=0;reason="未见移动锤";return false;}
        addPoint(ms);
        if(!ready()){state=COOL;good=0;reason="右锤未亮";return false;}
        state=SEEK;
        if(!target()){good=0;reason="未见橙区";return false;}
        int size=right-left+1;
        double c=(left+right)*0.5;
        if(good==0 || Math.abs(c-center)>15 || Math.abs(size-span)>27){
            center=c;span=size;good=1;changed=ms;
        }else{
            if(size>=span-3){ center=center*.65+c*.35;span=span*.6+size*.4; }
            good++;
        }
        if(locks<4 || good<2 || ms-changed<12)return false;
        state=TRACK;
        boolean valid=forecast(ms,lead);
        if(ms-sent<176)return false;
        if(span<345){
            if(!valid)return false;
            double margin=Math.min(span*.32,Math.max(6.5,Math.abs(velocity)*11));
            if(Math.abs(predicted-center)>margin || predicted<left+2 || predicted>right-2)return false;
        }else if(frames<3)return false;
        sent=ms;state=FIRE;count++;return true;
    }
}

