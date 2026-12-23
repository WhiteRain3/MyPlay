package net.prototux.aare.dj
import java.io.*
/** Where the time of a check goes, per minute of music, on one thread; the phone's own decoding is not in it. */
object Speed{@JvmStatic fun main(z:Array<String>){val fs=File(z[0]).readLines().take(6);val raw=fs.map{f->val p=ProcessBuilder("ffmpeg","-v","quiet","-i",f,"-f","f32le","-ac","2","-ar","44100","-").start();val b=java.nio.ByteBuffer.wrap(p.inputStream.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer();FloatArray(b.remaining()).also{b.get(it)}}
 val min=raw.sumOf{it.size/2/44100.0}/60;println("%.1f minutes in %d songs".format(min,raw.size));val d=File("spd").apply{mkdirs()}
 repeat(3){r->var t1=0L;var t2=0L;var t3=0L;var t4=0L;for(x in raw){var t=System.nanoTime();val s=DecodedSong(d,x.size/2L){Long.MAX_VALUE};val q=Resampler(44100,48000,2);var i=0;while(i<x.size/2){val n=minOf(1152,x.size/2-i);q.run(x,i,n){s.add(it[0],it[1])};i+=n};q.finish{s.add(it[0],it[1])};s.publish();s.finish();t1+=System.nanoTime()-t
  t=System.nanoTime();val a=SongAnalyzer(48000,2);val y=FloatArray(8192);var at=0L;while(at<s.frames){val n=minOf(4096L,s.frames-at).toInt();s.read(at,y,0,n);a.feed(y,n);at+=n};t2+=System.nanoTime()-t;t=System.nanoTime();a.finish();t3+=System.nanoTime()-t;s.close()
  t=System.nanoTime();val b=SongAnalyzer(44100,2);i=0;while(i<x.size/2){val n=minOf(1152,x.size/2-i);b.feed(x,n,i);i+=n};b.finish();t4+=System.nanoTime()-t}
  if(r==2)println("ms per minute of music: to 48 kHz and onto storage %.0f, listening %.0f, working out %.0f = %.0f; straight from the decoder %.0f".format(t1/1e6/min,t2/1e6/min,t3/1e6/min,(t1+t2+t3)/1e6/min,t4/1e6/min))}}}
