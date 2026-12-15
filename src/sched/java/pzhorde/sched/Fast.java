package pzhorde.sched;
import org.joml.Vector3f; import pzhorde.core.*;
import zombie.UpdateSchedulerSimulationLevel; import zombie.ai.*; import zombie.ai.states.*;
import zombie.characters.*; import zombie.characters.component.*; import zombie.characters.ecs.*; import zombie.core.raknet.UdpConnection; import zombie.iso.*; import zombie.vehicles.BaseVehicle;
/** Те же ответы, что у игры, но без поиска компонента в HashMap, без аллокации итератора и без точной проверки машин, которые далеко от линии взгляда. */
public final class Fast {
  static final int FAST=Switch.bit("fast");
  static boolean on(){ return (Switch.sched||Switch.perf||Switch.anim)&&(Switch.opt&FAST)!=0; }
  static Sched.S s(Object o){ return on()&&o instanceof IsoZombie z?Sched.s(Z.of(z)):null; }
  public static StateMachineComponent sm(IsoGameCharacter c){ Sched.S s=s(c); if(s==null) return c.getStateMachineComponent$orig();
    StateMachineComponent m=s.sm; try{ if(m!=null&&m.getECSOwnerEntity()==c) return m; }catch(Throwable t){ Err.off(t,"sched","getStateMachineComponent"); } return s.sm=c.getStateMachineComponent$orig(); }
  static NetworkZombieComponent net(Sched.S s,IsoZombie z){ try{ NetworkZombieComponent m=s.net; if(m!=null&&m.getECSOwnerEntity()==z) return m;
    return s.net=(NetworkZombieComponent)z.tryGetECSComponent(NetworkZombieComponent.class); }catch(Throwable t){ Err.off(t,"sched","сетевая часть"); return null; } }
  public static boolean remote(IsoGameCharacter c){ Sched.S s=s(c); NetworkZombieComponent n=s==null?null:net(s,(IsoZombie)c); return n==null?c.isRemote$orig():n.isRemote(); }
  public static boolean local(IsoGameCharacter c){ Sched.S s=s(c); NetworkZombieComponent n=s==null?null:net(s,(IsoZombie)c); return n==null?c.isLocal$orig():n.isLocal(); }
  public static UdpConnection owner(IsoZombie z){ Sched.S s=s(z); NetworkZombieComponent n=s==null?null:net(s,z); return n==null?z.getOwner$orig():n.getAuthOwner(); }
  public static NetworkZombieAI ai(IsoZombie z){ Sched.S s=s(z); NetworkZombieComponent n=s==null?null:net(s,z); return n==null?z.getNetworkCharacterAI$orig():n.getNetworkAI(); }
  /** Быстрый getECSComponent внутри separate(): избегает HashMap.get и getECSClass на каждой паре зомби */
  public static ECSComponent ecs(IsoMovingObject o,Class cls){
    if(cls==NetworkZombieComponent.class){ Sched.S s=s(o); if(s!=null){ NetworkZombieComponent n=net(s,(IsoZombie)o); if(n!=null) return n; } }
    else if(cls==StateMachineComponent.class && o instanceof IsoGameCharacter c){ StateMachineComponent m=sm(c); if(m!=null) return m; }
    return o.getECSComponent(cls);
  }
  /** Замена StateMachine.getMinimumSimulationLevel без аллокации ArrayList$Itr (убирает ~80% мусора ZGC) */
  public static UpdateSchedulerSimulationLevel minSimLevel(StateMachine sm){
    if(!on()) return sm.getMinimumSimulationLevel$orig();
    State cur=sm.getCurrent();
    if(cur==null) return UpdateSchedulerSimulationLevel.minimum();
    UpdateSchedulerSimulationLevel lv=cur.getMinimumSimulationLevel();
    int n=sm.getSubStateCount();
    for(int i=0;i<n;i++){
      State st=sm.getSubStateAt(i);
      if(st!=null) lv=lv.max(st.getMinimumSimulationLevel());
    }
    return lv;
  }
  /** Замена IsoZombie.isSolidForSeparate: один вызов getCurrentState() вместо 5 в цикле separate() */
  public static boolean solidForSeparate(IsoZombie z){
    if(!on()) return z.isSolidForSeparate$orig();
    State c=z.getCurrentState();
    if(c==FakeDeadZombieState.instance()||c==ZombieFallDownState.instance()||c==ZombieOnGroundState.instance()||c==ZombieGetUpState.instance()) return false;
    if(c==ZombieHitReactionState.instance()&&z.speedType!=1) return false;
    if(z.isSitAgainstWall()||z.isRagdoll()) return false;
    return z.current!=null&&z.solid&&!z.isOnFloor();
  }
  static final Vector3f a=new Vector3f(),b=new Vector3f(),c=new Vector3f();
  public static boolean vehicle(IsoZombie z,float x,float y,float h){ int r=-1; if(on()) try{ r=between(z,x,y,h); }catch(Throwable t){ Err.off(t,"sched","isVehicleBetween"); } return r<0?z.isVehicleBetween$orig(x,y,h):r==1; }
  // радиусы машин — раз в кадр (или когда машин стало больше/меньше): размеры берутся из описания модели и на ходу не меняются; место машины читаем каждый раз
  static BaseVehicle[] cv=new BaseVehicle[64]; static float[] cr=new float[64]; static int cn, cf=-1, cs; static boolean bad; static IsoCell cc;
  static void cars(){ IsoCell q=IsoWorld.instance.currentCell; var l=q.getVehicles(); int n=l.size(); if(cf==Frame.no&&cs==n&&cc==q) return; cf=-1; int k=0; bad=false; if(cv.length<n){ cv=new BaseVehicle[n*2]; cr=new float[n*2]; }
    for(BaseVehicle v:l){ if(v.script==null){ bad=true; continue; } float r=v.script.getExtents().length()*0.5f+v.script.getCenterOfMassOffset().length()*2+1; cv[k]=v; cr[k++]=r*r; }
    for(int i=k;i<cn;i++) cv[i]=null; cn=k; cs=n; cc=q; cf=Frame.no; }
  static void drop(){ java.util.Arrays.fill(cv,null); cn=0; cf=-1; cc=null; }
  /** 1 да, 0 нет, -1 пусть считает игра */
  private static int between(IsoZombie z,float x,float y,float h){
    cars(); if(bad) return -1; float dx=z.x-x,dy=z.y-y,l=dx*dx+dy*dy;
    for(int i=0;i<cn;i++){ BaseVehicle v=cv[i];
      float px=v.x-x,py=v.y-y,k=l>0?(px*dx+py*dy)/l:0; k=k<0?0:k>1?1:k; px-=k*dx; py-=k*dy; if(px*px+py*py>cr[i]) continue;
      a.set(x,y,h+0.1f); b.set(z.x,z.y,z.z+0.1f); if(v.getIntersectPoint(a,b,c)!=null) return 1; }
    return 0; }
}
