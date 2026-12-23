package net.prototux.aare.dj
import java.io.*
import kotlin.math.*
/** The whole engine over an evening in the planned order: Evening songs.txt count out|- [push] . push: every song is left by a push 60 s in. */
object Evening{@JvmStatic fun main(z:Array<String>){val paths=File(z[0]).readLines().associateBy{it.substringAfterLast("/")};val s=paths.values.toList().parallelStream().map{Sets.load(it)}.toList().filterNotNull().distinctBy{it.first.id};val an=s.associate{it.first.id to it.second}
 fun real(a:SongOrder.Song,b:SongOrder.Song):Boolean?=if(a.bpm<=0||b.bpm<=0)null else TransitionPlanner(an[a.id]!!,an[b.id]!!,MixStyle.SMOOTH).plan(0.0)?.let{it.move!=Move.ECHO_OUT}
 val set=SetPlanner(blends=::real).plan(emptyList(),s.map{it.first.copy(artist=null)},z[1].toInt());val push=z.size>3
 val m=Mixer(48000);val dj=AutoDj(m);var i=0;fun load(k:Int)=LoadedSong(set[k].id,MemoryPcm(pcm(paths[set[k].id]!!)),an[set[k].id]!!)
 val x=FloatArray(960);var ended=false;dj.onEnd={ended=true};dj.onMixed={if(++i+1<set.size)dj.queue(load(i+1)) else ended=true};dj.start(load(0));dj.queue(load(1))
 val out=if(z[2]=="-")null else BufferedOutputStream(FileOutputStream(z[2]));var n=0L;var was=false;var peak=0f;val lev=ArrayDeque<Double>();var low=99.0;var before=0.0;var pushed=0L;var since=0L;var begin=0L;var name="";val waits=ArrayList<Double>()
 while(!ended){if(push&&pushed==0L&&!dj.mixing&&n-since>60*48000){dj.mixNow();pushed=n}
  val from=dj.now!!.id;val sp=dj.speed;dj.render(x,480);n+=480;out?.let{val b=java.nio.ByteBuffer.allocate(3840).order(java.nio.ByteOrder.LITTLE_ENDIAN);b.asFloatBuffer().put(x);it.write(b.array())}
  for(v in x)peak=max(peak,abs(v));lev.addLast(x.sumOf{(it*it).toDouble()}/960);if(lev.size>200)lev.removeFirst();val l=10*log10(lev.average()+1e-9)
  if(dj.mixing&&!was){begin=n;before=l;low=99.0;val p=dj.plan!!;name="%6.0fs %-30s -> %-30s %s %s speed %.3f".format(n/48000.0,from.take(30),dj.next!!.id.take(30),dj.move,p.by?.let{"${it.before}+${it.after}${if(it.loopA+it.loopB>0)" loop" else ""}"}?:"plain ${p.beats}",sp);if(pushed>0)waits+=(n-pushed)/48000.0}
  if(dj.mixing)low=min(low,l);if(!dj.mixing&&was){println("$name | %.0f s, before %.1f lowest %.1f peak %.2f%s".format((n-begin)/48000.0,before,low,peak,if(waits.size>0&&pushed>0)" push waited %.1f s".format(waits.last()) else ""));peak=0f;pushed=0;since=n};was=dj.mixing}
 out?.close();println("%.0f minutes; push waits ${waits.map{it.roundToInt()}}".format(n/48000.0/60))}}
