package pzhorde.core;
import java.lang.management.*; import java.util.*;
/** Раз в 10 с строка в журнал: чем занят кадр на этом компьютере + компактные метрики патча.
 *  Выключить: -Dhorde.watch=0. Файл pz-horde.ab в папке игры: авто A/B OFF/ON каждые 30 с. */
final class Watch {
  static final boolean ON=!"0".equals(System.getProperty("horde.watch"));
  private static final long STEP=10_000_000_000L;
  private static final java.io.File AB=new java.io.File("pz-horde.ab");
  private static long last;
  private static volatile long sum, max;
  private static volatile int n, slow;
  private static volatile boolean flushReq;
  private static Thread game;

  static void frame(){ if(!ON) return; long t=System.nanoTime(), d=t-last; last=t; if(d>5_000_000_000L) return; sum+=d; n++; if(d>max) max=d; if(d>100_000_000L) slow++; }
  static void flushNow(){ flushReq=true; }
  static void start(){
    if(!ON||game!=null) return; game=Thread.currentThread(); last=System.nanoTime(); Runtime r=Runtime.getRuntime();
    Log.i("build="+Metrics.BUILD+" | ядер "+r.availableProcessors()+", куча до "+(r.maxMemory()>>20)+" МБ, java "+System.getProperty("java.version")+", "+System.getProperty("os.name")+" "+System.getProperty("os.version"));
    try{ zombie.core.opengl.RenderThread.queueInvokeOnRenderContext(()->{ try{ Log.i("видеокарта: "+org.lwjgl.opengl.GL11.glGetString(0x1F01)+", OpenGL "+org.lwjgl.opengl.GL11.glGetString(0x1F02)); }catch(Throwable t){ Log.i("видеокарта неизвестна: "+t); } }); }catch(Throwable t){}
    Thread t=new Thread(Watch::run,"horde-watch"); t.setDaemon(true); t.start();
  }

  private static final class Prof { int n; final HashMap<String,int[]> in=new HashMap<>(), top=new HashMap<>(); final HashSet<String> seen=new HashSet<>();
    static String name(StackTraceElement e){ String c=e.getClassName(); return c.substring(c.lastIndexOf('.')+1)+"."+e.getMethodName(); }
    void add(Thread t){ if(t==null) return; StackTraceElement[] s=t.getStackTrace(); if(s.length==0) return; n++; seen.clear(); top.computeIfAbsent(name(s[0]),k->new int[1])[0]++;
      for(StackTraceElement e:s){ String c=e.getClassName(); if(c.startsWith("java.")||c.startsWith("jdk.")||c.startsWith("se.krka.")) continue; String k=name(e); if(seen.add(k)) in.computeIfAbsent(k,x->new int[1])[0]++; } }
    String out(HashMap<String,int[]> m,int lim){ StringBuilder b=new StringBuilder(); m.entrySet().stream().filter(e->e.getValue()[0]*50>=n).sorted((p,q)->q.getValue()[0]-p.getValue()[0]).limit(lim).forEach(e->b.append(' ').append(e.getKey()).append(' ').append(e.getValue()[0]*100/n).append('%')); return b.toString(); }
    void clear(){ n=0; in.clear(); top.clear(); } }

  private static void run(){
    Prof g=new Prof(), r=new Prof();
    long next=System.nanoTime()+STEP, t0=System.nanoTime(), cg=0, cr=0, al=0, cp=0;
    long pMainNs=0, pMainF=0, pRtNs=0, pRtF=0, pGpuNs=0, pGpuF=0;
    long pEvict=0, pLend=0, pHid=0, pPR=0, pPP=0, pLF=0;
    ThreadMXBean mx=ManagementFactory.getThreadMXBean();
    com.sun.management.ThreadMXBean sm=mx instanceof com.sun.management.ThreadMXBean x?x:null;
    com.sun.management.OperatingSystemMXBean os=ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean x?x:null;
    HashMap<String,long[]> gc=new HashMap<>();
    while(true) try{
      Thread.sleep(25);
      Thread rt=zombie.core.opengl.RenderThread.renderThread;
      if(n>0){ g.add(game); r.add(rt); }
      long t=System.nanoTime();
      boolean forced=flushReq;
      if(!forced && t<next) continue;
      flushReq=false;
      next=t+STEP;
      int f=n; long s=sum, m=max; int sl=slow; n=0; sum=0; max=0; slow=0;
      double w=Math.max(0.05,(t-t0)/1e9); t0=t;

      long a=mx.getThreadCpuTime(game.threadId()), b=rt==null?0:mx.getThreadCpuTime(rt.threadId());
      long c=sm==null?0:sm.getThreadAllocatedBytes(game.threadId()), p=os==null?0:os.getProcessCpuTime();

      long cMainNs=Metrics.mainWorkNs, cMainF=Metrics.mainFrames;
      long cRtNs=Metrics.rtWorkNs, cRtF=Metrics.rtFrames;
      long cGpuNs=Metrics.gpuNsSum, cGpuF=Metrics.gpuFrames;
      double mainMs=(cMainF>pMainF)?(cMainNs-pMainNs)/1e6/(cMainF-pMainF):0;
      double rtMs=(cRtF>pRtF)?(cRtNs-pRtNs)/1e6/(cRtF-pRtF):0;
      double gpuMs=(cGpuF>pGpuF)?(cGpuNs-pGpuNs)/1e6/(cGpuF-pGpuF):0;
      pMainNs=cMainNs; pMainF=cMainF; pRtNs=cRtNs; pRtF=cRtF; pGpuNs=cGpuNs; pGpuF=cGpuF;

      long ev=Metrics.atlasEvict, le=Metrics.foreignLend, hi=Metrics.hiddenQuads;
      long pr=Metrics.panelsReal, pp=Metrics.panelsRep, lf=Metrics.luaFiltered;
      long dEv=ev-pEvict, dLe=le-pLend, dHi=hi-pHid, dPR=pr-pPR, dPP=pp-pPP, dLF=lf-pLF;
      pEvict=ev; pLend=le; pHid=hi; pPR=pr; pPP=pp; pLF=lf;
      int panPct=(dPR+dPP)>0?(int)(100L*dPP/(dPR+dPP)):0;

      long gcCnt=0, gcMs=0;
      StringBuilder q=new StringBuilder();
      for(GarbageCollectorMXBean z:ManagementFactory.getGarbageCollectorMXBeans()){
        long[] o=gc.computeIfAbsent(z.getName(),k->new long[2]);
        long cn=z.getCollectionCount(), ct=z.getCollectionTime();
        if(cn>o[0]){
          long dc=cn-o[0], dt=ct-o[1];
          q.append(", ").append(z.getName()).append(' ').append(dc).append(" раз ").append(dt).append(" мс");
          if(z.getName().contains("Pauses")||!z.getName().contains("Cycles")){ gcCnt+=dc; gcMs+=dt; }
        }
        o[0]=cn; o[1]=ct;
      }

      boolean en=Switch.sched||Switch.render||Switch.anim||Switch.tune||Switch.perf;
      if(f>0&&s>0){
        Runtime u=Runtime.getRuntime();
        Log.i(String.format(Locale.ROOT,
            "TELEM build=%s enabled=%s FPS=%.1f frame=%.1fms max=%.0fms slow100=%d Main=%.1fms RThr=%.1fms GPU=%.2fms GC=%d/%dms z=%d vis=%d 3D=%d imp=%d atlas_evict=%d foreign_lend=%d hidden_quads=%d panels_hit=%d%% lua_filtered=%d | cpuG=%.0f%% cpuR=%.0f%% cores=%.1f os=%.0f%% heap=%dMB alloc=%.0fMB/s%s | %s",
            Metrics.BUILD, en?"ON":"OFF", f*1e9/s, s/1e6/f, m/1e6, sl,
            mainMs, rtMs, gpuMs, gcCnt, gcMs, Frame.zombies, Frame.visible,
            Metrics.models3d, Metrics.impostors, dEv, dLe, dHi, panPct, dLF,
            (a-cg)/1e7/w, (b-cr)/1e7/w, (p-cp)/1e9/w, os==null?0:os.getCpuLoad()*100,
            (u.totalMemory()-u.freeMemory())>>20, (c-al)/1048576.0/w, q, Switch.get())
            +"\r\n   игра:"+g.out(g.in,30)+"\r\n   игра, верх:"+g.out(g.top,10)+"\r\n   рисование:"+r.out(r.in,20));
      }
      cg=a; cr=b; al=c; cp=p; g.clear(); r.clear();
      if(!forced) ab(t);
    }catch(Throwable t){ Log.e("наблюдение остановлено",t); return; }
  }

  private static int step; private static String prev;
  private static void ab(long t){ if(!AB.exists()||Flag.was){ if(prev!=null){ Switch.set(prev); prev=null; } step=0; return; } if(++step%3!=0) return; if(prev==null){ prev=Switch.get(); Switch.set("all=0"); } else { Switch.set(prev); prev=null; } }
}
