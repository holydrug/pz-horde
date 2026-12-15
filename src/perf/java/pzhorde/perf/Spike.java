package pzhorde.perf;
import java.util.*;
import pzhorde.core.*;
import zombie.Lua.LuaManager;
import se.krka.kahlua.vm.*;
/** Только для стенда: -Dhorde.perf.spike=28. Раз в ~1 мс снимает стек игрового потока (Java и Lua) и пишет, чем кадры дольше порога отличаются от обычных. */
final class Spike {
  static final int MS=Integer.getInteger("horde.perf.spike",0); static boolean up;
  static void start(){ if(up) return; up=true; Thread g=Thread.currentThread(); Thread t=new Thread(()->run(g),"horde-spike"); t.setDaemon(true); t.setPriority(Thread.MAX_PRIORITY); t.start(); }
  record F(int no,double ms,double at,HashMap<String,double[]> m){}
  static void run(Thread g){ ArrayList<F> l=new ArrayList<>(); HashMap<String,double[]> m=new HashMap<>(); HashSet<String> seen=new HashSet<>(); int no=-1; long t0=0,last=System.nanoTime(),rep=last,z=last;
    while(true) try{ Thread.sleep(1); long now=System.nanoTime(); int f=Frame.no;
      if(f!=no){ if(no>=0&&f==no+1) l.add(new F(no,(now-t0)/1e6,(t0-z)/1e9,m)); no=f; t0=now; m=new HashMap<>();
        if(now-rep>25_000_000_000L){ rep=now; out(l); l.clear(); } }
      StackTraceElement[] s=g.getStackTrace(); String lua=null; seen.clear(); double d=(now-last)/1e6; last=now; boolean k=false;
      for(StackTraceElement e:s){ String c=e.getClassName(); if(c.startsWith("se.krka.")){ k=true; } seen.add(c.substring(c.lastIndexOf('.')+1)+"."+e.getMethodName()); }
      if(s.length>0) seen.add("верх "+s[0].getClassName()+"."+s[0].getMethodName());
      if(k) try{ Coroutine c=LuaManager.thread.currentCoroutine; LuaCallFrame[] q=c.getCallframeStack(); int n=c.getCallframeTop(); for(int i=0;i<n&&i<q.length;i++) if(q[i]!=null&&q[i].closure!=null){ LuaClosure h=q[i].closure; seen.add("Lua"+i+" "+Events.src(h)+" "+h.prototype.name); } }catch(Throwable t){}
      for(String x:seen) m.computeIfAbsent(x,y->new double[1])[0]+=d;
    }catch(Throwable t){ Err.hit("perf","Spike",t); return; } }
  static void out(ArrayList<F> l){ ArrayList<F> a=new ArrayList<>(),b=new ArrayList<>(); for(F f:l) (f.ms>MS?b:a).add(f); if(a.isEmpty()||b.isEmpty()){ Log.i("рывки: нет, кадров "+l.size()); return; }
    HashMap<String,double[]> n=new HashMap<>(),x=new HashMap<>(); for(F f:a) f.m.forEach((k,v)->n.computeIfAbsent(k,y->new double[1])[0]+=v[0]/a.size()); for(F f:b) f.m.forEach((k,v)->x.computeIfAbsent(k,y->new double[1])[0]+=v[0]/b.size());
    StringBuilder o=new StringBuilder(String.format(Locale.ROOT,"рывки: кадров %d, дольше %d мс: %d, обычный %.1f мс, долгий %.1f мс. Прибавка долгих, мс (обычно -> долгий):",l.size(),MS,b.size(),a.stream().mapToDouble(F::ms).average().orElse(0),b.stream().mapToDouble(F::ms).average().orElse(0)));
    double[] zr={0}; x.entrySet().stream().sorted((p,q)->Double.compare(q.getValue()[0]-n.getOrDefault(q.getKey(),zr)[0],p.getValue()[0]-n.getOrDefault(p.getKey(),zr)[0])).limit(110).forEach(e->o.append(String.format(Locale.ROOT,"\n   %+.2f (%.2f -> %.2f) %s",e.getValue()[0]-n.getOrDefault(e.getKey(),zr)[0],n.getOrDefault(e.getKey(),zr)[0],e.getValue()[0],e.getKey())));
    o.append("\n обычный кадр, мс:"); n.entrySet().stream().filter(e->e.getValue()[0]>=0.04).sorted((p,q)->Double.compare(q.getValue()[0],p.getValue()[0])).limit(260).forEach(e->o.append(String.format(Locale.ROOT,"\n   %.2f %s",e.getValue()[0],e.getKey())));
    int c=0; for(F f:b){ if(c++>=40) break; o.append(String.format(Locale.ROOT,"\n  кадр %d на %.2f с, %.1f мс:",f.no,f.at,f.ms)); f.m.entrySet().stream().filter(e->e.getValue()[0]-n.getOrDefault(e.getKey(),zr)[0]>2.5&&!e.getKey().startsWith("KahluaThread")&&!e.getKey().startsWith("LuaCaller")).sorted((p,q)->Double.compare(q.getValue()[0]-n.getOrDefault(q.getKey(),zr)[0],p.getValue()[0]-n.getOrDefault(p.getKey(),zr)[0])).limit(22).forEach(e->o.append(String.format(Locale.ROOT," | %+.1f %s",e.getValue()[0]-n.getOrDefault(e.getKey(),zr)[0],e.getKey()))); }
    Log.i(o.toString()); }
}
