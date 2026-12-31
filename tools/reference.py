from util import *
import csv,time
cv.setNumThreads(1)
def gray(a): return cv.cvtColor(a,cv.COLOR_RGB2GRAY)
templates=[gray(bar[i,y-24:y+24,x-24:x+24]) for i,x,y in ((412,393,55),(422,301,49))]
def get(i):
 roi=gray(bar[i,14:90])
 best,x,y=-10,-1,-1
 for tpl in templates:
  _,s,_,(u,v)=cv.minMaxLoc(cv.matchTemplate(roi,tpl,cv.TM_CCOEFF_NORMED))
  if s>best:best,x,y=s,u+24,v+38
 a=bar[i,100:125:4,41:507,:].astype('int16')
 r,g,b=a.T
 win=((r>236)&(g<180)&(g>111)&(b<51)).sum(axis=1)>=4
 yellow=((r>225)&(g>195)&(b<151)&(b>59)).sum(axis=1)>=4
 ids=np.where(win)[0]
 if len(ids):
  groups=np.split(ids,np.where(np.diff(ids)>25)[0]+1)
  k=max(groups,key=len); left,right=41+k[0],41+k[-1]
 else:left,right=0,0
 active=(np.min(legend[i,50,50,:2])>102 and legend[i,50,50,0]>216 and pause[i,44,24,2]>224 and pause[i,44,39,0]<100)
 return int(active),int(hammer[i,121,127].mean()>200),x,y,round(best,3),left,right,int(yellow.sum()),int(win.sum())
def run():
 global times,bar,legend,hammer,pause
 with open('work/reference.csv','w',newline='') as f:
  w=csv.writer(f); w.writerow('idx,t,active,ready,x,y,score,left,right,yellow,orange'.split(','))
  if len(times)!=9407 or len(bar)!=9407:raise ValueError("Input frame count mismatch") 
  i=0
  while i<9407:
   w.writerow([i,round(times[i],5),*get(i)]); i+=1
if __name__=='__main__':run()

