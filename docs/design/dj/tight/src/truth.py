import mido,sys,os,glob,json,numpy as np
out={}
for f in sorted(glob.glob('mid/*.mid')):
    try: m=mido.MidiFile(f,clip=True)
    except Exception as e: print('bad',f,e); continue
    tpb=m.ticks_per_beat; tr=mido.merge_tracks(m.tracks); t=0; tempos=[(0,500000)]; sig=[]; on=[]; drums=0
    for x in tr:
        t+=x.time
        if x.type=='set_tempo': tempos.append((t,x.tempo))
        elif x.type=='time_signature': sig.append((t,x.numerator,x.denominator))
        elif x.type=='note_on' and x.velocity>0: on.append((t,x.channel,x.note)); drums+=x.channel==9
    if not on: continue
    sigs={(a,b) for _,a,b in sig} or {(4,4)}
    o=np.array([a for a,_,_ in on]); g=tpb/4; off=np.abs(o/g-np.round(o/g)); 
    def sec(tk):
        s=0; pt=0; pu=500000
        for a,u in tempos:
            if a>=tk: break
            s+=(a-pt)*pu/1e6/tpb; pt=a; pu=u
        return s+(tk-pt)*pu/1e6/tpb
    q=float((off<.12).mean()); L=sec(o.max())
    ok=sigs=={(4,4)} and q>.8 and drums>60 and L>60
    if not ok: continue
    nb=int(o.max()/tpb)+1
    kick=[0]*4; crash=[0]*4
    for a,c,n in on:
        b=a/tpb
        if c==9 and abs(b-round(b))<.1:
            if n in(35,36): kick[round(b)%4]+=1
            if n in(49,57): crash[round(b)%4]+=1
    out[os.path.basename(f)]=dict(beats=[sec(k*tpb) for k in range(nb)],kick=kick,crash=crash)
json.dump(out,open('truth.json','w')); print(len(out)); print(sum(1 for v in out.values() if v['crash'][0]==max(v['crash']) and sum(v['crash'])),'crash mostly on 1 of',sum(1 for v in out.values() if sum(v['crash'])>2)); print([ (k,v['crash']) for k,v in out.items() if sum(v['crash'])>2 and v['crash'][0]<max(v['crash'])])
