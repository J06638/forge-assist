import numpy as np,cv2 as cv,os,sys
regions=[(532,442,1084,602),(1160,364,1252,466),(1296,434,1540,670),(562,602,1078,676)]
n=sum((r-x)*(b-y)*3 for x,y,r,b in regions)
data=np.memmap('work/scan.rgb','uint8','r',shape=(os.path.getsize('work/scan.rgb')//n,n))
times=np.loadtxt("work/pts.txt")/1000
def region(i):
 x,y,r,b=regions[i]; offset=sum((u-s)*(v-t)*3 for s,t,u,v in regions[:i]);return data[:,offset:offset+(r-x)*(b-y)*3].reshape(len(data),b-y,r-x,3)
bar,pause,hammer,legend=[region(i) for i in range(4)]

