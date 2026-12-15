package pzhorde.perf;
import java.util.*;
import pzhorde.core.*;
import se.krka.kahlua.vm.LuaClosure;
/** ISHotbar.onClothingUpdated перестраивает рюкзаки и приходит пачками от пакетов одежды. Первый вызов сразу, следующие по тому же персонажу не чаще раза в GAP, последний всегда доходит (OnTick). */
final class Cloth {
  static final String ID="a034dbc71e584f70"; static final long GAP=200_000_000L;
  private static final class P { Object who; LuaClosure c; long t; boolean wait; }
  private static final ArrayList<P> l=new ArrayList<>(); static int waiting;
  static { World.onExit("perf",Cloth::clear); }
  static void clear(){ l.clear(); waiting=0; }
  static boolean now(LuaClosure c,Object who){ long t=System.nanoTime(); P p=null; for(P q:l) if(q.who==who&&q.c==c) p=q;
    if(p==null){ if(l.size()>32) l.removeIf(q->!q.wait); p=new P(); p.who=who; p.c=c; l.add(p); } else if(t-p.t<GAP){ if(!p.wait){ p.wait=true; waiting++; } return false; }
    if(p.wait){ p.wait=false; waiting--; } p.t=t; return true; }
  /** отложенные вызовы; all — всё сразу (модуль выключен) */
  static void flush(zombie.Lua.Event e,se.krka.kahlua.integration.LuaCaller caller,boolean all){ long t=System.nanoTime(); for(int i=0;i<l.size();i++){ P p=l.get(i); if(!p.wait||!all&&t-p.t<GAP) continue; p.wait=false; waiting--; p.t=t; Events.call(e,caller,p.c,new Object[]{p.who}); } }
}
