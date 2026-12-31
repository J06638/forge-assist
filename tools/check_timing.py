"""Compare decisions within complete passes and at the projected tap time.
No Android event or in-game outcome is implied by this counterfactual replay.
"""
import numpy as np
from pathlib import Path
def inspect(label,delay):
    ref=np.genfromtxt('reference-real.csv' if label=='real' else 'reference.csv',delimiter=',',names=True)
    table=np.genfromtxt('timing-'+label+'.csv',delimiter=',',names=True)
    t=ref['t']*1000
    active=(ref['active']>0)&(ref['ready']>0)
    x,l,h=ref['x'],ref['left'],ref['right']
    inside=active&(l>0)&(x>=l-3)&(x<=h+3)
    starts=np.flatnonzero(np.diff(np.r_[0,inside])==1)
    ends=np.flatnonzero(np.diff(np.r_[inside,0])==-1)
    passes=[]
    for a,b in zip(starts,ends):
        u,v=np.searchsorted(t,[t[a]-100,t[b]+100])
        if u==0 or v>=len(t) or not active[u:v].all():continue
        if min(ref['score'][a:b+1])<.70:continue
        # Both sides of a complete passage must be visible, without changing target.
        if not (l[u]>0 and l[v-1]>0 and abs(h[u]-h[v-1])<8 and abs(l[u]-l[v-1])<8):continue
        if (x[u]-l[u])*(x[v-1]-l[v-1])<0:passes.append((a,b))
    if label=='real':print('complete no-cooldown passes (ms)',[round(t[a]) for a,b in passes])
    if label=='real' and Path('stress.csv').is_file():
        stress=np.genfromtxt('stress.csv',delimiter=',',names=True)
        for m in range(12):
            lead=[50,54,60][m//4]
            a=stress[stress['mode']==m]
            due=a['ms']+lead
            count=sum(np.any((due>=t[u]-18)&(due<=t[v]+18)) for u,v in passes)
            y=np.array([np.argmin(abs(t-z)) for z in due])
            near=abs(x[y]+532-a['center'])<=a['span']*.5
            print('direct 540p',lead,['full','even','odd','irregular'][m%4],int(count),'/',len(passes),'projected',int(near.sum()),'/',len(a))
    for j in range(6):
        d=table[table['mode']==j]
        shots=d[d['state']==5]
        ms=shots['ms']
        missed=[round(t[a]) for a,b in passes if not np.any((ms+delay>=t[a]-18)&(ms+delay<=t[b]+18))]
        i=shots['i'].astype(int)
        assert (ref['ready'][i]>0).all()
        if label=='real':assert (ref['active'][i]>0).all()
        else:
            for u,v in [(1237,1558),(2647,2858),(3720,3925),(4984,5179),(6051,6299),(6916,7108)]:
                assert not np.any((i>=u)&(i<v))
        p=np.minimum(len(t)-1,np.searchsorted(t,ms+delay))
        ix=np.where(abs(t[p]-ms-delay)<abs(t[p-1]-ms-delay),p,p-1)
        valid=(ref['score'][ix]>.70)&(shots['span']<340)
        dist=abs(x[ix]+532-shots['center'])
        ok=dist<=shots['span']/2
        print(label,j,'shots',len(ms),'coverage',len(passes)-len(missed),'/',len(passes),'projected',sum(ok&valid),'/',sum(valid),'error px',np.round(np.percentile(dist[valid],[50,90]),1),'missed',missed[:15])
if __name__=='__main__':
    for name,lead in [('real',54),('orig',50)]:
        if Path('timing-'+name+'.csv').is_file():inspect(name,lead)
