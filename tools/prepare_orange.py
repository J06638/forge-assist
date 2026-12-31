"""Orange or yellow recording. For standalone verification run from repo root after preparing the first clip."""
from pathlib import Path
import numpy as np, cv2 as cv, sys,csv
cv.setNumThreads(2)
v=cv.VideoCapture(sys.argv[1])
v.set(cv.CAP_PROP_ORIENTATION_AUTO,0)
if (int(v.get(3)),int(v.get(4)))!=(1440,3168):raise ValueError('unrotated 1440 x 3168 required')
from reference import templates
name='yellow' if '--yellow' in sys.argv else 'orange'
n=0
with open('work/'+name+'540.rgb','wb') as small,open('work/'+name+'.pts','w') as out,open('work/reference-'+name+'.csv','w',newline='') as fp:
    w=csv.writer(fp)
    w.writerow('idx,t,active,ready,x,y,score,left,right,yellow,orange'.split(','))
    while True:
        ok,raw=v.read()
        if not ok:break
        ms=round(v.get(cv.CAP_PROP_POS_MSEC),3)
        a=cv.rotate(cv.resize(raw,(720,1584),interpolation=cv.INTER_AREA),cv.ROTATE_90_COUNTERCLOCKWISE)
        a=cv.cvtColor(a,cv.COLOR_BGR2RGB)
        low=cv.rotate(cv.resize(raw,(540,1188),interpolation=cv.INTER_AREA),cv.ROTATE_90_COUNTERCLOCKWISE)
        small.write(cv.cvtColor(low[243:525],cv.COLOR_BGR2RGB).tobytes())
        roi=cv.cvtColor(a[456:532,532:1084],cv.COLOR_RGB2GRAY)
        score=-1
        for tpl in templates:
            _,s,_,(u,b)=cv.minMaxLoc(cv.matchTemplate(roi,tpl,cv.TM_CCOEFF_NORMED))
            if s>score: score,x,y=s,u+24,b+38
        r,g,b=a[542:567:4,573:1039].astype('int16').T
        orange=((r>236)&(g<180)&(g>111)&(b<51)).sum(axis=1)>=4
        yellow=((r>225)&(g>195)&(b<151)&(b>59)).sum(axis=1)>=4
        active=np.min(a[652,612,:2])>102 and a[652,612,0]>216 and a[408,1184,2]>224 and a[408,1199,0]<100
        pos=np.where(yellow if name=='yellow' else orange)[0]
        l,h=(41+pos[0],41+pos[-1]) if len(pos) else (0,0)
        w.writerow([n,ms/1000,int(active),int(a[555,1423].mean()>200),x,y,round(score,3),l,h,int(yellow.sum()),int(orange.sum())])
        print(ms,file=out)
        if n%100==0:
            fp.flush();out.flush()
        n+=1
print('prepared',n)
