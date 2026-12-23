package net.prototux.aare.dj
import java.io.*
import kotlin.math.*
/** The app's own engine over one mix: Sample out A B from push|- [old] [push2=s] [tail=s] [style=S] [only=MOVE]. Times in seconds heard from the start of the clip. */
object Sample{@JvmStatic fun main(z:Array<String>){val o=z.drop(5);fun opt(n:String)=o.firstOrNull{it.startsWith("$n=")}?.substringAfter("=")
 val s=listOf(z[1],z[2]).map{pcm(it)};val an=s.map{an(it)};fun old(a:SongAnalysis)=if("old" in o)SongAnalysis(a.duration,a.start,a.end,a.grid,a.confidence,a.key,a.energy,a.loudness,a.cues,a.wave) else a
 val m=Mixer(48000);val dj=AutoDj(m);dj.style=MixStyle.valueOf(opt("style")?:"SMOOTH");opt("only")?.let{x->dj.onAsk={dj.answer(it,TransitionPlanner(an[0],an[1],dj.style).plan(dj.position+1,only=Move.valueOf(x)))}}
 var from=z[3].toDouble();if(from<0){dj.start(LoadedSong("a",MemoryPcm(s[0]),old(an[0])),0.0);dj.queue(LoadedSong("b",MemoryPcm(s[1]),old(an[1])));from=dj.plan!!.start+from}
 dj.start(LoadedSong("a",MemoryPcm(s[0]),old(an[0])),from);dj.queue(LoadedSong("b",MemoryPcm(s[1]),old(an[1])))
 val out=FloatArray(2*48000*300);val oa=FloatArray(out.size);val ob=FloatArray(out.size);var n=0;val push=z[4].toDoubleOrNull();val p2=opt("push2")?.toDouble();var a=false;var b=false;var end=-1;var hand=0;var beg=0;dj.onNow={hand=n}
 while(end<0||n<end){val t=n/48000.0;if(push!=null&&!a&&t>=push){a=true;dj.mixNow();println("  pushed at %.1f: %s in %.1f s, handover in %.1f s".format(t,dj.move,dj.untilMix,dj.untilOver))}
  if(p2!=null&&!b&&t>=p2){b=true;dj.mixNow()}
  val was=dj.mixing;val mv=dj.move;val at=n;var f=0;val x=FloatArray(960);dj.render(x,480){d,y,c->System.arraycopy(y,0,if((d===m.a))oa else ob,2*(at+(if(d===m.a)f else f)),2*c)};System.arraycopy(x,0,out,2*n,960);n+=480
  if(dj.mixing&&!was){beg=n;println("  starts %.1f %s %s".format(t,dj.move,dj.plan!!.by?.let{"${it.before}+${it.after} loops ${it.loopA}/${it.loopB} ${it.why}"}?:"plain ${dj.plan!!.beats} beats"))};if(was&&!dj.mixing)end=n+((opt("tail")?:"14").toDouble()*48000).toInt()}
 for(i in 0 until 48000){val v=i/48000f;for(c in 0..1){out[2*i+c]*=v;out[2*(n-1-i)+c]*=min(1f,i/96000f*2)}}
 save(z[0]+".f32",out,2*n);save(z[0]+".a.f32",oa,2*n);save(z[0]+".b.f32",ob,2*n);println("%s: handover at %.1f of %.1f s, peak %.2f".format(z[0],hand/48000.0,n/48000.0,(0 until 2*n).maxOf{abs(out[it])}))}}
