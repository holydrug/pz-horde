package pzhorde.perf;
import java.util.*;
import pzhorde.core.*;
import se.krka.kahlua.vm.*;
import zombie.Lua.LuaManager;
import zombie.characters.*;
import zombie.iso.*;
import zombie.iso.weather.ClimateManager;
import zombie.scripting.objects.CharacterTrait;
/** EvolvingTraitsWorld, catEyes: на каждое убийство ночью (и раз в игровую минуту) Lua обходит 61x61 клетку. Обход тот же, в том же порядке и той же точности, но на Java; проверку условий, запись в журнал и отправку по-прежнему делает сам мод. */
final class Eyes {
  static final String KILL="9f871ea67e655435",EYES="7a5f70dba7544ee",APPLY="6bcdba862a86867d"; static final int N=30;
  private static final IdentityHashMap<Prototype,String> ids=new IdentityHashMap<>();
  private static String id(LuaClosure c){ String s=ids.get(c.prototype); if(s==null){ if(ids.size()>4000) ids.clear(); s=Long.toHexString(Events.hash(c.prototype)); ids.put(c.prototype,s); } return s; }
  /** true — обработчик выполнен здесь; до первого вызова мода ничего не меняем, поэтому при любой странности возвращаем false, и мод считает сам */
  static boolean run(LuaClosure c,Object[] a){
    String h=id(c); boolean kill=h.equals(KILL); if(!kill&&!h.equals(EYES)||Core()) return false; LuaClosure e=c; Object arg=a==null||a.length==0?null:a[0]; IsoPlayer p=LuaManager.GlobalObject.getPlayer();
    if(kill){ if(!(arg instanceof IsoZombie z)) return false; if(p==null||z.getAttackedBy()!=p) return true; if(!(Filter.up(c,0) instanceof LuaClosure q)||!id(q).equals(EYES)) return false; e=q; } else if(arg!=null||p==null) return false;
    if(!(Filter.up(e,0) instanceof KahluaTable t)||!(t.rawget("CatEyesShouldExecute") instanceof LuaClosure should)||!(Filter.up(e,1) instanceof LuaClosure log)||!(Filter.up(e,2) instanceof LuaClosure apply)||!id(apply).equals(APPLY)) return false;
    KahluaThread th=LuaManager.thread; if(!Filter.yes(th.call(should,p,null,null))) return true;
    double night=ClimateManager.getInstance().getNightStrength(); if(night<=0) return true;
    int n=p.getPlayerNum(),seen=0; double x0=p.getX(),y0=p.getY(),z0=p.getZ(),sum=0; boolean in=p.isInARoom(); int eagle=p.hasTrait(CharacterTrait.EAGLE_EYED)?2:1;
    for(int x=-N;x<=N;x++) for(int y=-N;y<=N;y++){ IsoGridSquare s=LuaManager.GlobalObject.getSquare(x0+x,y0+y,z0); if(s==null||!s.isCanSee(n)) continue; double light=s.getLightLevel(n); seen++; sum+=night*(1-light)*0.01*(in&&s.isInARoom()?2:1)*eagle; }
    int all=(2*N+1)*(2*N+1);
    LuaManager.caller.protectedCallVoid(th,log,"ETW Logger | catEyes(): Checked squares: "+all+", visible squares: "+seen+" with total darkness level of "+KahluaUtil.numberToString(sum));
    LuaManager.caller.protectedCallVoid(th,apply,p,(Object)sum,(Object)kill); if(cnt++==0) Log.i("perf: catEyes на Java, видно клеток "+seen+", сумма "+sum); return true; }
  static int cnt; private static boolean Core(){ return zombie.core.Core.debug; }
}
