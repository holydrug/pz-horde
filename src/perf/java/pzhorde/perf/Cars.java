package pzhorde.perf;
import java.util.IdentityHashMap;
import pzhorde.core.*;
import zombie.core.skinnedmodel.animation.*;
import zombie.vehicles.*;
/** Кости стоящих частей машин (двери, окна, капот): если после CALM полных расчётов подряд вход не менялся, расчёт идёт раз в REST кадров. Любое изменение — снова каждый кадр.
 * Дверь и её окно делят один AnimationPlayer, поэтому память своя у каждой пары «проигрыватель + часть», а очередь редкого расчёта общая у проигрывателя: его части считаются в одном кадре и в том же порядке. */
public final class Cars {
  static final int CALM=20,REST=30;
  /** только для стенда: -Dhorde.perf.carstat=1 */
  static final boolean STAT="1".equals(System.getProperty("horde.perf.carstat"));
  static final class C { BaseVehicle v; VehiclePart part; C more; long sig; int same,next,seen; }
  static final IdentityHashMap<AnimationPlayer,C> map=new IdentityHashMap<>(); static int born;
  static { World.onExit("perf",map::clear); }
  static C find(BaseVehicle v,AnimationPlayer p,VehiclePart part){ C h=map.get(p); if(h!=null&&h.v!=v) h=null; // проигрыватель из запаса достался другой машине
    for(C c=h;c!=null;c=c.more) if(c.part==part) return c;
    if(h==null&&map.size()>4000) map.clear(); C c=new C(); c.v=v; c.part=part; c.seen=Frame.no; c.next=h!=null?h.next:born++%REST; if(h!=null){ c.more=h.more; h.more=c; } else map.put(p,c); return c; }
  public static void update(BaseVehicle v,AnimationPlayer p,VehiclePart part){
    if(!Opt.on(Opt.CARS)||p==null||!p.isReady()){ v.updateAnimationPlayer$orig(p,part); return; }
    int why=0; try{ C c=find(v,p,part); if(Frame.no-c.seen>2){ c.same=0; why=1; } c.seen=Frame.no;
      long s=sig(p,part); if(s!=c.sig||s==0){ why=s==0?2:3; c.sig=s; c.same=0; } else if(c.same<CALM){ c.same++; if(why==0) why=4; } else if((Frame.no+c.next)%REST!=0){ if(STAT) stat(5,0,p); return; } else why=6;
    }catch(Throwable t){ Err.off(t,"perf","машины"); }
    if(!STAT){ v.updateAnimationPlayer$orig(p,part); return; }
    long t0=System.nanoTime(); v.updateAnimationPlayer$orig(p,part); stat(why,System.nanoTime()-t0,p); }
  static final String[] WHY={"ошибка","перерыв","дорожка играет","вход сменился","успокаивается","пропущено","редкий расчёт"}; static final long[] n=new long[7],ns=new long[7]; static int f0,tr; static long at;
  static void stat(int k,long d,AnimationPlayer p){ n[k]++; ns[k]+=d; tr=Math.max(tr,p.getMultiTrack().getTrackCount()); long now=System.nanoTime(); if(now-at<25_000_000_000L) return;
    int f=Math.max(1,Frame.no-f0); StringBuilder o=new StringBuilder("машины, за кадр:"); for(int i=0;i<7;i++){ if(n[i]>0) o.append(String.format(java.util.Locale.ROOT," %s %.1f шт %.3f мс;",WHY[i],n[i]/(double)f,ns[i]/1e6/f)); n[i]=ns[i]=0; }
    if(at!=0) Log.i(o+" дорожек не больше "+tr+", проигрывателей "+map.size()); at=now; f0=Frame.no; tr=0; }
  /** 0 = что-то движется */
  static long sig(AnimationPlayer p,VehiclePart part){ AnimationMultiTrack m=p.getMultiTrack(); int n=m.getTrackCount(); long h=n+1; var l=m.getTracks();
    for(int i=0;i<n;i++){ AnimationTrack t=l.get(i); if(t.isPlaying) return 0; h=h*31+System.identityHashCode(t); h=h*31+Float.floatToRawIntBits(t.getCurrentTimeValue()); h=h*31+Float.floatToRawIntBits(t.blendWeight); }
    if(part!=null){ VehicleDoor d=part.getDoor(); if(d!=null) h=h*31+(d.isOpen()?7:3); VehicleWindow w=part.getWindow(); if(w!=null) h=h*31+Float.floatToRawIntBits(w.getOpenDelta()); }
    h=h*31+System.identityHashCode(p.getSkinningData()); return h==0?1:h; }
}
