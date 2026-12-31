"""Offline-only replay of the second clip. No Android capture, file access or taps."""
from pathlib import Path
import cv2 as cv
import numpy as np
import sys,csv
Path('work').mkdir(exist_ok=True)
small_only='--small-only' in sys.argv[2:]
v=cv.VideoCapture(sys.argv[1])
v.set(cv.CAP_PROP_ORIENTATION_AUTO,0)
cv.setNumThreads(2)
if (int(v.get(3)),int(v.get(4)))!=(1440,3168):
    raise ValueError('Expected the original 1440 x 3168 rotated stream')
if not small_only:
    full=open('work/real.rgb','wb')
    times=open('work/real.pts','w')
with open('work/live540.rgb','wb') as small:
    n=0
    while True:
        ok,raw=v.read()
        if not ok:break
        if not small_only:
            frame=cv.rotate(cv.resize(raw,(720,1584),interpolation=cv.INTER_AREA),cv.ROTATE_90_COUNTERCLOCKWISE)
            full.write(cv.cvtColor(frame,cv.COLOR_BGR2RGB).tobytes())
            print(round(v.get(cv.CAP_PROP_POS_MSEC),3),file=times)
        low=cv.rotate(cv.resize(raw,(540,1188),interpolation=cv.INTER_AREA),cv.ROTATE_90_COUNTERCLOCKWISE)
        small.write(cv.cvtColor(low[243:525],cv.COLOR_BGR2RGB).tobytes())
        n+=1
v.release()
if n!=1904:raise ValueError('Expected 1904 frames')
if not small_only:
    full.close()
    times.close()
    # Reuse only the templates taken from the first clip; new frames are labelled independently.
    import reference as ref
    x=np.memmap('work/real.rgb','uint8','r',shape=(n,720,1584,3))
    ref.bar=x[:,442:602,532:1084]
    ref.pause=x[:,364:466,1160:1252]
    ref.hammer=x[:,434:670,1296:1540]
    ref.legend=x[:,602:676,562:1078]
    t=np.loadtxt('work/real.pts')/1000
    with open('work/reference-real.csv','w',newline='') as f:
        w=csv.writer(f)
        w.writerow('idx,t,active,ready,x,y,score,left,right,yellow,orange'.split(','))
        for i in range(n):w.writerow([i,t[i],*ref.get(i)])
print('prepared',n)
