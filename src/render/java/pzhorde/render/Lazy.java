package pzhorde.render;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicIntegerFieldUpdater;
import java.util.concurrent.locks.LockSupport;
import pzhorde.core.*;
import zombie.core.skinnedmodel.ModelManager;
import zombie.core.skinnedmodel.model.ModelSlotRenderData;
import zombie.core.textures.TextureDraw;
import zombie.debug.DebugOptions;
/** Подготовка моделей толпы пачками. Игра на каждую модель отдельно будит поток — это дороже самой подготовки. Здесь поток будится раз на PACK моделей,
 *  а если поток рендера дошёл до модели раньше, он готовит её сам. Только внутри Crowd.renderMovingObjects, остальные модели идут путём игры. */
public final class Lazy implements Future<Object> {
  private static final int PACK=16, BIT=Switch.bit("mdl"), THIN=Switch.bit("thin"); private static final boolean OK=!"0".equals(System.getProperty("horde.render.mdl"));
  private static final class Batch implements Runnable { final Lazy[] a=new Lazy[PACK]; int n; public void run(){ for(int i=0;i<n;i++) a[i].work(); } }
  static boolean open; private static Batch cur;
  private ModelSlotRenderData sd; private ModelManager.ModelSlot ms; private Runnable job; private Throwable bad;
  private static boolean on(){ return open&&OK&&(Switch.opt&BIT)!=0; }
  /** TextureDraw.drawModel */
  public static void draw(TextureDraw t,ModelManager.ModelSlot ms){
    if(!on()||!DebugOptions.instance.threadModelSlotInit.getValue()){ TextureDraw.drawModel$orig(t,ms); return; }
    t.type=TextureDraw.Type.DrawModel; t.a=ms.id; ModelSlotRenderData d=ModelSlotRenderData.alloc(); d.initModel(ms); t.drawer=d; Lazy l=new Lazy(); l.sd=d; l.ms=ms; put(l); t.future=l; }
  /** картинка из атласа */
  static Future<?> go(Runnable r){ if(!on()&&!(open&&(Switch.opt&THIN)!=0)) return TextureDraw.slotInitExec.submit(r); Lazy l=new Lazy(); l.job=r; put(l); return l; }
  private static void put(Lazy l){ Batch b=cur; if(b==null) b=cur=new Batch(); b.a[b.n++]=l; if(b.n==PACK) send(); }
  private static void send(){ Batch b=cur; cur=null; if(b!=null) TextureDraw.slotInitExec.execute(b); }
  static void flush(){ open=false; send(); }
  /** 0 — ждёт, 1 — считается, 2 — готово */
  private volatile int st; private static final AtomicIntegerFieldUpdater<Lazy> ST=AtomicIntegerFieldUpdater.newUpdater(Lazy.class,"st");
  private boolean work(){ if(st!=0||!ST.compareAndSet(this,0,1)) return false;
    try{ if(job!=null) job.run(); else{ ModelSlotRenderData d=sd; synchronized(d){ d.init(ms); } } }catch(Throwable t){ bad=t; }finally{ job=null; sd=null; ms=null; st=2; } return true; }
  public boolean cancel(boolean b){ return false; } public boolean isCancelled(){ return false; } public boolean isDone(){ return st==2; }
  public Object get(long t,TimeUnit u) throws ExecutionException { return done(); }
  public Object get() throws ExecutionException { return done(); }
  private Object done() throws ExecutionException { if(st!=2&&!work()) for(int i=0;st!=2;i++) if(i<4000) Thread.onSpinWait(); else LockSupport.parkNanos(20_000); if(bad!=null) throw new ExecutionException(bad); return null; }
}
