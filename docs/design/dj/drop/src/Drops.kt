package net.prototux.aare.dj
import java.io.*
/** Where the songs have a drop: a quiet part (break or build) of 4 bars or more straight before a full one. */
object Drops{@JvmStatic fun main(z:Array<String>){val s=File(z[0]).readLines().parallelStream().map{f->Sets.load(f)}.toList().filterNotNull().distinctBy{it.first.id}.filter{it.second.sure};var n=0;var some=0
 for((o,a) in s){val l=a.parts.zipWithNext().filter{(p,q)->p.kind in setOf(Part.Kind.BREAK,Part.Kind.BUILD,Part.Kind.INTRO)&&q.kind in setOf(Part.Kind.PEAK,Part.Kind.VERSE)&&p.beats>=16};if(l.any{it.first.kind!=Part.Kind.INTRO})some++;if(l.isEmpty())continue;n++
 val b=a.bars;fun lv(k:Int,f:(Int)->Double)=(0..3).sumOf{f(k+it)}/4
 println("%-32s %5.1f %s".format(o.id.take(32),a.grid!!.bpm,l.joinToString("; "){(p,q)->val k=b.at(q.beat);"%s %dbars->%s @%.0fs low%+.0f all%+.0f busy%+.2f e%d>%d".format(p.kind,p.beats/4,q.kind,a.grid.timeAt(q.beat),lv(k,b::low)-lv(k-4,b::low),lv(k,b::level)-lv(k-4,b::level),lv(k,b::busy)-lv(k-4,b::busy),p.energy,q.energy)}))}
 println("$n of ${s.size} with any, $some past the opening")}}
