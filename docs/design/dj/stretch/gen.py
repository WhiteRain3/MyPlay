import numpy as np,sys
from scipy.signal import butter,sosfilt
SR=48000
def f(n):return 440*2**((n-69)/12)
def env(n,a,d):t=np.arange(n)/SR;return np.minimum(t/a,1)*np.exp(-t/d)
def saw(fr,n,det=0):
  t=np.arange(n)/SR;y=0
  for k in range(1,int(min(40,9000/fr))):y=y+np.sin(2*np.pi*fr*k*(1+det)*t+k)/k
  return y
def add(y,t,s,g=1,pan=0):
  i=int(round(t*SR));e=min(len(y),i+len(s));
  if e>i:y[i:e,0]+=g*(1-pan)*s[:e-i];y[i:e,1]+=g*(1+pan)*s[:e-i]
def kick():n=SR//3;t=np.arange(n)/SR;return np.sin(2*np.pi*(48*t+7*(1-np.exp(-t*30))))*np.exp(-t*9)+.3*np.exp(-t*600)
def noise(d,lo,s,hi=16000):n=int(SR*.3);r=np.random.default_rng(s).normal(size=n);return sosfilt(butter(4,[lo,hi],'band',fs=SR,output='sos'),r)*np.exp(-np.arange(n)/SR/d)
def snare():return .8*noise(.07,900,1)+.5*np.sin(2*np.pi*190*np.arange(int(SR*.3))/SR)*np.exp(-np.arange(int(SR*.3))/SR*22)
def song(kind,bpm,beats=64):
  q=60/bpm;y=np.zeros((int((beats*q+.5)*SR),2));prog=[(57,60,64),(53,57,60),(48,55,64),(55,59,62)]
  K,S,H=kick(),snare(),noise(.02,7000,2)
  for b in range(beats):
    ch=prog[(b//4)%4];t=b*q
    if kind=='house':
      add(y,t,K,.55);add(y,t+q/2,H,.25,.3)
      if b%2:add(y,t,S,.3)
      for h in(.5,.75):n=int(q*.25*SR);add(y,t+h*q,saw(f(ch[0]-24),n)*env(n,.004,.12),.22)
      if b%4==0:
        n=int(q*4*SR)
        for j,x in enumerate(ch):add(y,t,(saw(f(x),n,.002)+saw(f(x),n,-.002))*np.minimum(1,np.arange(n)/4800)*np.minimum(1,np.arange(n)[::-1]/2400),.035,(j-1)*.4)
    if kind=='piano':
      n=int(q*3*SR)
      for j,x in enumerate((ch[0]-12,)+ch if b%2==0 else(ch[b%3]+12,)):
        s=sum(np.sin(2*np.pi*f(x)*k*np.sqrt(1+4e-4*k*k)*np.arange(n)/SR)/k**1.4 for k in range(1,9));add(y,t,s*env(n,.003,1.1),.14,(j-1.5)*.2)
    if kind=='rock':
      if b%2==0:add(y,t,K,.5)
      else:add(y,t,S,.6)
      add(y,t,H,.2,.3);add(y,t+q/2,H,.2,.3);n=int(q*SR);g=np.tanh(3*(saw(f(ch[0]-12),n)+saw(f(ch[0]-5),n)));add(y,t,g*np.minimum(1,np.arange(n)[::-1]/960)*np.minimum(1,np.arange(n)/96),.14)
      n=int(q*SR);x=[0,3,7,12][b%4]+69;v=np.arange(n)/SR;add(y,t,np.sin(2*np.pi*f(x)*v+.5*np.sin(2*np.pi*5.5*v))*np.minimum(1,v/.03)*np.minimum(1,v[::-1]/.03),.16)
  return (y/np.abs(y).max()*.8).astype('<f4')
if __name__=='__main__':
  kinds={'house':122,'piano':84,'rock':140}
  for k,b in kinds.items():song(k,b).tofile(f'{k}.f32')
