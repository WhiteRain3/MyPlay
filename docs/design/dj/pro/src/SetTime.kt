package net.prototux.aare.dj
import java.io.*
/** How long working out a set takes, on one thread: SetTime songs.txt */
object SetTime{@JvmStatic fun main(z:Array<String>){val s=File(z[0]).readLines().parallelStream().map{Sets.load(it)}.toList().filterNotNull().distinctBy{it.first.id};val an=s.associate{it.first.id to it.second}
 var asks=0;var ns=0L;var sum=0.0
 fun way(a:String,b:String,last:Move?):Transition?{val x=an[a]!!;val y=an[b]!!;if(!x.sure||!y.sure)return null;val t=System.nanoTime();asks++;return TransitionPlanner(x,y,MixStyle.SMOOTH).plan(0.0,last=last).also{ns+=System.nanoTime()-t;sum+=it?.cost?:0.0}}
 for((name,sh) in listOf("evening" to SetPlanner.Shape.EVENING,"evening" to SetPlanner.Shape.EVENING,"up" to SetPlanner.Shape(3.0,6){0.1+0.85*it/19},"calm" to SetPlanner.Shape(3.0){0.2})){asks=0;ns=0;sum=0.0;val t=System.nanoTime()
  val o=SetPlanner(shape=sh,blends={a,b->way(a.id,b.id,null)?.let{it.move!=Move.ECHO_OUT}}).plan(emptyList(),s.map{it.first},20);var last:Move?=null;val m=o.zipWithNext{a,b->way(a.id,b.id,last)?.move.also{last=it}}
  println("%-8s %.1f s, %d mixes tried at %.0f ms each, checksum %.6f; %s; energy %s".format(name,(System.nanoTime()-t)/1e9,asks,ns/1e6/asks,sum,m.groupingBy{it}.eachCount(),o.joinToString(" "){"%.0f".format(it.drive)}))}}}
