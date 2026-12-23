// PC test tool, not app code. Render one transition: One <out> <songA> <songB> <MOVE or -> <STYLE>. See ../README.md
package net.prototux.aare.dj
import java.io.*
import kotlin.math.*
class Song(val f:String){val x=pcm(f);val a=an(x);val name=f.substringAfterLast("/")}
fun save(f:String,y:FloatArray,n:Int){val o=java.nio.ByteBuffer.allocate(n*4).order(java.nio.ByteOrder.LITTLE_ENDIAN);o.asFloatBuffer().put(y,0,n);File(f).writeBytes(o.array())}
/** Pairs: which move the planner takes. */
object Pairs{@JvmStatic fun main(a:Array<String>){val s=File(a[0]).readLines().parallelStream().map{f->try{Song(f)}catch(e:Throwable){null}}.toList().filterNotNull().filter{it.a.sure&&it.a.bars.count>=24}
 val c=HashMap<Move,Int>()
 for(x in s)for(y in s)if(x!==y){val t=TransitionPlanner(x.a,y.a,MixStyle.valueOf(a.getOrElse(1){"SMOOTH"})).plan(30.0)?:continue;c.merge(t.move,1,Int::plus)
  println("%5.2f %-9s %2d+%2d %s%s %-26s > %-26s %5.1f>%5.1f %4s>%4s @%3.0f>%3.0f  %s".format(t.cost,t.move,t.before,t.after,if(t.loopA>0)"A" else "-",if(t.loopB>0)"B" else "-",x.name.take(26),y.name.take(26),x.a.grid!!.bpm,y.a.grid!!.bpm,Keys.name(x.a.key),Keys.name(y.a.key),x.a.grid!!.timeAt(t.beatA),y.a.grid!!.timeAt(t.beatB),t.why))}
 println(c)}}
/** outfile songA songB move|- style [lead-in s] [out s] */
object One{@JvmStatic fun main(z:Array<String>){val(sa,sb)=listOf(z[1],z[2]).parallelStream().map{Song(it)}.toList();render(z[0],sa,sb,z[3].takeIf{it!="-"}?.let(Move::valueOf),MixStyle.valueOf(z[4]),z.getOrElse(5){"14"}.toDouble(),z.getOrElse(6){"16"}.toDouble())}
 fun render(o:String,sa:Song,sb:Song,only:Move?,st:MixStyle,pre:Double,post:Double){
  val t=TransitionPlanner(sa.a,sb.a,st).plan(20.0,only=only)?:return println("none");val g=sa.a.grid!!;val gb=sb.a.grid!!
  println("%s: %s %d+%d loops %d/%d | %s %.1f bpm %s -> %s %.1f bpm %s | A %.1f..%.1f(handover) of %.0f, B %.1f..%.1f | speed %.3f>%.3f cost %.2f\n   %s".format(o,t.move,t.before,t.after,t.loopA,t.loopB,sa.name,g.bpm,Keys.name(sa.a.key),sb.name,gb.bpm,Keys.name(sb.a.key),t.start,g.timeAt(t.beatA),sa.a.duration,t.entry,gb.timeAt(t.beatB),t.speedFrom,t.speedTo,t.cost,t.why))
  val m=Mixer(48000);val a=m.a;val b=m.b;a.load(LoadedSong("a",MemoryPcm(sa.x),sa.a),max(0.0,t.start-pre));a.play()
  val out=FloatArray(2*48000*400);val oa=FloatArray(out.size);val ob=FloatArray(out.size);var n=0;var mv:Mover?=null;var end=-1;var xs=StringBuilder();var hand=0
  while(true){var k=480
   if(mv==null&&end<0){val l=a.framesTo(t.start);if(l<k){if(l>0.5)k=ceil(l).toInt().coerceIn(1,k) else{mv=Mover(m,a,b,t);mv.begin(LoadedSong("b",MemoryPcm(sb.x),sb.a))}}}
   mv?.let{k=it.upTo(k);it.steer(k);if(hand==0&&it.x>=0)hand=n;if(it.done){it.finish();mv=null;end=n+(post*48000).toInt()}}
   val at=n;m.render(out,k,n){d,x,c->System.arraycopy(x,0,if(d===a)oa else ob,2*at,2*c)};n+=k;if(end in 1..n)break}
  // fade the ends of the clip
  for(i in 0 until 48000){val v=i/48000f;for(c in 0..1){out[2*i+c]*=v;out[2*(n-1-i)+c]*=min(1f,i/96000f*2)}}
  save("$o.f32",out,2*n);save("$o.a.f32",oa,2*n);save("$o.b.f32",ob,2*n);println("   handover at %.2f s of %.1f".format(hand/48000.0,n/48000.0))}}
fun pcm(f:String):FloatArray{val p=ProcessBuilder("ffmpeg","-v","quiet","-i",f,"-f","f32le","-ac","2","-ar","48000","-").redirectError(ProcessBuilder.Redirect.DISCARD).start();val b=java.nio.ByteBuffer.wrap(p.inputStream.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer();val x=FloatArray(b.remaining()/2*2);b.get(x);return x}
fun an(x:FloatArray):SongAnalysis{val a=SongAnalyzer(48000,2);a.feed(x,x.size/2);return a.finish()}
