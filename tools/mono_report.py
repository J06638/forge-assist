import numpy as np,sys
def report(verbose=False):
 q=np.genfromtxt('reference-orange.csv',delimiter=',',names=True)
 z=np.genfromtxt('orange-test.csv',delimiter=',',names=True)
 x=q['x']+532
 l=q['left']+532; h=q['right']+532
 t=q['t']*1000
 active=q['active']>0;bright=q['ready']>0;ok=active&bright
 assert len(q)==1275 and len(z[z['mode']==1])==1275
 for mode in range(8):
  v=z[z['mode']==mode];hits=v[v['state']==5]; ix=hits['i'].astype(int)
  assert ok[ix].all()
  lead=[50,50,50,50,50,45,55,50][mode]
  k=np.array([np.argmin(abs(t-t[i]-lead)) for i in ix],dtype=int)
  good=(x[k]>=l[ix])&(x[k]<=h[ix])&(q['score'][k]>.7)
  print('mode',mode,'fire',len(ix),'in orange',sum(good),'outside',ix[~good].tolist(),'types',np.bincount(hits['kind'].astype(int)).tolist(),'missing',int(sum(v['missing'])))
  if mode==1 and verbose:
   for i,j in zip(ix,k):
    print(i,round(t[i]),int(x[i]),int(l[i]),int(h[i]),int(v['aim'][i]),'future',int(x[j]),'offset',round(x[j]-(l[i]+h[i])/2),int(v['quick'][i]))
   for a,b in zip(np.flatnonzero(np.diff(np.r_[0,ok])==1),np.flatnonzero(np.diff(np.r_[ok,0])==-1)):
    hit=ix[(ix>=a)&(ix<=b)]
    print('window',a,b,'triggers',hit,'marker',int(x[a]),int(x[b]),'goal',int(l[a]),int(h[a]),'states',np.bincount(v['state'][a:b+1].astype(int),minlength=6).tolist())
if __name__=='__main__':report('-v' in sys.argv)
