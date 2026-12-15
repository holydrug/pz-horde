package pzhorde.sched;
import java.util.ArrayList; import java.util.Arrays; import zombie.core.skinnedmodel.animation.AnimationPlayer;
import pzhorde.core.*;
import zombie.*; import zombie.Lua.LuaEventManager; import zombie.ai.State; import zombie.ai.states.*; import zombie.characters.*;
import zombie.core.Core; import zombie.core.PerformanceSettings; import zombie.core.math.PZMath; import zombie.core.skinnedmodel.ModelManager; import zombie.core.skinnedmodel.model.ModelInstance;
import zombie.iso.*; import zombie.iso.objects.*; import zombie.network.GameServer; import zombie.popman.NetworkZombieSimulator; import zombie.vehicles.*;
/** Кто из зомби считается в этом кадре и где его рисовать. Всё в игровом потоке, без выделения памяти. */
public final class Sched {
  /** личные данные sched о зомби (Z.s) */
  static final class S { zombie.characters.component.StateMachineComponent sm; zombie.characters.component.NetworkZombieComponent net; float ang=Float.NaN; int angF; int next, idx=-1, seen, moved, visAt; int losF=-99, mus, spotE; boolean losV, losR; int solF=-1, why; boolean sol; double t; float px,py,pz,ox,oy,oz,rx,ry,rz; boolean init,vis,swapped; float acc=Float.NaN,hx,hy; boolean sepd; IsoGridSquare vq; int vc,vF=-99; boolean vCould,vCan; float v; float dx,dy,ddx; }
  static S s(Z z){ Object o=z.s; if(o!=null) return (S)o; S n=new S(); z.s=n; return n; }
  // ---- состояние кадра ----
  static boolean on, scan; static int now; static double clock; static float dt=1; static float frameMs=16;
  static IsoZombie[] due=new IsoZombie[1024]; static int dueN, ranN; static int epoch=-1;
  static final int RING=64; static final int[] load=new int[RING];
  static final int BINS=512; static final int[] hAll=new int[BINS+1], hVis=new int[BINS+1];
  static long lastNs;
  static float lastZoom=-1f; static int zoomHold; static final float[] maxOffW=new float[4], maxOffH=new float[4];
  // ---- начало кадра ----
  static { World.onExit("sched",()->{ on=false; scan=false; clear(); restore(); lsRef=null; lsN=0; mkN=0; lastZoom=-1f; zoomHold=0; Arrays.fill(maxOffW,0); Arrays.fill(maxOffH,0); Fast.drop(); nobody(); }); }
  /** Прошлый кадр мог оборваться исключением до postupdate. Без сброса idx такие зомби считались бы стоящими в очереди и замерли бы навсегда. В обычном кадре очередь уже пуста. */
  static void clear(){ int c=0; for(int i=0;i<dueN;i++){ IsoZombie z=due[i]; due[i]=null; if(z!=null&&z.horde$ instanceof Z d&&d.s instanceof S s){ s.idx=-1; c++; } } dueN=0; if(c>0&&lost++<5) Log.i("sched: прошлый кадр оборвался, в очереди осталось "+c+", возвращены"); }
  static int lost;
  /** -Dhorde.sched.fault=N: каждые N кадров бросать исключение посреди расчёта, будто упала сама игра */
  static final int FAULT=Integer.getInteger("horde.sched.fault",0);
  public static void start(MovingObjectUpdateScheduler m){
    on=false; scan=false; now=Frame.no; clear(); restore(); if(GameServer.server) return;
    if((Switch.sched||Switch.anim)&&zombie.debug.DebugOptions.instance.threadAnimation.getValue()){ Throwable t=new IllegalStateException("включён Threading.Animation, а sched и anim рассчитаны на игровой поток"); Err.off(t,"sched","start"); Err.off(t,"anim","start"); }
    long n=System.nanoTime(); float ms=(n-lastNs)/1e6f; lastNs=n; if(ms>0&&ms<1000) frameMs+=(ms-frameMs)*0.1f;
    GameTime g=GameTime.instance; dt=Math.max(1e-4f,g.multiplier*g.fpsMultiplier); clock+=dt;
    IsoCell cell=IsoWorld.instance.currentCell; if(cell==null) return; ArrayList<IsoZombie> l=cell.getZombieList(); Frame.zombies=l.size();
    scan=Switch.sched||Switch.render||Switch.anim; if(Diag.ON){ Diag.frame(l); Why.frame(l); } if(!scan){ Frame.visible=0; return; }
    on=Switch.sched&&l.size()>Cfg.crowd; Tune.frame(frameMs); if(on) try{ bodies(cell); }catch(Throwable t){ bodyN=0; Err.off(t,"sched","касания"); on=false; }
    try{ scan(l); }catch(Throwable t){ boolean was=Switch.sched; on=false; scan=false; Err.off(t,"sched","обход"); if(!was){ Err.off(t,"render","обход"); Err.off(t,"anim","обход"); } } // обход общий: упал и без sched — выключаем остальных
  }
  static final int HZL=Switch.bit("hzlow"), POSE=Switch.bit("pose"), GLIDE=Switch.bit("glide");
  /** частоты поз в секунду: первые 100, до 350-го, остальные; -Dhorde.hz=15,10,5 */
  static final float[] HZ={15,10,5}, LOW={12,8,4}; // LOW — выключатель hzlow
  static { try{ String[] q=System.getProperty("horde.hz","").split(","); if(q.length==3) for(int i=0;i<3;i++) HZ[i]=Math.max(1f,Float.parseFloat(q[i].trim())); }catch(RuntimeException e){ Log.i("horde.hz: "+e); } }
  /** период обновления видимого зомби с ОТРИЦАТЕЛЬНОЙ обратной связью:
   *  при росте нагрузки (Tune.load > 1) период РАСТЁТ, а не сжимается к 1 (убирает петлю смерти). */
  static int posePeriod(float baseHz, int rv, int seed){
    float effHz=Math.max(2.5f, baseHz/Tune.load);
    int minP=rv<80?2:rv<220?3:4;
    float p=60f/effHz; // привязано к номинальным 60 Гц, а не к раздутому frameMs
    int b=Math.max(minP,(int)p);
    return b+((seed*0x9E3779B9>>>16)<(p-b)*65536f?1:0);
  }
  static int bin(float d2){ int b=(int)(Math.sqrt(d2)*4); return b<BINS?b:BINS; }
  static void scan(ArrayList<IsoZombie> l){
    int n=l.size(); if(due.length<n+64) due=new IsoZombie[n*2];
    IsoPlayer[] pl=IsoPlayer.players; int np=IsoPlayer.numPlayers; java.util.Arrays.fill(hAll,0); java.util.Arrays.fill(hVis,0); int vis=0;
    Core core=Core.getInstance();
    float curZoom=core.getZoom(0);
    if(lastZoom>0&&Math.abs(curZoom-lastZoom)>1e-3f) zoomHold=4;
    else if(zoomHold>0) zoomHold--;
    lastZoom=curZoom;
    for(int p=0;p<np&&p<4;p++){
      float ow=core.getOffscreenWidth(p), oh=core.getOffscreenHeight(p);
      if(zoomHold==0){ maxOffW[p]=ow; maxOffH[p]=oh; }
      else { if(ow>maxOffW[p]) maxOffW[p]=ow; if(oh>maxOffH[p]) maxOffH[p]=oh; }
    }
    for(int i=0;i<n;i++){ IsoZombie z=l.get(i); Z d=Z.of(z); S s=s(d); float best=1e9f; boolean scr=false,seen=false; float x=z.x,y=z.y,zz=z.z;
      for(int p=0;p<np;p++){ IsoPlayer pp=pl[p]; if(pp==null) continue; float a=x-pp.x,b=y-pp.y,c=(zz-pp.z)*3,q=a*a+b*b+c*c; if(q<best)best=q;
        if(seen||z.current==null) continue;
        // При смене зума getScreenProperX/Y ещё в координатах прошлого кадра: держим широкое окно, чтобы не сбросить видимых зомби в Z.NONE и не сбить им модели
        boolean inScr;
        if(zoomHold>0&&q<1600f){ inScr=true; }
        else {
          float sx=z.getScreenProperX(p),sy=z.getScreenProperY(p);
          float wMax=p<4&&zoomHold>0?maxOffW[p]:core.getOffscreenWidth(p);
          float hMax=p<4&&zoomHold>0?maxOffH[p]:core.getOffscreenHeight(p);
          inScr=sx>=-160&&sy>=-160&&sx<=wMax+160&&sy<=hMax+160;
        }
        if(!inScr) continue; scr=true;
        if(z.getAlpha(p)!=0&&z.legsSprite.def.alpha!=0||z.current.isCouldSee(p)||z.couldSeeHeadSquare(pp)) seen=true; }
      d.dist2=best; d.onScreen=scr; s.vis=seen; if(seen) s.visAt=now; int b=bin(best); hAll[b]++; if(seen){ hVis[b]++; vis++; } }
    Frame.visible=vis; if(!Switch.render){ Metrics.models3d=vis; Metrics.impostors=0; } int a=0,v=0; for(int b=0;b<=BINS;b++){ int c=hAll[b]; hAll[b]=a; a+=c; c=hVis[b]; hVis[b]=v; v+=c; }
    // Единый контракт d.draw между Sched, Anim/Bones и render/Crowd (с гистерезисом)
    float zoom=core.getZoom(0);
    int zFull=zoom>1.55f?36:zoom>1.05f?56:72;
    int full=Math.min(Cfg.full,zFull), keep=full+Math.max(12,full/4);
    boolean rend=Switch.render; int near=Cfg.near;
    int soft=(int)Tune.max; float want=0;
    boolean pose=on&&(Switch.opt&POSE)!=0; float[] hz=(Switch.opt&HZL)!=0?LOW:HZ;
    for(int i=0;i<n;i++){ IsoZombie z=l.get(i); Z d=(Z)z.horde$; S s=(S)d.s; int b=bin(d.dist2); int rank=hAll[b]++; int rv=s.vis?hVis[b]++:hVis[BINS]; d.rank=rank;
      int w=s.why=why(z,d); boolean f=w>0&&w<11; d.forced=f; // модель сверх предела: в руках, горит, схвачен, подсвечен, вплотную, бьёт
      d.draw=!d.onScreen?Z.NONE:!rend||rv<full||(d.draw==Z.MODEL&&rv<keep)||(w>0&&(w<=8||rv<full*2))?Z.MODEL:Z.IMPOSTOR;
      int cp=99;
      if(pose&&s.vis&&d.onScreen){
        float bh=hz[rv<100?0:rv<350?1:2];
        d.hz=Math.max(2.5f,bh/Tune.load);
        cp=posePeriod(bh,rv,z.getID()*31+d.lastFrame);
      } else d.hz=0;
      if(!on){ d.period=1; continue; } // остальное заполнит add() по решению игры
      int p=(f||rank<near)?1:(cp<99?table(s,cp):period(z,d,s,rank)); int last=d.lastFrame;
      if(s.seen!=now-1||last==0){ s.init=false; d.lastFrame=last=now-1; s.next=now+(p==1?0:z.getID()%p); s.t=clock-dt; if(s.next>now) load[s.next&RING-1]++; }
      else if(last+p<s.next){ load[s.next&RING-1]--; s.next=last+p; if(s.next>now) load[s.next&RING-1]++; }
      s.seen=now; d.period=p; want+=1f/p;
      boolean go=(p==1)||(now>=s.next);
      // Жёсткий бюджет soft (нельзя обойти через pose): анти-голодание только после max(p*3, 24) кадров
      if(go&&p>1){
        int starveLim=Math.max(p*3,24);
        if(soft<=0&&(now-last)<starveLim) go=false;
        else soft--;
      }
      d.due=go; }
    load[now&RING-1]=0; float k=want/Math.max(1f,Tune.max); stretch*=k>1.1f?1.1f:k<0.95f?0.95f:k; float top=Tune.far?4f:6f; stretch=stretch<1?1:stretch>top?top:stretch;
  }
  /** во сколько раз растянуты периоды не ближних зомби, чтобы расчётов за кадр было не больше Tune.max при любом виде и FPS */
  static float stretch=1;
  static final String[] WHY={"-","машина","в руках","горит","схвачен","вплотную","подсвечен","бьёт машину","бьёт игрока","бьёт другого","падает/мёртв","удар/падение"};
  /** почему зомби нельзя считать реже (1..10); 11 — считать реже можно, но рисовать лучше настоящей моделью */
  static int why(IsoZombie z,Z d){
    if(z.vehicle4testCollision!=null) return 1; if(z.getPrimaryHandItem()!=null) return 2; if(z.isOnFire()) return 3; if(z.isBeingGrappled()||z.isReanimatedForGrappleOnly()) return 4;
    if(d.dist2<1.5f&&d.rank<Tune.touch) return 5; if(z.isHighlighted()||z.isOutlineHighlight()) return 6; // ближе 1,2 клетки — только такие могут укусить
    State c=z.getCurrentState(); boolean at=c==AttackState.instance(); if(c==AttackVehicleState.instance()||c==FakeDeadAttackState.instance()) return 7;
    if(at){ if(!(z.target instanceof IsoPlayer)) return 9; if(d.dist2<4&&d.rank<120) return 8; }
    int q=z.getMinimumSimulationLevel().getFrameMod(); if(q==1) return 10;
    // минимум игры (1/2) рассчитан на её 1/16 вдали; здесь шаг ограничен ещё и временем, поэтому рывку и толчку хватает 1/4, а вне кадра 1/8
    boolean hit=c==ZombieHitReactionState.instance()||c==StaggerBackState.instance()||c==ZombieFallDownState.instance();
    if(q==2&&(c==LungeState.instance()||c==BumpedState.instance()||at&&d.rank>=120)) q=d.onScreen?4:8;
    ((S)d.s).moved=q; return hit?11:0;
  }
  static int period(IsoZombie z,Z d,S s,int rank){
    int p; boolean far=Tune.far;
    if(s.vis){ p=rank<Tune.r2?2:rank<Tune.r4?4:!far||rank<Tune.r8?8:16; }
    else if(far&&d.onScreen&&rank>=Tune.r4){ p=16; } else if(d.onScreen){ p=8; } else { p=d.dist2<1600?8:16; }
    int min=s.moved; if(min<p) p=min; // состояние зомби не разрешает реже (атака, рывок, падение)
    float st=Math.max(stretch,Tune.load);
    if(st>1.05f) p=Math.min(s.vis&&!far?16:24,(int)(p*st+(z.getID()&7)*0.125f));
    float lim=st>2.0f?0.95f:0.75f; while(p>2&&s.v*p>lim) p>>=1; // быстрый зомби не проскакивает клетку, но не сжимает период до 1
    return p<1?1:p;
  }
  /** видимый зомби: по таблице частот с защитой от проскока клетки, но не ниже 2 (если не forced) */
  static int table(S s,int p){ if(s.moved<p) p=s.moved; while(p>2&&s.v*p>0.75f) p>>=1; return p<2?2:p; }
  // ---- планировщик игры ----
  public static UpdateSchedulerSimulationLevel level(MovingObjectUpdateScheduler m,IsoMovingObject o,float fps){
    return on&&o instanceof IsoZombie?UpdateSchedulerSimulationLevel.FULL:m.getUpdateSchedulerSimulationLevelForObject$orig(o,fps); }
  /** true — зомби берём себе, в список игры не попадает */
  public static boolean add(MovingObjectUpdateSchedulerUpdateBucket b,IsoMovingObject o){
    if(!scan||!(o instanceof IsoZombie z)) return false; Z d=Z.of(z);
    if(!on){ d.period=b.frameMod; d.due=(int)MovingObjectUpdateScheduler.instance.frameCounter%b.frameMod==z.getID()%b.frameMod; if(d.due) d.lastFrame=now; S s=s(d); s.init=false; d.sx=z.x; d.sy=z.y; d.sz=z.z; return false; }
    S s=s(d); if(s.seen!=now){ if(s.seen!=now-1){ s.t=clock-dt; d.lastFrame=now-1; } s.seen=now; d.due=true; d.period=1; d.forced=true; } // есть в мире, но не в списке зомби
    if(d.due&&s.idx<0){ if(dueN==due.length) due=java.util.Arrays.copyOf(due,dueN*2); s.idx=dueN; due[dueN++]=z; } return true; }
  public static void removed(MovingObjectUpdateScheduler m,IsoMovingObject o){ if(o instanceof IsoZombie z&&z.horde$ instanceof Z d&&d.s instanceof S s&&s.idx>=0){ if(s.idx<dueN&&due[s.idx]==z) due[s.idx]=null; s.idx=-1; } }
  static float mult(S s){ float k=(float)((clock-s.t)/dt); return k<1?1:k>32?32:k; }
  static final UpdateSchedulerSimulationLevel[] LV=UpdateSchedulerSimulationLevel.allValues();
  static UpdateSchedulerSimulationLevel lv(int p){ for(UpdateSchedulerSimulationLevel l:LV) if(l.getFrameMod()==Integer.highestOneBit(p)) return l; return UpdateSchedulerSimulationLevel.FULL; }
  public static void update(MovingObjectUpdateSchedulerUpdateBucket b,int frame){
    if(!on||b.frameMod!=2) return; GameTime g=GameTime.instance; float old=g.perObjectMultiplier; int step=1000/Math.max(1,PerformanceSettings.getLockFPS()); ranN=dueN; if(CMP) cmp();
    try{
    for(int i=0;i<dueN;i++){ IsoZombie z=due[i]; if(z==null||VirtualZombieManager.instance.isReused(z)) continue;
      try{ Z d=Z.of(z); S s=s(d); g.perObjectMultiplier=mult(s); int k=now-d.lastFrame-1;
        if(k>0){ if(z.thumpTimer>0) z.thumpTimer=Math.max(1,z.thumpTimer-k); if(z.spotSoundDelay>0) z.spotSoundDelay=Math.max(1,z.spotSoundDelay-k); z.lastRemoteUpdate=(short)Math.min(30000,z.lastRemoteUpdate+k*step); }
        z.setCurrentSimulationLevel(lv(d.period)); z.preupdate(); z.frameStep(); z.update();
      }catch(Throwable t){ Err.hit("sched","update",t); } }
    }finally{ g.perObjectMultiplier=old; } if(FAULT>0&&now%FAULT==0) throw new Err.Fault("проверка: сбой кадра по заказу"); }
  public static void postupdate(MovingObjectUpdateSchedulerUpdateBucket b,int frame){
    if(b.frameMod!=2||!scan) return; if(!on) return; GameTime g=GameTime.instance; float old=g.perObjectMultiplier;
    try{ for(int i=0;i<dueN;i++){ IsoZombie z=due[i]; if(z==null) continue; Z d=Z.of(z); S s=s(d); s.idx=-1; due[i]=null; if(VirtualZombieManager.instance.isReused(z)) continue;
      try{ g.perObjectMultiplier=mult(s); int k=now-d.lastFrame; if(k>1) z.timeSinceZombieAttack+=k-1; float x=z.x,y=z.y; z.postupdate();
        x-=z.x; y-=z.y; float v=(float)Math.sqrt(x*x+y*y)/Math.max(1,k); s.v=v>s.v?v:s.v*0.8f+v*0.2f;
      }catch(Throwable t){ Err.hit("sched","postupdate",t); }
      plan(d,s); }
    }finally{ g.perObjectMultiplier=old; }
    try{ smooth(); }catch(Throwable t){ Err.off(t,"sched","сглаживание"); } }
  static final int GIBS=Switch.bit("gibs");
  /** Ошмётки: игра на каждый дважды за кадр проходит полную проверку стен и ещё дважды ищет клетку. Если впереди ничего нет (одна проверка той же функцией игры), двигаем напрямую; при стене, толчке или краю мира — путь игры. */
  public static boolean gib(IsoPhysicsObject o){
    if(!on||(Switch.opt&GIBS)==0||o.getClass()!=zombie.iso.objects.IsoZombieGiblets.class) return false; IsoGridSquare a=o.getCurrentSquare(); if(a==null||o.isDestroyed()||o.getImpulsex()!=0||o.getImpulsey()!=0) return false;
    float nx=o.getNextX(),ny=o.getNextY(),dx=nx-o.getX(),dy=ny-o.getY(); if(!(dx*dx+dy*dy<=1)) return false;
    IsoGridSquare b=o.getCell().getGridSquare(PZMath.fastfloor(nx),PZMath.fastfloor(ny),PZMath.fastfloor(o.getZ())); if(b==null) return false;
    if(o.isCollidable()){ IsoGridSquare c=b; if(b==a&&(nx!=o.getLastX()||ny!=o.getLastY())){ c=o.getFeelerTile(0.5f); if(c==null) c=b; } if(c!=a&&a.testCollideAdjacent(o,c.x-a.x,c.y-a.y,c.z-a.z)) return false; }
    o.setCollidedThisFrame(false); o.setCollidedN(false); o.setCollidedS(false); o.setCollidedW(false); o.setCollidedE(false); o.setCollidedWithDoor(false); o.setCollidedObject(null);
    o.last=a; o.setX(nx); o.setY(ny); o.setCurrent(b); o.snapZToCurrentSquare(); o.setMovingSquare(b); o.square=b; o.setFirstUpdate(false); return true; }
  /** следующий расчёт: в наименее занятый кадр рядом с нужным */
  static void plan(Z d,S s){ int p=d.period; d.lastFrame=now; s.t=clock; int best=now+p; if(p>1){ int lo=p<4?best:now+p-p/4; int m=load[best&RING-1]-2; for(int f=best-1;f>=lo;f--) if(load[f&RING-1]<m){ m=load[f&RING-1]; best=f; } load[best&RING-1]++; } s.next=best; }
  // ---- плавная позиция ----
  static void smooth(){ boolean glide=(Switch.opt&GLIDE)!=0; float jump=0.12f*Math.max(1f,frameMs/16.7f); ArrayList<IsoZombie> l=IsoWorld.instance.currentCell.getZombieList();
    for(int i=0,n=l.size();i<n;i++){ IsoZombie z=l.get(i); Z d=Z.of(z); S s=s(d); float x=z.x,y=z.y,h=z.z;
      if(!d.due&&z.target instanceof IsoPlayer p) p.getStats().numChasingZombies++; // игра считает их по одному за кадр
      if(!s.init||!d.onScreen||Math.abs(h-d.sz)>0.6f||Math.abs(x-d.sx)>2||Math.abs(y-d.sy)>2){ d.sx=x; d.sy=y; d.sz=h; s.ox=s.oy=s.oz=0; s.init=true; }
      else if(d.period==1){ if(s.px==1){ s.ox*=0.88f; s.oy*=0.88f; s.oz*=0.88f; } else if(glide){ s.ox=(d.sx-x)*0.88f; s.oy=(d.sy-y)*0.88f; s.oz=(d.sz-h)*0.88f; } // шаг, накопленный за редкие расчёты, доезжает, а не прыгает
          else { s.ox=(d.sx-s.rx)*0.88f; s.oy=(d.sy-s.ry)*0.88f; s.oz=(d.sz-s.rz)*0.88f; }
        if(glide&&s.px==1){ float a=x-s.rx,b=y-s.ry; if(a*a+b*b>jump*jump){ s.ox-=a*0.88f; s.oy-=b*0.88f; } } // поправка сервера или толчок
        if(s.ox*s.ox+s.oy*s.oy+s.oz*s.oz<1e-6f) s.ox=s.oy=s.oz=0; d.sx=x+s.ox; d.sy=y+s.oy; d.sz=h+s.oz; }
      else { int r=s.next-now; float k=r<=1?1:1f/r; d.sx+=(x-d.sx)*k; d.sy+=(y-d.sy)*k; d.sz+=(h-d.sz)*k; }
      s.px=d.period; s.rx=x; s.ry=y; s.rz=h; } }
  // ---- отрисовка по плавной позиции: на время рисования мира подменяем x,y,z ----
  static IsoZombie[] sw=new IsoZombie[1024]; static float[] sv=new float[3072]; static int swN;
  static AnimationPlayer[] aw=new AnimationPlayer[1024]; static float[] av=new float[2048]; static int awN;
  static float wrap(float a){ while(a>3.1415927f) a-=6.2831855f; while(a<-3.1415927f) a+=6.2831855f; return a; }
  /** поворот, как и позиция, доезжает до расчётного к следующему расчёту */
  static void turn(Z d,S s,AnimationPlayer p){ float a=p.angle; boolean gl=(Switch.opt&GLIDE)!=0; if(gl&&d.period==1&&now-s.angF<=3&&!Float.isNaN(s.ang)&&!Float.isNaN(a)){ if(s.angF!=now){ s.angF=now; float f=wrap(a-s.ang); s.ang=Math.abs(f)>0.3f?wrap(s.ang+f*0.3f):a; } }
    else if(Float.isNaN(s.ang)||now-s.angF>3||d.period==1||Float.isNaN(a)){ s.ang=a; s.angF=now; return; }
    if(s.angF!=now){ s.angF=now; int q=s.next-now; float df=wrap(a-s.ang); s.ang=q<=1||!gl&&Math.abs(df)>2.6f?a:wrap(s.ang+df/q); }
    if(s.ang==a) return; if(awN==aw.length){ aw=Arrays.copyOf(aw,awN*2); av=Arrays.copyOf(av,awN*4); }
    aw[awN]=p; av[awN*2]=a; av[awN*2+1]=s.ang; awN++; p.angle=s.ang; }
  public static void renderBegin(Object cell){ if(!on) return; restore(); ArrayList<IsoZombie> l=IsoWorld.instance.currentCell.getZombieList(); int n=l.size(); if(sw.length<n){ sw=new IsoZombie[n*2]; sv=new float[n*6]; }
    for(int i=0;i<n;i++){ IsoZombie z=l.get(i); if(!(z.horde$ instanceof Z d)||!d.onScreen||d.s==null||!((S)d.s).init) continue; if(z.hasAnimationPlayer()&&z.getAnimationPlayer().isReady()) turn(d,(S)d.s,z.getAnimationPlayer()); if(d.sx==z.x&&d.sy==z.y&&d.sz==z.z) continue;
      sw[swN]=z; sv[swN*3]=z.x; sv[swN*3+1]=z.y; sv[swN*3+2]=z.z; swN++; z.x=d.sx; z.y=d.sy; z.z=d.sz; } if(Diag.ON) Diag.drawn(l); }
  public static void renderEnd(Object cell){ if(Diag.ON&&!on) Diag.drawn(IsoWorld.instance.currentCell.getZombieList()); if(Smooth.ON) Smooth.frame(); restore(); }
  static void restore(){ for(int i=0;i<awN;i++){ if(aw[i].angle==av[i*2+1]) aw[i].angle=av[i*2]; aw[i]=null; } awN=0; for(int i=0;i<swN;i++){ IsoZombie z=sw[i]; sw[i]=null; if(z.horde$ instanceof Z d){ if(z.x==d.sx) z.x=sv[i*3]; if(z.y==d.sy) z.y=sv[i*3+1]; if(z.z==d.sz) z.z=sv[i*3+2]; } else { z.x=sv[i*3]; z.y=sv[i*3+1]; z.z=sv[i*3+2]; } } swN=0; }
  // ---- заметил ли зомби игрока: проверка в кадре расчёта, вероятность в игре зависит от шага времени, поэтому шаг = прошедшее время ----
  public static void spot(IsoPlayer p,IsoMovingObject c){
    if(!on||!(c instanceof IsoZombie z)||!(z.horde$ instanceof Z d)||d.s==null||d.period==1&&now-d.lastFrame<=1){ p.TestZombieSpotPlayer$orig(c); return; }
    if(d.due){ GameTime g=GameTime.instance; float old=g.perObjectMultiplier,k=mult((S)d.s),a=z.targetSeenTime; g.perObjectMultiplier=k; try{ p.TestZombieSpotPlayer$orig(c); }finally{ g.perObjectMultiplier=old; } if(z.targetSeenTime>a) z.targetSeenTime=a+(z.targetSeenTime-a)*k; }
    else { float q=c.DistTo(p); if(q<p.closestZombie&&!c.isOnFloor()) p.closestZombie=q; } }
  // ---- что видит игрок: игра каждый кадр проверяет всех; здесь — тех, кто считается сейчас, ближних и раз в ~60 мс остальных ----
  static java.util.Stack<IsoMovingObject> lsRef; static int lsN, lsE;
  public static void los(IsoPlayer p){
    if(!on||p.remote||p.playerIndex!=0||p.getClass()!=IsoPlayer.class||p.isSeeEveryone()||p.isAsleep()||p.getCurrentSquare()==null){ p.updateLOS$orig(); return; }
    try{ look(p); }catch(Throwable t){ Err.off(t,"sched","updateLOS"); } } // часть зомби уже проверена: повторять в этом кадре нельзя, со следующего смотрит игра
  private static void look(IsoPlayer p){
    Stats st=p.stats; p.spottedList.clear(); st.numVisibleZombies=0; st.setLastNumberChasingZombies(st.numChasingZombies); st.numChasingZombies=0;
    st.musicZombiesTargetingDistantNotMoving=st.musicZombiesTargetingNearbyNotMoving=st.musicZombiesTargetingDistantMoving=st.musicZombiesTargetingNearbyMoving=st.musicZombiesVisible=0; p.numSurvivorsInVicinity=0;
    if(p.lastSpotted!=lsRef||p.lastSpotted.size()!=lsN){ lsRef=p.lastSpotted; lsN=lsRef.size(); lsE++; for(int i=0;i<lsN;i++) if(lsRef.get(i) instanceof IsoZombie z) s(Z.of(z)).spotE=lsE; }
    IsoGridSquare ps=p.getCurrentSquare(); float lx=p.x,ly=p.y,lz=p.z; int vclose=0,spotted=0, every=Math.max(1,Math.min(8,(int)(60/Math.max(1f,frameMs)))); float range=p.getDetectionRange(); int light=LightingJNI.getUpdateCounter(0); boolean hide=zombie.network.ServerOptions.getInstance().hidePlayersBehindYou.getValue(), client=zombie.network.GameClient.client;
    for(IsoMovingObject o:p.getCell().getObjectList()){
      if(!(o instanceof IsoZombie z)||z.isReanimatedForGrappleOnly()||z.isInvisible()){ vclose+=other(p,o,ps,range,hide,client); continue; }
      IsoGridSquare q=z.getCurrentSquare(); if(q==null) continue; Z d=Z.of(z); S s=s(d); float dx=z.x-lx,dy=z.y-ly,d2=dx*dx+dy*dy; boolean fresh=d.due||d2<9||now-s.losF>=(d2<144?every:Math.max(5,every))||s.losF>now||!s.losV&&now-s.losF>1&&sees(s,q,light,every).vCan;
      if(fresh){ s.losF=now; float dist=(float)Math.sqrt(d2); sees(s,q,light,every); boolean could=s.vCould||z.couldSeeHeadSquare(p), can=s.vCan||z.canSeeHeadSquare(p), was=s.losV; s.losV=false;
        if(d.period>1||!d.due) z.updateSeenVisibility(0); // игра обновляет признак только в расчёте зомби: у редко считаемых он отставал, и видимый зомби оставался прозрачным
        if(!can&&!(dist<range&&could)){ z.setTargetAlpha(0,0); if(could) p.TestZombieSpotPlayer(z); }
        else { p.TestZombieSpotPlayer(z); if(z.isVisibleToPlayer[0]){ s.losV=true; s.losR=d2<49&&!z.ghost&&!z.isFakeDead()&&q.getRoom()==ps.getRoom(); z.setTargetAlpha(0,1);
          int m=0; if(!z.isSceneCulled()){ m=1; if(z.target==p){ State c=z.getCurrentState(); boolean far=p.DistToProper(z)>=10; m=c==WalkTowardState.instance()||c==LungeState.instance()||c==PathFindState.instance()?far?4:5:far?2:3; } } s.mus=m;
          if(!was&&!d.due&&s.next>now+1&&z.getAlpha(0)<0.5f){ load[s.next&RING-1]--; s.next=now+1; load[s.next&RING-1]++; } } } // только что показался: проявляем сразу, не дожидаясь очереди
      } else if(d2<p.closestZombie*p.closestZombie&&!z.isOnFloor()) p.closestZombie=(float)Math.sqrt(d2);
      if(s.losV){ p.lastSeenZombieTime=0; if(s.losR&&z.z>=lz-1&&d2<49){ p.ticksSinceSeenZombie=0; st.numVisibleZombies++; } if(d2<9) vclose++;
        switch(s.mus){ case 0: break; case 5: st.musicZombiesTargetingNearbyMoving++; st.musicZombiesVisible++; break; case 4: st.musicZombiesTargetingDistantMoving++; st.musicZombiesVisible++; break; case 3: st.musicZombiesTargetingNearbyNotMoving++; st.musicZombiesVisible++; break; case 2: st.musicZombiesTargetingDistantNotMoving++; st.musicZombiesVisible++; break; default: st.musicZombiesVisible++; }
        p.spottedList.add(z); spotted++; float md=st.numVisibleZombies>4?7:4;
        if(d2<md*md&&PZMath.fastfloor(z.z)==PZMath.fastfloor(lz)){ if(!p.isGhostMode()&&!client){ GameTime.instance.setMultiplier(1); zombie.ui.UIManager.getSpeedControls().SetCurrentGameSpeed(1); } if(s.spotE!=lsE) st.numVisibleZombies+=2; } }
      // игра проявляет зомби только в его расчёте; между расчётами шагаем сами тем же шагом, поэтому ни период, ни очередь видимого не держат прозрачным
      if(s.losV&&!d.due&&z.getAlpha(0)<z.getTargetAlpha(0)) z.updateAlpha(0);
      if(d2<4&&z.getTargetAlpha(0)==1) z.setAlpha(0,1); }
    if(p.isAlive()&&vclose>0&&st.lastVeryCloseZombies==0&&st.numVisibleZombies>0&&st.lastNumVisibleZombies==0&&p.timeSinceLastStab>=600){ p.timeSinceLastStab=0; long h=p.getEmitter().playSoundImpl("ZombieSurprisedPlayer",null); p.getEmitter().setVolume(h,Core.getInstance().getOptionJumpScareVolume()/10f); }
    if(st.numVisibleZombies>0) p.timeSinceLastStab=0; if(p.timeSinceLastStab<600) p.timeSinceLastStab+=GameTime.getInstance().getThirtyFPSMultiplier();
    java.util.Stack<IsoMovingObject> a=p.spottedList, b=p.lastSpotted;
    for(int i=0,n=a.size();i<n;i++){ IsoMovingObject o=a.get(i); if(o instanceof IsoZombie z&&z.horde$ instanceof Z d&&d.s instanceof S s){ if(s.spotE!=lsE){ s.spotE=lsE; b.add(z); } } else if(!b.contains(o)) b.add(o); }
    if(p.clearSpottedTimer<=0&&spotted==0){ b.clear(); lsE++; p.clearSpottedTimer=1000; } else p.clearSpottedTimer--;
    lsN=b.size(); st.lastNumVisibleZombies=st.numVisibleZombies; st.lastVeryCloseZombies=vclose; }
  /** видимость клетки меняется, только когда игра приняла новый расчёт света (счётчик растёт и от поворота игрока) или зомби перешёл в другую клетку; раз в ~60 мс спрашиваем в любом случае */
  static S sees(S s,IsoGridSquare q,int light,int every){ if(CMP) visAsk++; if((Switch.opt&SEE)!=0&&s.vq==q&&s.vc==light&&now-s.vF<every&&now>=s.vF) return s; if(CMP) visMiss++; s.vq=q; s.vc=light; s.vF=now; s.vCould=q.isCouldSee(0); s.vCan=q.isCanSee(0); return s; }
  /** -Dhorde.cmp=1: раз в 120 кадров одного и того же набора выключателей — строка счётчиков в лог */
  static final boolean CMP="1".equals(System.getProperty("horde.cmp"));
  static int visAsk,visMiss,sepRun,sepSkip,cmpN,cmpDue,cmpOpt,cmpFull,cmpForced; static final int[] cmpP=new int[6];
  static void cmp(){ if(cmpOpt!=Switch.opt){ cmpOpt=Switch.opt; zero(); } cmpN++; cmpDue+=dueN; for(int i=0;i<dueN;i++){ IsoZombie z=due[i]; if(z==null) continue; Z d=Z.of(z); if(d.period==1) cmpFull++; if(d.forced) cmpForced++; }
    ArrayList<IsoZombie> l=IsoWorld.instance.currentCell.getZombieList(); for(int i=0,n=l.size();i<n;i++){ int p=Z.of(l.get(i)).period; cmpP[p<=1?0:p<=2?1:p<=4?2:p<=8?3:p<=16?4:5]++; }
    if(cmpN<120) return; float k=1f/cmpN; Log.i(String.format(java.util.Locale.ROOT,"счёт [%s]: расчётов за кадр %.0f, каждый кадр %.0f (из них обязательных %.0f), зомби по периодам 1/2/4/8/16/реже %.0f/%.0f/%.0f/%.0f/%.0f/%.0f, растяжение %.2f, q %.2f, видимость спрошена %.0f, у игры %.0f, толчков с поиском %.0f, без поиска %.0f",Switch.get().replaceAll("[a-z]+=1,?",""),cmpDue*k,cmpFull*k,cmpForced*k,cmpP[0]*k,cmpP[1]*k,cmpP[2]*k,cmpP[3]*k,cmpP[4]*k,cmpP[5]*k,stretch,Tune.q,visAsk*k,visMiss*k,sepRun*k,sepSkip*k)); zero(); }
  private static void zero(){ visAsk=visMiss=sepRun=sepSkip=cmpN=cmpDue=cmpFull=cmpForced=0; Arrays.fill(cmpP,0); }
  /** всё, кроме обычных зомби: слово в слово порядок игры */
  static int other(IsoPlayer p,IsoMovingObject o,IsoGridSquare ps,float range,boolean hide,boolean client){
    if(o instanceof IsoPhysicsObject||o instanceof BaseVehicle) return 0; if(o==p){ p.spottedList.add(o); return 0; }
    IsoGridSquare q=o.getCurrentSquare(); if(q==null) return 0; float dist=IsoUtils.DistanceTo(o.getX(),o.getY(),p.x,p.y); int vc=0;
    IsoGameCharacter c=o instanceof IsoGameCharacter g?g:null; zombie.characters.animals.IsoAnimal an=o instanceof zombie.characters.animals.IsoAnimal g?g:null; IsoPlayer pl=an==null&&o instanceof IsoPlayer g?g:null; IsoZombie z=o instanceof IsoZombie g?g:null;
    if(z!=null&&z.isReanimatedForGrappleOnly()){ IsoMovingObject by=(Object)z.getGrappledBy() instanceof IsoMovingObject g?g:null; o.setAlphaAndTarget(by==null?1:by.getTargetAlpha()); }
    else if(client&&c!=null&&c.isInvisible()&&!p.getRole().hasCapability(Capability.SeesInvisiblePlayers)) c.setAlphaAndTarget(0,0);
    else { boolean could=q.isCouldSee(0)||z!=null&&z.couldSeeHeadSquare(p), can=could; if(pl==null||hide){ if(client&&pl!=null&&q.getCanSee(0)) can=true; else can=q.isCanSee(0)||z!=null&&z.canSeeHeadSquare(p); }
      if(!can&&(!(dist<range)||!could)){ o.setTargetAlpha(0,an!=null&&p.getAttachedAnimals().contains(an)?1:0); if(could) p.TestZombieSpotPlayer(o); }
      else { p.TestZombieSpotPlayer(o); if(c==null) return 0;
        if(c.isVisibleToPlayer[0]){ if(c instanceof IsoSurvivor) p.numSurvivorsInVicinity++; if(z!=null&&dist<3) vc=1; p.spottedList.add(c); if(pl==null) c.setTargetAlpha(0,1); if(!client&&pl!=null) pl.setTargetAlpha(0,1); } } }
    if(dist<2&&o.getTargetAlpha(0)==1) o.setAlpha(0,1); return vc; }
  /** голоса: игра обходит всех каждый кадр, а список голосов разбирает раз в 500 мс — хватает захода раз в ~150 мс */
  public static boolean vocals(IsoZombie z){ return on&&(now+z.getID())%Math.max(1,Math.min(16,(int)(150/Math.max(1f,frameMs))))!=0; }
  // ---- какие модели живы ----
  public static void cull(IsoWorld w){ if(!on){ w.sceneCullZombies$orig(); return; }
    try{ models(w); }catch(Throwable t){ mkN=0; Err.off(t,"sched","sceneCullZombies"); } }
  private static void models(IsoWorld w){
    ArrayList<IsoZombie> l=w.currentCell.getZombieList(); int max=Switch.render?2000:510, c=0; PerformanceSettings.animationSkip=0;
    for(int i=0,n=l.size();i<n;i++){ IsoZombie z=l.get(i); Z d=Z.of(z); S s=s(d); boolean alive=z.current!=null&&z.getCurrentState()!=FakeDeadZombieState.instance();
      boolean keepRecent=alive&&(zoomHold>0||Switch.render)&&(now-s.visAt<90)&&d.rank<max;
      boolean with=(s.vis&&alive)||keepRecent;
      if(with&&Frame.visible>max&&d.rank>=max) with=false;
      if(with){ if(z.ghost) continue; if(z.isSceneCulled()||!z.isAddedToModelManager()){ if(!s.vis) continue; var ms=z.legsSprite==null?null:z.legsSprite.modelSlot;
          if(ms!=null&&ms.remove) z.setSceneCulled(false); else { if(mkN==mk.length) mk=Arrays.copyOf(mk,mkN*2); mk[mkN++]=((long)Math.max(0,d.forced?d.rank-64:d.rank)<<32)|i; continue; } }
        if(z.legsSprite!=null&&z.legsSprite.modelSlot!=null){ ModelInstance m=z.legsSprite.modelSlot.model; if(m.animPlayer!=null) m.animPlayer.doBlending=d.rank<PerformanceSettings.numberZombiesBlended&&(!z.isAlphaAndTargetZero(0)||!z.isAlphaAndTargetZero(1)||!z.isAlphaAndTargetZero(2)||!z.isAlphaAndTargetZero(3)); } }
      else { if(z.hasActiveModel()) z.setSceneCulled(true); if(z.hasAnimationPlayer()) z.getAnimationPlayer().doBlending=false; } }
    if(mkN>0) make(l); }
  /** новая модель стоит дорого (одежда, части, кости): не больше ~2 мс за кадр, ближние первыми, вплотную к игроку — до 10 мс; остальные ждут очереди без модели */
  static long[] mk=new long[256]; static int mkN; static int mkMade,mkWait; static long mkNs,mkMax;
  static void make(ArrayList<IsoZombie> l){ Arrays.sort(mk,0,mkN); long t0=System.nanoTime(),t=0; int i=0; for(;i<mkN;i++){ IsoZombie z=l.get((int)mk[i]); if(i>0&&t>(Z.of(z).dist2<9?10_000_000L:2_000_000L)) break;
      z.setSceneCulled(false); long e=System.nanoTime()-t0; if(e-t>mkMax) mkMax=e-t; t=e; }
    mkMade+=i; mkNs+=t; mkWait=Math.max(mkWait,mkN-i); mkN=0; }
  // ---- расталкивание ----
  /** то же, что в игре для зомби, но сила толчка по прошедшему времени и без лишних проверок на каждую пару */
  public static void separate(IsoMovingObject o){ if(!on||!(o instanceof IsoZombie z)){ o.separate$orig(); return; } try{ apart(z); }catch(Throwable t){ Err.off(t,"sched","separate"); } }
  private static void apart(IsoZombie z){
    float mul=GameTime.instance.perObjectMultiplier, pace=pace(), times=Math.min(mul,16)*pace; S me=s(Z.of(z)); boolean half=false;
    if(pace<1&&(Switch.opt&PUSHES)!=0){ if(Float.isNaN(me.acc)) me.acc=(z.getID()&3)*0.25f; float acc=me.acc+times;
      // толчок ещё не набрался: соседей не ищем, только доводим вторую половину прошлого, чтобы движение шло каждый кадр
      if(acc<0.9f){ me.acc=acc; if(me.hx!=0||me.hy!=0){ if(solid(z)&&z.isPushableForSeparate()){ z.nx+=me.hx; z.ny+=me.hy; } me.hx=me.hy=0; } if(me.sepd) z.getNetworkCharacterAI().wasSeparated=true; if(CMP) sepSkip++;
        if(touches(z)) near(z,me,0,false); return; }
      me.acc=0; times=Math.min(acc,16); half=mul*pace<0.9f; }
    me.hx=me.hy=0; me.sepd=false; float x0=z.nx,y0=z.ny; if(CMP) sepRun++; near(z,me,times,(Switch.opt&PUSHES)==0?mul>1:times>1.01f);
    if(half){ me.hx=(z.nx-x0)*0.5f; me.hy=(z.ny-y0)*0.5f; z.nx-=me.hx; z.ny-=me.hy; } }
  /** Игроки, животные и предметы, которых можно задеть. Касание с ними игра сообщает каждый кадр: от него мутанты сбивают с ног (OnCharacterCollide), а толкаемый предмет набирает импульс. Реже делаются только сами толчки.
   * Касания зомби с зомби идут вместе с толчками: подписчиков, которым они нужны, нет ни в игре, ни в модах сервера. */
  static IsoMovingObject[] body=new IsoMovingObject[64]; static int bodyN; static final int TOUCH=Switch.bit("touch"), PUSHES=Switch.bit("push"), SEE=Switch.bit("see");
  static void nobody(){ Arrays.fill(body,null); bodyN=0; }
  static void bodies(IsoCell c){ int k=0; for(IsoMovingObject o:c.getObjectList()) if(!(o instanceof IsoZombie)&&!(o instanceof BaseVehicle)) k=body(o,k); var l=c.getPushableObjectList(); for(int i=0,n=l.size();i<n;i++) k=body(l.get(i),k);
    for(int i=k;i<bodyN;i++) body[i]=null; bodyN=k; }
  private static int body(IsoMovingObject o,int k){ if(k==body.length) body=Arrays.copyOf(body,k*2); body[k]=o; return k+1; }
  private static boolean touches(IsoZombie z){ if((Switch.opt&TOUCH)==0) return false; float x=z.nx,y=z.ny,w=z.width; for(int i=0;i<bodyN;i++){ IsoMovingObject b=body[i]; float dx=x-b.nx,dy=y-b.ny,r=w+b.width; if(dx*dx+dy*dy<r*r&&Math.abs(z.z-b.z)<=0.3f) return true; } return false; }
  private static void near(IsoZombie z,S me,float times,boolean more){
    if(!solid(z)||!z.isPushableForSeparate()) return; IsoGridSquare cur=z.current; IsoGridSquare[] near=cur.getSurroundingSquares(); int range=-1, mine=-1; float zh=z.z, reach=more?0.25f:0; int c=0; boolean sep=false;
    for(int i=0;i<=8;i++){ IsoGridSquare q=i==8?cur:near[i]; if(q==null) continue; ArrayList<IsoMovingObject> m=q.getMovingObjects(); int n=m.size(); if(n==0) continue; int open=q==cur?1:-1;
      for(int j=0;j<n&&j<m.size();j++){ IsoMovingObject b=m.get(j); if(b==z) continue; float w=z.width+b.width,dx=z.nx-b.nx,dy=z.ny-b.ny,l2=dx*dx+dy*dy; if(l2>=(w+reach)*(w+reach)||Math.abs(zh-b.z)>0.3f) continue; boolean hit=l2<w*w;
        IsoZombie bz=b instanceof IsoZombie g?g:null; if(bz!=null?!solid(bz):!b.isSolidForSeparate()) continue; if(open<0){ open=cur.isBlockedTo(q)?0:1; } if(open==0) break;
        if(bz==null&&!(b instanceof IsoGameCharacter)){ if(b instanceof BaseVehicle||!hit) continue; CollisionManager.instance.AddContact(z,b); return; }
        if(range<0){ range=z.distToNearestCamCharacter()<60?1:0; if(range==0) return; } if(hit&&!sep){ sep=me.sepd=true; z.getNetworkCharacterAI().wasSeparated=true; }
        boolean pushed; if(bz!=null&&bz.getGrappledBy()==null&&z.getGrappledBy()==null){ // кто толкает — неважно, пока он не падает от удара: своё состояние проверяем один раз
          if(mine<0) mine=z.getCurrentState()==ZombieHitReactionState.instance()&&!z.collideWhileHit||zombie.network.GameClient.client&&!NetworkZombieSimulator.getInstance().isZombieSimulated(z.getOnlineID())?0:1;
          pushed=mine==1&&(bz.collideWhileHit||bz.getCurrentState()!=ZombieHitReactionState.instance()); }
        else pushed=z.isPushedByForSeparate(b);
        if(pushed){ if(hit) push(z,dx,dy,l2,w,0.125f*Math.min(1,times)); if(more&&c<64){ nb[c*3]=b.nx; nb[c*3+1]=b.ny; nb[c++*3+2]=w; } } if(!hit) continue;
        if(bz==null||b.rerouteCollide!=null) z.collideWith(b); else if(!z.ghost) LuaEventManager.triggerEvent("OnCharacterCollide",z,b); } }
    // пропущенные кадры — повторами по 1/8, как в игре: один большой шаг от десятка соседей сразу выбрасывал зомби из толпы
    if(c>0) for(float left=times-1;left>0.01f;left--){ float f=0.125f*Math.min(1,left),x=z.nx,y=z.ny; for(int i=0;i<c;i++){ float w=nb[i*3+2],dx=z.nx-nb[i*3],dy=z.ny-nb[i*3+1],l2=dx*dx+dy*dy; if(l2<w*w) push(z,dx,dy,l2,w,f); } if(Math.abs(z.nx-x)+Math.abs(z.ny-y)<1e-4f) break; } }
  /** Игра толкает на 1/8 за КАДР, поэтому при 55 FPS толпа расползалась в 7 раз быстрее, чем при 8: зомби за спиной игрока отходили дальше слышимости, и игра их прятала. Толчков в секунду — не больше PUSH при любом FPS; ниже PUSH кадров — как в игре. 0 — как в игре всегда. */
  static final int PUSH=Integer.getInteger("horde.push",30);
  static float pace(){ return PUSH<=0||Diag.ON&&!Switch.tune?1:Math.min(1,frameMs*PUSH/1000); } // при диагностике tune=0 — старые толчки, для сравнения в одном прогоне
  static final float[] nb=new float[192];
  static void push(IsoZombie z,float dx,float dy,float l2,float w,float f){ float len=(float)Math.sqrt(l2); if(len>1e-5f){ float k=(len-w)*f/len; z.nx-=dx*k; z.ny-=dy*k; } }
  static boolean solid(IsoZombie z){ S s=s(Z.of(z)); if(s.solF==now) return s.sol; s.solF=now; return s.sol=z.isSolidForSeparate(); }
}
