import numpy as np,sys,matplotlib; matplotlib.use('Agg'); import matplotlib.pyplot as p
from scipy.signal import butter,sosfiltfilt
R=48000
def ld(f): return np.fromfile(f,np.float32).reshape(-1,2).mean(1)
fig,ax=p.subplots(4,len(sys.argv)-1,figsize=(6.5*(len(sys.argv)-1),12),squeeze=False)
for i,n in enumerate(sys.argv[1:]):
    m,a,b=[ld(f'r/{n}{e}.f32') for e in ('','.a','.b')]; T=len(m)/R
    s=np.abs(np.lib.stride_tricks.sliding_window_view(m,4096)[::2400]*np.hanning(4096)); S=np.abs(np.fft.rfft(np.lib.stride_tricks.sliding_window_view(m,4096)[::2400]*np.hanning(4096),axis=1)).T
    ax[0,i].pcolormesh(np.arange(S.shape[1])*.05,np.fft.rfftfreq(4096,1/R)[1:600],20*np.log10(S[1:600]+1e-3),vmin=-20,vmax=45,cmap='magma'); ax[0,i].set_yscale('log'); ax[0,i].set_title(n)
    def rms(x,w=4800): k=len(x)//w; return 10*np.log10((x[:k*w].reshape(k,w)**2).mean(1)+1e-7)
    def sm(x): return 10*np.log10(np.convolve(10**(x/10),np.ones(10)/10,'same'))
    t=np.arange(len(m)//4800)*.1
    lo=butter(4,150,'low',fs=R,output='sos')
    ax[1,i].plot(t,sm(rms(a)),label='old');ax[1,i].plot(t,sm(rms(b)),label='new');ax[1,i].plot(t,sm(rms(m)),'k',lw=1,label='mix');ax[1,i].set_ylim(-40,0);ax[1,i].legend();ax[1,i].set_title('all')
    for x,c in((a,'C0'),(b,'C1'),(m,'k')): ax[2,i].plot(t,sm(rms(sosfiltfilt(lo,x))),c,lw=1)
    ax[2,i].set_ylim(-50,0);ax[2,i].set_title('bass'); [ax[j,i].set_xlim(0,T) for j in(0,1,2,3)]
    hi=butter(4,300,'high',fs=R,output='sos')
    for x,c in((a,'C0'),(b,'C1'),(m,'k')): ax[3,i].plot(t,sm(rms(sosfiltfilt(hi,x))),c,lw=1)
    ax[3,i].set_ylim(-50,0);ax[3,i].set_title('above 300 Hz')
    print(n,'peak %.3f'%np.abs(np.fromfile(f'r/{n}.f32',np.float32)).max())
p.tight_layout();p.savefig('look.png',dpi=55)
