import numpy as np,glob,os
S=[];Y=[];G=[]
for p in sorted(glob.glob('bars2/*.csv')):
    b=os.path.basename(p)[:-4]; v=np.load('../ref/v/'+b+'.npy')
    for l in open(p):
        a,e,s=map(float,l.split()); r=v[int(a*10):int(e*10)]
        if len(r)<8 or np.isnan(r).any() or r[:,1].mean()<1e-3: continue
        q=((r[:,0]/(r[:,1]+1e-9))>.1).mean()
        if .15<q<.5: continue
        s=min(max(s,.002),.998); S.append(.14+.02*np.log(s/(1-s)));Y.append(q>=.5);G.append(b)
S=np.array(S);Y=np.array(Y);G=np.array(G);print(len(Y),Y.mean())
r=S.argsort().argsort();print('auc',(r[Y].mean()-(Y.sum()-1)/2)/(~Y).sum())
for t in np.arange(.06,.26,.02): print('%.2f hit %.2f false %.2f'%(t,(S[Y]>t).mean(),(S[~Y]>t).mean()))
T=set(l.strip() for l in open('tuned.txt'))
for nm,m in(('tuned on',np.array([g in T for g in G])),('new songs',np.array([g not in T for g in G]))): print(nm,m.sum(),'bars; hit',(S[m&Y]>.14).mean(),'of',(m&Y).sum(),'false',(S[m&~Y]>.14).mean())
for t in():
  for g in sorted(set(G)):
    m=G==g; print('%-32s sung %.2f said %.2f false %.2f'%(g,Y[m].mean(),(S[m]>t).mean(),(S[m&~Y]>t).mean() if (m&~Y).any() else 0))
