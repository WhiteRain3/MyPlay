package net.prototux.aare.dj
import java.io.*
import kotlin.math.*
/** Orders: list of songs -> analyses kept in an/, orders compared by the moves the real planner takes. */
object Sets{
 fun load(f:String):Pair<SongOrder.Song,SongAnalysis>?{val k=File("an/"+f.replace("/","_").takeLast(150));val a=(if(k.exists())SongAnalysis.fromBytes(k.readBytes()) else null)?:try{an(pcm(f)).also{k.writeBytes(it.toBytes())}}catch(e:Throwable){return null}
  return SongOrder.Song(f.substringAfterLast("/"),File(f).parentFile.path.substringAfter("x/").substringBefore("/"),if(a.sure)a.grid!!.bpm else 0.0,a.key,a.energy,a.drive.toDouble()) to a}
 fun wave(l:List<SongOrder.Song>,all:List<SongOrder.Song>):String{val r=all.map{it.drive}.sorted();val p=l.map{x->(10.0*r.count{it<x.drive}/r.size).toInt()};var run=0;var most=0;for(q in p){run=if(q>=7.5)run+1 else 0;most=max(most,run)};return p.take(24).joinToString("")+" fit %.2f most peaks %d".format(l.indices.map{abs(p[it]/10.0-SetPlanner.curve(it))}.average(),most)}
 fun show(n:String,o:List<SongOrder.Song>,an:Map<String,SongAnalysis>,first:Int){val l=o.take(first);val c=java.util.TreeMap<String,Int>();var last:Move?=null
  for((x,y) in l.zipWithNext()){val m=if(x.bpm<=0||y.bpm<=0)null else TransitionPlanner(an[x.id]!!,an[y.id]!!,MixStyle.SMOOTH).plan(30.0,last=last)?.move;c.merge(m?.name?:"fade",1,Int::plus);last=m}
  val e=l.map{it.energy};val drift=l.zipWithNext{x,y->if(x.bpm<=0||y.bpm<=0)99.0 else 100*abs(y.bpm/(x.bpm*BeatGrid.beatsPerBeat(y.bpm,x.bpm))-1)};println("%-8s first %3d: %s | within 8%%: %d of %d | median step %.1f%% | energy %s".format(n,l.size,c,drift.count{it<=8},drift.size,drift.sorted()[drift.size/2],wave(l,o)))}
 @JvmStatic fun main(z:Array<String>){File("an").mkdirs();val s=File(z[0]).readLines().parallelStream().map{load(it)}.toList().filterNotNull().filter{it.second.bars.count>=24||it.second.grid==null}.distinctBy{it.first.id};val an=s.associate{it.first.id to it.second}
  val artists=z.getOrElse(1){""}!="noart";val songs=s.map{if(artists)it.first else it.first.copy(artist=null)};println("${songs.size} songs, ${songs.count{it.bpm<=0}} without a sure beat")
  val old=ArrayList<SongOrder.Song>();val left=songs.toMutableList();while(left.isNotEmpty()){val n=left.minByOrNull{x->old.lastOrNull()?.let{SongOrder.cost(it,x,SongOrder.Lead.SMART)+(if(it.artist!=null&&it.artist==x.artist)100 else 0)}?:0.0}!!;old+=n;left-=n}
  var asks=0;fun real(a:SongOrder.Song,b:SongOrder.Song):Boolean?{asks++;if(a.bpm<=0||b.bpm<=0)return null;return TransitionPlanner(an[a.id]!!,an[b.id]!!,MixStyle.SMOOTH).plan(30.0)?.let{it.move!=Move.ECHO_OUT}}
  val t=System.nanoTime();val guess=SetPlanner().plan(emptyList(),songs,songs.size);println("planning all: %.0f ms".format((System.nanoTime()-t)/1e6));val new=SetPlanner(blends=::real).plan(emptyList(),songs,songs.size);println("asked $asks times")
  for(k in listOf(20,songs.size)){show("random",songs.shuffled(kotlin.random.Random(1)),an,k);show("today",old,an,k);show("guess",guess,an,k);show("asked",new,an,k)}
  if(z.size>2)new.forEach{println("  %-34s %5.1f %-4s e%d %s".format(it.id.take(34),it.bpm,Keys.name(it.key),it.energy,it.artist))}}}
