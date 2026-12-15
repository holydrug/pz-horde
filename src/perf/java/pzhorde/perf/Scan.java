package pzhorde.perf;
import java.util.*;
import pzhorde.core.*;
import se.krka.kahlua.vm.*;
import zombie.Lua.LuaManager;
import zombie.characters.IsoPlayer;
import zombie.inventory.InventoryItem;
import zombie.iso.*;
import zombie.iso.objects.IsoWorldInventoryObject;
/** Обходы клеток вокруг игрока в OnTick модов (раз в 30 и 60 тиков, все в одном кадре). В тик обхода Java смотрит те же клетки; если обход ничего бы не изменил, счётчик мода обнуляется, как сделал бы он сам, и обход не вызывается. Иначе, или если что-то непонятно, обход делает мод. */
class Scan {
  static int skipped,passed; private static final Scan NONE=new Scan(); private static LuaClosure[] c=new LuaClosure[0]; private static Scan[] s=new Scan[0];
  /** true = вызов обработчика не нужен */
  static boolean done(LuaClosure f,int n){
    if(n>=c.length){ c=Arrays.copyOf(c,n+64); s=Arrays.copyOf(s,n+64); }
    if(c[n]!=f){ Scan x=NONE; try{ x=bind(f); }catch(Throwable t){ Err.hit("perf","Scan.bind",t); } c[n]=f; s[n]=x; if(x!=NONE) Log.i("perf: обход клеток "+Events.src(f)+" — "+x.getClass().getSimpleName()); }
    Scan x=s[n]; if(x==NONE) return false; if(!x.due()) return false;
    if(!x.idle()){ passed++; note(); return false; } x.reset(); skipped++; note(); return true; }
  private static final IdentityHashMap<LuaClosure,Scan> min=new IdentityHashMap<>();
  /** то же для EveryOneMinute: счётчика нет, проверяется каждый вызов */
  static boolean minute(LuaClosure f){ Scan x=min.get(f); if(x==null){ x=NONE; try{ x=bind(f); }catch(Throwable t){ Err.hit("perf","Scan.bind",t); } if(min.size()>4000) min.clear(); min.put(f,x); } if(!(x instanceof Drain)) return false; if(!x.idle()){ passed++; return false; } skipped++; return true; }
  static { World.onExit("perf",Scan::clear); } private static void note(){ int n=skipped+passed; if(n==8||n%400==0) Log.i("perf: обходы клеток — без вызова мода "+skipped+", с вызовом "+passed); }
  static void clear(){ c=new LuaClosure[0]; s=new Scan[0]; min.clear(); }
  boolean due(){ return false; } boolean idle(){ return false; } void reset(){}

  private static Scan bind(LuaClosure f){ return switch(Long.toHexString(Events.hash(f.prototype))){
      case "fde8ed54cfc9bacc"->{ KahluaTable t=Filter.tab(f,0); LuaClosure q=fn(t.rawget("scan"),"93b9983d849fb8c9"); if(q==null) yield NONE; LuaClosure p=any(q,"ff1c03150700eada");
        yield p!=null&&"rt_orderpost_".equals(t.rawget("PREFIX"))&&t.rawget("DEG") instanceof KahluaTable d&&d.size()==4?new Post(t,q):NONE; }
      case "72ac8429fa4b0e9b"->{ KahluaTable t=Filter.tab(f,0); LuaClosure q=fn(t.rawget("scan"),"c0c10b6094509736"); if(q==null||fn(t.rawget("powered"),"763135eefcb09327")==null) yield NONE; LuaClosure m=any(q,"b15b1eb7667032a7"); if(m==null) yield NONE;
        KahluaTable sl=null; for(UpValue u:m.upvalues) if(u.getValue() instanceof KahluaTable k&&k.rawget("facingOf")!=null) sl=k; yield sl!=null&&fn(sl.rawget("facingOf"),FACING)!=null&&"rt_slotmachine_".equals(sl.rawget("SPRITE"))?new Slots(t,q):NONE; }
      case "1227ccc2168a4cf7"->{ LuaClosure q=fn(Filter.up(f,2),"d2366fc18ff630ee"); yield q!=null&&Filter.up(f,0) instanceof Double&&Filter.up(f,1) instanceof Double&&Filter.up(q,0) instanceof Double&&Filter.up(q,1) instanceof KahluaTable&&Filter.up(q,2) instanceof KahluaTable?new Glow(f,q):NONE; }
      case "dd78572f30e27b8a"->fn(Filter.up(f,3),"e3736ba164980828")!=null&&Filter.up(f,0) instanceof Double&&Filter.up(f,1) instanceof Double&&Filter.up(f,2) instanceof Double?new Locks(f):NONE;
      case "8c300c8a70bb8e1d"->{ KahluaTable d=null; Double r=null; boolean w=false; for(UpValue u:f.upvalues){ Object v=u.getValue(); if(v instanceof KahluaTable t) d=t; else if(v instanceof Double n) r=n; else w=fn(v,"f6dac4511d1b6e70")!=null; } yield d!=null&&r!=null&&w?new Drain(d,r.intValue()):NONE; }
      default->NONE; }; }
  private static final String FACING="4a6087f672a8f145";
  private static LuaClosure fn(Object o,String h){ return o instanceof LuaClosure q&&Long.toHexString(Events.hash(q.prototype)).equals(h)?q:null; }
  private static LuaClosure any(LuaClosure f,String h){ for(UpValue u:f.upvalues){ LuaClosure q=fn(u.getValue(),h); if(q!=null) return q; } return null; }
  static int num(KahluaTable t,String k){ return ((Double)t.rawget(k)).intValue(); }
  static int fl(float v){ return (int)Math.floor(v); }
  static IsoPlayer me(){ return IsoPlayer.getInstance(); }
  static IsoCell cell(){ return IsoWorld.instance.currentCell; }
  /** хвост имени тайла после приставки: 0..3 — да (1), число больше — нет (0), иначе -1: пусть решает мод */
  static int tail(String n,int from){ int l=n.length()-from; if(l<=0) return -1; for(int i=from;i<n.length();i++) if(n.charAt(i)<'0'||n.charAt(i)>'9') return -1; char a=n.charAt(from); return l==1?(a<='3'?1:0):a=='0'?-1:0; }
  static int has(IsoGridSquare q,String pre){ List<IsoObject> l=q.getObjects(); for(int i=0,n=l.size();i<n;i++){ IsoObject o=l.get(i); if(o==null||o.getSprite()==null) continue; String s=o.getSprite().getName(); if(s==null||!s.startsWith(pre)) continue; int r=tail(s,pre.length()); if(r!=0) return r; } return 0; }
  static String key(int x,int y,int z){ return x+","+y+","+z; }

  /** RadioTraders: лампы у столбов заказов */
  static final class Post extends Scan { final KahluaTable t; final LuaClosure q; Post(KahluaTable t,LuaClosure q){ this.t=t; this.q=q; }
    boolean due(){ return t.rawget("tick") instanceof Double n&&t.rawget("EVERY") instanceof Double e&&n+1>=e&&t.rawget("scan")==q; }
    void reset(){ t.rawset("tick",0.0); }
    boolean idle(){ IsoPlayer p=me(); IsoCell c=cell(); if(p==null||c==null||!(t.rawget("lamps") instanceof KahluaTable m)) return false;
      Object[] r=LuaManager.caller.pcall(LuaManager.thread,t.rawget("night"),new Object[0]); if(r.length<2||r[0]!=Boolean.TRUE) return false; if(r[1]!=Boolean.TRUE) return m.isEmpty();
      int x=fl(p.getX()),y=fl(p.getY()),z=fl(p.getZ()),R=num(t,"RANGE"),K=num(t,"KEEP");
      for(int i=x-R;i<=x+R;i++) for(int j=y-R;j<=y+R;j++){ IsoGridSquare s=c.getGridSquare(i,j,z); if(s==null) continue; int h=has(s,"rt_orderpost_"); if(h<0||h>0&&m.rawget(key(i,j,z))==null) return false; }
      if(!m.isEmpty()){ KahluaTableIterator it=m.iterator(); while(it.advance()){ if(!(it.getValue() instanceof KahluaTable l)) return false; int a=num(l,"x"),b=num(l,"y"); if(Math.abs(a-x)>K||Math.abs(b-y)>K) return false; IsoGridSquare s=c.getGridSquare(a,b,num(l,"z")); if(s!=null&&has(s,"rt_orderpost_")!=1) return false; } }
      return true; } }
  /** RadioTraders: свет и звук игровых автоматов */
  static final class Slots extends Scan { final KahluaTable t; final LuaClosure q; Slots(KahluaTable t,LuaClosure q){ this.t=t; this.q=q; }
    boolean due(){ return t.rawget("tick") instanceof Double n&&t.rawget("EVERY") instanceof Double e&&n+1>=e&&t.rawget("scan")==q; }
    void reset(){ t.rawset("tick",0.0); }
    boolean idle(){ IsoPlayer p=me(); IsoCell c=cell(); if(p==null||c==null||!(t.rawget("live") instanceof KahluaTable m)) return false;
      int x=fl(p.getX()),y=fl(p.getY()),z=fl(p.getZ()),R=num(t,"RANGE"),K=num(t,"KEEP");
      for(int i=x-R;i<=x+R;i++) for(int j=y-R;j<=y+R;j++){ IsoGridSquare s=c.getGridSquare(i,j,z); if(s==null) continue; int h=has(s,"rt_slotmachine_"); if(h<0||h>0&&s.haveElectricity()!=(m.rawget(key(i,j,z))!=null)) return false; }
      if(!m.isEmpty()){ KahluaTableIterator it=m.iterator(); while(it.advance()){ if(!(it.getValue() instanceof KahluaTable l)) return false; int a=num(l,"x"),b=num(l,"y"),d=num(l,"z"); if(Math.abs(a-x)>K||Math.abs(b-y)>K||d!=z) return false; IsoGridSquare s=c.getGridSquare(a,b,d); if(s==null||has(s,"rt_slotmachine_")!=1||!s.haveElectricity()) return false; } }
      return true; } }
  /** Authentic Z: светящиеся палочки на земле */
  static final class Glow extends Scan { final LuaClosure f,q; Glow(LuaClosure f,LuaClosure q){ this.f=f; this.q=q; }
    boolean due(){ return Filter.up(f,0) instanceof Double n&&Filter.up(f,1) instanceof Double e&&n+1>=e; }
    void reset(){ f.upvalues[0].setValue(0.0); }
    boolean idle(){ IsoPlayer p=me(); IsoCell c=cell(); if(p==null||c==null) return false; int x=fl(p.getX()),y=fl(p.getY()),z=fl(p.getZ()),R=((Double)Filter.up(q,0)).intValue(),lit=0; KahluaTable d=Filter.tab(q,1),g=Filter.tab(q,2);
      for(int i=x-R;i<=x+R;i++) for(int j=y-R;j<=y+R;j++){ IsoGridSquare s=c.getGridSquare(i,j,z); if(s==null) continue; List<IsoWorldInventoryObject> l=s.getWorldObjects();
        for(int k=0,n=l.size();k<n;k++){ IsoWorldInventoryObject o=l.get(k); InventoryItem it=o.getItem(); if(it==null||d.rawget(it.getType())==null) continue; boolean on=g.rawget(o)!=null; if(on!=it.getCurrentUsesFloat()>0) return false; if(on) lit++; } }
      return lit==g.size(); } }
  /** Authentic Z: расход палочек на земле */
  static final class Drain extends Scan { final KahluaTable d; final int R; Drain(KahluaTable d,int R){ this.d=d; this.R=R; }
    boolean idle(){ IsoPlayer p=IsoPlayer.players[0]; IsoCell c=cell(); if(p==null||c==null||IsoPlayer.numPlayers!=1) return false; int x=fl(p.getX()),y=fl(p.getY()),z=fl(p.getZ());
      for(int i=x-R;i<=x+R;i++) for(int j=y-R;j<=y+R;j++){ IsoGridSquare s=c.getGridSquare(i,j,z); if(s==null) continue; List<IsoWorldInventoryObject> l=s.getWorldObjects(); for(int k=0,n=l.size();k<n;k++){ InventoryItem it=l.get(k).getItem(); if(it!=null&&d.rawget(it.getType())!=null) return false; } }
      return true; } }
  /** Locksmith: пометка замков для подсказки */
  static final class Locks extends Scan { final LuaClosure f; Locks(LuaClosure f){ this.f=f; }
    boolean due(){ return Filter.up(f,0) instanceof Double n&&Filter.up(f,1) instanceof Double e&&n+1>=e; }
    void reset(){ f.upvalues[0].setValue(0.0); }
    boolean idle(){ KahluaTable L=Filter.glob("Locksmith"); if(L==null||!Filter.yes(L.rawget("configLoaded"))||!(L.rawget("config") instanceof KahluaTable g)) return false; if(!Filter.yes(g.rawget("Enabled"))||!Filter.yes(g.rawget("ShowLockTooltip"))) return true;
      IsoPlayer p=IsoPlayer.players[0]; IsoCell c=cell(); if(p==null||c==null) return false; IsoGridSquare a=p.getCurrentSquare(); if(a==null) return true; int x=a.getX(),y=a.getY(),z=a.getZ(),R=((Double)Filter.up(f,2)).intValue();
      for(int i=x-R;i<=x+R;i++) for(int j=y-R;j<=y+R;j++){ IsoGridSquare s=c.getGridSquare(i,j,z); if(s==null) continue; List<IsoObject> l=s.getObjects();
        for(int k=0,n=l.size();k<n;k++){ IsoObject o=l.get(k); if(o==null||!o.hasModData()||o.haveSpecialTooltip()) continue; KahluaTable m=o.getModData(); if(m.rawget("LG")!=null||m.rawget("LGBroken")!=null) return false; } }
      return true; } }
}
