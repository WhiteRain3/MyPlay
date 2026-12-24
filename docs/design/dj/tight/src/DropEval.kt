package net.prototux.aare.dj
import java.io.File
/** every pair that can have a drop swap. */
object DropEval{@JvmStatic fun main(z:Array<String>){val s=File(z[0]).readLines().mapNotNull{f->val k=File(z[1],f.replace("/","_").takeLast(150));if(!k.exists())null else SongAnalysis.fromBytes(k.readBytes())?.let{f to it}}.filter{it.second.sure&&it.second.bars.count>=24}
 for((f,a) in s)for((g,b) in s)if(f!=g){val t=try{TransitionPlanner(a,b,MixStyle.SMOOTH).plan(0.0,only=Move.DROP)}catch(e:Exception){null}?:continue;println("M\t${t.move}\t${t.before}\t${t.after}\t${a.grid!!.timeAt(t.beatA)}\t${b.grid!!.timeAt(t.beatB)}\t${t.seconds}\t$f\t$g")}}}
