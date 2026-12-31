from pathlib import Path
import cv2 as cv,sys,numpy as np
Path('work').mkdir(exist_ok=True)
cv.setNumThreads(2)
v=cv.VideoCapture(sys.argv[1]); v.set(cv.CAP_PROP_ORIENTATION_AUTO,0)
if (int(v.get(3)),int(v.get(4)))!=(1440,3168):raise ValueError('This replay expects the original unrotated 1440 x 3168 stream with 270-degree metadata')
regions=[(532,442,1084,602),(1160,364,1252,466),(1296,434,1540,670),(562,602,1078,676)]
with open('work/scan.rgb','wb') as out,open('work/pts.txt','w') as times:
 i=0
 while True:
  ok,raw=v.read()
  if not ok:break
  t=v.get(cv.CAP_PROP_POS_MSEC)
  im=cv.rotate(cv.resize(raw,(720,1584),interpolation=cv.INTER_AREA),cv.ROTATE_90_COUNTERCLOCKWISE)
  im=cv.cvtColor(im,cv.COLOR_BGR2RGB)
  for x,y,r,b in regions:out.write(im[y:b,x:r].tobytes())
  print(round(t,3),file=times)
  if i%500==0:print(i,t,flush=True);times.flush()
  i+=1
print(i,flush=True)
if i!=9407: raise ValueError('Expected the 9407-frame recording')

