package net.prototux.aare.dj
import java.io.File
/** After n "badly made" or plain thumbs down for the mix of one pair: how often that pair, and others, get another move. */
object BadMix{@JvmStatic fun main(z:Array<String>){val kept=HashMap<String,SongAnalysis>();fun a(f:String)=kept.getOrPut(f){SongAnalysis.fromBytes(File("an3",f.replace("/","_").takeLast(150)).readBytes())!!}
 val now=System.currentTimeMillis()
  val st=MixStyle.valueOf(z[0])
 val pairs=File("se_${st}_real.txt").readLines().map{it.split("\t")}.filter{it[0]=="M"&&it[1]!="FADE"}.map{a(it[7]) to a(it[8])}
 fun g(p:Pair<SongAnalysis,SongAnalysis>)=Traits.gap(p.first.grid!!.bpm,p.second.grid!!.bpm)
 fun k(p:Pair<SongAnalysis,SongAnalysis>)=Traits.keys(p.first.key,p.second.key)
 val base=pairs.map{TransitionPlanner(it.first,it.second,st).plan(0.0)!!}
 for(bad in listOf(false,true))for(n in listOf(1,2,3)){var self=0;var near=0;var nearN=0;var far=0;var farN=0;var worse=0.0
  for(i in pairs.indices step 6){val t=base[i]
  val tr=Traits.of(t.move,t.beats,t,pairs[i].first,pairs[i].second)
   val lean=DjTaste.of(List(n){Thumb("mix:$it",now,false,1.0,tr,bad=bad)},now).lean()
   TransitionPlanner(pairs[i].first,pairs[i].second,st,lean).plan(0.0)!!.let{if(it.move!=t.move)self++}
   for(j in pairs.indices step 5)if(j!=i&&base[j].move==t.move){val d=Math.hypot((g(pairs[i])-g(pairs[j]))/.25,(k(pairs[i])-k(pairs[j]))/.35)
  val c=TransitionPlanner(pairs[j].first,pairs[j].second,st,lean).plan(0.0)!!.move!=t.move
    if(d<.7){nearN++;if(c)near++}else if(d>1.7){farN++;if(c)far++}}}
  println("$st ${if(bad)"badly made" else "plain down"} x$n: same pair other move ${100*self/((pairs.size+5)/6)}%  similar pairs ${100*near/maxOf(1,nearN)}% of $nearN  unlike pairs ${100*far/maxOf(1,farN)}% of $farN")}}}
