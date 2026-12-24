package net.prototux.aare.dj
import java.io.*
import kotlin.math.*
/** A push 25 s into songs that go together: how long until the mix, which, how long. Once as analysed by 0.1.89, once as the older finder left them. */
object Push{@JvmStatic fun main(z:Array<String>){val s=File(z[0]).readLines().parallelStream().map{f->Sets.load(f)?.let{f to it}}.toList().filterNotNull().distinctBy{it.second.first.id}.filter{it.second.second.sure&&it.second.second.bars.count>=40}
 val r=kotlin.random.Random(5);val pairs=s.shuffled(r).zip(s.shuffled(r)).filter{(x,y)->x!==y&&(y.second.second.grid!!.bpm/x.second.second.grid!!.bpm).let{abs(it-1)<0.07}}.take(12)
 fun old(a:SongAnalysis)=SongAnalysis(a.duration,a.start,a.end,a.grid,a.confidence,a.key,a.energy,a.loudness,a.cues,a.wave)
 for(o in listOf(true,false)){println(if(o)"songs not looked at again yet" else "songs looked at by 0.1.89");for((x,y) in pairs){val m=Mixer(48000);val dj=AutoDj(m);fun l(p:Pair<String,Pair<SongOrder.Song,SongAnalysis>>)=LoadedSong(p.second.first.id,MemoryPcm(pcm(p.first)),if(o)old(p.second.second) else p.second.second)
  dj.start(l(x),25.0);dj.queue(l(y));val b=FloatArray(960);repeat(20){dj.render(b,480)};dj.mixNow();var n=0;while(!dj.mixing&&n<6000){dj.render(b,480);n++};val k=n;val mv=dj.move;val bt=dj.plan!!.beats;while(dj.mixing){dj.render(b,480);n++}
  println("  starts after %4.1f s, %s %d beats, %.0f s long".format(k/100.0,mv?:"plain crossfade",bt,(n-k)/100.0))}}}}
