from pathlib import Path
import csv
import numpy as np
Path('outputs').mkdir(exist_ok=True)
q=np.genfromtxt("work/reference.csv",delimiter=',',names=True)
segments=[(1237,1558),(2647,2858),(3720,3925),(4984,5179),(6051,6299),(6916,7108)]
print('card count',sum(y-x for x,y in segments))
names=['等待或保护','定位指针','锤子冷却','确认橙区','跟踪','建议出锤']
for key in ('50_1','50_2','33_1','67_1'):
 v=np.genfromtxt("work/trace"+key+".csv",delimiter=',',names=True)
 idx=v['i'].astype(int)
 fire=v['state']==5
 active=q['active'][idx]==1
 cool=q['ready'][idx]==0
 future=q['t'][idx]+float(key.split('_')[0])/1000
 check=np.minimum(np.searchsorted(q['t'],future),len(q)-1)
 check-=np.abs(q['t'][check-1]-future)<np.abs(q['t'][check]-future)
 valid=(q['active'][check]>0)&(q['score'][check]>.70)&fire
 inside=abs(q['x'][check]+532-v['center'])<=v['span']*.5
 c=((q['left'][check]+q['right'][check])*.5+532)
 same=valid&(q['ready'][check]==1)&(abs(c-v['center'])<11)
 print(key,'n',len(v),'fire',sum(fire),'stable',sum(same),'stable within',sum(inside&same),'existing',sum(valid),'inside previous target',sum(inside&valid), 'outside',sum(fire&~active),'cool',sum(fire&cool))
 if key!='50_1': continue
 assert np.all(idx==np.arange(9407))
 print('active',sum(active),'cool',sum(cool&active),'min interval',np.diff(v['t'][fire]).min())
 print('card triggers',[(a,b,int(fire[a:b].sum())) for a,b in segments])
 print('different',idx[~inside&valid])
 print('not visible',idx[fire&~valid])
 print('other',int((~active).sum()),'ready',int(sum(active&~cool)))
 with open('outputs/逐帧分析_9407帧.csv','w',encoding='utf-8-sig',newline='') as out:
  w=csv.writer(out)
  w.writerow('原片帧号从1起 时间秒 画面分段 锤子状态参考 辅助判定 小锤X 橙区左X 橙区右X 拟合速度像素每秒 预测X 出锤建议 约50毫秒后小锤参考X 与出锤时目标比较'.split())
  for i,row in enumerate(v):
   seg='锻造中' if active[i] else ('进入锻造前' if i<315 else ('选卡或转场' if i<9048 else '结束或结算'))
   values=[int(row[k]) if row[k]>0 else '' for k in ('marker','left','right')]
   if row['state']<4:values[1:]=['','']
   w.writerow([i+1,'%.5f'%q['t'][i],seg,('冷却' if cool[i] else '就绪') if active[i] else '',names[int(row['state'])],*values,int(row['v']) if row['v'] else '',int(row['predicted']) if row['predicted'] else '',int(fire[i]),int(q['x'][check[i]]+532) if valid[i] else '',('区内' if inside[i] else '区外') if valid[i] else ('不可核验' if fire[i] else '')])

