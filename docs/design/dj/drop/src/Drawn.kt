package net.prototux.aare.dj
import java.io.*
import kotlin.math.*
/** Bars and parts from the drawing against the heard ones. */
object Drawn{@JvmStatic fun main(z:Array<String>){val l=File(z[0]).readLines().mapNotNull{f->Sets.load(f)?.second?.takeIf{it.sure&&it.bars.count>8}}
 val w=l.map{a->PartFinder(a.grid!!,a.start,a.end,DrawnBars(a.wave)::bar).let{p->SongAnalysis(a.duration,a.start,a.end,a.grid,a.confidence,a.key,a.energy,a.loudness,a.cues,a.wave,p.bars,p.parts(),a.energy.toFloat())}}
 fun fit(n:String,f:(Bars,Int)->Double){var d=0.0;var c=0;var sq=0.0;for((a,b) in l.zip(w))for(k in 0 until min(a.bars.count,b.bars.count)){val x=f(a.bars,k);val y=f(b.bars,k);if(x< -60)continue;d+=x-y;sq+=(x-y)*(x-y);c++};println("%s off by %.3f, spread %.3f (ratio %.3f)".format(n,d/c,sqrt(sq/c-(d/c)*(d/c)),l.zip(w).sumOf{(a,_)->(0 until a.bars.count).sumOf{f(a.bars,it)}}/l.zip(w).sumOf{(_,b)->(0 until b.bars.count).sumOf{f(b.bars,it)}}))}
 fit("low",Bars::low);fit("mid",Bars::mid);fit("high",Bars::high);fit("busy",Bars::busy);fit("voice",Bars::voice);fit("tune",Bars::tune)
 fun q(k:Part.Kind)=k==Part.Kind.INTRO||k==Part.Kind.BREAK||k==Part.Kind.BUILD||k==Part.Kind.OUTRO
 var same=0;var bars=0;for((a,b) in l.zip(w))for(k in 0 until a.bars.count){val t=a.bars.beat(k);val x=a.parts.firstOrNull{t in it.beat until it.end}?:continue;val y=b.parts.firstOrNull{t in it.beat until it.end}?:continue;bars++;if(q(x.kind)==q(y.kind))same++}
 val da=l.sumOf{it.drops.size};val db=w.sumOf{it.drops.size};val both=l.zip(w).sumOf{(a,b)->a.drops.count{x->b.drops.any{abs(it.beat-x.beat)<=4}}}
 println("bars both call quiet or both full: %.0f%%; drops heard %d, drawn %d, the same %d".format(100.0*same/bars,da,db,both))
 var n=0;var place=0;var worse=0;var move=0;for(i in 0 until l.size)for(d in listOf(1,37)){val j=(i+d)%l.size;val h=TransitionPlanner(l[i],l[j],MixStyle.SMOOTH);val t=h.plan(20.0)?:continue;val u=TransitionPlanner(w[i],w[j],MixStyle.SMOOTH).plan(20.0)?:continue;n++;if(t.beatA==u.beatA&&t.beatB==u.beatB)place++;if(t.move==u.move)move++}
 println("$n pairs: the same move in $move, the same place in both songs in $place")}}
