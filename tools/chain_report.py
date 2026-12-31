"""Score each observed ready interval during a rightward leg once. Offline photos cannot react to new taps."""
from pathlib import Path
import numpy as np
import csv,sys
def inspect(label):
    live=label=='real'
    n=1904 if live else 9407
    ref=np.genfromtxt('reference-real.csv' if live else 'reference.csv',delimiter=',',names=True)
    z=np.genfromtxt('chain-'+label+'.csv',delimiter=',',names=True)
    assert len(ref)==n and int(z['i'][-1])==n-1
    t=ref['t']*1000
    x=ref['x']+532
    a=ref['active']>0
    ready=ref['ready']>0
    right=np.zeros(n,dtype=bool)
    # Independent template positions around the frame, no Android tracker direction data.
    sx=np.median(np.stack([np.roll(x,j) for j in range(-1,2)]),axis=0)
    right[2:-2]=sx[4:]-sx[:-4]>7
    right &= a & (ref['score']>.7)
    leg=right.cumsum()*0
    leg=np.cumsum(right & ~np.r_[False,right[:-1]])
    ok=right&ready
    window=np.cumsum(ok&~np.r_[False,ok[:-1]])
    inp=np.memmap('live540.rgb' if live else 'v222_full.rgb','uint8','r',
        shape=(n,282,1188,3) if live else (n,375,1584,3))
    def classified(index,delay):
        # Read the current band at the future marker coordinate; the recorded next target can differ.
        k=np.array([np.argmin(abs(t-t[i]-delay)) for i in index])
        px=x[k].astype(int)
        if live:
            px=np.floor(px*.75).astype(int)
        y=(415-243) if live else (554-324)
        block=inp[index[:,None,None],y+np.arange(-7,8,2)[None,:,None],px[:,None,None]+np.arange(-3,4)[None,None,:]].astype('int16')
        r,g,b=block[...,0],block[...,1],block[...,2]
        color=(r>221)&(g>95)&(b<166)&(r-b>66)
        bright=color.mean(axis=(1,2))>.5
        orange=(color&(g<184)&(b<75)).mean(axis=(1,2))>.5
        return np.where(ref['score'][k]<.7,'?',np.where(bright,np.where(orange,'orange','yellow'),'outside'))
    count=4 if live else 3
    for mode in range(count):
        groups=[]
        for variant in range(2):
            tab=z[z['mode']==mode*2+variant]
            hits=tab[tab['state']==5]
            idx=hits['i'].astype(int)
            assert ready[idx].all()
            if live:assert a[idx].all()
            else:assert (a[idx]|((idx>=266)&(idx<=314))).all()
            idx=idx[ok[idx]]
            membership={};legs={}
            for u in idx:
                if window[u] in membership:continue
                membership[window[u]]=u
                legs[leg[u]]=legs.get(leg[u],0)+1
            groups.append(membership)
            if variant==0:oldlegs=legs
            else:
                qidx=hits[hits['quick']==1]['i'].astype(int)
                q=classified(qidx,50)
                early=classified(qidx,34)
                late=classified(qidx,67)
                missed=qidx[q=='outside']
                old,new=groups
                both=old.keys()&new.keys()
                change=[t[old[w]]-t[new[w]] for w in both]
                print(label,mode,'right windows',len(old),len(new),'added',len(new.keys()-old.keys()),
                    'lost',len(old.keys()-new.keys()),'median earlier',round(np.median(change),1),'multi',
                    sum(v>1 for v in oldlegs.values()),sum(v>1 for v in legs.values()),'quick',len(qidx),
                    'outside -16,0,+17ms',sum(early=='outside'),len(missed),sum(late=='outside'),
                    'unknown',sum(q=='?'),'outside_reference',sum(~right[qidx]),'out',missed[:12])
                if not mode:
                    data=sorted(old.keys()|new.keys())
                    assert np.all(np.diff(hits['ms'])>=135)
                    with open('right-'+label+'.csv','w',encoding='utf-8-sig',newline='') as f:
                        w=csv.writer(f);w.writerow(['右移段','旧版建议时刻（秒）','新版建议时刻（秒）','提前（毫秒）','新版建议方式','按50毫秒估计的色带'])
                        for win in data:
                            oldi=old.get(win);newi=new.get(win)
                            qt=np.flatnonzero(qidx==newi) if newi is not None else []
                            w.writerow([leg[new.get(win,oldi)],round(t[oldi]/1000,4) if oldi is not None else '',
                               round(t[newi]/1000,4) if newi is not None else '',
                               round(t[oldi]-t[newi],1) if win in both else '',
                               ('快敲' if len(qt) else '原判定') if newi is not None else '',
                               {'yellow':'黄色','orange':'橙色','outside':'区外','?':'待核对'}[q[qt[0]]] if len(qt) else ''])
if __name__=='__main__':
    for name in (sys.argv[1:] or ('real','orig')):inspect(name)
