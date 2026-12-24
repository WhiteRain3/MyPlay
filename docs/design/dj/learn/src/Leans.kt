package net.prototux.aare.dj
import java.io.File
import kotlin.random.Random
/** What thumbs do to the mixes of real songs: how much worse a mix gets by itself, and how often another way is taken. */
object Leans{@JvmStatic fun main(z:Array<String>){val l=File(z[0]).readLines().mapNotNull{f->Sets.load(f)?.second?.takeIf{it.sure&&it.bars.count>8}}.sortedBy{it.grid!!.bpm}
 fun fan(up:List<String>,down:List<String>,n:Int)=DjTaste.of((up.map{it to true}+down.map{it to false}).flatMap{(t,u)->List(n){Thumb("mix:$t$it",0,u,1.0,mapOf(Traits.ANY to 1.0,t to 1.0))}},now=0)
 val pairs=l.indices.flatMap{i->listOf(1,3).map{l[i] to l[(i+it)%l.size]}}
 val base=pairs.map{(a,b)->TransitionPlanner(a,b,MixStyle.SMOOTH).plan(20.0)}
 fun look(name:String,taste:DjTaste,tries:Boolean){var n=0;var other=0;var worse=0.0;var most=0.0;var v=0.0;var v0=0.0;val moves=HashMap<Move,Int>()
  for((k,p) in pairs.withIndex()){val t0=base[k]?:continue;val lean=taste.lean(if(tries)Random(k) else null);val t=TransitionPlanner(p.first,p.second,MixStyle.SMOOTH,lean).plan(20.0)?:continue
   val own=t.cost-lean.cost(t.move,t.beats,t.spot)-lean.voices(t.voices);n++;if(t.move!=t0.move)other++;worse+=own-t0.cost;most=maxOf(most,own-t0.cost);v+=t.voices;v0+=t0.voices;moves.merge(t.move,1,Int::plus)}
  println("%-34s another move %4.1f%%, worse by %.2f, at most %.2f; two voices %.3f (%.3f before); %s".format(name,100.0*other/n,worse/n,most,v/n,v0/n,moves.toSortedMap()))}
 look("no thumbs, no tries",DjTaste.NONE,false);look("no thumbs, trying",DjTaste.NONE,true)
 look("5 each: drops yes, long no",fan(listOf("move:DROP"),listOf("move:LONG"),5),true)
 look("50 each: drops yes, long no",fan(listOf("move:DROP"),listOf("move:LONG"),50),true)
 look("50 each: echo yes, bass swap no",fan(listOf("move:ECHO_OUT"),listOf("move:BASS_SWAP"),50),true)
 look("50 each: long and voices yes",fan(listOf("move:LONG","len:long","voices"),listOf("len:short"),50),true)}}
