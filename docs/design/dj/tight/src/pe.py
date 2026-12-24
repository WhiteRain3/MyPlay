import sys,numpy as np,json,os
S='./'; TD={}
for l in open(S+'truedrops.tsv'): p=l.rstrip('\n').split('\t'); TD.setdefault(p[0],[]).append(tuple(map(float,p[1:])))
T=json.load(open(S+'gt/truth2.json')); BAD=('01-Sim','02-Got','04-Sim','08-The')
def drop_err(f,t):
    for a,b,s in TD.get(f,[]):
        if abs(a-t)<.02: return (b-a)*1000 if s>8 else None
def ones(f):
    n=os.path.basename(f)[:-4]; n=n if n in T else n+'.mid'
    if n in T: return None if n.startswith(BAD) else np.array(T[n]['beats'])[::4]
    m=S+'mdm/real/'+f.replace('/','_')[-150:]+'.txt'
    if not os.path.exists(m): return None
    d=np.loadtxt(m)
    if d.ndim<2 or len(d)<32 or d[:,1].max()!=4: return None
    return d[d[:,1]==1,0]
C={}
def one_err(f,t):
    if f not in C: C[f]=ones(f)
    o=C[f]
    if o is None or len(o)<4: return None
    i=abs(o-t).argmin(); e=t-o[i]; b=np.median(np.diff(o)); return (e-b*np.round(e/b) if abs(e)>.6*b else e)*1000
for v in sys.argv[1:]:
    R=[l.rstrip('\n').split('\t') for l in open(S+'pro/'+v) if l[0]=='M']; print('==',v,len(R)); kind='real' in v
    d=[(drop_err(r[7],float(r[4])),drop_err(r[8],float(r[5])),r) for r in R if r[1]=='DROP']; e=np.array([a-b for a,b,_ in d if a is not None and b is not None]); 
    if len(e): print('  drop swaps %d, measured %d: within 20 ms %.0f%%, within 60 ms %.0f%%, median error %.0f ms, 90%% %.0f ms'%(len(d),len(e),100*np.mean(abs(e)<=20),100*np.mean(abs(e)<=60),np.median(abs(e)),np.percentile(abs(e),90)))
    tol=70 if kind else 45
    for m in('BASS_SWAP','LONG','CUT','FILTER','ECHO_OUT'):
        z=[(one_err(r[7],float(r[4])),one_err(r[8],float(r[5]))) for r in R if r[1]==m]; z=[x for x in z if None not in x]
        if z: a=np.array(z); print('  %-9s n %4d: both songs on a "one" %.0f%%'%(m,len(z),100*np.mean((abs(a)<=tol).all(1))))
    L=np.array([float(r[6]) for r in R if r[1] not in('FADE','CUT','ECHO_OUT','DROP')]); b=np.array([int(r[2])+int(r[3]) for r in R if r[1] not in('FADE','CUT','ECHO_OUT','DROP')]); print('  blends: median %.0f s, %.0f beats; longer than 16 bars %.0f%%'%(np.median(L),np.median(b),100*np.mean(b>64)),dict(zip(*np.unique(b,return_counts=True))))
