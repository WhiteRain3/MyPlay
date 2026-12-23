# PC yardstick only: how loud the singing is, per 0.1 s, against everything else.
import sys,os,subprocess,numpy as np,onnxruntime as o
so=o.SessionOptions(); so.intra_op_num_threads=4
s=o.InferenceSession('dm/package/htdemucs.onnx',so); N=343980; w=np.hanning(4097)[:4096]
def st(x):
    p=1536; x=np.pad(x,((0,0),(p,p+336*1024-N)),'reflect'); x=np.pad(x,((0,0),(2048,2048)),'reflect')
    f=(x.shape[1]-4096)//1024+1; z=np.stack([np.fft.rfft(x[:,i*1024:i*1024+4096]*w,axis=1) for i in range(f)],2)/64
    return z[:,:2048,2:338]
def ist(z):
    z=np.pad(z,((0,0),(0,1),(2,2))); n=z.shape[2]; y=np.zeros((2,n*1024+4096)); q=np.zeros(n*1024+4096)
    for i in range(n): y[:,i*1024:i*1024+4096]+=np.fft.irfft(z[:,:,i],axis=1)*64*w; q[i*1024:i*1024+4096]+=w*w
    y/=np.maximum(q,1e-8); a=2048+1536; return y[:,a:a+N]
for line in open(sys.argv[1]):
    every,f=line.rstrip('\n').split('\t'); every=int(every); out='v/'+os.path.basename(f)+'.npy'
    if os.path.exists(out): continue
    x=np.frombuffer(subprocess.run(['ffmpeg','-v','quiet','-i',f,'-f','f32le','-ac','2','-ar','44100','-'],stdout=subprocess.PIPE).stdout,np.float32).reshape(-1,2).T
    m=x.mean(); d=x.std(); T=x.shape[1]; k=int(np.ceil(T/N)); res=np.full((k*78,2),np.nan)
    keep=np.zeros((2,k*N),np.float32) if every==1 else None
    for c in range(0,k,every):
        g=np.zeros((2,N)); a=x[:,c*N:(c+1)*N]; g[:,:a.shape[1]]=(a-m)/d
        z=st(g); cac=np.stack([z[0].real,z[0].imag,z[1].real,z[1].imag])[None].astype(np.float32)
        zo,to=s.run(None,{'input':g[None].astype(np.float32),'onnx::ReduceMean_1':cac})
        v=zo[0,3]; y=ist(np.stack([v[0]+1j*v[1],v[2]+1j*v[3]]))+to[0,3]
        if keep is not None: keep[:,c*N:(c+1)*N]=y*d
        for i in range(78):
            r=slice(i*4410,(i+1)*4410); res[c*78+i]=[(y[:,r]**2).mean(),(g[:,r]**2).mean()]
    np.save(out,res)
    if keep is not None: keep[:,::1].T.astype(np.float32).tofile('v/'+os.path.basename(f)+'.f32')
    r=res[~np.isnan(res[:,0])]; db=10*np.log10((r[:,0]+1e-9)/(r[:,1]+1e-9)); print('%3d%% sung  %s'%(100*((db>-10)&(r[:,1]>1e-3)).mean(),f.split('/')[-1]),flush=True)
