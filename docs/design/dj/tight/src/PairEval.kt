package net.prototux.aare.dj
import java.io.File
import kotlin.random.Random
/** list analyses-dir tries [style]: which moves the planner takes, and where. */
object PairEval{@JvmStatic fun main(z:Array<String>){val s=File(z[0]).readLines().mapNotNull{f->val k=File(z[1],f.replace("/","_").takeLast(150));if(!k.exists())null else SongAnalysis.fromBytes(k.readBytes())?.let{f to it}}.filter{it.second.sure&&it.second.bars.count>=24}
 val r=Random(7);val st=MixStyle.valueOf(z.getOrElse(3){"SMOOTH"});println("N ${s.size}")
 for((f,a) in s)for((g,b) in s.shuffled(r).filter{it.first!=f}.take(z[2].toInt())){val t=try{TransitionPlanner(a,b,st).plan(0.0)}catch(e:Exception){null};if(t==null){println("M\tFADE\t0\t0\t0\t0\t0\t$f\t$g");continue};println("M\t${t.move}\t${t.before}\t${t.after}\t${a.grid!!.timeAt(t.beatA)}\t${b.grid!!.timeAt(t.beatB)}\t${t.seconds}\t$f\t$g")}}}
