package pzhorde.anim;
import java.lang.management.*; import java.util.*;
import pzhorde.core.*;
/** Журнал долгих кадров, только для стенда: -Dhorde.anim.slow=40 (мс). Поток-наблюдатель снимает стеки игрового потока и потока рендера и для долгого кадра пишет, где прошло время. */
final class Slow {
  static final int MS=Integer.getInteger("horde.anim.slow",0);
  static void start(Thread game){ if(MS<=0) return; Thread t=new Thread(()->run(game),"horde-slow"); t.setDaemon(true); t.setPriority(Thread.MAX_PRIORITY); t.start(); }
  static long gc(){ long s=0; for(var g:ManagementFactory.getGarbageCollectorMXBeans()) if(!g.getName().contains("Cycles")&&!g.getName().contains("Concurrent")) s+=Math.max(0,g.getCollectionTime()); return s; }
  static void run(Thread game){ int no=-1; long t0=0,g0=0,last=0; List<StackTraceElement[]> a=new ArrayList<>(),b=new ArrayList<>(); Thread rt=null; double avg=0;
    while(true) try{ Thread.sleep(2); long now=System.nanoTime(); int f=Frame.no;
      if(f!=no){ if(no>=0){ double ms=(now-t0)/1e6; avg=avg==0?ms:avg*0.98+ms*0.02; if(ms>MS&&ms>avg*1.6) Log.i(String.format(Locale.ROOT,"долгий кадр %d: %.0f мс (обычно %.0f), сборка мусора %d мс, выключатели sched=%b render=%b anim=%b%n  игра: %s%n  рендер: %s",no,ms,avg,gc()-g0,Switch.sched,Switch.render,Switch.anim,top(a),top(b))); }
        no=f; t0=now; g0=gc(); a.clear(); b.clear(); }
      if(now-last<4_000_000) continue; last=now; if(rt==null) rt=find(); if(a.size()<2000){ a.add(game.getStackTrace()); if(rt!=null) b.add(rt.getStackTrace()); }
    }catch(Throwable t){ Err.hit("anim","slow",t); return; } }
  static Thread find(){ return zombie.core.opengl.RenderThread.renderThread; }
  /** пять самых частых цепочек: последние 4 метода игры или патча плюс верхний метод стека */
  static String top(List<StackTraceElement[]> l){ if(l.isEmpty()) return "-"; Map<String,Integer> m=new HashMap<>(); for(var s:l){ if(s.length==0) continue; StringBuilder x=new StringBuilder(n(s[0])); int k=0; for(int i=1;i<s.length&&k<7;i++){ String c=s[i].getClassName(); if(c.startsWith("zombie.")||c.startsWith("pzhorde.")||c.startsWith("se.krka")){ x.append(" < ").append(n(s[i])); k++; } } m.merge(x.toString(),1,Integer::sum); }
    StringBuilder o=new StringBuilder(); m.entrySet().stream().sorted((p,q)->q.getValue()-p.getValue()).limit(5).forEach(e->o.append("\n    ").append(e.getValue()*100/l.size()).append("% ").append(e.getKey())); return o.toString(); }
  static String n(StackTraceElement e){ String c=e.getClassName(); return c.substring(c.lastIndexOf('.')+1)+"."+e.getMethodName(); }
}
