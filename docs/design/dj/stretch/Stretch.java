import java.nio.*;import java.nio.file.*;import java.util.*;
/** Tempo change with the pitch kept, two of our own ways, and media3's Sonic. Interleaved stereo f32 raw at 48 kHz. */
public class Stretch {
  static final int SR=48000;
  static float[] mono(float[] x){float[] m=new float[x.length/2];for(int i=0;i<m.length;i++)m[i]=(x[2*i]+x[2*i+1])*.5f;return m;}
  /** Normalised correlation of m[a..a+n) and m[b..b+n), every step-th sample. */
  static double corr(float[] m,int a,int b,int n,int step){double p=0,ea=1e-9,eb=1e-9;for(int i=0;i<n;i+=step){float u=m[a+i],v=m[b+i];p+=u*v;ea+=u*u;eb+=v*v;}return p/Math.sqrt(ea*eb);}
  /** Lag in [lo,hi] where b=base+lag best continues a. Coarse then fine. */
  static int best(float[] m,int a,int base,int lo,int hi,int n,double[] score){int bl=0;double bs=-9;for(int l=lo;l<=hi;l+=4){if(base+l<0||base+l+n>=m.length)continue;double s=corr(m,a,base+l,n,4);if(s>bs){bs=s;bl=l;}}
    int c=bl;bs=-9;for(int l=Math.max(lo,c-4);l<=Math.min(hi,c+4);l++){if(base+l<0||base+l+n>=m.length)continue;double s=corr(m,a,base+l,n,1);if(s>bs){bs=s;bl=l;}}score[0]=bs;return bl;}
  /** Classic WSOLA: 50% overlapped Hann frames, each moved to where it best continues the last. */
  static float[] wsola(float[] x,double speed,int N,int R){float[] m=mono(x);int H=N/2;int outN=(int)(m.length/speed);float[] y=new float[2*(outN+N)];double[] sc=new double[1];
    int prev=0;for(int k=0;;k++){int o=k*H;int ideal=(int)Math.round(o*speed);if(o+N>=outN||ideal+N+R>=m.length||prev+H+N>=m.length)break;int p=ideal;if(k>0)p=ideal+best(m,prev+H,ideal,-R,R,H,sc);if(p<0)p=0;
      for(int i=0;i<N;i++){float w=(float)(.5-.5*Math.cos(2*Math.PI*i/N));if(k==0&&i<H)w=1;y[2*(o+i)]+=w*x[2*(p+i)];y[2*(o+i)+1]+=w*x[2*(p+i)+1];}prev=p;}
    return Arrays.copyOf(y,2*outN);}
  /** error (ms) at each input sample copied 1:1, sampled every 10 ms */
  static java.util.ArrayList<double[]> map=new java.util.ArrayList<>();
  static void at(int p,int o,int n,double sp){for(int i=0;i<n;i+=480)map.add(new double[]{(p+i)/48000.0,((o+i)-(p+i)/sp)/48.0});}
  static int splices;static double worstDrift;
  /**
   * Splices: the song is copied untouched, and only every so often a short piece is skipped or repeated, at a
   * moment without a drum hit and where the sound best continues itself. For speeds near 1.
   */
  static float[] splice(float[] x,double speed,int minLag,int maxLag,int fade){float[] m=mono(x);int outN=(int)(m.length/speed);float[] y=new float[2*outN];
    // hit strength per 5 ms: the rise of the high-passed level
    int B=240;int nb=m.length/B+2;float[] e=new float[nb],hit=new float[nb];float pv=0;for(int i=0;i<m.length;i++){float d=m[i]-pv;pv=m[i];e[i/B]+=d*d;}
    for(int i=0;i<nb;i++)e[i]=(float)Math.log(1e-5+e[i]);for(int i=2;i<nb;i++)hit[i]=Math.max(0,e[i]-Math.min(e[i-1],e[i-2]));
    boolean faster=speed>1;int p=0,o=0;splices=0;worstDrift=0;double[] sc=new double[1];int step=240;
    while(o<outN){double drift=p-o*speed; // samples ahead of (+) or behind (-) where the song should be
      worstDrift=Math.max(worstDrift,Math.abs(drift));
      double need=faster?-drift:drift; // grows by |speed-1| a sample
      boolean done=false;
      if(need>minLag/2.0&&p>maxLag&&p+2*maxLag+2*fade<m.length&&o+fade<outN){
        // how long we may still wait for a better moment
        double urgency=Math.min(1,(need-minLag/2.0)/(maxLag/2.0-minLag/2.0+1));
        int lo=minLag,hi=maxLag;int l;if(faster)l=best(m,p,p,lo,hi,fade,sc);else l=best(m,p,p,-hi,-lo,fade,sc);
        float h=0;for(int b=p/B-1;b<=(p+fade)/B+1;b++)if(b>=0&&b<nb)h=Math.max(h,hit[b]);for(int b=(p+l)/B-1;b<=(p+l+fade)/B+1;b++)if(b>=0&&b<nb)h=Math.max(h,hit[b]);
        double good=sc[0]-Math.min(1,h/3)*.8;double want=.97-1.6*urgency*urgency;
        if(good>=want){double c=Math.max(0,sc[0]);for(int i=0;i<fade;i++){double t=(i+.5)/fade,wi=.5-.5*Math.cos(Math.PI*t),wo=1-wi;double g=1/Math.sqrt(wi*wi+wo*wo+2*wi*wo*c);for(int ch=0;ch<2;ch++)y[2*(o+i)+ch]=(float)(g*(wo*x[2*(p+i)+ch]+wi*x[2*(p+l+i)+ch]));}
          p+=l+fade;o+=fade;splices++;done=true;}
      }
      if(!done){int n=Math.min(step,Math.min(outN-o,m.length-p));if(n<=0)break;System.arraycopy(x,2*p,y,2*o,2*n);at(p,o,n,speed);p+=n;o+=n;}
    }
    return y;}
  /** Joins placed between the beats, sized so that every beat itself lands within tol of its exact place. */
  static float[] beat(float[] x,double speed,double bpm,double first,double tolMs,double big){float[] m=mono(x);int outN=(int)(m.length/speed);float[] y=new float[2*outN+4*SR];int B=240,nb=m.length/B+2;float[] e=new float[nb],hit=new float[nb];float pv=0;
    for(int i=0;i<m.length;i++){float d=m[i]-pv;pv=m[i];e[i/B]+=d*d;}for(int i=0;i<nb;i++)e[i]=(float)Math.log(1e-5+e[i]);for(int i=2;i<nb;i++)hit[i]=Math.max(0,e[i]-Math.min(e[i-1],e[i-2]));
    int fade=480,tol=(int)(tolMs*48);double q=60/bpm*SR;int p=0,o=0;splices=0;worstDrift=0;double[] sc=new double[1];
    for(double bt=first*SR;p<m.length-SR/2&&o<outN;bt+=q){int end=(int)Math.min(m.length,bt+q);if(bt<0||end>m.length-SR/8){int n=Math.min(m.length-p,Math.max(0,end-p));System.arraycopy(x,2*p,y,2*o,2*n);p+=n;o+=n;continue;}
      double D=end/speed-(o+(end-p)); // output samples to add (+) or drop (-) before the next beat
      int n=Math.max(1,(int)Math.ceil((Math.abs(D)-tol)/big));
      for(int k=0;k<n;k++){double left=end/speed-(o+(end-p));if(Math.abs(left)<=tol*.6)break;double T=left/(n-k);int slot0=(int)(bt+q*(.12+.82*k/n)),slot1=(int)(bt+q*(.12+.82*(k+1)/n))-fade-1000;
        double bs=-9,bc=0;int bp=-1,bl=0;for(int a=Math.max(p,slot0);a<Math.max(slot1,Math.max(p,slot0)+1);a+=480){int c=-(int)Math.round(T);int l=best(m,a,a,c-tol,c+tol,fade*2,sc);
          float h=0;for(int b=a/B-1;b<=(a+fade)/B+1;b++)if(b>=0&&b<nb)h=Math.max(h,hit[b]);for(int b=(a+l)/B-1;b<=(a+l+fade)/B+1;b++)if(b>=0&&b<nb)h=Math.max(h,hit[b]);
          double g=sc[0]-Math.min(1,h/3)*.8;if(g>bs){bs=g;bc=sc[0];bp=a;bl=l;}}
        if(bp<0||bl==0||bp+bl<0)break;int c0=bp-p;System.arraycopy(x,2*p,y,2*o,2*c0);at(p,o,c0,speed);p+=c0;o+=c0;double c=Math.max(0,bc);
        for(int i=0;i<fade;i++){double t=(i+.5)/fade,wi=.5-.5*Math.cos(Math.PI*t),wo=1-wi,g=1/Math.sqrt(wi*wi+wo*wo+2*wi*wo*c);for(int ch=0;ch<2;ch++)y[2*(o+i)+ch]=(float)(g*(wo*x[2*(p+i)+ch]+wi*x[2*(p+bl+i)+ch]));}
        p+=bl+fade;o+=fade;splices++;}
      int r=end-p;if(r>0){System.arraycopy(x,2*p,y,2*o,2*r);at(p,o,r,speed);p+=r;o+=r;}worstDrift=Math.max(worstDrift,Math.abs(o-end/speed));}
    return Arrays.copyOf(y,2*Math.min(o,outN));}
  static float[] sonic(float[] x,double speed)throws Exception{Class<?> c=Class.forName("androidx.media3.common.audio.Sonic");
    var k=c.getDeclaredConstructors()[0];k.setAccessible(true);if(System.getProperty("sig")!=null)for(var q:c.getDeclaredMethods())System.err.println(q);
    Object s=k.getParameterCount()==6?k.newInstance(SR,2,(float)speed,1f,SR,false):k.newInstance(SR,2,(float)speed,1f,SR);
    var qi=Arrays.stream(c.getDeclaredMethods()).filter(q->q.getName().equals("queueInput")).findFirst().get();var go=Arrays.stream(c.getDeclaredMethods()).filter(q->q.getName().equals("getOutput")).findFirst().get();var qe=c.getDeclaredMethod("queueEndOfStream");var os=c.getDeclaredMethod("getOutputSize");for(var q:new java.lang.reflect.Method[]{qi,go,qe,os})q.setAccessible(true);
    ByteBuffer in=ByteBuffer.allocateDirect(x.length*2).order(ByteOrder.nativeOrder());for(float v:x)in.putShort((short)Math.max(-32768,Math.min(32767,Math.round(v*32767))));in.flip();ByteBuffer out=ByteBuffer.allocateDirect((int)(x.length*2/speed)/4*4+SR*4).order(ByteOrder.nativeOrder());
    while(in.hasRemaining()){ByteBuffer q=in.slice().order(ByteOrder.nativeOrder());q.limit(Math.min(q.remaining(),4096));in.position(in.position()+q.limit());qi.invoke(s,q);go.invoke(s,out);}
    qe.invoke(s);go.invoke(s,out);out.flip();float[] y=new float[out.remaining()/2];for(int i=0;i<y.length;i++)y[i]=out.getShort()/32767f;return y;}
  public static void main(String[] a)throws Exception{ByteBuffer b=ByteBuffer.wrap(Files.readAllBytes(Path.of(a[0]))).order(ByteOrder.LITTLE_ENDIAN);float[] x=new float[b.remaining()/4/2*2];b.asFloatBuffer().get(x);double sp=Double.parseDouble(a[2]);float[] y=null;long t=0;
    for(int i=0;i<Integer.getInteger("reps",1);i++){t=System.nanoTime();y=switch(a[3]){case"wsola"->wsola(x,sp,1920,480);case"wsolaL"->wsola(x,sp,3840,720);case"splice"->splice(x,sp,480,1200,720);case"tight"->splice(x,sp,240,800,480);case"tight2"->splice(x,sp,336,1056,960);case"beat"->beat(x,sp,Double.parseDouble(a[4]),Double.parseDouble(a[5]),3,1000);case"beats"->beat(x,sp,Double.parseDouble(a[4]),Double.parseDouble(a[5]),3,500);case"sonic"->sonic(x,sp);default->throw new Error();};t=System.nanoTime()-t;}
    ByteBuffer o=ByteBuffer.allocate(y.length*4).order(ByteOrder.LITTLE_ENDIAN);o.asFloatBuffer().put(y);Files.write(Path.of(a[1]),o.array());
    if(!map.isEmpty()&&a.length>5){double q=60/Double.parseDouble(a[4]),f=Double.parseDouble(a[5]);double[] on=map.stream().filter(m->{double v=((m[0]-f)/q)%1;return v<.06||v>.97;}).mapToDouble(m->Math.abs(m[1])).sorted().toArray(),off=map.stream().filter(m->{double v=((m[0]-f)/q)%1;return v>=.06&&v<=.97;}).mapToDouble(m->Math.abs(m[1])).sorted().toArray();System.out.printf("ON-BEAT p95 %.1f max %.1f ms, BETWEEN p95 %.1f ms, ",on[(int)(on.length*.95)],on[on.length-1],off[(int)(off.length*.95)]);}
    System.out.printf("cpu %.2f%% of real time%s%n",100.0*t/1e9/(x.length/2.0/SR),splices>0?String.format(", %.1f splices/s, worst drift %.1f ms",splices/(y.length/2.0/SR),worstDrift/48):"");}
}
