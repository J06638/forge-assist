"""Run in work/ following TimingReplay real and StressReplay."""
from pathlib import Path
import csv
import sys
import numpy as np
q=np.genfromtxt('reference-real.csv',delimiter=',',names=True)
z=np.genfromtxt('timing-real.csv',delimiter=',',names=True)
d=np.genfromtxt('stress.csv',delimiter=',',names=True)
assert len(q)==1904 and len(z)==8568
t=q['t']*1000
active=(q['active']>0)&(q['ready']>0)
x,l,h=q['x'],q['left'],q['right']
inside=active&(l>0)&(x>=l-3)&(x<=h+3)
starts=np.flatnonzero(np.diff(np.r_[0,inside])==1)
ends=np.flatnonzero(np.diff(np.r_[inside,0])==-1)
passes={}
for a,b in zip(starts,ends):
    u,v=np.searchsorted(t,[t[a]-100,t[b]+100])
    if u==0 or v>=len(t) or not active[u:v].all():continue
    if min(q['score'][a:b+1])<.70:continue
    if not (l[u]>0 and l[v-1]>0 and abs(h[u]-h[v-1])<8 and abs(l[u]-l[v-1])<8):continue
    if (x[u]-l[u])*(x[v-1]-l[v-1])<0:passes[a]=b
assert len(passes)==11
modes=[z[(z['mode']==m)&(z['state']==5)] for m in [0,2,3,5]]
def covers(a,rows):
    due=rows['ms']+54
    return '有' if np.any((due>=t[a]-18)&(due<=t[passes[a]]+18)) else '无'
signals=[set(rows['i'].astype(int)) for rows in modes]
real={int(row['i']):row for row in d[d['mode']==0]}
dest=Path(sys.argv[1]) if len(sys.argv)>1 else Path('../outputs')
dest.mkdir(exist_ok=True,parents=True)
with (dest/'新录屏_1904帧_漏敲对照.csv').open('w',newline='',encoding='utf-8-sig') as f:
    w=csv.writer(f)
    w.writerow('帧号从1起 时间秒 画面参考 右锤参考 小锤X参考_1584宽 橙区左X参考 橙区右X参考 完整经过未冷却_开始秒 2.2.1全帧覆盖_54ms 2.2.2全帧覆盖_54ms 2.2.1隔帧覆盖_54ms 2.2.2隔帧覆盖_54ms 2.2.1此帧建议_54ms 2.2.2此帧建议_54ms 2.2.2直接540p建议_50ms 约50ms后小锤X参考 与触发时橙区对照'.split())
    for i in range(len(t)):
        row=[i+1,round(q['t'][i],4),'锻造' if q['active'][i] else '选卡或过渡',
             ('亮' if q['ready'][i] else '未亮') if q['active'][i] else '',
             int(x[i]+532) if q['active'][i] and q['score'][i]>.70 else '',
             int(l[i]+532) if q['active'][i] and l[i]>0 else '',
             int(h[i]+532) if q['active'][i] and h[i]>0 else '']
        row+=([round(q['t'][i],4)]+[covers(i,r) for r in modes]) if i in passes else ['']*5
        row+=['出锤' if i in ss else '' for ss in signals[:2]]
        if i in real:
            shot=real[i]
            k=np.argmin(abs(t-shot['ms']-50))
            pos=int(x[k]+532)
            row+=['补判' if shot['extra'] else '原判定',pos,'区内' if abs(pos-shot['center'])<=shot['span']/2 else '区外']
        else:row+=['']*3
        w.writerow(row)
