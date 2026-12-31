"""Measure where the template marker is 50 ms after each suggestion vs the strip at the instant of decision.
No Android gesture or game feedback is simulated. Includes all decisions, including both entry frames.
"""
from pathlib import Path
import numpy as np
import csv,sys
def report(name):
    live=name=='real'
    n=1904 if live else 9407
    q=np.genfromtxt('reference-real.csv' if live else 'reference.csv',delimiter=',',names=True)
    z=np.genfromtxt('cards-'+name+'.csv',delimiter=',',names=True)
    t=q['t']*1000
    refpos=q['x']+532
    assert z['i'][-1]==n-1
    inp=np.memmap('live540.rgb' if live else 'v222_full.rgb','uint8','r',
        shape=(n,282,1188,3) if live else (n,375,1584,3))
    def classify(i,delay=50):
        nearest=np.array([np.argmin(abs(t-t[r]-delay)) for r in i])
        px=refpos[nearest].astype(int)
        if live:px=np.floor(px*.75).astype(int)
        y=415-243 if live else 554-324
        sample=inp[i[:,None,None],y+np.arange(-7,8,2)[None,:,None],px[:,None,None]+np.arange(-3,4)[None,None,:]].astype('int16')
        r,g,b=sample[...,0],sample[...,1],sample[...,2]
        bar=(r>221)&(g>95)&(b<166)&(r-b>66)
        color=bar.mean(axis=(1,2))>.5
        orange=(bar&(g<184)&(b<75)).mean(axis=(1,2))>.5
        return np.where(q['score'][nearest]<.7,3,np.where(orange,0,np.where(color,1,2)))
    for k in range(8 if live else 6):
        s=z[(z['mode']==k)&(z['state']==5)]
        idx=s['i'].astype(int)
        assert (q['ready'][idx]>0).all()
        if not live:
            for a,b in [(1237,1558),(2647,2858),(3720,3925),(4984,5179),(6051,6299),(6916,7108)]:
                assert not np.any((idx>=a)&(idx<b))
        c=classify(idx)
        print(name,k,'decisions',len(s),'orange/yellow/outside/unknown',np.bincount(c,minlength=4).tolist(),
            'kinds',np.bincount(s['kind'].astype(int),minlength=6).tolist(),'out',idx[c==2][:10].tolist())
        if k==1:
            with open('landings-'+name+'.csv','w',encoding='utf-8-sig',newline='') as f:
                w=csv.writer(f);w.writerow(['帧号从1起','建议时刻（秒）','识别类型','预计落点颜色（按50ms）'])
                for j,i in enumerate(idx):
                    w.writerow([i+1,round(t[i]/1000,4),['未定','混合','仅橙','仅黄','整条橙','整条黄'][int(s['kind'][j])],
                         ['橙','黄','区外或被特效遮挡','模板置信度不足'][c[j]]])
            if not live:
                for a,b in [(2345,2647),(4682,4984),(5749,6051)]:
                    sel=(idx>=a)&(idx<b)
                    print(a,'all orange segments',sum(sel),'seen',sum(s['kind'][sel]==4))
    history=Path(__file__).parent/'baseline_223.csv'
    with history.open() as stream:
        idx=np.array([int(v['i']) for v in csv.DictReader(stream) if v['clip']==name])
    print('archived 2.2.3',name,len(idx),np.bincount(classify(idx),minlength=4))
if __name__=='__main__':
    for name in sys.argv[1:] or ('orig','real'): report(name)
