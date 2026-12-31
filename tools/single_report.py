"""Independent visual reference for the third and fourth clips.
For the second card the game temporarily fills the bar with orange twice.
The card-specific result excludes both overrides and scene changes.
"""
import csv
import numpy as np

def analyze(tag):
    n=1275 if tag=='orange' else 3467
    ref=np.genfromtxt('reference-'+tag+'.csv',delimiter=',',names=True)
    predictions=np.genfromtxt(tag+'-test.csv',delimiter=',',names=True)
    assert len(ref)==n and len(predictions[predictions['mode']==1])==n
    valid=(ref['active']==1)&(ref['ready']==1)
    full=(ref['orange']>=320)
    main=(ref['active']==1)&~full
    if tag=='yellow':
        assert not np.any(main[648:948]) and not np.any(main[1520:1819])
    t=ref['t']*1000
    inp=np.memmap(tag+'540.rgb',dtype='uint8',mode='r',shape=(n,282,1188,3))
    with open('test-'+tag+'-decisions.csv','w',newline='',encoding='utf-8-sig') as out:
        w=csv.writer(out)
        w.writerow(['建议时刻（秒）','帧号从1起','色带','当时目标左边界','当时目标右边界','约50ms后指针位置','落点复核'])
        for m,delay in enumerate([50,50,50,50,50,45,55,50]):
            tr=predictions[predictions['mode']==m]
            hits=tr[tr['state']==5]
            i=hits['i'].astype(int)
            assert valid[i].all(), (tag,m,i[~valid[i]])
            assert (np.diff(hits['ms'])>=135).all()
            sel=main[i]
            k=np.array([np.argmin(abs(t-t[u]-delay)) for u in i],dtype=int)
            x=(ref['x'][k]+532).astype(int)
            px=(x*.75).astype(int)
            region=inp[i[:,None,None],172+np.arange(-7,8,2)[None,:,None],px[:,None,None]+np.arange(-3,4)[None,None,:]].astype('int16')
            r,g,b=region[...,0],region[...,1],region[...,2]
            colored=((r>221)&(g>95)&(b<166)&(r-b>66)).mean(axis=(1,2))>.5
            known=(ref['score'][k]>.7)&(ref['active'][k]==1)
            print(tag,m,'single',int(sel.sum()),'full override',int((~sel).sum()),
                'verified in color',int((sel&known&colored).sum()),'uncertain',int((sel&~known).sum()),
                'outside/occluded',i[sel&known&~colored].tolist(),'waiting',int(tr['missing'].sum()))
            if m!=1:continue
            for a,j in enumerate(i):
                band='整条橙色' if full[j] else ('局部橙色' if tag=='orange' else '局部黄色')
                check='指针不清晰' if not known[a] else ('色带内' if colored[a] else '区外或遮挡')
                w.writerow([round(t[j]/1000,4),j+1,band,int(hits['left'][a]),int(hits['right'][a]),int(x[a]),check])

if __name__=='__main__':
    for label in ['orange','yellow']:analyze(label)
