import numpy as np,subprocess,os
from gen import song,SR
from scipy.signal import stft
CP=os.path.abspath('../m3/classes.jar')+':'+os.path.abspath('guava.jar')
def load(p):return np.fromfile(p,'<f4').reshape(-1,2)
def mel(x):
  m=x.mean(1);_,_,Z=stft(m,SR,nperseg=2048,noverlap=2048-240);P=abs(Z)**2;fr=np.fft.rfftfreq(2048,1/SR);e=np.geomspace(50,15000,61);M=np.array([P[(fr>=a)&(fr<max(b,a+25))].sum(0) for a,b in zip(e,e[1:])]);return 10*np.log10(M+1e-9)
def lsd(a,b):n=min(a.shape[1],b.shape[1]);a,b=a[:,40:n-40],b[:,40:n-40];top=max(a.max(),b.max())-55;return np.sqrt(((np.maximum(a,top)-np.maximum(b,top))**2).mean())
def warp(S,r,n):t=np.arange(n)*r;i=np.clip(t.astype(int),0,S.shape[1]-2);w=np.clip(t-i,0,1);return S[:,i]*(1-w)+S[:,i+1]*w
def flux(x,h=48):
  m=np.diff(x.mean(1),prepend=0);n=len(m)//h;e=np.log(1e-6+(m[:n*h].reshape(n,h)**2).mean(1));e=np.convolve(e,np.ones(4)/4,'same');d=np.maximum(0,e[4:]-e[:-4]);return np.concatenate([np.zeros(4),d]) # 1 ms
def timing(x,y,r):
  a,b=flux(x),flux(y);errs=[];n=min(len(b),int(len(a)/r))
  bi=b[:n];ai=np.interp(np.arange(n)*r,np.arange(len(a)),a);W=400
  for s in range(1000,n-1400,250):
    w=ai[s:s+W];
    if w.max()<1.5:continue
    c=[np.dot(w-w.mean(),bi[s+l:s+l+W]) for l in range(-60,61)];errs.append(np.argmax(c)-60)
  e=np.array(errs);
  if len(e)<5:return float('nan'),float('nan'),float('nan')
  return np.percentile(abs(e-np.median(e)),95),np.median(e),np.polyfit(np.linspace(0,1,len(e)),e,1)[0]
def sharp(x,y,r):
  a,b=flux(x),flux(y);k=int(len(a)/r/500);return np.sort(b)[-k*2:].mean()/np.sort(a)[-k*2:].mean()
def run(src,r,alg):
  o=f'o_{src}_{r}_{alg}.f32'
  if alg=='rubberband':subprocess.run(['ffmpeg','-v','error','-y','-f','f32le','-ar','48000','-ac','2','-i',f'{src}.f32','-af',f'rubberband=tempo={r}','-f','f32le',o],check=True);c='(reference)'
  else:c=subprocess.run(['java','-cp',CP+':.','Stretch',f'{src}.f32',o,str(r),alg,*map(str,GRID[src])],capture_output=True,text=True,check=True).stdout.strip()
  return load(o),c
from scipy.signal import butter,sosfiltfilt
LP=butter(4,[35,180],'band',fs=SR,output='sos')
def low(x):
  m=sosfiltfilt(LP,x.mean(1));h=480;n=len(m)//h;return 10*np.log10(1e-7+np.convolve((m[:n*h].reshape(n,h)**2).mean(1),np.ones(3)/3,'same'))
def bass(x,y,r):
  a,b=low(x),low(y);n=min(len(b),int(len(a)/r))-20;i=np.arange(20,n);w=np.interp(i*r,np.arange(len(a)),a);k=w>w.max()-20
  # the wobble: how far the bass level strays from the song's, allowing 20 ms either way
  d=np.array([b[i+s]-w for s in(-2,-1,0,1,2)]);d=d[abs(d).argmin(0),np.arange(len(i))][k];return np.percentile(abs(d),99)
def grid(x):
  f=flux(x);t=np.arange(len(f));best=(0,)
  for b in np.arange(100,160,.05):
    q=60000/b;ph=np.arange(0,q,4);n=int((len(f)-q)//q)
    g=f[np.clip((ph[:,None]+q*np.arange(n)[None]).round().astype(int),0,len(f)-1)].mean(1);j=g.argmax();best=max(best,(g[j],b,ph[j]/1000))
  return best[1],best[2]
GRID={'house':(122,0),'piano':(84,0),'rock':(140,0),'real':grid(load('real.f32'))}
BP={'house':122,'piano':84,'rock':140}
if __name__=='__main__':
  import sys
  algs=sys.argv[1].split(',')
  tot={}
  for src in sys.argv[3].split(','):
    x=load(f'{src}.f32');Sx=mel(x)
    for r in map(float,sys.argv[2].split(',')):
      T=mel(song(src,BP[src]*r)) if src in BP else None
      for a in algs:
        y,c=run(src,r,a);Sy=mel(y);w=lsd(Sy,warp(Sx,r,Sy.shape[1]));g=lsd(Sy,T) if T is not None else float('nan');j,m,d=timing(x,y,r);s=sharp(x,y,r);ba=bass(x,y,r)
        print(f'{src:6}{r:6} {a:10} warpdist {w:5.2f}dB truth {g:5.2f}dB jitter95 {j:4.0f}ms offset {m:4.0f} drift {d:5.1f} bass99 {ba:4.1f}dB attack {s:4.2f} {c}');tot.setdefault(a,[]).append((w,g,j,s,ba))
  print(GRID['real'])
  for a,v in tot.items():print('MEAN',a,np.round(np.nanmean(v,0),2))
