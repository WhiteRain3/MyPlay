import numpy as np,json,glob,os,sys,pickle
from scipy.optimize import minimize
S='./'; T=json.load(open(S+'gt/truth2.json')); BAD=('01-Sim','02-Got','04-Sim','08-The')
e=np.arange(16); PT=np.array([e==0,e==8,(e%8)==4,(e%4)==2,(e%2)==1,e==14,e==12],float)
def rd(f):
    r=dict(H={},D={})
    for l in open(f):
        p=l.split()
        if p[0]=='F': r['f']=l[2:].strip()
        elif p[0]=='I': r['conf']=float(p[1]); r['dur']=float(p[3]); r['ms']=float(p[6])
        elif p[0] in 'HD' and p[1]=='clear': r[p[0]]['clear']=float(p[2]); r[p[0]]['alone']=float(p[4])
        elif p[0] in 'HD' and p[1]=='N': r[p[0]].update(step=int(p[2]),bpm=float(p[3]),anc=np.array(p[4:],float),W=[])
        elif p[0] in 'HD': r[p[0]]['W'].append((float(p[2]),float(p[3]),np.array(p[4:],float).reshape(-1,16)))
        elif p[0]=='T': r['dms']=float(p[1])
    return r
def beatAt(g,t): a=g['anc']; i=np.clip(np.searchsorted(a,t,side='right')-1,0,len(a)-2); return (i+(t-a[i])/(a[i+1]-a[i]))*g['step']
def timeAt(g,b): a=g['anc']; i=np.clip(np.floor(b/g['step']).astype(int),0,len(a)-2); return a[i]+(b-i*g['step'])/g['step']*(a[i+1]-a[i])
def truth(r):
    n=os.path.basename(r['f'])[:-4]; n=n if n in T else n+'.mid'
    if n not in T: return None,n
    return np.array(T[n]['beats']),n
def X_of(P): Q=P-P.mean(1,keepdims=True); return np.stack([(np.roll(Q,-s,1)@PT.T).ravel() for s in range(16)])
def fit(X,Y,l2,u):
    def f(w):
        s=X@w; m=s.max(1,keepdims=True); e=np.exp(s-m); p=e/e.sum(1,keepdims=True); q=e*Y; Z_=q.sum(1,keepdims=True)+1e-30; q=q/Z_
        return -(u*(np.log(Z_[:,0])-np.log(e.sum(1)))).sum()+l2*w@w, (((p-q)*u[:,None])[:,:,None]*X).sum((0,1))+2*l2*w
    return minimize(f,np.zeros(X.shape[2]),jac=True,method='L-BFGS-B').x
def soft(s): x=np.exp(s-s.max(-1,keepdims=True)); return x/x.sum(-1,keepdims=True)
def labels(g,ones,dur):
    """share of the known ones on each 16th, by window; and ms spread"""
    k=beatAt(g,ones)*4; r=np.round(k).astype(int); ms=(k-r)*15000/g['bpm']; n0=np.ceil(beatAt(g,.03)*4); n=beatAt(g,dur-.03)*4-n0; out=[]
    for lo,hi,P in g['W']: z=r[(r>=n0+lo*n)&(r<n0+hi*n)]; out.append(np.bincount(z%16,minlength=16)/max(1,len(z)) if len(z)>=3 else np.zeros(16))
    return out,ms
def load():
    K=[];R=[]
    for f in sorted(glob.glob(S+'pro/fold/*.txt')):
        r=rd(f); 
        if '/gt/wav/' in r['f']:
            b,n=truth(r)
            if b is not None: r.update(name=n,beats=b,ones=b[::4]); K.append(r)
        else:
            m=S+'mdm/real/'+os.path.basename(f)
            if os.path.exists(m):
                d=np.loadtxt(m)
                if d.ndim==2 and len(d)>32: r.update(name=os.path.basename(f)[-44:-4],beats=d[:,0],ones=d[d[:,1]==1,0],three=d[:,1].max()==3); R.append(r)
    return K,R
def design(K,kind,rows=None):
    X=[];Y=[];U=[];G=[];n=0;names=[];M=[]
    for r in K:
        g=r[kind]
        if 'W' not in g or r['name'].startswith(BAD): continue
        tb=60/np.median(np.diff(r['beats'])); m=min((.5,1,2),key=lambda x:abs(np.log2(g['bpm']/tb/x)))
        if abs(np.log2(g['bpm']/tb/m))>.01: continue
        L,ms=labels(g,r['ones'],r['dur'])
        if L[0].max()<=.4: continue
        for j,(y,(lo,hi,P)) in enumerate(zip(L,g['W'])):
            if y.max()>.4: X.append(X_of(P if rows is None else P[rows])); Y.append((y>.25)*1.);U.append(1 if j==0 else .4);G.append(n);M.append(j==0)
        names.append(r['name']);n+=1
    return map(np.array,(X,Y,U,G,M,names))
def cv(X,Y,U,G,l2,k=12):
    sd=X.std((0,1))+1e-6; X=X/sd; g=np.random.RandomState(1).permutation(G.max()+1)%k; P=np.zeros((len(X),16))
    for i in range(k): t=g[G]==i; w=fit(X[~t],Y[~t],l2,U[~t]); P[t]=soft(X[t]@w)
    return P
def quarters(P): return P.reshape(-1,4,4).sum(1)
if __name__=='__main__':
    K,R=load(); print(len(K),'known,',len(R),'real with reference; finish %.0f ms, drawing %.0f ms'%(np.median([r['ms'] for r in K]),np.median([r['dms'] for r in K])))
    for kind in 'HD':
        ok=0; sp=[];of=[]
        for r in K:
            g=r[kind]
            if 'W' not in g: continue
            tb=60/np.median(np.diff(r['beats'])); x=g['bpm']/tb
            if min(abs(np.log2(x/m)) for m in(.5,1,2))<.002: ok+=1; k=beatAt(g,r['beats'])*4; ms=(k-np.round(k))*15000/g['bpm']; of.append(np.median(ms)); sp.append(np.percentile(abs(ms-np.median(ms)),95))
            else: print('   tempo',kind,r['name'],round(tb,2),round(g['bpm'],2),'clear',r[kind]['clear'],'alone',round(r[kind]['alone'],2),'anchors',len(g['anc']))
        print(kind,'tempo right %d of %d; offset median %.1f ms (10..90%%: %.1f..%.1f); spread median %.1f, over 15 ms: %d'%(ok,len(K),np.median(of),*np.percentile(of,[10,90]),np.median(sp),(np.array(sp)>15).sum()))
        n=[r for r in K if 'W' in r[kind]][0][kind]['W'][0][2].shape[0]
        for nm,rows in(('without sections',list(range(n-2))),('with',list(range(n)))):
            X,Y,U,G,M,names=design(K,kind,rows)
            for l2 in(1,3,10,30):
                P=cv(X,Y,U,G,l2); c=P.max(1); o=Y[np.arange(len(X)),P.argmax(1)]; w=fit(X/(X.std((0,1))+1e-6),Y,l2,U)/(X.std((0,1))+1e-6)
                a=b=0; cc=[];oo=[]
                for r in R:
                    g=r[kind]
                    if 'W' not in g or r['three']: continue
                    L,ms=labels(g,r['ones'],r['dur']); y=L[0]
                    if y.max()<.6: continue
                    p=soft(X_of(g['W'][0][2][rows])@w); cc.append(p.max()); oo.append(y[p.argmax()]>.4); b+=quarters(p[None])[0].argmax()==quarters(y[None])[0].argmax()
                cc=np.array(cc);oo=np.array(oo)
                print('  %s %s l2 %d: known ones %d/%d, sure>.7 %d/%d, >.85 %d/%d | real (ref) %d/%d beats %d, sure>.7 %d/%d, >.85 %d/%d'%(kind,nm,l2,o[M].sum(),M.sum(),o[M&(c>.7)].sum(),(M&(c>.7)).sum(),o[M&(c>.85)].sum(),(M&(c>.85)).sum(),oo.sum(),len(oo),b,oo[cc>.7].sum(),(cc>.7).sum(),oo[cc>.85].sum(),(cc>.85).sum()))
