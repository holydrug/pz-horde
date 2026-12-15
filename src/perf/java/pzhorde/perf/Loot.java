package pzhorde.perf;
import java.util.*;
import pzhorde.core.*;
import se.krka.kahlua.vm.*;
import zombie.Lua.LuaManager;
import zombie.characters.IsoPlayer;
import zombie.input.Mouse;
import zombie.iso.*;
import zombie.ui.*;
/** ISInventoryPage.OnContainerUpdate помечает окна вещей на полную пересборку (десятки мс с модами) из-за любого трупа в мире, хотя окно добычи смотрит на 3x3 клетки вокруг игрока.
 *  Событие рядом или без адреса: первое сразу, следующие не чаще раза в GAP, последнее всегда доходит. Далёкое: одна пересборка, когда стихло на QUIET, но не реже раза в LONG.
 *  Без задержек, когда игрок занят вещами: мышь над окном или идёт действие. Пометки, которые ставит сам Lua (перенос, одевание), сюда не попадают. */
final class Loot {
  static final long GAP=200_000_000L,QUIET=1_000_000_000L,LONG=5_000_000_000L; static final int R=3;
  static boolean near,far; static long last,farAt,farLast,log; static int now,held,away;
  static { World.onExit("perf",Loot::clear); } static void clear(){ near=far=false; last=0; }
  static KahluaTable page(){ return LuaManager.env.rawget("ISInventoryPage") instanceof KahluaTable t?t:null; }
  static boolean mine(LuaClosure c){ KahluaTable t=page(); return t!=null&&t.rawget("OnContainerUpdate")==c; }
  /** звать ли обработчик сейчас */
  static boolean need(Object o){ long t=System.nanoTime(); if(t>log){ if(log!=0) Log.i(stat()); log=t+10_000_000_000L; } if(busy()) return go(t);
    if(away(o)){ away++; farLast=t; if(!far){ far=true; farAt=t; } return false; }
    if(t-last>=GAP) return go(t); held++; near=true; return false; }
  private static boolean go(long t){ now++; near=far=false; last=t; return true; }
  private static boolean away(Object o){ if(!(o instanceof IsoObject)&&!(o instanceof IsoGridSquare)) return false; float x,y,z;
    if(o instanceof IsoGridSquare s){ x=s.getX(); y=s.getY(); z=s.getZ(); } else if(o instanceof IsoMovingObject m){ x=m.getX(); y=m.getY(); z=m.getZ(); } else { IsoGridSquare s=((IsoObject)o).getSquare(); if(s==null) return false; x=s.getX(); y=s.getY(); z=s.getZ(); }
    for(IsoPlayer p:IsoPlayer.players) if(p!=null&&Math.abs(p.getX()-x)<=R+1&&Math.abs(p.getY()-y)<=R+1&&Math.abs(p.getZ()-z)<1.5f) return false; return true; }
  static boolean busy(){ IsoPlayer p=IsoPlayer.players[0]; if(p==null||IsoPlayer.numPlayers>1||!p.getCharacterActions().isEmpty()) return true; int x=Mouse.getXA(),y=Mouse.getYA(); List<UIElementInterface> l=UIManager.getUI();
    for(int i=0,n=l.size();i<n;i++) if(l.get(i) instanceof UIElement u&&u.visible&&x>=u.x&&y>=u.y&&x<=u.x+u.width&&y<=u.y+u.height&&u.table!=null&&"ISInventoryPage".equals(u.table.rawget("Type"))) return true; return false; }
  /** каждый OnTick: отложенная пометка; all — выключатель снят */
  static void flush(boolean all){ long t=System.nanoTime(); if(!all&&!(near&&t-last>=GAP||far&&(t-farLast>=QUIET||t-farAt>=LONG)||busy())) return; KahluaTable p=page(); go(t); if(p!=null) p.rawset("renderDirty",Boolean.TRUE); }
  static String stat(){ String s="окна вещей: пересборок "+now+", придержано рядом "+held+", далёких "+away; now=held=away=0; return s; }
}
