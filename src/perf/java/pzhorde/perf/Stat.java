package pzhorde.perf;
import java.util.*;
import pzhorde.core.*;
import zombie.Lua.Event;
import se.krka.kahlua.vm.*;
/** Счётчики при -Dhorde.diag=1: мс на кадр по каждому обработчику ВСЕХ событий (своё время вместе с вложенным), раз в 5 с в журнал. */
public final class Stat {
  static final boolean ON="1".equals(System.getProperty("horde.diag")); static double uiMs; static int uiN;
  static final class H { String n; long ns; int calls,skip; }
  static final IdentityHashMap<LuaClosure,H> map=new IdentityHashMap<>(); static long next; static int f0; static int depth; static long top;
  static H of(Event e,LuaClosure c){ H h=map.get(c); if(h==null){ h=new H(); h.n=e.name+" "+Events.src(c); map.put(c,h); } return h; }
  static void tick(){ long t=System.nanoTime(); if(t<next) return; int f=Frame.no-f0; if(next!=0&&f>0) out(f); for(H h:map.values()){ h.ns=0; h.calls=h.skip=0; } if(map.size()>5000) map.clear(); top=0; uiMs=0; uiN=0; f0=Frame.no; next=t+5_000_000_000L; }
  private static void out(int f){ ArrayList<H> l=new ArrayList<>(map.values()); l.sort((a,b)->Long.compare(b.ns,a.ns)); StringBuilder b=new StringBuilder("perf="+(Switch.perf?1:0)+" кадров "+f+String.format(Locale.ROOT,", события Lua %.2f мс/кадр, интерфейс %.2f мс/кадр (%.2f за раз, перерисован %d раз, предел %.0f/с)",top/1e6/f,uiMs/f,uiN==0?0:uiMs/uiN,uiN,Ui.cap));
    int k=0; for(H h:l){ if(h.ns+h.skip==0||k++>=24&&h.skip==0) continue; b.append(String.format(Locale.ROOT,"\n    %.3f мс/кадр вызовов %d пропущено %d  %s",h.ns/1e6/f,h.calls,h.skip,h.n)); } Log.i(b.toString()); }
}
