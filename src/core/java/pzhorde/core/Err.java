package pzhorde.core;
import java.util.*;
/** Ошибки модулей. hit — сбой на одном зомби: catch(Throwable t){ Err.hit("render","место",t); }, больше 20 подряд без чистого кадра — модуль выключается.
 *  off — сбой самого крючка: модуль выключается сразу, дальше работает код игры. Пишут в лог один раз на место. Нехватку памяти и остановку потока не глотаем. */
public final class Err {
  public static int total; static final Set<String> seen=new HashSet<>(); static final Map<String,int[]> run=new HashMap<>(); static volatile boolean any;
  /** сбой по заказу (-Dhorde.sched.fault): изображает исключение самой игры, поэтому наша защита его пропускает */
  public static final class Fault extends RuntimeException { public Fault(String s){ super(s); } }
  static void fatal(Throwable t){ if(t instanceof OutOfMemoryError||t instanceof ThreadDeath) throw (Error)t; if(t instanceof Fault f) throw f; }
  public static void hit(String module,String place,Throwable t){ fatal(t); synchronized(Err.class){ total++; any=true; if(seen.add(module+":"+place)) Log.e(module+": "+place,t);
    int[] r=run.computeIfAbsent(module,k->new int[2]); r[0]++; r[1]=1; if(r[0]==21){ Switch.kill(module); Log.i("модуль "+module+" выключен: больше 20 ошибок подряд"); } } }
  /** порядок параметров — под код, который вставляет Patcher */
  public static void off(Throwable t,String module,String place){ fatal(t); synchronized(Err.class){ total++; if(seen.add(module+":"+place)) Log.e(module+": "+place,t); if(Switch.kill(module)) Log.i("модуль "+module+" выключен из-за сбоя, дальше работает код игры: "+Switch.get()); } }
  static void frame(){ if(any) synchronized(Err.class){ any=false; for(int[] r:run.values()){ if(r[1]==0) r[0]=0; else any=true; r[1]=0; } } }
}
