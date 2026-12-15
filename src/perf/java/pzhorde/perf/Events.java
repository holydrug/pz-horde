package pzhorde.perf;
import java.util.*;
import pzhorde.core.*;
import zombie.Lua.*;
import zombie.core.logger.ExceptionLogger;
import zombie.characters.*;
import se.krka.kahlua.integration.LuaCaller;
import se.krka.kahlua.vm.*;
/** Замена Event.trigger. Для OnZombieUpdate и OnCharacterCollide перед вызовом обработчика проверяет на Java его же собственный ранний выход. Незнакомый обработчик вызывается всегда. */
public final class Events {
  static final class Slot { LuaClosure[] c=new LuaClosure[0]; Filter[] f=new Filter[0]; }
  static final Slot ZU=new Slot(),CC=new Slot(),CU=new Slot(); static final Filter CLOTH=new Filter(){ { name="Cloth"; } boolean need(Object a,Object b){ return true; } };
  public static boolean trigger(Event e,KahluaTable env,LuaCaller caller,Object[] a){
    if(Spike.MS>0&&!Spike.up) Spike.start();
    boolean on=Switch.perf; if(Cloth.waiting>0&&"OnTick".equals(e.name)) try{ Cloth.flush(e,caller,!on); }catch(Throwable t){ Cloth.clear(); Err.off(t,"perf","Cloth.flush"); } if((Blood.waiting>0||Blood.drawn>0)&&"OnTick".equals(e.name)) try{ Blood.flush(!Opt.on(Opt.BLOOD)); }catch(Throwable t){ Blood.clear(); Err.off(t,"perf","Blood.flush"); } if((Loot.near||Loot.far)&&"OnTick".equals(e.name)) try{ Loot.flush(!Opt.on(Opt.LOOT)); }catch(Throwable t){ Loot.clear(); Err.off(t,"perf","Loot.flush"); } if(!on&&!Stat.ON) return e.trigger$orig(env,caller,a);
    ArrayList<LuaClosure> cb=e.callbacks; if(cb.isEmpty()) return false; boolean ey=on&&Opt.on(Opt.EYES)&&("OnZombieDead".equals(e.name)||"EveryOneMinute".equals(e.name)),mi=on&&Opt.on(Opt.TICK)&&"EveryOneMinute".equals(e.name),tk=on&&Opt.on(Opt.TICK)&&"OnTick".equals(e.name),lu=on&&Opt.on(Opt.LOOT)&&"OnContainerUpdate".equals(e.name);
    Slot s=!on||a==null?null:a.length==1?("OnZombieUpdate".equals(e.name)?ZU:"OnClothingUpdated".equals(e.name)?CU:null):a.length==2&&"OnCharacterCollide".equals(e.name)?CC:null;
    if(s==null&&!tk&&!mi&&!lu&&!ey&&!Stat.ON) return e.trigger$orig(env,caller,a);
    if(Stat.ON&&Stat.depth==0) Stat.tick();
    Object p0=s==null?null:a[0],p1=s==CC?a[1]:null;
    for(int n=0;n<cb.size();n++){
      LuaClosure c=cb.get(n);
      if(s!=null){ Filter f=s.c.length>n&&s.c[n]==c?s.f[n]:bind(s,n,c); boolean need=true;
        if(f!=null) try{ need=f==CLOTH?Cloth.now(c,p0):f.need(p0,p1); }catch(Throwable t){ Err.hit("perf",f.name,t); }
        if(!need){ Metrics.luaFiltered++; if(Stat.ON) Stat.of(e,c).skip++; continue; } }
      if(lu){ boolean need=true; try{ need=!Loot.mine(c)||Loot.need(a==null||a.length==0?null:a[0]); }catch(Throwable t){ Err.hit("perf","Loot",t); } if(!need){ Metrics.luaFiltered++; continue; } }
      if(tk||mi){ boolean done=false; try{ done=mi?Scan.minute(c):Scan.done(c,n); }catch(Throwable t){ Err.hit("perf","Scan",t); } if(done){ Metrics.luaFiltered++; continue; } }
      if(ey){ boolean done=false; try{ done=Eyes.run(c,a); }catch(Throwable t){ Err.hit("perf","Eyes",t); } if(done){ Metrics.luaFiltered++; continue; } }
      Metrics.luaCalled++;
      call(e,caller,c,a);
      if(n>=cb.size()||cb.get(n)!=c){ if(!cb.contains(c)) n--; }
    }
    return true;
  }
  static void call(Event e,LuaCaller caller,LuaClosure c,Object[] a){
      long t=0; if(Stat.ON){ t=System.nanoTime(); Stat.depth++; }
      try{ caller.protectedCallVoid(LuaManager.thread,c,a); }catch(Exception x){ ExceptionLogger.logException(x); }
      if(Stat.ON){ long d=System.nanoTime()-t; Stat.depth--; Stat.H h=Stat.of(e,c); h.ns+=d; h.calls++; if(Stat.depth==0) Stat.top+=d; }
  }
  static Filter bind(Slot s,int n,LuaClosure c){ if(s.c.length<=n){ s.c=Arrays.copyOf(s.c,n+8); s.f=Arrays.copyOf(s.f,n+8); } Filter f=null; String h="?";
    try{ h=Long.toHexString(hash(c.prototype)); f=s==CU?(h.equals(Cloth.ID)?CLOTH:null):Filter.make(h,c); }catch(Throwable t){ Err.hit("perf","bind "+h,t); }
    s.c[n]=c; s.f[n]=f; Log.i("perf: "+src(c)+" "+h+(f==null?" — без фильтра":" — фильтр "+f.name)); return f; }
  static String src(LuaClosure c){ Prototype p=c.prototype; String o=String.valueOf(p.origin==null?null:p.origin.filename()); return (p.origin==null?"":p.origin.modId()+" ")+o.substring(o.replace('\\','/').lastIndexOf('/')+1)+":"+(p.lines==null||p.lines.length==0?0:p.lines[0]); }
  /** Отпечаток тела функции: код, константы, вложенные функции. Без путей и номеров строк. */
  public static long hash(Prototype p){ long h=1125899906842597L; for(int x:p.code) h=h*31+x; for(Object k:p.constants) h=h*31+(k==null?7:k.hashCode()); h=h*31+p.numUpvalues; h=h*31+p.numParams; if(p.prototypes!=null) for(Prototype q:p.prototypes) h=h*31+hash(q); return h; }
}
