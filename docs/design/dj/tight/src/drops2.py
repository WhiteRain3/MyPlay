# Where the bass really comes back at each drop the app would use, in beats from the app's own drop.
import sys,glob,numpy as np,subprocess
from scipy.signal import butter,sosfiltfilt
from concurrent.futures import ThreadPoolExecutor as TP
R=8000; h=40 # 5 ms
def job(f):
    L=[l.split() for l in open(f)]; path=' '.join(open(f).readline().split()[1:]); i=L[1]
    if i[1]!='true': return []
    D=[(int(l[1]),float(l[3]),l[4],l[5]=='true' if len(l)>5 else True) for l in L if l[0]=='D']
    if not D: return []
    g=np.array([float(l[2]) for l in L if l[0]=='B']); x=np.frombuffer(subprocess.run(['ffmpeg','-v','quiet','-i',path,'-f','f32le','-ac','1','-ar',str(R),'-'],stdout=subprocess.PIPE).stdout,np.float32)
    lo=sosfiltfilt(butter(4,150,'low',fs=R,output='sos'),x); e=lo[:len(lo)//h*h].reshape(-1,h); e=(e**2).mean(1); c=np.concatenate([[0],np.cumsum(e)]); out=[]
    for b,s,o,sure in D:
        if b+16>=len(g) or b<16: continue
        p=(g[b+8]-g[b-8])/16; best=(-9,0)
        # the moment with the largest step: mean level of 2 beats after against 2 beats before
        # split the bars around into quiet and loud where the two are most alike in themselves (4 beats each side)
        w=int(4*p/.005); top=np.percentile(e[max(0,int(g[b]/.005)-4*w):int(g[b]/.005)+4*w],95); q=(e/top+1e-9)**.25; cq=np.concatenate([[0],np.cumsum(q)])
        for t in np.arange(g[b]-8.5*p,g[b]+8.5*p,.005):
            k=int(round(t/.005))
            if k-w<0 or k+w>=len(cq): continue
            d=(cq[k+w]-cq[k])/w-(cq[k]-cq[k-w])/w
            if d>best[0]: best=(d,t)
        # to the hit itself: the steepest rise within a third of a beat
        k=int(best[1]/.005); r=int(p/3/.005); sm=np.convolve(q,np.ones(3)/3,'same'); z=sm[max(6,k-r):k+r]-sm[max(6,k-r)-6:k+r-6]; best=(best[0]*30,(max(6,k-r)+int(np.argmax(z))-3)*.005)
        out.append((path.split('/')[-1],(best[1]-g[b])/p,(best[1]-g[b])*1000,best[0],s,o,sure))
    return out
with TP(4) as ex: r=[y for x in ex.map(job,sorted(glob.glob(sys.argv[1]+'/*.txt'))) for y in x]
def show(r):
  s=[x for x in r if x[3]>8]
  a=np.array([x[1] for x in s]); n=np.round(a); print('drops',len(r),'clear bass step',len(s))
  print('on the app\'s beat (within 60 ms)',sum(abs(x[2])<60 for x in s))
  for k in range(-8,9):
      c=((n==k)&(abs(a-n)<=.25)).sum(); 
      if c: print('  %+d beats: %d'%(k,c))
  print('  between beats:',(abs(a-n)>.25).sum())
  if '-v' in sys.argv:
      for x in s: print('%-30s %+5.2f beats %+5.0f ms step %.0f dB %s'%(x[0][:30],x[1],x[2],x[3],x[5]))
show(r)
if not all(x[6] for x in r): print('--- only those the app calls sure'); r=[x for x in r if x[6]]; show(r); s=[x for x in r if x[3]>8]; print('  within 20 ms: %d of %d, median %.0f ms, 95%% %.0f ms'%(sum(abs(x[2])<20 for x in s),len(s),np.median([abs(x[2]) for x in s]),np.percentile([abs(x[2]) for x in s],95)))
