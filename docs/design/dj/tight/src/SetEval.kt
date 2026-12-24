package net.prototux.aare.dj
import java.io.File
import kotlin.random.Random
/** list dir [style]: evenings of 25 songs put together by the set planner; the moves in them, as PairEval prints them. */
object SetEval{@JvmStatic fun main(z:Array<String>){val s=File(z[0]).readLines().mapNotNull{f->val k=File(z[1],f.replace("/","_").takeLast(150));if(!k.exists())null else SongAnalysis.fromBytes(k.readBytes())?.let{f to it}}.filter{it.second.grid==null||it.second.bars.count>=24};val an=s.toMap();val st=MixStyle.valueOf(z.getOrElse(2){"SMOOTH"})
 for(e in 0 until 12){val some=s.shuffled(Random(e)).take(120).map{(f,a)->SongOrder.Song(f,null,if(a.sure)a.grid!!.bpm else 0.0,a.key,a.energy,a.drive.toDouble())}
  fun t(a:String,b:String,last:Move?):Transition?{val x=an[a]!!;val y=an[b]!!;return if(!x.sure||!y.sure)null else try{TransitionPlanner(x,y,st).plan(0.0,last=last)}catch(q:Exception){null}}
  val o=SetPlanner(blends={a,b->t(a.id,b.id,null)?.let{SetPlanner.worth(it.move)}}).plan(emptyList(),some,25);var last:Move?=null
  for((x,y) in o.zipWithNext()){val m=t(x.id,y.id,last);last=m?.move;println("M\t${m?.move?:"FADE"}\t${m?.before?:0}\t${m?.after?:0}\t${m?.let{an[x.id]!!.grid!!.timeAt(it.beatA)}?:0.0}\t${m?.let{an[y.id]!!.grid!!.timeAt(it.beatB)}?:0.0}\t${m?.seconds?:0.0}\t${x.id}\t${y.id}")}}}}
